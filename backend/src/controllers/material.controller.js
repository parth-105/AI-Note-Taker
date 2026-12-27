const fs = require('fs');
const path = require('path');
const LectureMaterial = require('../models/lectureMaterial.model');
const {
  storeMaterial,
  safeUnlink,
  resolveMaterialPath,
  removeStoredMaterial,
} = require('../services/imageStorage');
const { extractMaterial } = require('../services/materialExtractor');
const { ApiError } = require('../middleware/errorHandler');
const { asyncHandler } = require('../utils/asyncHandler');
const { ensureLectureAccess } = require('../utils/lectureAccess');
const { assertObjectId } = require('../utils/objectId');
const { decodeUploadFilename } = require('../utils/filename');

const PDF_MIMES = new Set(['application/pdf']);
const PPTX_MIMES = new Set([
  'application/vnd.openxmlformats-officedocument.presentationml.presentation',
  'application/vnd.ms-powerpoint',
]);

function detectMaterialFormat(file) {
  const ext = path.extname(file.originalname || '').toLowerCase();
  if (ext === '.pdf' || PDF_MIMES.has(file.mimetype)) return 'pdf';
  if (ext === '.pptx' || ext === '.ppt' || PPTX_MIMES.has(file.mimetype)) return 'pptx';
  return null;
}

exports.upload = asyncHandler(async (req, res) => {
  let lecture;
  try {
    ({ lecture } = await ensureLectureAccess(req.params.id, req.user, { requireOwner: true }));
  } catch (err) {
    if (req.file?.path) await safeUnlink(req.file.path);
    throw err;
  }

  if (!req.file) throw new ApiError(400, 'File required');
  req.file.originalname = decodeUploadFilename(req.file.originalname);

  const format = detectMaterialFormat(req.file);
  if (!format) {
    if (req.file.path) await safeUnlink(req.file.path);
    throw new ApiError(400, 'Only PDF and PPTX files are supported');
  }

  let extraction = { status: 'error', pages: [], fullText: '', wordCount: 0, message: 'Extraction not run' };
  try {
    const buffer = req.file.buffer || await fs.promises.readFile(req.file.path);
    extraction = await extractMaterial(req.file.originalname, buffer);
  } catch (err) {
    extraction = {
      status: 'error',
      pages: [],
      fullText: '',
      wordCount: 0,
      message: String(err && err.message),
    };
  }

  const stored = await storeMaterial(req.file);
  const material = await LectureMaterial.create({
    lectureId: lecture._id,
    uploaderId: req.user.sub,
    filename: stored.filename,
    originalName: path.basename(req.file.originalname || stored.filename),
    mime: req.file.mimetype,
    sizeBytes: stored.sizeBytes,
    storageUrl: stored.url,
    format,
    extraction,
  });

  res.status(201).json({ material });
});

exports.list = asyncHandler(async (req, res) => {
  await ensureLectureAccess(req.params.id, req.user);
  const materials = await LectureMaterial.find({ lectureId: req.params.id }).sort({ createdAt: -1 });
  res.json({ materials });
});

exports.download = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user);
  assertObjectId(req.params.materialId, 'materialId');

  const material = await LectureMaterial.findOne({ _id: req.params.materialId, lectureId: lecture._id });
  if (!material) throw new ApiError(404, 'Material not found');

  if (material.storageUrl && /^https?:\/\//i.test(material.storageUrl)) {
    return res.redirect(302, material.storageUrl);
  }

  const localPath = resolveMaterialPath(material.filename || path.basename(material.storageUrl || ''));
  if (!localPath || !fs.existsSync(localPath)) {
    throw new ApiError(404, 'Stored material file not found');
  }

  res.setHeader('X-Content-Type-Options', 'nosniff');
  return res.download(localPath, path.basename(material.originalName || material.filename || 'material'));
});

exports.remove = asyncHandler(async (req, res) => {
  const { lecture } = await ensureLectureAccess(req.params.id, req.user, { requireOwner: true });
  assertObjectId(req.params.materialId, 'materialId');

  const material = await LectureMaterial.findOne({ _id: req.params.materialId, lectureId: lecture._id });
  if (!material) throw new ApiError(404, 'Material not found');

  await removeStoredMaterial(material);
  await LectureMaterial.deleteOne({ _id: material._id });
  res.json({ deleted: true, materialId: material._id });
});
