const rateLimit = require('express-rate-limit');

function makeLimiter({ windowMs, limit, message, byUser = false }) {
  return rateLimit({
    windowMs,
    limit,
    standardHeaders: true,
    legacyHeaders: false,
    skip: () => process.env.NODE_ENV === 'test' && process.env.RATE_LIMIT_IN_TEST !== 'true',
    keyGenerator: (req) => (byUser && req.user?.sub ? `user:${req.user.sub}` : req.ip),
    message: { message },
  });
}

const loginLimiter = makeLimiter({
  windowMs: 15 * 60 * 1000,
  limit: 20,
  message: 'Too many login attempts, try again later',
});

const registerLimiter = makeLimiter({
  windowMs: 60 * 60 * 1000,
  limit: 15,
  message: 'Too many registration attempts, try again later',
});

const observationLimiter = makeLimiter({
  windowMs: 10 * 60 * 1000,
  limit: 120,
  byUser: true,
  message: 'Too many observations posted, slow down',
});

const aiLimiter = makeLimiter({
  windowMs: 10 * 60 * 1000,
  limit: 30,
  byUser: true,
  message: 'Too many AI queries, try again later',
});

const materialLimiter = makeLimiter({
  windowMs: 15 * 60 * 1000,
  limit: 20,
  byUser: true,
  message: 'Too many material uploads, try again later',
});

const synthesisLimiter = makeLimiter({
  windowMs: 15 * 60 * 1000,
  limit: 15,
  byUser: true,
  message: 'Too many note synthesis requests, try again later',
});

const systemConfigLimiter = makeLimiter({
  windowMs: 15 * 60 * 1000,
  limit: 20,
  message: 'Too many system configuration updates, try again later',
});

module.exports = {
  loginLimiter,
  registerLimiter,
  observationLimiter,
  aiLimiter,
  materialLimiter,
  synthesisLimiter,
  systemConfigLimiter,
};
