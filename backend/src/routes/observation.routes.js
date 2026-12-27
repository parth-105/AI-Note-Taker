const path = require('path');
const router = require('express').Router();
const multer = require('multer');
const observation = require('../controllers/observation.controller');
const { authenticate } = require('../middleware/auth');
const { observationLimiter } = require('../middleware/rateLimit');
const { ApiError } = require('../middleware/errorHandler');
const { validateObjectIdParam } = require('../utils/objectId');
const { UPLOAD_ROOT } = require('../services/imageStorage');

const ALLOWED_IMAGE_MIMES = new Set(['image/jpeg', 'image/png', 'image/webp', 'image/gif']);

const upload = multer({
  dest: path.join(UPLOAD_ROOT, 'tmp'),
  limits: { fileSize: 8 * 1024 * 1024, files: 1 },
  fileFilter: (req, file, cb) => {
    if (ALLOWED_IMAGE_MIMES.has(file.mimetype)) {
      return cb(null, true);
    }
    return cb(new ApiError(400, 'Invalid image type. Allowed: jpeg, png, webp, gif.'));
  },
});

router.use(authenticate);

router.post('/', observationLimiter, upload.single('image'), observation.create);
router.get('/lectures/:id', validateObjectIdParam('id'), observation.listForLecture);

module.exports = router;
