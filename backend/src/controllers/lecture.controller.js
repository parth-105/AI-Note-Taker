const { z } = require('zod');
const Lecture = require('../models/lecture.model');
const Participant = require('../models/participant.model');
const Observation = require('../models/observation.model');
const ObservationCluster = require('../models/observationCluster.model');
const LectureInsight = require('../models/lectureInsight.model');
const LectureMaterial = require('../models/lectureMaterial.model');
const SynthesizedNote = require('../models/synthesizedNote.model');
const { ApiError } = require('../middleware/errorHandler');
const { asyncHandler } = require('../utils/asyncHandler');
const { generateSessionCode } = require('../utils/sessionCode');
const { ensureLectureAccess } = require('../utils/lectureAccess');
const { removeStoredMaterial } = require('../services/imageStorage');
const { buildTimeline } = require('../services/timelineService');
const {
  getIo,
  scheduleFacultyCounts,
  computeFacultyCounts,
} = require('../services/socketService');

const optionsSchema = z.object({
  allowImages: z.boolean().optional(),
  allowText: z.boolean().optional(),
});

const createSchema = z.object({
  title: z.string().trim().min(1).max(120),
  subject: z.string().trim().max(80).optional().default(''),
  topic: z.string().trim().max(120).optional().default(''),
  description: z.string().trim().max(1000).optional().default(''),
  allowImages: z.boolean().optional(),
  allowText: z.boolean().optional(),
  options: optionsSchema.optional(),
});

const updateSchema = z.object({
  title: z.string().trim().min(1).max(120).optional(),
  subject: z.string().trim().max(80).optional(),
  topic: z.string().trim().max(120).optional(),
  description: z.string().trim().max(1000).optional(),
  allowImages: z.boolean().optional(),
  allowText: z.boolean().optional(),
  options: optionsSchema.optional(),
});

const joinSchema = z.object({ code: z.string().trim().min(1).max(30) });

async function createLectureWithUniqueCode(payload) {
  for (let attempt = 0; attempt < 5; attempt += 1) {
    const sessionCode = generateSessionCode();
    try {
      return await Lecture.create({ ...payload, sessionCode });
    } catch (err) {
      if (err?.code !== 11000) throw err;
    }
  }
  throw new ApiError(500, 'Could not allocate a unique session code');
}

exports.create = asyncHandler(async (req, res) => {
  const data = createSchema.parse(req.body);
  const allowImages = data.options?.allowImages ?? data.allowImages ?? true;
  const allowText = data.options?.allowText ?? data.allowText ?? true;

  const lecture = await createLectureWithUniqueCode({
    title: data.title,
    subject: data.subject,
    topic: data.topic,
    description: data.description,
    options: { allowImages, allowText },
    facultyId: req.user.sub,
    status: 'DRAFT',
  });
  res.status(201).json({ lecture });
});

exports.list = asyncHandler(async (req, res) => {
  const isFaculty = req.user.role === 'FACULTY';
  const statusFilter = req.query.status;
  const allowedStatuses = new Set(['DRAFT', 'ACTIVE', 'ENDED', 'ARCHIVED']);

  let query;
  if (isFaculty) {
    query = { facultyId: req.user.sub };
  } else {
    const participantDocs = await Participant.find({ studentId: req.user.sub }).select('lectureId');
    const joinedIds = participantDocs.map((p) => p.lectureId);
    query = { _id: { $in: joinedIds } };
  }

  if (statusFilter && allowedStatuses.has(String(statusFilter).toUpperCase())) {
    query.status = String(statusFilter).toUpperCase();
  }

  const lectures = await Lecture.find(query).sort({ createdAt: -1 }).limit(100);
  res.json({ lectures });
});

exports.get = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user);
  res.json({ lecture });
});

exports.update = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user, { requireOwner: true });
  if (!['DRAFT', 'ACTIVE'].includes(lecture.status)) {
    throw new ApiError(409, 'Only DRAFT or ACTIVE lectures can be updated');
  }

  const data = updateSchema.parse(req.body);
  if (data.title !== undefined) lecture.title = data.title;
  if (data.subject !== undefined) lecture.subject = data.subject;
  if (data.topic !== undefined) lecture.topic = data.topic;
  if (data.description !== undefined) lecture.description = data.description;

  const allowImages = data.options?.allowImages ?? data.allowImages;
  const allowText = data.options?.allowText ?? data.allowText;
  if (allowImages !== undefined) lecture.options.allowImages = allowImages;
  if (allowText !== undefined) lecture.options.allowText = allowText;

  await lecture.save();
  res.json({ lecture });
});

exports.start = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user, { requireOwner: true });
  if (lecture.status !== 'DRAFT') throw new ApiError(409, 'Only DRAFT lectures can be started');
  lecture.status = 'ACTIVE';
  lecture.startTime = new Date();
  await lecture.save();
  getIo().to(`room:${lecture._id}`).emit('lecture:started', { lectureId: lecture._id });
  res.json({ lecture });
});

exports.end = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user, { requireOwner: true });
  if (lecture.status !== 'ACTIVE') throw new ApiError(409, 'Only ACTIVE lectures can be ended');
  lecture.status = 'ENDED';
  lecture.endTime = new Date();
  await lecture.save();
  getIo().to(`room:${lecture._id}`).emit('lecture:ended', { lectureId: lecture._id });
  res.json({ lecture });
});

exports.archive = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user, { requireOwner: true });
  if (!['DRAFT', 'ENDED'].includes(lecture.status)) {
    throw new ApiError(409, 'Only DRAFT or ENDED lectures can be archived');
  }
  lecture.status = 'ARCHIVED';
  await lecture.save();
  res.json({ lecture });
});

exports.remove = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user, { requireOwner: true });
  if (lecture.status !== 'DRAFT') {
    throw new ApiError(409, 'Only DRAFT lectures can be deleted');
  }

  const materials = await LectureMaterial.find({ lectureId: lecture._id });
  for (const material of materials) {
    await removeStoredMaterial(material);
  }

  await Promise.all([
    Participant.deleteMany({ lectureId: lecture._id }),
    Observation.deleteMany({ lectureId: lecture._id }),
    ObservationCluster.deleteMany({ lectureId: lecture._id }),
    LectureInsight.deleteMany({ lectureId: lecture._id }),
    LectureMaterial.deleteMany({ lectureId: lecture._id }),
    SynthesizedNote.deleteMany({ lectureId: lecture._id }),
    Lecture.deleteOne({ _id: lecture._id }),
  ]);

  res.json({ deleted: true, lectureId: lecture._id });
});

exports.join = asyncHandler(async (req, res) => {
  const { code } = joinSchema.parse(req.body);
  const lecture = await Lecture.findOne({ sessionCode: code.toUpperCase() });
  if (!lecture) throw new ApiError(404, 'Lecture not found');
  if (lecture.status !== 'ACTIVE') throw new ApiError(409, 'Lecture is not active');

  let isNewParticipant = false;
  const existing = await Participant.findOne({ lectureId: lecture._id, studentId: req.user.sub });
  if (existing) {
    existing.lastActiveAt = new Date();
    await existing.save();
  } else {
    try {
      await Participant.create({
        lectureId: lecture._id,
        studentId: req.user.sub,
        joinedAt: new Date(),
        lastActiveAt: new Date(),
      });
      isNewParticipant = true;
    } catch (err) {
      if (err?.code !== 11000) throw err;
      await Participant.updateOne(
        { lectureId: lecture._id, studentId: req.user.sub },
        { $set: { lastActiveAt: new Date() } }
      );
    }
  }

  if (isNewParticipant) {
    await Lecture.updateOne({ _id: lecture._id }, { $inc: { studentCount: 1 } });
    lecture.studentCount += 1;
  }

  getIo().to(`room:${lecture._id}`).emit('student:joined', {
    lectureId: lecture._id,
    studentId: req.user.sub,
    isNew: isNewParticipant,
  });
  scheduleFacultyCounts(lecture._id, 150);
  res.json({ lecture, rejoined: !isNewParticipant });
});

exports.participants = asyncHandler(async (req, res) => {
  const { isOwner } = await ensureLectureAccess(req.params.id, req.user);
  const participants = await Participant.find({ lectureId: req.params.id })
    .populate('studentId', isOwner ? 'name email role' : 'name role')
    .sort({ joinedAt: 1 });
  res.json({ participants });
});

exports.timeline = asyncHandler(async (req, res) => {
  await ensureLectureAccess(req.params.id, req.user);
  const bucketSec = req.query.bucketSec ? Number(req.query.bucketSec) : 60;
  const observations = await Observation.find({ lectureId: req.params.id, isDuplicate: { $ne: true } })
    .sort({ elapsedSec: 1 });
  const timeline = buildTimeline(observations, { bucketSec });
  res.json({ lectureId: req.params.id, bucketSec: Math.max(10, bucketSec || 60), timeline });
});

exports.analytics = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user);
  const bucketSec = req.query.bucketSec ? Number(req.query.bucketSec) : 60;
  const [observations, topClusters, insights, counts] = await Promise.all([
    Observation.find({ lectureId: lecture._id, isDuplicate: { $ne: true } }).sort({ elapsedSec: 1 }),
    ObservationCluster.find({ lectureId: lecture._id }).sort({ participantCount: -1 }).limit(10),
    LectureInsight.find({ lectureId: lecture._id }).sort({ createdAt: -1 }),
    computeFacultyCounts(lecture._id),
  ]);

  const timeline = buildTimeline(observations, { bucketSec });
  const activeThreshold = new Date(Date.now() - 5 * 60 * 1000);
  const activeParticipants = await Participant.countDocuments({
    lectureId: lecture._id,
    lastActiveAt: { $gte: activeThreshold },
  });

  res.json({
    lectureId: lecture._id,
    status: lecture.status,
    statistics: lecture.statistics,
    counts,
    activeParticipants,
    timeline,
    topClusters,
    insights,
  });
});
