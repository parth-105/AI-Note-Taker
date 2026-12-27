const Observation = require('../models/observation.model');
const ObservationCluster = require('../models/observationCluster.model');
const config = require('../config');
const {
  buildVocabulary,
  buildDocumentFrequency,
  tfidfVector,
  cosine,
  averageVectors,
} = require('./tfidf');
const { embedTexts } = require('./embeddingService');
const { effectiveObsType, observationText } = require('../utils/observationType');

function observationDoc(observation) {
  return `${effectiveObsType(observation, 'TOPIC')}: ${observationText(observation)}`.trim();
}

function buildClusterLabel(observation) {
  const primary = String(observation?.text || '').trim();
  if (primary) return primary.slice(0, 160);
  const ocr = String(observation?.ocrText || '').replace(/\s+/g, ' ').trim();
  if (ocr) return ocr.length > 120 ? `${ocr.slice(0, 117)}...` : ocr;
  return effectiveObsType(observation, 'TOPIC');
}

function mapCategory(type) {
  if (type === 'QUESTION' || type === 'CONFUSION' || type === 'IMPORTANT') return type;
  return 'TOPIC';
}

function clusterWithVectors(observations, vectors, threshold) {
  let clusterIdx = 0;
  const clusters = [];

  for (let i = 0; i < observations.length; i += 1) {
    const obs = observations[i];
    const vec = vectors[i];
    let bestCluster = null;
    let bestScore = -1;

    if (Array.isArray(vec) && vec.length > 0) {
      for (const cluster of clusters) {
        if (!cluster.centroid?.length || cluster.centroid.length !== vec.length) continue;
        const score = cosine(vec, cluster.centroid);
        if (score >= threshold && score > bestScore) {
          bestScore = score;
          bestCluster = cluster;
        }
      }
    }

    if (bestCluster) {
      bestCluster.items.push({ obs, vec, score: bestScore });
      bestCluster.studentIds = new Set(bestCluster.items.map((x) => String(x.obs.studentId)));
      bestCluster.participantCount = bestCluster.studentIds.size;
      bestCluster.centroid = averageVectors(bestCluster.items.map((x) => x.vec));
    } else {
      clusters.push({
        id: `cluster-${clusterIdx += 1}`,
        items: [{ obs, vec, score: 1 }],
        studentIds: new Set([String(obs.studentId)]),
        participantCount: 1,
        label: buildClusterLabel(obs),
        category: mapCategory(effectiveObsType(obs, 'TOPIC')),
        centroid: Array.isArray(vec) && vec.length ? [...vec] : [],
      });
    }
  }

  return clusters;
}

function clusterWithTfidf(observations, threshold) {
  const docs = observations.map(observationDoc);
  const vocab = buildVocabulary(docs);
  const df = buildDocumentFrequency(docs);
  const vectors = docs.map((doc) => tfidfVector(doc, vocab, df));
  return {
    clusters: clusterWithVectors(observations, vectors, threshold),
    usedEmbeddings: false,
    vectors,
  };
}

async function resolveEmbeddingVectors(observations) {
  if (!config.embeddingsEnabled) return null;

  const docs = observations.map(observationDoc);
  const missingIdx = [];
  const missingDocs = [];
  const vectors = observations.map((obs, idx) => {
    if (Array.isArray(obs.embedding) && obs.embedding.length > 0) {
      return obs.embedding;
    }
    missingIdx.push(idx);
    missingDocs.push(docs[idx]);
    return null;
  });

  if (missingDocs.length > 0) {
    try {
      const computed = await embedTexts(missingDocs);
      if (computed?.length === missingDocs.length) {
        for (let k = 0; k < missingIdx.length; k += 1) {
          vectors[missingIdx[k]] = computed[k];
        }
      } else {
        return null;
      }
    } catch (err) {
      console.warn('[clusterService] embedding fallback to TF-IDF:', err?.message || err);
      return null;
    }
  }

  const firstDim = vectors[0]?.length || 0;
  if (!firstDim || !vectors.every((v) => Array.isArray(v) && v.length === firstDim)) {
    return null;
  }
  return vectors;
}

async function clusterObservations(observations, threshold = 0.55) {
  if (!observations.length) return [];

  const semanticVectors = await resolveEmbeddingVectors(observations);
  if (semanticVectors) {
    return clusterWithVectors(observations, semanticVectors, 0.72);
  }

  return clusterWithTfidf(observations, threshold).clusters;
}

async function syncObservationClusters(lectureId) {
  const [observations, existingClusters] = await Promise.all([
    Observation.find({ lectureId, isDuplicate: { $ne: true } })
      .select('+embedding')
      .sort({ createdAt: 1 }),
    ObservationCluster.find({ lectureId }).select('+centroid'),
  ]);

  if (!observations.length) {
    await ObservationCluster.deleteMany({ lectureId });
    await Observation.updateMany({ lectureId }, { $set: { clusterRef: null } });
    return [];
  }

  const semanticVectors = await resolveEmbeddingVectors(observations);
  const usingEmbeddings = Boolean(semanticVectors);
  const grouped = usingEmbeddings
    ? clusterWithVectors(observations, semanticVectors, 0.72)
    : clusterWithTfidf(observations, 0.55).clusters;

  // Match newly formed groups against existing clusters by member overlap so cluster IDs stay stable.
  const unmatchedExisting = new Map(existingClusters.map((c) => [String(c._id), c]));
  const keptClusterIds = new Set();
  const persisted = [];

  for (const group of grouped) {
    const memberIds = group.items.map((x) => x.obs._id);
    const memberIdSet = new Set(memberIds.map(String));
    const studentIds = [...group.studentIds];

    let bestExisting = null;
    let bestOverlap = 0;
    for (const candidate of unmatchedExisting.values()) {
      const overlap = (candidate.memberIds || []).reduce(
        (count, id) => count + (memberIdSet.has(String(id)) ? 1 : 0),
        0
      );
      if (overlap > bestOverlap) {
        bestOverlap = overlap;
        bestExisting = candidate;
      }
    }

    const clusterData = {
      lectureId,
      category: group.category,
      label: group.label,
      memberIds,
      studentIds,
      participantCount: studentIds.length,
      centroid: group.centroid?.length ? group.centroid : undefined,
    };

    let cluster;
    if (bestExisting) {
      unmatchedExisting.delete(String(bestExisting._id));
      Object.assign(bestExisting, clusterData);
      cluster = await bestExisting.save();
    } else {
      cluster = await ObservationCluster.create(clusterData);
    }

    keptClusterIds.add(String(cluster._id));
    persisted.push(cluster);

    const bulkObsOps = group.items.map((item) => {
      const $set = { clusterRef: cluster._id };
      if (usingEmbeddings && Array.isArray(item.vec) && item.vec.length > 0) {
        $set.embedding = item.vec;
      }
      return {
        updateOne: {
          filter: { _id: item.obs._id },
          update: { $set },
        },
      };
    });
    if (bulkObsOps.length) {
      await Observation.bulkWrite(bulkObsOps);
    }
  }

  // Clear stale clusterRef on duplicates and delete obsolete clusters only.
  await Observation.updateMany(
    { lectureId, isDuplicate: true, clusterRef: { $ne: null } },
    { $set: { clusterRef: null } }
  );

  const staleIds = existingClusters
    .map((c) => c._id)
    .filter((id) => !keptClusterIds.has(String(id)));
  if (staleIds.length) {
    await ObservationCluster.deleteMany({ _id: { $in: staleIds } });
  }

  return ObservationCluster.find({ lectureId }).sort({ participantCount: -1 });
}

module.exports = {
  clusterObservations,
  syncObservationClusters,
  mapCategory,
  buildClusterLabel,
};
