const ObservationCluster = require('../models/observationCluster.model');
const LectureInsight = require('../models/lectureInsight.model');
const { asyncHandler } = require('../utils/asyncHandler');
const { ensureLectureAccess } = require('../utils/lectureAccess');

exports.clusters = asyncHandler(async (req, res) => {
  await ensureLectureAccess(req.params.id, req.user);
  const clusters = await ObservationCluster.find({ lectureId: req.params.id }).sort({ participantCount: -1 });
  res.json({ clusters });
});

exports.insights = asyncHandler(async (req, res) => {
  await ensureLectureAccess(req.params.id, req.user);
  const insights = await LectureInsight.find({ lectureId: req.params.id }).sort({ createdAt: -1 });
  res.json({ insights });
});
