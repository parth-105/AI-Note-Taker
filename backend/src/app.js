const fs = require('fs');
const express = require('express');
const cors = require('cors');
const helmet = require('helmet');
const mongoose = require('mongoose');

const config = require('./config');
const api = require('./routes');
const { authenticate } = require('./middleware/auth');
const { notFound, errorHandler, ApiError } = require('./middleware/errorHandler');
const { resolveImagePath } = require('./services/imageStorage');

const app = express();

app.set('trust proxy', 1);
app.use(helmet({ crossOriginResourcePolicy: { policy: 'cross-origin' } }));
app.use(cors({ origin: config.corsOrigin }));
app.use(express.json({ limit: '1mb' }));

app.get('/health', (req, res) => res.json({ ok: true }));
app.get('/health/ready', (req, res) => {
  const ready = mongoose.connection.readyState === 1;
  return res.status(ready ? 200 : 503).json({
    ok: ready,
    dbState: mongoose.connection.readyState,
  });
});

// Serve observation images safely behind authentication and path containment checks.
app.get('/uploads/images/:filename', authenticate, (req, res, next) => {
  const filePath = resolveImagePath(req.params.filename);
  if (!filePath || !fs.existsSync(filePath)) {
    return next(new ApiError(404, 'Image not found'));
  }
  res.setHeader('X-Content-Type-Options', 'nosniff');
  return res.sendFile(filePath);
});

app.use('/api', api);

app.use(notFound);
app.use(errorHandler);

module.exports = app;
