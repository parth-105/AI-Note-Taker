const Observation = require('../models/observation.model');
const ObservationCluster = require('../models/observationCluster.model');
const LectureInsight = require('../models/lectureInsight.model');
const LectureMaterial = require('../models/lectureMaterial.model');
const config = require('../config');
const { embedTexts } = require('./embeddingService');
const {
  searchTokens,
  bm25Scores,
  buildVocabulary,
  buildDocumentFrequency,
  tfidfVector,
  cosine,
} = require('./tfidf');
const { generateCloudAnswer, hasCloudLlm, formatElapsedTag } = require('./cloudLlmService');
const { effectiveObsType, observationText } = require('../utils/observationType');
const { logInfo, logWarn } = require('../utils/logger');

const TAG_INTENT_PATTERNS = [
  ['IMPORTANT', /\b(important|key|highlight|highlighted|exam|formula|marked|critical)\b/i],
  ['QUESTION', /\b(question|questions|asked|ask|doubt|doubts|query|queries)\b/i],
  ['CONFUSION', /\b(confus\w*|unclear|hard|difficult|stuck|struggl\w*|lost|(?:do|don'?t|does|doesn'?t|did|didn'?t)\s+not?\s*understand|don'?t\s+understand|can'?t\s+follow|cannot\s+follow|makes?\s+no\s+sense)\b/i],
  ['EXAMPLE', /\b(example|examples|demo|sample|illustration)\b/i],
  ['NOTE', /\b(notes?|summary|wrote|written)\b/i],
];

const QUERY_INTENT_STOPWORDS = new Set([
  'important', 'key', 'highlight', 'highlighted', 'marked', 'mark', 'exam',
  'critical', 'question', 'questions', 'asked', 'ask', 'doubt', 'doubts',
  'query', 'queries', 'confusion', 'confusing', 'confused', 'unclear', 'hard',
  'difficult', 'stuck', 'struggle', 'struggling', 'lost', 'example', 'examples',
  'sample', 'notes', 'note', 'summary', 'summarize', 'summarise', 'wrote',
  'written', 'slide', 'slides', 'uploaded', 'pdf', 'ppt', 'pptx', 'lecture',
  'class', 'classmate', 'classmates', 'student', 'students', 'topic', 'topics',
  'repeated', 'list',
]);

function detectRequestedTags(question) {
  const text = String(question || '');
  const matched = new Set();
  for (const [tag, regex] of TAG_INTENT_PATTERNS) {
    if (regex.test(text)) matched.add(tag);
  }
  return matched;
}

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

function isMarkdownSeparatorLine(line) {
  const t = String(line || '').trim();
  return /^\|?[\s:]*-{2,}[\s:|\-]*\|?$/.test(t);
}

function isTableRowLine(line) {
  const t = String(line || '').trim();
  return t.includes('|') && t.split('|').filter((c) => c.trim().length > 0).length >= 2;
}

function parsePipeCells(line) {
  return String(line || '')
    .trim()
    .replace(/^\|/, '')
    .replace(/\|$/, '')
    .split('|')
    .map((cell) => cell.replace(/\s+/g, ' ').trim());
}

/**
 * Converts Markdown pipe tables (including flattened "||" single-line exports)
 * into clean, phone-readable bullet lines with zero raw |---|---| separators.
 */
function cleanTableTextForDisplay(rawText) {
  const normalized = String(rawText || '')
    .replace(/\r?\n/g, '\n')
    .replace(/\|\s*\|/g, '|\n|')
    .replace(/<!--\s*image\s*-->/gi, '');

  const lines = normalized.split('\n');
  const out = [];
  let headers = null;

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line) {
      headers = null;
      if (out.length && out[out.length - 1] !== '') out.push('');
      continue;
    }
    if (isMarkdownSeparatorLine(line)) {
      continue;
    }
    if (isTableRowLine(line)) {
      const cells = parsePipeCells(line).filter(Boolean);
      if (!cells.length) continue;
      if (!headers) {
        headers = cells;
        out.push(cells.join(' • '));
      } else {
        const pairs = cells.map((val, idx) => (headers[idx] && headers[idx] !== val ? `${headers[idx]}: ${val}` : val));
        out.push(`- ${pairs.join(', ')}`);
      }
      continue;
    }
    headers = null;
    out.push(line.replace(/^\s*#{1,6}\s+/, '').trim());
  }

  return out
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

function detectQuestionBank(text) {
  const matches = String(text || '').match(/(?:^|\n|\s)\d{1,2}\.\s+(?:explain|what|discuss|define|describe|write|compare|differentiate|list|state|how)\b/gi);
  return Boolean(matches && matches.length >= 3);
}

function splitPageIntoBlocks(pageText) {
  const raw = String(pageText || '')
    .replace(/\r?\n/g, '\n')
    .replace(/<!--\s*image\s*-->/gi, '')
    .trim();
  if (!raw) return [];

  const lines = raw.split('\n');
  const blocks = [];
  let currentHeading = '';
  let buf = [];
  let bufType = null; // 'text' | 'table'

  function flush() {
    if (!buf.length) return;
    const text = buf.join('\n').trim();
    if (text) {
      blocks.push({
        type: bufType || 'text',
        heading: currentHeading,
        text,
      });
    }
    buf = [];
    bufType = null;
  }

  for (const rawLine of lines) {
    const trimmed = rawLine.trim();
    if (!trimmed) {
      flush();
      continue;
    }
    if (/^#{1,6}\s+/.test(trimmed)) {
      flush();
      currentHeading = trimmed.replace(/^#{1,6}\s+/, '').trim();
      bufType = 'text';
      buf.push(trimmed);
      continue;
    }
    const lineIsTable = isTableRowLine(trimmed) || isMarkdownSeparatorLine(trimmed);
    if (lineIsTable) {
      if (bufType !== 'table') {
        flush();
        bufType = 'table';
      }
      buf.push(trimmed);
    } else {
      if (bufType === 'table') {
        flush();
      }
      bufType = 'text';
      buf.push(trimmed);
    }
  }
  flush();
  return blocks;
}

function buildMaterialChunks(materials, maxChunkChars = 750) {
  const chunks = [];
  for (const material of materials) {
    if (material?.extraction?.status !== 'done') continue;
    const materialName = material.originalName || material.filename || 'material';
    const pages = Array.isArray(material.extraction.pages) && material.extraction.pages.length
      ? material.extraction.pages
      : (material.extraction.fullText ? [{ index: 1, text: material.extraction.fullText }] : []);

    for (const page of pages) {
      const blocks = splitPageIntoBlocks(page?.text || '');
      if (!blocks.length) continue;

      let acc = '';
      let accHeading = '';
      let accIsTable = false;

      const pushChunk = (promptText, heading, isTable) => {
        const displayText = cleanTableTextForDisplay(promptText);
        if (!displayText) return;
        chunks.push({
          materialId: material._id,
          materialName,
          format: material.format,
          pageIndex: page.index,
          heading: heading || '',
          isTable: Boolean(isTable),
          isQuestionBank: !isTable && detectQuestionBank(displayText),
          text: displayText,
          promptText: promptText.trim(),
        });
      };

      for (const block of blocks) {
        if (block.type === 'table') {
          if (acc) {
            pushChunk(acc, accHeading, accIsTable);
            acc = '';
            accHeading = '';
            accIsTable = false;
          }
          // Keep tables atomic unless extremely large (split on row boundaries keeping header).
          if (block.text.length <= maxChunkChars * 1.6) {
            pushChunk(block.text, block.heading, true);
          } else {
            const tLines = block.text.split('\n');
            const headerSlice = tLines.slice(0, 2).join('\n');
            let tableBuf = headerSlice;
            for (const row of tLines.slice(2)) {
              if ((tableBuf.length + row.length + 1) > maxChunkChars && tableBuf !== headerSlice) {
                pushChunk(tableBuf, block.heading, true);
                tableBuf = `${headerSlice}\n${row}`;
              } else {
                tableBuf = `${tableBuf}\n${row}`;
              }
            }
            if (tableBuf) pushChunk(tableBuf, block.heading, true);
          }
          continue;
        }

        if (!acc) {
          acc = block.text;
          accHeading = block.heading;
          accIsTable = false;
        } else if ((acc.length + block.text.length + 2) <= maxChunkChars) {
          acc = `${acc}\n\n${block.text}`;
          if (!accHeading && block.heading) accHeading = block.heading;
        } else {
          pushChunk(acc, accHeading, accIsTable);
          acc = block.text;
          accHeading = block.heading;
          accIsTable = false;
        }
      }
      if (acc) pushChunk(acc, accHeading, accIsTable);
    }
  }
  return chunks.slice(0, 250);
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
  const wantsTable = /\b(table|compare|comparison|matrix|difference|differences|versus|vs\.?)\b/i.test(lowerQuestion);
  const wantsQuestionBank = /\b(exam|practice|question bank|list questions|sample questions)\b/i.test(lowerQuestion);
  const topicQueryTokens = searchTokens(lowerQuestion, { extraStopwords: QUERY_INTENT_STOPWORDS });

  const obsTags = observations.map((obs) => effectiveObsType(obs));
  const obsTexts = observations.map((obs) => observationText(obs));
  const obsDocs = observations.map((obs, idx) => `${obsTexts[idx]} ${obsTags[idx].toLowerCase()}`.trim());
  const obsTokenLists = obsTexts.map((t) => searchTokens(t));

  // Score observations with stemmed stopword-filtered BM25 + tag-intent boost.
  const obsBm25 = bm25Scores(topicQueryTokens, obsTokenLists);
  let obsEmbedScores = null;
  if (config.embeddingsEnabled && observations.length) {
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
    try {
      const embedded = await embedTexts(textsToEmbed, options.embedding || {});
      if (embedded?.length === textsToEmbed.length) {
        const qVec = embedded[0];
        for (let i = 0; i < missingIdx.length; i += 1) {
          cachedObsVecs[missingIdx[i]] = embedded[1 + i];
        }
        const dim = qVec?.length || 0;
        if (dim > 0 && cachedObsVecs.every((v) => Array.isArray(v) && v.length === dim)) {
          obsEmbedScores = cachedObsVecs.map((v) => cosine(qVec, v));
        }
      }
    } catch (err) {
      embeddingFallbackWarned(err?.message || err);
    }
  }

  let scoredObservations = observations
    .map((observation, index) => {
      const lexScore = obsBm25[index] || 0;
      const semScore = obsEmbedScores ? Math.max(0, obsEmbedScores[index]) : 0;
      const baseScore = obsEmbedScores ? (0.55 * lexScore + 0.45 * semScore) : lexScore;
      const tagBoost = requestedTags.has(obsTags[index]) ? 0.35 : 0;
      return {
        observation,
        score: Number((baseScore + tagBoost).toFixed(4)),
      };
    })
    .filter((item) => item.score > 0)
    .sort((a, b) => b.score - a.score)
    .slice(0, 6);

  // Pull in sibling observations sharing the same cluster as top matched items (peer cross-linking).
  if (scoredObservations.length) {
    const matchedIds = new Set(scoredObservations.map((x) => String(x.observation._id)));
    const matchedClusters = new Set(
      scoredObservations
        .map((x) => (x.observation.clusterRef ? String(x.observation.clusterRef) : null))
        .filter(Boolean)
    );
    if (matchedClusters.size && scoredObservations.length < 6) {
      for (const obs of observations) {
        if (scoredObservations.length >= 6) break;
        const oid = String(obs._id);
        if (!matchedIds.has(oid) && obs.clusterRef && matchedClusters.has(String(obs.clusterRef))) {
          matchedIds.add(oid);
          scoredObservations.push({ observation: obs, score: 0.25 });
        }
      }
    }
  }

  // Fallback lexical check if query contained only intent words and no observations matched yet.
  if (!scoredObservations.length && !requestedTags.size && observations.length) {
    const allDocs = obsDocs;
    const corpus = [...allDocs, lowerQuestion];
    const vocab = buildVocabulary(corpus);
    const df = buildDocumentFrequency(corpus);
    const qv = tfidfVector(lowerQuestion, vocab, df);
    scoredObservations = observations
      .map((observation, idx) => ({
        observation,
        score: Number(cosine(qv, tfidfVector(allDocs[idx], vocab, df)).toFixed(4)),
      }))
      .filter((item) => item.score > 0)
      .sort((a, b) => b.score - a.score)
      .slice(0, 6);
  }

  // Expand slide query with key terms from top matched observations (e.g., "file module" -> also "file method").
  const expandedTokens = [...topicQueryTokens];
  for (const item of scoredObservations.slice(0, 3)) {
    const obsToks = searchTokens(observationText(item.observation), { extraStopwords: QUERY_INTENT_STOPWORDS });
    for (const t of obsToks) {
      if (expandedTokens.length >= 16) break;
      if (!expandedTokens.includes(t)) expandedTokens.push(t);
    }
  }

  const matTokenLists = materialChunks.map((chunk) => searchTokens(chunk.text));
  const headingTokenLists = materialChunks.map((chunk) => searchTokens(chunk.heading || ''));
  const matBm25 = bm25Scores(expandedTokens, matTokenLists);
  const topicSet = new Set(topicQueryTokens);

  const scoredMaterials = materialChunks
    .map((chunk, index) => {
      let score = matBm25[index] || 0;
      if (score <= 0) return { ...chunk, score: 0 };

      // Boost when heading directly matches core topic tokens.
      const headingHit = headingTokenLists[index].some((t) => topicSet.has(t));
      if (headingHit) score += 0.25;

      // Demote pure pipe tables and exam question banks unless explicitly asked for.
      if (chunk.isTable && !wantsTable) score *= 0.35;
      if (chunk.isQuestionBank && !wantsQuestionBank) score *= 0.5;

      return {
        ...chunk,
        score: Number(score.toFixed(4)),
      };
    })
    .filter((item) => item.score > 0.05)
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
    lines.push(`${lines.length + 1}. [MATERIAL:${name}${page}] ${item.promptText || item.text}`);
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
      parts.push(`### What Classmates Marked\nBased on one matching ${typeText} observation, the most relevant lecture evidence is: "${topText}".`);
    } else {
      const bullets = obsList
        .slice(0, 4)
        .map((item) => `- **${effectiveObsType(item.observation)}** (\`${formatElapsedTag(item.observation?.elapsedSec)}\`): ${observationText(item.observation)}`)
        .join('\n');
      parts.push(`### What Classmates Marked\nBased on ${obsList.length} matching observations (${typeText}), the most relevant lecture evidence is:\n${bullets}`);
    }
  }

  if (matList.length) {
    const matBullets = matList
      .slice(0, 2)
      .map((m) => {
        const clean = cleanTableTextForDisplay(m.text).replace(/\n{2,}/g, ' ').slice(0, 240);
        return `- [MATERIAL:${m.materialName || 'material'}${m.pageIndex != null ? ` p.${m.pageIndex}` : ''}] ${clean}`;
      })
      .join('\n');
    parts.push(`### Related Slide Excerpts\n${matBullets}`);
  }

  return parts.join('\n\n');
}

async function generateAnswer(question, evidence, options = {}) {
  const startedAt = Date.now();
  const task = options.task || 'query';
  const evidenceObs = (evidence.observations || []).length;
  const evidenceMaterials = (evidence.materials || []).length;

  const enabled = options.enabled ?? config.aiEnabled;
  const allowLocal = options.allowLocal ?? config.llmEnabled;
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
  const preferCloud = options.preferCloud ?? new Set(['auto', 'cloud', 'groq', 'gemini', 'cerebras']).has(config.llmProvider);
  if (preferCloud && hasCloudLlm()) {
    try {
      const cloud = await generateCloudAnswer(question, evidence, {
        task,
        ...(options.cloud || {}),
      });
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
        provider: 'cloud',
        fallbackTo: allowLocal ? 'local-transformers' : 'evidence-fallback',
        reason: cloudError,
      });
    }
  }

  if (!allowLocal) {
    logInfo('ai', {
      task,
      provider: 'evidence-fallback',
      evidenceObs,
      evidenceMaterials,
      durationMs: Date.now() - startedAt,
      fallbackReason: cloudError || (hasCloudLlm() ? 'local-disabled' : 'groq-key-missing'),
    });
    return {
      answer: fallbackAnswer(question, evidence),
      provider: 'evidence-fallback',
      generationError: cloudError || (hasCloudLlm() ? null : 'No cloud AI key configured (GEMINI_API_KEY / CEREBRAS_API_KEY / GROQ_API_KEY)'),
    };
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
  cleanTableTextForDisplay,
};
