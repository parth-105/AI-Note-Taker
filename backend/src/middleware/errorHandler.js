const { ZodError } = require('zod');
const multer = require('multer');
const mongoose = require('mongoose');

class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

function notFound(req, res, next) {
  next(new ApiError(404, `Not found: ${req.method} ${req.originalUrl}`));
}

function errorHandler(err, req, res, _next) {
  if (err instanceof ZodError) {
    return res.status(400).json({ message: 'Validation failed', details: err.flatten() });
  }
  if (err instanceof multer.MulterError) {
    return res.status(400).json({ message: `Upload error: ${err.code}` });
  }
  if (err instanceof mongoose.Error.CastError) {
    return res.status(400).json({ message: `Invalid ${err.path || 'identifier'}` });
  }
  if (err instanceof mongoose.Error.ValidationError) {
    return res.status(400).json({ message: err.message });
  }
  if (err && err.code === 11000) {
    const field = Object.keys(err.keyPattern || {})[0] || 'resource';
    return res.status(409).json({ message: `Duplicate ${field} conflict` });
  }
  const status = err.status || 500;
  const message = err.status ? err.message : 'Internal server error';
  if (status >= 500) console.error(err);
  return res.status(status).json({ message });
}

module.exports = { ApiError, notFound, errorHandler };
