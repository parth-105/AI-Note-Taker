const router = require('express').Router();
const auth = require('../controllers/auth.controller');
const { authenticate } = require('../middleware/auth');
const { loginLimiter, registerLimiter } = require('../middleware/rateLimit');

router.post('/register', registerLimiter, auth.register);
router.post('/login', loginLimiter, auth.login);
router.get('/me', authenticate, auth.me);

module.exports = router;
