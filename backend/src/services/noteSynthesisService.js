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
  getConfiguredProviders,
  getProviderConfig,
  generateCloudSingleShotSynthesis,
  generateCloudMapBatch,
  generateCloudMasterSynthesis,
} = require('./cloudLlmService');
const { tokenize } = require('./tfidf');
const { effectiveObsType, observationText } = require('../utils/observationType');
const { withLectureLock } = require('../utils/lectureLock');
const { logInfo, logWarn } = require('../utils/logger');

const DEFAULT_MAX_BATCHES = 5;
const DEFAULT_BATCH_CHARS = 5800;
const GROQ_MAX_BATCHES = 3;
const GROQ_BATCH_CHARS = 5500;
const MAX_TOTAL_PACING_MS = 55000;
const MAX_SINGLE_WAIT_MS = 22000;
const CLOUD_PROVIDER_MODES = new Set(['auto', 'cloud', 'groq', 'gemini', 'cerebras']);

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

function sanitizeHeadingLine(rawLine) {
  return stripLeadingHeading(rawLine)
    .replace(/\(\s*click for assignment\s*\)/gi, '')
    .replace(/\s*[-–—:]\s*$/, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function extractMaterialHeadings(materials) {
  const headings = [];
  for (const material of materials) {
    if (material?.extraction?.status !== 'done') continue;
    for (const page of material.extraction.pages || []) {
      const firstLine = String(page?.text || '')
        .split(/\r?\n/)
        .map((line) => sanitizeHeadingLine(line))
        .find((line) => line.length >= 6);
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

function collectCleanMaterialPages(materials) {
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
  return allPages;
}

function buildSingleShotMaterialText(materials, maxChars = 60000) {
  const allPages = collectCleanMaterialPages(materials);
  if (!allPages.length) {
    return { text: '', totalPages: 0, pagesCovered: 0 };
  }
  const totalRaw = allPages.reduce((sum, p) => sum + p.text.length + 32, 0);
  const perPageCap = totalRaw > maxChars
    ? Math.max(300, Math.floor((maxChars * 0.94) / allPages.length))
    : 6000;
  const text = allPages
    .map((p) => `[${p.materialName} p.${p.pageIndex}]\n${p.text.length > perPageCap ? `${p.text.slice(0, perPageCap - 3)}...` : p.text}`)
    .join('\n\n');
  return {
    text,
    totalPages: allPages.length,
    pagesCovered: allPages.length,
  };
}

/**
 * Groups ALL extracted pages across all uploaded materials into <= maxBatches balanced
 * batches staying well inside the target provider's TPM budget.
 */
function buildMaterialBatches(materials, options = {}) {
  const maxBatches = Math.max(1, Number(options.maxBatches) || DEFAULT_MAX_BATCHES);
  const targetChars = Math.max(1200, Number(options.targetChars) || DEFAULT_BATCH_CHARS);
  const allPages = collectCleanMaterialPages(materials);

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

function computeBoundedWait(requestedMs, budgetState) {
  const remaining = Math.max(0, MAX_TOTAL_PACING_MS - budgetState.waitedMs);
  if (remaining <= 0) return 0;
  const clamped = Math.min(MAX_SINGLE_WAIT_MS, remaining, Math.max(0, Math.round(requestedMs || 0)));
  budgetState.waitedMs += clamped;
  return clamped;
}

async function withSingleRateLimitRetry(fn, budgetState) {
  try {
    return await fn();
  } catch (err) {
    if (err?.status !== 429) throw err;
    const rawWait = err.retryAfterMs || err.resetTokensMs || 15000;
    const delay = computeBoundedWait(rawWait, budgetState);
    if (delay <= 0 && process.env.NODE_ENV !== 'test') throw err;
    await waitMs(delay);
    return fn();
  }
}

async function runBudgetedMapReduce(question, batches, evidence, options = {}) {
  const startedAt = Date.now();
  const providerName = options.provider || 'groq';
  const providerCfg = getProviderConfig(providerName);
  const mapMaxTokens = options.mapMaxTokens || (providerName === 'groq' ? 1200 : 1500);
  const budgetState = { waitedMs: 0 };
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
        const mapped = await withSingleRateLimitRetry(
          () => generateCloudMapBatch(batch.text, {
            materialName: batch.materialName,
            pageRange: batch.pageRange,
          }, {
            provider: providerName,
            temperature: config.groqTemperature,
            maxTokens: mapMaxTokens,
          }),
          budgetState
        );
        batchSummaries.push({
          pageRange: batch.pageRange,
          summary: mapped.content,
        });
        pagesCovered += batch.pageCount;

        if (
          providerName === 'groq'
          && i < batches.length - 1
          && mapped.remainingTokens !== null
          && mapped.remainingTokens < 2600
        ) {
          const delay = computeBoundedWait(Math.max(4500, mapped.resetTokensMs || 18000), budgetState);
          await waitMs(delay);
        }
      } catch (err) {
        logWarn('ai', {
          task: 'note-map',
          provider: providerName,
          batch: i + 1,
          pageRange: batch.pageRange,
          status: err?.status || undefined,
          reason: String(err?.message || err),
        });
        batchSummaries.push({
          pageRange: batch.pageRange,
          summary: batch.text.slice(0, 900),
        });
        pagesCovered += batch.pageCount;
      }
    }
  }

  const masterMaxTokens = options.maxTokens || Math.max(4096, providerCfg.maxTokens || 4096);
  const reduced = await withSingleRateLimitRetry(
    () => generateCloudMasterSynthesis(question, batchSummaries, evidence, {
      provider: providerName,
      maxTokens: masterMaxTokens,
      temperature: config.groqTemperature,
    }),
    budgetState
  );

  logInfo('ai', {
    task: 'note-synthesis',
    provider: reduced.provider,
    model: reduced.model,
    batches: batches.length,
    pagesCovered,
    waitedMs: budgetState.waitedMs,
    durationMs: Date.now() - startedAt,
  });

  return {
    ...reduced,
    generationError: null,
    pagesCovered,
    batchCount: batches.length,
  };
}

async function runCloudSynthesisChain(question, materials, evidenceForLlm, options = {}) {
  const providerOrder = getConfiguredProviders('synthesis');
  const errors = [];

  for (let i = 0; i < providerOrder.length; i += 1) {
    const providerName = providerOrder[i];
    const startedAt = Date.now();
    try {
      if (providerName === 'gemini') {
        const singleShot = buildSingleShotMaterialText(materials, 60000);
        const masterMax = options.maxTokens || Math.max(4096, config.geminiMaxTokens);
        const res = await generateCloudSingleShotSynthesis(question, singleShot.text, evidenceForLlm, {
          provider: 'gemini',
          maxTokens: masterMax,
          temperature: config.groqTemperature,
        });
        logInfo('ai', {
          task: 'note-synthesis',
          provider: res.provider,
          model: res.model,
          mode: 'single-shot',
          pagesCovered: singleShot.pagesCovered,
          durationMs: Date.now() - startedAt,
        });
        return {
          generated: {
            ...res,
            generationError: null,
            pagesCovered: singleShot.pagesCovered,
            batchCount: singleShot.totalPages ? 1 : 0,
          },
          cloudError: null,
        };
      }

      const batchOpts = providerName === 'groq'
        ? { maxBatches: GROQ_MAX_BATCHES, targetChars: GROQ_BATCH_CHARS }
        : { maxBatches: DEFAULT_MAX_BATCHES, targetChars: 7500 };
      const { batches } = buildMaterialBatches(materials, batchOpts);
      const res = await runBudgetedMapReduce(question, batches, evidenceForLlm, {
        ...options,
        provider: providerName,
      });
      return { generated: res, cloudError: null };
    } catch (err) {
      const statusLabel = err?.status ? `HTTP ${err.status}` : 'ERR';
      const detail = String(err?.message || err).slice(0, 140);
      errors.push(`${providerName} (${statusLabel}): ${detail}`);
      logWarn('ai', {
        task: 'note-synthesis',
        provider: providerName,
        status: err?.status || undefined,
        fallbackTo: i < providerOrder.length - 1
          ? providerOrder[i + 1]
          : (config.llmEnabled ? 'local-transformers' : 'evidence-fallback'),
        reason: detail,
      });
    }
  }

  return {
    generated: null,
    cloudError: errors.length ? errors.join(' | ').slice(0, 320) : null,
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
  const { totalPages } = buildMaterialBatches(materials);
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

  const configuredProviders = getConfiguredProviders('synthesis');
  const canUseCloud = config.aiEnabled
    && config.noteSynthesisEnabled
    && CLOUD_PROVIDER_MODES.has(config.llmProvider)
    && configuredProviders.length > 0;

  let generated = null;
  let cloudError = null;
  if (canUseCloud) {
    const chain = await runCloudSynthesisChain(question, materials, evidenceForLlm, options);
    generated = chain.generated;
    cloudError = chain.cloudError;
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

  const finalError = generated.provider === 'evidence-fallback'
    ? (cloudError || generated.generationError || null)
    : null;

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
      generationError: finalError,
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
  buildSingleShotMaterialText,
  sanitizeHeadingLine,
};
