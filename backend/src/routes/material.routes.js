const path = require('path');
const router = require('express').Router();
const multer = require('multer');
const material = require('../controllers/material.controller');
const { authenticate, requireRole } = require('../middleware/auth');
const { materialLimiter } = require('../middleware/rateLimit');
const { ApiError } = require('../middleware/errorHandler');
const { validateObjectIdParam } = require('../utils/objectId');
const { UPLOAD_ROOT } = require('../services/imageStorage');

const ALLOWED_MIMES = new Set([
  'application/pdf',
  'application/vnd.openxmlformats-officedocument.presentationml.presentation',
  'application/vnd.ms-powerpoint',
]);
const ALLOWED_EXTS = new Set(['.pdf', '.pptx', '.ppt']);

const upload = multer({
  dest: path.join(UPLOAD_ROOT, 'tmp'),
  limits: { fileSize: 20 * 1024 * 1024, files: 1 },
  fileFilter: (req, file, cb) => {
    const ext = path.extname(file.originalname || '').toLowerCase();
    if (ALLOWED_MIMES.has(file.mimetype) || ALLOWED_EXTS.has(ext)) {
      return cb(null, true);
    }
    return cb(new ApiError(400, 'Invalid file type. Only PDF and PPTX files are allowed.'));
  },
});

router.use(authenticate);

router.post(
  '/:id/materials',
  validateObjectIdParam('id'),
  requireRole('FACULTY'),
  materialLimiter,
  upload.single('file'),
  material.upload
);
router.get('/:id/materials', validateObjectIdParam('id'), material.list);
router.get(
  '/:id/materials/:materialId/file',
  validateObjectIdParam('id'),
  validateObjectIdParam('materialId'),
  material.download
);
router.delete(
  '/:id/materials/:materialId',
  validateObjectIdParam('id'),
  validateObjectIdParam('materialId'),
  requireRole('FACULTY'),
  material.remove
);

module.exports = router;
