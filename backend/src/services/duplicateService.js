const Observation = require('../models/observation.model');
const config = require('../config');
const { tokenize, cosine, buildVocabulary, buildDocumentFrequency, tfidfVector } = require('./tfidf');
const { embedTexts } = require('./embeddingService');
const { observationText } = require('../utils/observationType');

function normalizedText(observation) {
  return observationText(observation);
}

function tokenJaccard(a, b) {
  const at = new Set(tokenize(a));
  const bt = new Set(tokenize(b));
  if (!at.size || !bt.size) return 0;

  let intersection = 0;
  for (const t of at) if (bt.has(t)) intersection += 1;

  return intersection / (at.size + bt.size - intersection);
}

async function resolveVectorsForObservations(observations) {
  const docs = observations.map(normalizedText);

  if (config.embeddingsEnabled) {
    const missingIdx = [];
    const missingTexts = [];
    const result = observations.map((o, idx) => {
      if (Array.isArray(o.embedding) && o.embedding.length > 0 && docs[idx].length > 0) {
        return o.embedding;
      }
      if (docs[idx].length > 0) {
        missingIdx.push(idx);
        missingTexts.push(docs[idx]);
      }
      return null;
    });

    if (missingTexts.length > 0) {
      try {
        const computed = await embedTexts(missingTexts);
        if (computed?.length === missingTexts.length) {
          for (let k = 0; k < missingIdx.length; k += 1) {
            const obsIdx = missingIdx[k];
            result[obsIdx] = computed[k];
            observations[obsIdx].embedding = computed[k];
          }
        }
      } catch (err) {
        console.warn('[duplicateService] embedding fallback to TF-IDF:', err?.message || err);
      }
    }

    const nonEmptyAligned = docs.every((doc, idx) => !doc || (Array.isArray(result[idx]) && result[idx].length > 0));
    if (nonEmptyAligned) {
      return result.map((vec) => vec || []);
    }
  }

  const vocab = buildVocabulary(docs);
  const df = buildDocumentFrequency(docs);
  return docs.map((doc) => (doc ? tfidfVector(doc, vocab, df) : []));
}

async function markDuplicates(observations) {
  if (!observations.length) return { observations, changed: [] };

  const docs = observations.map(normalizedText);
  const vectors = await resolveVectorsForObservations(observations);
  const changed = [];

  for (let i = 0; i < observations.length; i += 1) {
    const current = observations[i];
    const currentVec = vectors[i];

    // Two empty observations (e.g. image-only without OCR text) must not be falsely flagged duplicate.
    if (!docs[i] || !currentVec?.length) {
      if (current.isDuplicate || current.duplicateOf) {
        current.isDuplicate = false;
        current.duplicateOf = null;
        await current.save();
        changed.push(current);
      }
      continue;
    }

    const priorMatches = [];
    for (let j = 0; j < i; j += 1) {
      const prior = observations[j];
      if (!docs[j] || !vectors[j]?.length) continue;

      // Only the same student's resubmission is a duplicate.
      if (String(current.studentId) !== String(prior.studentId)) continue;

      const score = cosine(currentVec, vectors[j]);
      if (score >= 0.88) {
        priorMatches.push({ observation: prior, score });
      }
    }

    const isDuplicate = priorMatches.length > 0;
    const best = priorMatches.sort((a, b) => b.score - a.score)[0];
    const nextDuplicateOf = isDuplicate ? best.observation._id : null;

    if (
      isDuplicate !== Boolean(current.isDuplicate)
      || String(current.duplicateOf || '') !== String(nextDuplicateOf || '')
    ) {
      current.isDuplicate = isDuplicate;
      current.duplicateOf = nextDuplicateOf;
      await current.save();
      changed.push(current);
    }
  }

  return { observations, changed };
}

async function markDuplicatesForStudent(lectureId, studentId) {
  const observations = await Observation.find({ lectureId, studentId })
    .select('+embedding')
    .sort({ createdAt: 1 });
  return markDuplicates(observations);
}

module.exports = {
  markDuplicates,
  markDuplicatesForStudent,
  normalizedText,
  tokenJaccard,
};
