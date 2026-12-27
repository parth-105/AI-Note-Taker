const mongoose = require('mongoose');
const config = require('../config');
const SystemConfig = require('../models/systemConfig.model');
const { logInfo, logWarn, extractHost } = require('../utils/logger');

const DOCLING_CONFIG_KEY = 'docling_api_url';
const CACHE_TTL_MS = 15_000;
const HEALTH_TIMEOUT_MS = 3_000;

let cache = {
  loadedAt: 0,
  value: '',
  source: 'none',
};

function isAllowedDoclingHost(hostname) {
  const allowed = config.doclingAllowedHosts;
  if (!allowed.length) return true;
  const host = String(hostname || '').toLowerCase();
  return allowed.some((rule) => {
    if (rule.startsWith('.')) {
      const base = rule.slice(1);
      return host === base || host.endsWith(rule);
    }
    return host === rule;
  });
}

function normalizeDoclingBaseUrl(rawUrl) {
  const trimmed = String(rawUrl || '').trim();
  if (!trimmed) return '';
  let parsed;
  try {
    parsed = new URL(trimmed);
  } catch {
    return '';
  }

  const isHttps = parsed.protocol === 'https:';
  const isProd = config.nodeEnv === 'production';
  const isLocalHttp = !isProd
    && parsed.protocol === 'http:'
    && (parsed.hostname === '127.0.0.1' || parsed.hostname === 'localhost');
  if (!isHttps && !isLocalHttp) {
    return '';
  }
  if (isHttps && !isAllowedDoclingHost(parsed.hostname)) {
    return '';
  }

  let pathname = parsed.pathname.replace(/\/+$/, '');
  pathname = pathname.replace(/\/(extract|health)$/i, '');
  return `${parsed.origin}${pathname}`;
}

function invalidateDoclingUrlCache() {
  cache = { loadedAt: 0, value: '', source: 'none' };
}

async function resolveDoclingConfig() {
  const now = Date.now();
  if (cache.loadedAt > 0 && now - cache.loadedAt < CACHE_TTL_MS) {
    if (cache.source === 'db' && cache.value) {
      return { url: cache.value, source: 'db' };
    }
    const envUrl = normalizeDoclingBaseUrl(config.doclingApiUrl);
    if (envUrl) return { url: envUrl, source: 'env' };
    return { url: '', source: 'none' };
  }

  let dbUrl = '';
  if (mongoose.connection.readyState === 1) {
    try {
      const entry = await SystemConfig.findOne({ key: DOCLING_CONFIG_KEY }).lean();
      if (entry && typeof entry.value === 'string') {
        dbUrl = normalizeDoclingBaseUrl(entry.value);
      }
    } catch (err) {
      console.warn('[docling] failed to read dynamic URL from DB:', err?.message || err);
    }
  }

  if (dbUrl) {
    cache = { loadedAt: now, value: dbUrl, source: 'db' };
    return { url: dbUrl, source: 'db' };
  }

  cache = { loadedAt: now, value: '', source: 'none' };
  const envUrl = normalizeDoclingBaseUrl(config.doclingApiUrl);
  if (envUrl) {
    return { url: envUrl, source: 'env' };
  }
  return { url: '', source: 'none' };
}

async function hasDoclingConfigured() {
  if (!config.doclingEnabled) return false;
  const resolved = await resolveDoclingConfig();
  return Boolean(resolved.url);
}

async function checkDoclingHealth(baseUrl) {
  const normalized = normalizeDoclingBaseUrl(baseUrl);
  if (!normalized) return false;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), HEALTH_TIMEOUT_MS);
  try {
    const response = await fetch(`${normalized}/health`, {
      method: 'GET',
      signal: controller.signal,
    });
    return response.ok;
  } catch {
    return false;
  } finally {
    clearTimeout(timer);
  }
}

function cleanDoclingText(raw) {
  return String(raw || '')
    .replace(/<!--\s*image\s*-->/gi, '')
    .replace(/\r?\n/g, '\n')
    .replace(/[ \t]+\n/g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

function normalizePages(rawPages, fullText) {
  if (Array.isArray(rawPages)) {
    const mapped = rawPages
      .map((page, idx) => ({
        index: Number.isFinite(Number(page?.index)) ? Number(page.index) : idx + 1,
        text: cleanDoclingText(page?.text || ''),
      }))
      .filter((page) => page.text.length > 0);
    if (mapped.length > 0) return mapped;
  }
  const cleanedFull = cleanDoclingText(fullText);
  if (cleanedFull) {
    return [{ index: 1, text: cleanedFull }];
  }
  return [];
}

async function extractWithDocling(buffer, filename = 'document.bin', mimeType = 'application/octet-stream') {
  if (!config.doclingEnabled) return null;
  const resolved = await resolveDoclingConfig();
  if (!resolved.url) return null;

  const controller = new AbortController();
  const timeoutMs = config.doclingTimeoutMs;
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  const startedAt = Date.now();
  const host = extractHost(resolved.url);

  try {
    const form = new FormData();
    const blob = new Blob([buffer], { type: mimeType || 'application/octet-stream' });
    form.append('file', blob, filename || 'document.bin');

    const headers = {};
    if (config.doclingApiKey) {
      headers['x-api-key'] = config.doclingApiKey;
    }

    const response = await fetch(`${resolved.url}/extract`, {
      method: 'POST',
      headers,
      body: form,
      signal: controller.signal,
    });

    if (!response.ok) {
      const msg = `Docling HTTP ${response.status}`;
      logWarn('docling', {
        host,
        file: filename || 'document.bin',
        status: response.status,
        durationMs: Date.now() - startedAt,
        reason: msg,
      });
      return { ok: false, error: msg };
    }

    const data = await response.json();
    const fullText = cleanDoclingText(data?.markdown || data?.text || '');
    const pages = normalizePages(data?.pages, fullText);
    const wordCount = fullText ? fullText.split(/\s+/).filter(Boolean).length : 0;
    const rawTables = Number(data?.tables_count);
    const tablesCount = Number.isFinite(rawTables) && rawTables >= 0 ? rawTables : 0;

    logInfo('docling', {
      host,
      file: filename || 'document.bin',
      status: response.status,
      pages: pages.length,
      words: wordCount,
      tables: tablesCount,
      durationMs: Date.now() - startedAt,
    });

    return {
      ok: true,
      fullText,
      pages,
      wordCount,
      tablesCount,
      provider: 'docling',
    };
  } catch (err) {
    const isAbort = err?.name === 'AbortError';
    const underlying = err?.cause?.code || err?.message || String(err);
    const message = isAbort ? `Docling timeout after ${timeoutMs}ms` : String(underlying);
    logWarn('docling', {
      host,
      file: filename || 'document.bin',
      durationMs: Date.now() - startedAt,
      reason: message,
    });
    return { ok: false, error: message };
  } finally {
    clearTimeout(timer);
  }
}

module.exports = {
  DOCLING_CONFIG_KEY,
  cleanDoclingText,
  normalizeDoclingBaseUrl,
  invalidateDoclingUrlCache,
  resolveDoclingConfig,
  hasDoclingConfigured,
  checkDoclingHealth,
  extractWithDocling,
};
