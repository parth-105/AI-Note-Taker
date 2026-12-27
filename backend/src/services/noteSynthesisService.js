const Observation = require('../models/observation.model');
const Lecture = require('../models/lecture.model');
const LectureMaterial = require('../models/lectureMaterial.model');
const LectureInsight = require('../models/lectureInsight.model');
const SynthesizedNote = require('../models/synthesizedNote.model');
const config = require('../config');
const { ApiError } = require('../middleware/errorHandler');
const { syncObservationClusters } = require('./clusterService');
const { generateAnswer, buildMaterialChunks, cleanTableTextForDisplay } = require('./answerService');
const {
  hasCloudLlm,
  generateCloudMapBatch,
  generateCloudMasterSynthesis,
} = require('./cloudLlmService');
const { tokenize } = require('./tfidf');
const { effectiveObsType, observationText } = require('../utils/observationType');
const { withLectureLock } = require('../utils/lectureLock');
const { logInfo, logWarn } = require('../utils/logger');

const DEFAULT_MAX_BATCHES = 5;
const DEFAULT_BATCH_CHARS = 5800;

function stripLeadingHeading(line) {
  return String(line || '').replace(/^\s*#{1,6}\s+/, '').trim();
}

function cleanEvidenceText(text, maxLength = 220) {
  const value = stripLeadingHeading(cleanTableTextForDisplay(text).replace(/\s+/g, ' ').trim());
  return value.length > maxLength ? `${value.slice(0, maxLength - 1)}...` : value;
}

function uniqueByContent(values, maxItems = 8) {
  const set = new Set();
  const result = [];
  for (const value of values) {
    const key = String(value || '').toLowerCase().replace(/\s+/g, ' ').trim();
    if (key && !set.has(key)) {
      set.add(key);
      result.push(cleanEvidenceText(value, 180));
    }
  }
  return result.slice(0, maxItems);
}

function extractTopicsFromText(value) {
  return tokenize(value)
    .filter((term) => term.length > 2)
    .slice(0, 8);
}

function extractMaterialHeadings(materials) {
  const headings = [];
  for (const material of materials) {
    if (material?.extraction?.status !== 'done') continue;
    for (const page of material.extraction.pages || []) {
      const firstLine = String(page?.text || '')
        .split(/\r?\n/)
        .map((line) => stripLeadingHeading(line))
        .find((line) => line.length >= 3);
      if (firstLine) {
        headings.push(`${material.originalName || 'Material'} (p.${page.index}): ${cleanEvidenceText(firstLine, 120)}`);
      }
    }
  }
  return headings;
}

function formatPageRange(pages) {
  if (!pages.length) return 'pages';
  const first = pages[0].pageIndex;
  const last = pages[pages.length - 1].pageIndex;
  return first === last ? `p.${first}` : `p.${first}-p.${last}`;
}

/**
 * Groups ALL extracted pages across all uploaded materials into <= maxBatches balanced
 * batches staying well inside Groq's free-tier 8,000 TPM budget.
 */
function buildMaterialBatches(materials, options = {}) {
  const maxBatches = Math.max(1, Number(options.maxBatches) || DEFAULT_MAX_BATCHES);
  const targetChars = Math.max(1200, Number(options.targetChars) || DEFAULT_BATCH_CHARS);

  const allPages = [];
  for (const material of materials || []) {
    if (material?.extraction?.status !== 'done') continue;
    const materialName = material.originalName || material.filename || 'Material';
    const rawPages = Array.isArray(material.extraction.pages) && material.extraction.pages.length
      ? material.extraction.pages
      : (material.extraction.fullText ? [{ index: 1, text: material.extraction.fullText }] : []);
    for (const page of rawPages) {
      const text = cleanTableTextForDisplay(page?.text || '');
      if (!text) continue;
      allPages.push({
        materialName,
        pageIndex: page.index ?? allPages.length + 1,
        text,
      });
    }
  }

  if (!allPages.length) {
    return { batches: [], totalPages: 0 };
  }

  const totalChars = allPages.reduce((sum, p) => sum + p.text.length + 16, 0);
  const desiredBatches = Math.min(maxBatches, Math.max(1, Math.ceil(totalChars / targetChars)));
  const maxTotalBudget = maxBatches * targetChars;
  const perPageCap = totalChars > maxTotalBudget
    ? Math.max(250, Math.floor((maxTotalBudget * 0.92) / allPages.length))
    : 4000;

  const trimmedPages = allPages.map((p) => ({
    ...p,
    entry: `[${p.materialName} p.${p.pageIndex}]\n${p.text.length > perPageCap ? `${p.text.slice(0, perPageCap - 3)}...` : p.text}`,
  }));

  // Partition sequentially into desiredBatches balanced groups so every page p.1..p.N is covered.
  const batches = [];
  const totalTrimmedChars = trimmedPages.reduce((sum, p) => sum + p.entry.length + 2, 0);
  const batchTarget = Math.ceil(totalTrimmedChars / desiredBatches);

  let current = [];
  let currentLen = 0;
  for (let i = 0; i < trimmedPages.length; i += 1) {
    const page = trimmedPages[i];
    const remainingPages = trimmedPages.length - i;
    const remainingSlots = desiredBatches - batches.length - 1;
    if (
      current.length > 0
      && remainingSlots > 0
      && (currentLen + page.entry.length > batchTarget || remainingPages === remainingSlots)
    ) {
      batches.push({
        materialName: current[0].materialName,
        pageRange: formatPageRange(current),
        pageCount: current.length,
        text: current.map((p) => p.entry).join('\n\n'),
      });
      current = [];
      currentLen = 0;
    }
    current.push(page);
    currentLen += page.entry.length + 2;
  }
  if (current.length) {
    batches.push({
      materialName: current[0].materialName,
      pageRange: formatPageRange(current),
      pageCount: current.length,
      text: current.map((p) => p.entry).join('\n\n'),
    });
  }

  return { batches, totalPages: allPages.length };
}

function waitMs(ms) {
  if (!ms || ms <= 0 || process.env.NODE_ENV === 'test') return Promise.resolve();
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function runBudgetedMapReduce(question, batches, evidence, options = {}) {
  const startedAt = Date.now();
  const batchSummaries = [];
  let pagesCovered = 0;

  if (batches.length === 1) {
    batchSummaries.push({
      pageRange: batches[0].pageRange,
      summary: batches[0].text,
    });
    pagesCovered = batches[0].pageCount;
  } else if (batches.length > 1) {
    for (let i = 0; i < batches.length; i += 1) {
      const batch = batches[i];
      try {
        const mapped = await generateCloudMapBatch(batch.text, {
          materialName: batch.materialName,
          pageRange: batch.pageRange,
        }, {
          temperature: config.groqTemperature,
          maxTokens: 1500,
        });
        batchSummaries.push({
          pageRange: batch.pageRange,
          summary: mapped.content,
        });
        pagesCovered += batch.pageCount;

        // Pace requests safely on Groq's 8,000 TPM free tier when remaining budget drops low.
        if (i < batches.length - 1 && mapped.remainingTokens !== null && mapped.remainingTokens < 2400) {
          await waitMs(4500);
        }
      } catch (err) {
        logWarn('ai', {
          task: 'note-map',
          batch: i + 1,
          pageRange: batch.pageRange,
          reason: String(err?.message || err),
        });
        // Preserve heading/excerpt fallback for this batch instead of dropping its pages silently.
        batchSummaries.push({
          pageRange: batch.pageRange,
          summary: batch.text.slice(0, 900),
        });
        pagesCovered += batch.pageCount;
      }
    }
  }

  const masterMaxTokens = options.maxTokens || Math.max(4096, config.groqMaxTokens);
  const reduced = await generateCloudMasterSynthesis(question, batchSummaries, evidence, {
    maxTokens: masterMaxTokens,
    temperature: config.groqTemperature,
  });

  logInfo('ai', {
    task: 'note-synthesis',
    provider: reduced.provider,
    model: reduced.model,
    batches: batches.length,
    pagesCovered,
    durationMs: Date.now() - startedAt,
  });

  return {
    ...reduced,
    generationError: null,
    pagesCovered,
    batchCount: batches.length,
  };
}

async function buildCollectiveNote(lectureId, options = {}) {
  const lecture = await Lecture.findById(lectureId);
  if (!lecture) {
    throw new ApiError(404, 'Lecture not found');
  }

  const [clusters, clusteredObservations, materials, insights] = await withLectureLock(lectureId, async () => {
    const syncedClusters = await syncObservationClusters(lectureId);
    const [obs, mats, ins] = await Promise.all([
      Observation.find({
        lectureId,
        isDuplicate: { $ne: true },
        $or: [
          { text: { $ne: '' } },
          { ocrText: { $ne: '' } },
        ],
      }).sort({ createdAt: 1 }),
      LectureMaterial.find({ lectureId }).sort({ createdAt: -1 }),
      LectureInsight.find({ lectureId }).sort({ createdAt: -1 }).limit(6),
    ]);
    return [syncedClusters, obs, mats, ins];
  });

  // Always use evidence language. Notes do not prove student understanding.
  const importantPoints = [];
  const commonQuestions = [];
  const confusionPoints = [];
  const optionalNotes = [];

  for (const cluster of clusters) {
    const items = clusteredObservations.filter(
      (o) => String(o.clusterRef || '') === String(cluster._id)
    );
    if (!items.length) continue;

    const participants = cluster.participantCount
      || new Set(items.map((o) => String(o.studentId))).size;
    const label = cleanEvidenceText(cluster.label, 160);

    const importantItems = items.filter((o) => effectiveObsType(o) === 'IMPORTANT');
    const questionItems = items.filter((o) => effectiveObsType(o) === 'QUESTION');
    const confusionItems = items.filter((o) => effectiveObsType(o) === 'CONFUSION');
    const questionParticipants = new Set(questionItems.map((o) => String(o.studentId))).size;
    const confusionParticipants = new Set(confusionItems.map((o) => String(o.studentId))).size;

    if (importantItems.length) {
      importantPoints.push(
        `${label} was emphasized by ${participants} student${participants === 1 ? '' : 's'}.`
      );
    }

    if (questionParticipants >= 3) {
      commonQuestions.push(`${label} was asked independently by ${questionParticipants} students.`);
    } else if (questionItems.length) {
      optionalNotes.push(`A question about ${label} appeared in the lecture evidence.`);
    }

    if (confusionParticipants >= 5) {
      confusionPoints.push(`Several students reported confusion around ${label} (${confusionParticipants} students).`);
    } else if (confusionItems.length) {
      optionalNotes.push(`Confusion evidence appeared around ${label}.`);
    }
  }

  const materialHeadings = extractMaterialHeadings(materials);
  const { batches, totalPages } = buildMaterialBatches(materials);
  const fallbackChunks = buildMaterialChunks(materials).slice(0, 12);

  const coveredTopics = uniqueByContent([
    ...clusters.map((cluster) => cluster.label),
    ...materialHeadings,
    ...clusteredObservations.map((observation) => observationText(observation)),
    ...extractTopicsFromText(lecture.topic || ''),
    ...extractTopicsFromText(lecture.subject || ''),
  ], 18);

  const question = options.question
    || 'Produce a complete, exam-ready collective study guide covering every page of the uploaded lecture materials and all classmate observations (important, questions, and confusion points).';

  const evidenceForLlm = {
    observations: clusteredObservations.slice(0, 30).map((observation) => ({
      observation,
      score: 1,
    })),
    materials: fallbackChunks.map((chunk) => ({ ...chunk, score: 1 })),
    observationCount: clusteredObservations.length,
    materialChunkCount: totalPages,
    clusters,
    insights,
  };

  const canUseCloud = config.aiEnabled
    && config.noteSynthesisEnabled
    && (config.llmProvider === 'cloud' || config.llmProvider === 'groq')
    && hasCloudLlm();

  let generated;
  if (canUseCloud) {
    try {
      generated = await runBudgetedMapReduce(question, batches, evidenceForLlm, options);
    } catch (err) {
      logWarn('ai', {
        task: 'note-synthesis',
        provider: 'groq',
        fallbackTo: config.llmEnabled ? 'local-transformers' : 'evidence-fallback',
        reason: String(err?.message || err),
      });
    }
  }

  if (!generated) {
    generated = await generateAnswer(question, evidenceForLlm, {
      task: 'note-synthesis',
      enabled: config.aiEnabled && config.noteSynthesisEnabled,
      allowLocal: config.llmEnabled,
      preferCloud: false,
      maxTokens: options.maxTokens || 320,
    });
  }

  const note = await SynthesizedNote.create({
    lectureId,
    title: `Collective class note: ${lecture.title || lecture.subject || 'Lecture'}`,
    summary: generated.answer,
    sections: {
      importantPoints: uniqueByContent(importantPoints),
      commonQuestions: uniqueByContent(commonQuestions),
      confusionPoints: uniqueByContent(confusionPoints),
      coveredTopics,
      optionalNotes: uniqueByContent(optionalNotes),
    },
    evidenceClusters: clusters.slice(0, 12).map((cluster) => ({
      clusterId: cluster._id,
      label: cleanEvidenceText(cluster.label, 180),
      participantCount: cluster.participantCount,
    })),
    generation: {
      provider: generated.provider,
      model: generated.model,
      evidenceObservationCount: clusteredObservations.length,
      materialPagesCovered: generated.pagesCovered || 0,
      materialPagesTotal: totalPages,
      batchCount: generated.batchCount || 0,
    },
  });

  return {
    note,
    materialCount: materials.length,
  };
}

module.exports = {
  buildCollectiveNote,
  buildMaterialBatches,
};
