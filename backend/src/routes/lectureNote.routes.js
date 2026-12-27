const router = require('express').Router();
const controller = require('../controllers/noteSynthesis.controller');
const { authenticate, requireRole } = require('../middleware/auth');
const { synthesisLimiter } = require('../middleware/rateLimit');
const { validateObjectIdParam } = require('../utils/objectId');

router.use(authenticate);

router.post(
  '/:id/notes/synthesize',
  validateObjectIdParam('id'),
  requireRole('FACULTY'),
  synthesisLimiter,
  controller.synthesize
);
router.get('/:id/notes', validateObjectIdParam('id'), controller.list);

module.exports = router;
