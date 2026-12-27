const Observation = require('../models/observation.model');
const ObservationCluster = require('../models/observationCluster.model');
const LectureInsight = require('../models/lectureInsight.model');
const LectureMaterial = require('../models/lectureMaterial.model');
const config = require('../config');
const { embedTexts } = require('./embeddingService');
const {
  buildVocabulary,
  buildDocumentFrequency,
  tfidfVector,
  cosine,
} = require('./tfidf');
const { generateCloudAnswer, hasCloudLlm, formatElapsedTag } = require('./cloudLlmService');
const { effectiveObsType, observationText } = require('../utils/observationType');

const TAG_INTENT_PATTERNS = [
  ['IMPORTANT', /\b(important|key|highlight|highlighted|exam|formula|marked|critical)\b/i],
  ['QUESTION', /\b(question|questions|asked|ask|doubt|doubts|query|queries)\b/i],
  ['CONFUSION', /\b(confus\w*|unclear|hard|difficult|stuck|struggl\w*|lost)\b/i],
  ['EXAMPLE', /\b(example|examples|demo|sample|illustration)\b/i],
  ['NOTE', /\b(notes?|summary|wrote|written)\b/i],
];

function detectRequestedTags(question) {
  const text = String(question || '');
  const matched = new Set();
  for (const [tag, regex] of TAG_INTENT_PATTERNS) {
    if (regex.test(text)) matched.add(tag);
  }
  return matched;
}
const { logInfo, logWarn } = require('../utils/logger');

const generators = new Map();

async function getGenerator(modelName) {
  if (generators.has(modelName)) return generators.get(modelName);
  try {
    const transformers = require('@huggingface/transformers');
    if (transformers.env) {
      transformers.env.cacheDir = config.hfCacheDir;
    }
    const generator = await transformers.pipeline('text2text-generation', modelName);
    generators.set(modelName, generator);
    return generator;
  } catch (err) {
    console.warn('[answerService] local generator unavailable:', err?.message || err);
    return null;
  }
}

function buildMaterialChunks(materials, maxChunkChars = 600) {
  const chunks = [];
  for (const material of materials) {
    if (material?.extraction?.status !== 'done') continue;
    const materialName = material.originalName || material.filename || 'material';
    const pages = Array.isArray(material.extraction.pages) && material.extraction.pages.length
      ? material.extraction.pages
      : (material.extraction.fullText ? [{ index: 1, text: material.extraction.fullText }] : []);

    for (const page of pages) {
      const clean = String(page?.text || '').replace(/\s+/g, ' ').trim();
      if (!clean) continue;
      for (let offset = 0; offset < clean.length; offset += maxChunkChars) {
        const text = clean.slice(offset, offset + maxChunkChars).trim();
        if (!text) continue;
        chunks.push({
          materialId: material._id,
          materialName,
          format: material.format,
          pageIndex: page.index,
          text,
        });
      }
    }
  }
  return chunks.slice(0, 200);
}

async function retrieveEvidence(lectureId, question, options = {}) {
  const obsLimit = Math.min(500, Math.max(1, Number(options.limit) || 500));

  const [observations, materials, clusters, insights] = await Promise.all([
    Observation.find({
      lectureId,
      isDuplicate: { $ne: true },
      $or: [
        { text: { $ne: '' } },
        { ocrText: { $ne: '' } },
      ],
    }).select('+embedding').sort({ createdAt: -1 }).limit(obsLimit),
    LectureMaterial.find({
      lectureId,
      'extraction.status': 'done',
    }).sort({ createdAt: -1 }).limit(20),
    ObservationCluster.find({ lectureId }).sort({ participantCount: -1 }).limit(8),
    LectureInsight.find({ lectureId }).sort({ createdAt: -1 }).limit(5),
  ]);

  const materialChunks = buildMaterialChunks(materials);
  if (!observations.length && !materialChunks.length) {
    return {
      observations: [],
      materials: [],
      observationCount: 0,
      materialChunkCount: 0,
      clusters,
      insights,
    };
  }

  const lowerQuestion = String(question || '').toLowerCase();
  const requestedTags = detectRequestedTags(lowerQuestion);
  const obsTags = observations.map((obs) => effectiveObsType(obs));
  const obsDocs = observations.map((obs, idx) => `${observationText(obs)} ${obsTags[idx].toLowerCase()}`.trim());
  const matDocs = materialChunks.map((chunk) => chunk.text);
  const allDocs = [...obsDocs, ...matDocs];

  let questionVec = null;
  let docVecs = null;

  if (config.embeddingsEnabled) {
    const missingIdx = [];
    const textsToEmbed = [lowerQuestion];
    const cachedObsVecs = observations.map((obs, idx) => {
      if (Array.isArray(obs.embedding) && obs.embedding.length > 0) {
        return obs.embedding;
      }
      missingIdx.push(idx);
      textsToEmbed.push(obsDocs[idx]);
      return null;
    });
    const matOffset = textsToEmbed.length;
    textsToEmbed.push(...matDocs);

    try {
      const embedded = await embedTexts(textsToEmbed, options.embedding || {});
      if (embedded?.length === textsToEmbed.length) {
        questionVec = embedded[0];
        for (let i = 0; i < missingIdx.length; i += 1) {
          cachedObsVecs[missingIdx[i]] = embedded[1 + i];
        }
        const matVecs = embedded.slice(matOffset);
        const dim = questionVec?.length || 0;
        const candidateDocVecs = [...cachedObsVecs, ...matVecs];
        if (dim > 0 && candidateDocVecs.every((v) => Array.isArray(v) && v.length === dim)) {
          docVecs = candidateDocVecs;
        }
      }
    } catch (err) {
      embeddingFallbackWarned(err?.message || err);
    }
  }

  if (!docVecs || !questionVec) {
    const corpus = [...allDocs, lowerQuestion];
    const vocab = buildVocabulary(corpus);
    const df = buildDocumentFrequency(corpus);
    questionVec = tfidfVector(lowerQuestion, vocab, df);
    docVecs = allDocs.map((doc) => tfidfVector(doc, vocab, df));
  }

  const scoredObservations = observations
    .map((observation, index) => {
      const semanticScore = cosine(questionVec, docVecs[index]);
      const tagBoost = requestedTags.has(obsTags[index]) ? 0.35 : 0;
      return {
        observation,
        score: Number((semanticScore + tagBoost).toFixed(4)),
      };
    })
    .filter((item) => item.score > 0)
    .sort((a, b) => b.score - a.score)
    .slice(0, 6);

  const obsCount = observations.length;
  const scoredMaterials = materialChunks
    .map((chunk, index) => ({
      ...chunk,
      score: Number(cosine(questionVec, docVecs[obsCount + index]).toFixed(4)),
    }))
    .filter((item) => item.score > 0)
    .sort((a, b) => b.score - a.score)
    .slice(0, 4);

  return {
    observations: scoredObservations,
    materials: scoredMaterials,
    observationCount: observations.length,
    materialChunkCount: materialChunks.length,
    clusters,
    insights,
  };
}

function formatEvidenceForPrompt(evidence) {
  const lines = [];
  for (const item of evidence.observations || []) {
    const obs = item.observation;
    const type = effectiveObsType(obs);
    const ts = formatElapsedTag(obs?.elapsedSec);
    const mediaTag = obs?.image?.url ? ' PHOTO' : '';
    const text = observationText(obs);
    lines.push(`${lines.length + 1}. [OBSERVATION:${type} @ ${ts}${mediaTag}] ${text}`);
  }
  for (const item of evidence.materials || []) {
    const name = item.materialName || 'material';
    const page = item.pageIndex != null ? ` p.${item.pageIndex}` : '';
    lines.push(`${lines.length + 1}. [MATERIAL:${name}${page}] ${item.text}`);
  }
  return lines.join('\n');
}

function fallbackAnswer(question, evidence) {
  const obsList = evidence.observations || [];
  const matList = evidence.materials || [];

  if (!obsList.length && !matList.length) {
    return 'No matching evidence was found in this lecture. Ask the faculty for clarification.';
  }

  const parts = [];
  if (obsList.length) {
    const top = obsList[0];
    const topText = observationText(top.observation);
    const types = [...new Set(obsList.map((item) => effectiveObsType(item.observation)))];
    const typeText = types.map((type) => type.toLowerCase()).join(', ');

    if (obsList.length === 1) {
      parts.push(`Based on one matching ${typeText} observation, the strongest related lecture evidence says: "${topText}".`);
    } else {
      const bullets = obsList
        .slice(0, 3)
        .map((item) => `- [OBSERVATION:${effectiveObsType(item.observation)}] ${observationText(item.observation)}`)
        .join('\n');
      parts.push(`Based on ${obsList.length} matching observations (${typeText}), the most relevant lecture evidence is:\n${bullets}`);
    }
  }

  if (matList.length) {
    const matBullets = matList
      .slice(0, 2)
      .map((m) => `- [MATERIAL:${m.materialName || 'material'}${m.pageIndex != null ? ` p.${m.pageIndex}` : ''}] ${m.text.slice(0, 220)}`)
      .join('\n');
    parts.push(`Related lecture material evidence:\n${matBullets}`);
  }

  return parts.join('\n\n');
}

async function generateAnswer(question, evidence, options = {}) {
  const startedAt = Date.now();
  const task = options.task || 'query';
  const evidenceObs = (evidence.observations || []).length;
  const evidenceMaterials = (evidence.materials || []).length;

  const enabled = options.enabled ?? (config.aiEnabled && config.llmEnabled);
  if (!enabled) {
    logInfo('ai', {
      task,
      provider: 'evidence-fallback',
      evidenceObs,
      evidenceMaterials,
      durationMs: Date.now() - startedAt,
      fallbackReason: 'disabled',
    });
    return {
      answer: fallbackAnswer(question, evidence),
      provider: 'evidence-fallback',
      generationError: null,
    };
  }

  let cloudError = null;
  const preferCloud = options.preferCloud ?? (config.llmProvider === 'cloud' || config.llmProvider === 'groq');
  if (preferCloud && hasCloudLlm()) {
    try {
      const cloud = await generateCloudAnswer(question, evidence, options.cloud || {});
      logInfo('ai', {
        task,
        provider: cloud.provider,
        model: cloud.model,
        evidenceObs,
        evidenceMaterials,
        durationMs: Date.now() - startedAt,
      });
      return {
        ...cloud,
        generationError: null,
        evidenceIdCount: evidenceObs,
        materialChunkCount: evidenceMaterials,
      };
    } catch (err) {
      cloudError = String(err && err.message);
      logWarn('ai', {
        task,
        provider: 'groq',
        fallbackTo: 'local-transformers',
        reason: cloudError,
      });
    }
  }

  const modelName = options.model || process.env.AI_ANSWER_MODEL || 'Xenova/flan-t5-small';

  try {
    const generator = await getGenerator(modelName);
    if (!generator) {
      logInfo('ai', {
        task,
        provider: 'evidence-fallback',
        evidenceObs,
        evidenceMaterials,
        durationMs: Date.now() - startedAt,
        fallbackReason: cloudError || 'local-generator-unavailable',
      });
      return {
        answer: fallbackAnswer(question, evidence),
        provider: 'evidence-fallback',
        generationError: cloudError,
      };
    }

    const context = formatEvidenceForPrompt(evidence);
    const prompt = [
      'You are a lecture assistant.',
      'Answer the student question using only the numbered evidence.',
      'Cite source labels like [OBSERVATION:CONFUSION] or [MATERIAL:slides.pdf p.3].',
      'Do not invent facts. If evidence is insufficient, say that the lecture evidence is insufficient.',
      '',
      'Evidence:',
      context || '(none)',
      '',
      `Student question: ${question}`,
      'Answer:',
    ].join('\n');

    const output = await generator(prompt, {
      max_new_tokens: Number(options.maxTokens || 180),
      do_sample: false,
    });

    const generated = Array.isArray(output) ? output[0]?.generated_text : output?.generated_text;
    const answer = String(generated || '').trim();
    if (!answer) throw new Error('Empty generation result');

    logInfo('ai', {
      task,
      provider: 'local-transformers',
      model: modelName,
      evidenceObs,
      evidenceMaterials,
      durationMs: Date.now() - startedAt,
      fallbackReason: cloudError || undefined,
    });

    return {
      answer,
      provider: 'local-transformers',
      model: modelName,
      generationError: cloudError,
    };
  } catch (err) {
    const localError = String(err && err.message) || cloudError;
    logInfo('ai', {
      task,
      provider: 'evidence-fallback',
      evidenceObs,
      evidenceMaterials,
      durationMs: Date.now() - startedAt,
      fallbackReason: localError,
    });
    return {
      answer: fallbackAnswer(question, evidence),
      provider: 'evidence-fallback',
      generationError: localError,
    };
  }
}

let loggedEmbeddingRetrievalFallback = false;
function embeddingFallbackWarned(reason) {
  if (loggedEmbeddingRetrievalFallback) return;
  loggedEmbeddingRetrievalFallback = true;
  logWarn('embeddings', { fallback: 'tfidf', reason });
}

module.exports = {
  retrieveEvidence,
  generateAnswer,
  fallbackAnswer,
  formatEvidenceForPrompt,
  buildMaterialChunks,
};
