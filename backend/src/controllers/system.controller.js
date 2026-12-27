const crypto = require('crypto');
const jwt = require('jsonwebtoken');
const { z } = require('zod');
const config = require('../config');
const SystemConfig = require('../models/systemConfig.model');
const { ApiError } = require('../middleware/errorHandler');
const { asyncHandler } = require('../utils/asyncHandler');
const {
  DOCLING_CONFIG_KEY,
  normalizeDoclingBaseUrl,
  invalidateDoclingUrlCache,
  resolveDoclingConfig,
  checkDoclingHealth,
} = require('../services/doclingService');
const { logInfo, extractHost } = require('../utils/logger');

const urlSchema = z.object({
  url: z.string().trim().min(1),
});

function timingSafeKeyEquals(provided, expected) {
  if (!provided || !expected) return false;
  const a = crypto.createHash('sha256').update(String(provided)).digest();
  const b = crypto.createHash('sha256').update(String(expected)).digest();
  return crypto.timingSafeEqual(a, b);
}

function hasValidApiKey(req) {
  const configured = config.doclingApiKey;
  if (!configured) return false;
  const headerKey = req.headers['x-api-key'];
  if (typeof headerKey !== 'string' || !headerKey.trim()) return false;
  return timingSafeKeyEquals(headerKey.trim(), configured);
}

function authorizeSystemRequest(req, { missingAuthStatus = 401, missingAuthMessage = 'Authentication required' } = {}) {
  const header = req.headers.authorization || '';
  if (header.startsWith('Bearer ')) {
    const token = header.slice(7).trim();
    if (!token) {
      throw new ApiError(401, 'Invalid or expired token');
    }
    let decoded;
    try {
      decoded = jwt.verify(token, config.jwtSecret);
    } catch {
      throw new ApiError(401, 'Invalid or expired token');
    }
    if (decoded.role !== 'FACULTY') {
      throw new ApiError(403, 'Forbidden: insufficient role');
    }
    return { method: 'faculty-jwt', userId: decoded.sub };
  }

  if (hasValidApiKey(req)) {
    return { method: 'api-key' };
  }

  throw new ApiError(missingAuthStatus, missingAuthMessage);
}

function authorizeDoclingMutation(req) {
  const header = req.headers.authorization || '';
  if (header.startsWith('Bearer ')) {
    return authorizeSystemRequest(req);
  }
  if (!config.doclingApiKey) {
    throw new ApiError(503, 'DOCLING_API_KEY is not configured');
  }
  if (!hasValidApiKey(req)) {
    throw new ApiError(401, 'Invalid API key');
  }
  return { method: 'api-key' };
}

exports.setDoclingUrl = asyncHandler(async (req, res) => {
  authorizeDoclingMutation(req);

  const parsed = urlSchema.parse(req.body || {});
  const normalized = normalizeDoclingBaseUrl(parsed.url);
  if (!normalized) {
    const hosts = config.doclingAllowedHosts;
    const hostHint = hosts.length ? ` Allowed hosts: ${hosts.join(', ')}.` : '';
    throw new ApiError(
      400,
      `Invalid Docling URL. Use https:// (or http://localhost / http://127.0.0.1 in dev).${hostHint}`
    );
  }

  await SystemConfig.findOneAndUpdate(
    { key: DOCLING_CONFIG_KEY },
    { $set: { value: normalized } },
    { upsert: true, new: true }
  );
  invalidateDoclingUrlCache();
  logInfo('docling', { event: 'runtime-url-updated', host: extractHost(normalized) });

  return res.json({ ok: true, doclingUrl: normalized });
});

exports.clearDoclingUrl = asyncHandler(async (req, res) => {
  authorizeDoclingMutation(req);

  await SystemConfig.deleteOne({ key: DOCLING_CONFIG_KEY });
  invalidateDoclingUrlCache();
  const resolved = await resolveDoclingConfig();
  logInfo('docling', { event: 'runtime-url-cleared', fallbackSource: resolved.source });

  return res.json({
    ok: true,
    doclingUrl: resolved.url || null,
    source: resolved.source,
  });
});

exports.getDoclingStatus = asyncHandler(async (req, res) => {
  authorizeSystemRequest(req);

  const resolved = await resolveDoclingConfig();
  const enabled = config.doclingEnabled;
  const reachable = enabled && resolved.url ? await checkDoclingHealth(resolved.url) : false;

  return res.json({
    enabled,
    configuredUrl: resolved.url || null,
    source: resolved.source,
    reachable,
  });
});
