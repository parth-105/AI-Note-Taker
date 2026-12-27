const router = require('express').Router();
const learningGap = require('../controllers/learningGap.controller');
const { authenticate } = require('../middleware/auth');
const { validateObjectIdParam } = require('../utils/objectId');

router.get(
  '/:id/learning-gaps',
  authenticate,
  validateObjectIdParam('id', { allowValues: ['me'] }),
  learningGap.gaps
);

module.exports = router;
