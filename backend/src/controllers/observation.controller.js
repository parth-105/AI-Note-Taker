const { z } = require('zod');
const Observation = require('../models/observation.model');
const Lecture = require('../models/lecture.model');
const { ApiError } = require('../middleware/errorHandler');
const { asyncHandler } = require('../utils/asyncHandler');
const { ensureLectureAccess } = require('../utils/lectureAccess');
const { isValidObjectId } = require('../utils/objectId');
const { withLectureLock } = require('../utils/lectureLock');
const { debouncedEmit, getIo, scheduleFacultyCounts } = require('../services/socketService');
const { syncObservationClusters } = require('../services/clusterService');
const { persistInsights } = require('../services/insightService');
const { markDuplicatesForStudent } = require('../services/duplicateService');
const { classifyText } = require('../services/classificationService');
const { storeImage, safeUnlink } = require('../services/imageStorage');
const { extractTextFromImage } = require('../services/ocrService');
const { decodeUploadFilename } = require('../utils/filename');

const OBSERVATION_TYPES = ['IMPORTANT', 'QUESTION', 'CONFUSION', 'EXAMPLE', 'NOTE', 'IMAGE'];

const normalizedTypeSchema = z.preprocess(
  (value) => (typeof value === 'string' && value.trim() ? value.trim().toUpperCase() : undefined),
  z.enum(OBSERVATION_TYPES).optional()
);

const createSchema = z.object({
  lectureId: z.string().trim().min(1),
  type: normalizedTypeSchema,
  tag: normalizedTypeSchema,
  userType: normalizedTypeSchema,
  text: z.string().max(500).optional().default(''),
  elapsedSec: z.coerce.number().min(0).max(86400).optional().default(0),
  idempotencyKey: z.string().trim().max(100).optional(),
});

exports.create = asyncHandler(async (req, res) => {
  const rawBody = req.body || {};
  let payload;
  try {
    payload = createSchema.parse(rawBody);
  } catch (err) {
    if (req.file?.path) await safeUnlink(req.file.path);
    throw err;
  }

  let lecture;
  try {
    ({ lecture } = await ensureLectureAccess(payload.lectureId, req.user));
  } catch (err) {
    if (req.file?.path) await safeUnlink(req.file.path);
    throw err;
  }

  if (lecture.status !== 'ACTIVE') {
    if (req.file?.path) await safeUnlink(req.file.path);
    throw new ApiError(409, 'Lecture is not active');
  }

  const explicitType = payload.type || payload.tag || payload.userType;
  const effectiveRequestType = explicitType || (req.file ? 'IMAGE' : 'NOTE');
  const hasImage = Boolean(req.file || effectiveRequestType === 'IMAGE');
  const hasText = Boolean(payload.text && payload.text.trim().length > 0);

  if (hasImage && lecture.options?.allowImages === false) {
    if (req.file?.path) await safeUnlink(req.file.path);
    throw new ApiError(403, 'Image observations are disabled for this lecture');
  }
  if (hasText && lecture.options?.allowText === false) {
    if (req.file?.path) await safeUnlink(req.file.path);
    throw new ApiError(403, 'Text observations are disabled for this lecture');
  }

  if (payload.idempotencyKey) {
    const existing = await Observation.findOne({
      lectureId: lecture._id,
      studentId: req.user.sub,
      idempotencyKey: payload.idempotencyKey,
    });
    if (existing) {
      if (req.file?.path) await safeUnlink(req.file.path);
      return res.json({ observation: existing, duplicate: true });
    }
  }

  let image = null;
  let ocrResult = { text: '', status: 'skipped', confidence: null };
  if (req.file) {
    req.file.originalname = decodeUploadFilename(req.file.originalname);
    ocrResult = await extractTextFromImage(req.file);
    image = await storeImage(req.file);
  }

  const classification = classifyText(payload.text, ocrResult.text);
  let observation;
  try {
    observation = await Observation.create({
      lectureId: lecture._id,
      studentId: req.user.sub,
      type: effectiveRequestType,
      text: payload.text,
      image: image
        ? {
            type: req.file.mimetype,
            mime: req.file.mimetype,
            storage: image.storage,
            url: image.url,
            width: image.width,
            height: image.height,
            sizeBytes: image.sizeBytes,
            ocrStatus: ocrResult.status || 'skipped',
            ocrConfidence: ocrResult.confidence ?? null,
          }
        : undefined,
      ocrText: image ? ocrResult.text : '',
      classification: { ...classification, classifiedAt: new Date() },
      elapsedSec: payload.elapsedSec || 0,
      idempotencyKey: payload.idempotencyKey || undefined,
    });
  } catch (err) {
    if (image?.localPath) await safeUnlink(image.localPath);
    if (err?.code === 11000 && payload.idempotencyKey) {
      const existing = await Observation.findOne({
        lectureId: lecture._id,
        studentId: req.user.sub,
        idempotencyKey: payload.idempotencyKey,
      });
      if (existing) return res.json({ observation: existing, duplicate: true });
    }
    throw err;
  }

  const uniqueStudents = await Observation.distinct('studentId', { lectureId: lecture._id });
  await Lecture.updateOne(
    { _id: lecture._id },
    {
      $inc: {
        'statistics.totalObservations': 1,
        [`statistics.observationTypeCounts.${observation.type}`]: 1,
      },
      $set: {
        'statistics.participationCount': uniqueStudents.length,
      },
    }
  );

  const { refreshedObservation, clusters, insights } = await withLectureLock(lecture._id, async () => {
    await markDuplicatesForStudent(lecture._id, req.user.sub);
    const syncedClusters = await syncObservationClusters(lecture._id);
    const syncedInsights = await persistInsights(lecture._id);
    const latest = await Observation.findById(observation._id);
    return {
      refreshedObservation: latest,
      clusters: syncedClusters,
      insights: syncedInsights,
    };
  });

  const room = `room:${lecture._id}`;
  getIo().to(room).emit('observation:new', { observation: refreshedObservation });
  debouncedEmit(room, 'cluster:updated', { lectureId: lecture._id, clusters }, 300);
  if (insights.length) {
    debouncedEmit(room, 'insight:new', { lectureId: lecture._id, insights }, 300);
  }
  scheduleFacultyCounts(lecture._id, 250);

  return res.status(201).json({ observation: refreshedObservation, clusters, insights });
});

exports.listForLecture = asyncHandler(async (req, res) => {
  await ensureLectureAccess(req.params.id, req.user);
  const query = { lectureId: req.params.id };

  if (req.query.type && OBSERVATION_TYPES.includes(String(req.query.type).toUpperCase())) {
    query.type = String(req.query.type).toUpperCase();
  }
  if (req.query.student && isValidObjectId(String(req.query.student))) {
    query.studentId = String(req.query.student);
  }
  if (req.query.after !== undefined && req.query.after !== '') {
    const afterSec = Number(req.query.after);
    if (Number.isFinite(afterSec) && afterSec >= 0) {
      query.elapsedSec = { $gt: afterSec };
    }
  }

  const observations = await Observation.find(query).sort({ createdAt: 1 });
  res.json({ observations });
});
