const mongoose = require('mongoose');
const { ApiError } = require('../middleware/errorHandler');

function isValidObjectId(value) {
  if (typeof value !== 'string' || !value.trim()) return false;
  if (!mongoose.Types.ObjectId.isValid(value)) return false;
  return String(new mongoose.Types.ObjectId(value)) === value;
}

function assertObjectId(value, label = 'id') {
  if (!isValidObjectId(value)) {
    throw new ApiError(400, `Invalid ${label}`);
  }
  return value;
}

function validateObjectIdParam(paramName = 'id', options = {}) {
  const allowValues = new Set(options.allowValues || []);
  return (req, res, next) => {
    const val = req.params[paramName];
    if (allowValues.has(val) || isValidObjectId(val)) {
      return next();
    }
    return next(new ApiError(400, `Invalid ${paramName}`));
  };
}

module.exports = { isValidObjectId, assertObjectId, validateObjectIdParam };
