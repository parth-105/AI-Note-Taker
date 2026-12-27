const router = require('express').Router();
const ai = require('../controllers/ai.controller');
const { authenticate } = require('../middleware/auth');
const { aiLimiter } = require('../middleware/rateLimit');

router.post('/query', authenticate, aiLimiter, ai.query);

module.exports = router;
