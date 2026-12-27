const Observation = require('../models/observation.model');
const ObservationCluster = require('../models/observationCluster.model');
const { ApiError } = require('../middleware/errorHandler');
const { asyncHandler } = require('../utils/asyncHandler');
const { ensureLectureAccess } = require('../utils/lectureAccess');
const { assertObjectId } = require('../utils/objectId');
const { effectiveObsType } = require('../utils/observationType');

function topicKey(value) {
  return String(value || '').toLowerCase().replace(/[^a-z0-9\s]/g, ' ').replace(/\s+/g, ' ').trim();
}

function pushUnique(target, seen, value) {
  const key = topicKey(value);
  if (!key || seen.has(key)) return;
  seen.add(key);
  target.push(value);
}

exports.gaps = asyncHandler(async (req, res) => {
  const rawStudentParam = req.params.id;
  const studentId = rawStudentParam === 'me' ? req.user.sub : rawStudentParam;
  assertObjectId(studentId, 'studentId');

  const lectureId = req.query.lectureId;
  if (!lectureId) {
    throw new ApiError(400, 'lectureId query parameter is required');
  }

  const { isOwner } = await ensureLectureAccess(lectureId, req.user);
  const isSelf = String(studentId) === String(req.user.sub);
  if (!isSelf && !isOwner) {
    throw new ApiError(403, 'Forbidden: you cannot access another student\'s evidence profile');
  }

  const [clusters, myObservations] = await Promise.all([
    ObservationCluster.find({ lectureId, participantCount: { $gte: 2 } })
      .sort({ participantCount: -1 })
      .limit(20),
    Observation.find({ lectureId, studentId }).sort({ createdAt: 1 }),
  ]);

  const contributedClusterIds = new Set(
    myObservations.map((o) => String(o.clusterRef || '')).filter(Boolean)
  );

  const gaps = clusters
    .filter((c) => !contributedClusterIds.has(String(c._id)))
    .map((c) => ({
      clusterId: c._id,
      label: c.label,
      participantCount: c.participantCount,
      priority: c.participantCount >= 3 ? 'high' : 'medium',
      reason: 'High-participant cluster you did not contribute to',
    }));

  const topicsCovered = [];
  const topicsMarkedImportant = [];
  const topicsQuestioned = [];
  const topicsReportedConfusing = [];

  const seenCovered = new Set();
  const seenImportant = new Set();
  const seenQuestioned = new Set();
  const seenConfusing = new Set();

  for (const observation of myObservations) {
    if (observation.isDuplicate) continue;
    const rawText = String(observation.text || observation.ocrText || '').trim();
    if (!rawText) continue;

    const type = effectiveObsType(observation);
    if (type === 'IMPORTANT') pushUnique(topicsMarkedImportant, seenImportant, rawText);
    if (type === 'QUESTION') pushUnique(topicsQuestioned, seenQuestioned, rawText);
    if (type === 'CONFUSION') pushUnique(topicsReportedConfusing, seenConfusing, rawText);
    if (['IMPORTANT', 'QUESTION', 'CONFUSION', 'EXAMPLE', 'NOTE'].includes(type)) {
      pushUnique(topicsCovered, seenCovered, rawText);
    }
  }

  res.json({
    gaps,
    evidenceProfile: {
      studentId,
      lectureId,
      topicsCovered,
      topicsMarkedImportant,
      topicsQuestioned,
      topicsReportedConfusing,
      participationCount: myObservations.length,
      duplicateCount: myObservations.filter((o) => o.isDuplicate).length,
      understandingClaim: 'not-assessed',
      policy: 'Evidence only. Notes do not prove understanding.',
    },
  });
});
