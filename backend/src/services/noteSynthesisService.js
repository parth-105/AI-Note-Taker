const Observation = require('../models/observation.model');
const Lecture = require('../models/lecture.model');
const LectureMaterial = require('../models/lectureMaterial.model');
const SynthesizedNote = require('../models/synthesizedNote.model');
const config = require('../config');
const { ApiError } = require('../middleware/errorHandler');
const { syncObservationClusters } = require('./clusterService');
const { generateAnswer, buildMaterialChunks, cleanTableTextForDisplay } = require('./answerService');
const { tokenize } = require('./tfidf');
const { effectiveObsType, observationText } = require('../utils/observationType');
const { withLectureLock } = require('../utils/lectureLock');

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

async function buildCollectiveNote(lectureId, options = {}) {
  const lecture = await Lecture.findById(lectureId);
  if (!lecture) {
    throw new ApiError(404, 'Lecture not found');
  }

  const [clusters, clusteredObservations, materials] = await withLectureLock(lectureId, async () => {
    const syncedClusters = await syncObservationClusters(lectureId);
    const [obs, mats] = await Promise.all([
      Observation.find({
        lectureId,
        isDuplicate: { $ne: true },
        $or: [
          { text: { $ne: '' } },
          { ocrText: { $ne: '' } },
        ],
      }).sort({ createdAt: 1 }),
      LectureMaterial.find({ lectureId }).sort({ createdAt: -1 }),
    ]);
    return [syncedClusters, obs, mats];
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
  const materialChunks = buildMaterialChunks(materials).slice(0, 6);

  const coveredTopics = uniqueByContent([
    ...clusters.map((cluster) => cluster.label),
    ...materialHeadings,
    ...clusteredObservations.map((observation) => observationText(observation)),
    ...extractTopicsFromText(lecture.topic || ''),
    ...extractTopicsFromText(lecture.subject || ''),
  ], 12);

  const question = options.question
    || 'What important topics, questions, and confusion points appear in the collective student notes and lecture materials?';

  const evidenceForLlm = {
    observations: clusteredObservations.slice(0, 15).map((observation) => ({
      observation,
      score: 1,
    })),
    materials: materialChunks.map((chunk) => ({ ...chunk, score: 1 })),
    observationCount: clusteredObservations.length,
    materialChunkCount: materialChunks.length,
    clusters,
    insights: [],
  };

  const generated = await generateAnswer(question, evidenceForLlm, {
    task: 'note-synthesis',
    enabled: config.aiEnabled && config.noteSynthesisEnabled,
    allowLocal: config.llmEnabled,
    preferCloud: config.llmProvider === 'cloud' || config.llmProvider === 'groq',
    cloud: {
      maxTokens: options.maxTokens || config.groqMaxTokens,
      temperature: config.groqTemperature,
      mode: 'synthesis',
    },
    maxTokens: options.maxTokens || 320,
  });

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
    },
  });

  return {
    note,
    materialCount: materials.length,
  };
}

module.exports = {
  buildCollectiveNote,
};
