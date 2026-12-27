const SENSITIVE_KEY_RE = /(apikey|api_key|token|authorization|password|secret)/i;

function isTestMode() {
  return process.env.NODE_ENV === 'test' && process.env.LOG_IN_TEST !== 'true';
}

function sanitizeFields(fields = {}) {
  const safe = {};
  for (const [key, value] of Object.entries(fields || {})) {
    if (value === undefined || value === null || value === '') continue;
    if (SENSITIVE_KEY_RE.test(key)) {
      safe[key] = '[REDACTED]';
      continue;
    }
    safe[key] = value;
  }
  return safe;
}

function formatValue(value) {
  if (typeof value === 'string') {
    return /[\s="]/.test(value) ? JSON.stringify(value) : value;
  }
  if (typeof value === 'number' || typeof value === 'boolean') {
    return String(value);
  }
  return JSON.stringify(value);
}

function formatLogLine(scope, fields = {}) {
  const safe = sanitizeFields(fields);
  const parts = Object.entries(safe).map(([key, val]) => `${key}=${formatValue(val)}`);
  const ts = new Date().toISOString();
  return `${ts} [${scope}]${parts.length ? ` ${parts.join(' ')}` : ''}`;
}

function extractHost(rawUrl) {
  if (!rawUrl) return 'none';
  try {
    return new URL(String(rawUrl)).host || 'none';
  } catch {
    return 'invalid';
  }
}

function logInfo(scope, fields = {}) {
  if (isTestMode()) return '';
  const line = formatLogLine(scope, fields);
  console.log(line);
  return line;
}

function logWarn(scope, fields = {}) {
  const line = formatLogLine(scope, fields);
  console.warn(line);
  return line;
}

function logError(scope, fields = {}) {
  const line = formatLogLine(scope, fields);
  console.error(line);
  return line;
}

module.exports = {
  sanitizeFields,
  formatLogLine,
  extractHost,
  logInfo,
  logWarn,
  logError,
};
