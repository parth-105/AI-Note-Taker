import { describe, it, expect, vi, afterEach } from 'vitest';
import { createRequire } from 'module';

const require = createRequire(import.meta.url);
const {
  formatLogLine,
  sanitizeFields,
  extractHost,
  logInfo,
  logWarn,
} = require('../src/utils/logger');

describe('logger', () => {
  afterEach(() => {
    delete process.env.LOG_IN_TEST;
    vi.restoreAllMocks();
  });

  it('formats fields cleanly as single-line key=value output', () => {
    const line = formatLogLine('material', {
      file: 'Cloud Computing – Notes.pdf',
      parser: 'docling',
      status: 'done',
      pages: 14,
      tables: 2,
      durationMs: 4280,
      ignoredEmpty: '',
      ignoredNull: null,
    });
    expect(line).toContain('[material]');
    expect(line).toContain('file="Cloud Computing – Notes.pdf"');
    expect(line).toContain('parser=docling');
    expect(line).toContain('pages=14');
    expect(line).toContain('tables=2');
    expect(line).toContain('durationMs=4280');
    expect(line).not.toContain('ignoredEmpty');
    expect(line).not.toContain('ignoredNull');
    expect(line).not.toContain('\n');
  });

  it('redacts sensitive keys (apiKey, token, authorization, password, secret)', () => {
    const safe = sanitizeFields({
      apiKey: 'gsk_super_secret',
      token: 'jwt.abc.def',
      authorization: 'Bearer xyz',
      password: 'password123',
      clientSecret: 's3cr3t',
      parser: 'docling',
    });
    expect(safe.apiKey).toBe('[REDACTED]');
    expect(safe.token).toBe('[REDACTED]');
    expect(safe.authorization).toBe('[REDACTED]');
    expect(safe.password).toBe('[REDACTED]');
    expect(safe.clientSecret).toBe('[REDACTED]');
    expect(safe.parser).toBe('docling');
  });

  it('extracts host safely without leaking paths or query parameters', () => {
    expect(extractHost('https://abc.trycloudflare.com/extract?foo=bar')).toBe('abc.trycloudflare.com');
    expect(extractHost('')).toBe('none');
    expect(extractHost('not-a-url')).toBe('invalid');
  });

  it('suppresses logInfo in NODE_ENV=test unless LOG_IN_TEST=true, while logWarn still logs', () => {
    const logSpy = vi.spyOn(console, 'log').mockImplementation(() => {});
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});

    const suppressed = logInfo('material', { parser: 'docling' });
    expect(suppressed).toBe('');
    expect(logSpy).not.toHaveBeenCalled();

    process.env.LOG_IN_TEST = 'true';
    const emitted = logInfo('material', { parser: 'docling', apiKey: 'secret' });
    expect(emitted).toContain('parser=docling');
    expect(emitted).toContain('apiKey=[REDACTED]');
    expect(emitted).not.toContain('secret');
    expect(logSpy).toHaveBeenCalledTimes(1);

    logWarn('docling', { reason: 'timeout', token: 'abc' });
    expect(warnSpy).toHaveBeenCalledTimes(1);
    expect(warnSpy.mock.calls[0][0]).toContain('token=[REDACTED]');
  });
});
