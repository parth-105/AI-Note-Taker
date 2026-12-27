import { describe, it, expect, vi, afterEach } from 'vitest';
import { createRequire } from 'module';
import { extractTextFromImage } from '../src/services/ocrService.js';

const require = createRequire(import.meta.url);

describe('ocrService', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('skips cleanly when neither path nor buffer is provided', async () => {
    const result = await extractTextFromImage({});
    expect(result.status).toBe('skipped');
    expect(result.text).toBe('');
    expect(result.provider).toBe('none');
  });

  it('processes file.path without requiring file.buffer', async () => {
    const tesseract = require('tesseract.js');
    const spy = vi.spyOn(tesseract, 'recognize').mockResolvedValue({
      data: { text: '  B+ Tree Index  ', confidence: 91.5 },
    });

    const result = await extractTextFromImage({ path: '/fake/board.png' });
    expect(spy).toHaveBeenCalledWith('/fake/board.png', 'eng');
    expect(result.status).toBe('done');
    expect(result.text).toBe('B+ Tree Index');
    expect(result.confidence).toBe(91.5);
  });

  it('processes file.buffer without requiring file.path', async () => {
    const tesseract = require('tesseract.js');
    const buf = Buffer.from('fake-image');
    const spy = vi.spyOn(tesseract, 'recognize').mockResolvedValue({
      data: { text: 'BCNF rule', confidence: 120 },
    });

    const result = await extractTextFromImage({ buffer: buf }, { language: 'eng' });
    expect(spy).toHaveBeenCalledWith(buf, 'eng');
    expect(result.status).toBe('done');
    expect(result.text).toBe('BCNF rule');
    expect(result.confidence).toBe(100);
  });

  it('returns status error gracefully when recognize throws', async () => {
    const tesseract = require('tesseract.js');
    vi.spyOn(tesseract, 'recognize').mockRejectedValue(new Error('corrupt image'));

    const result = await extractTextFromImage({ buffer: Buffer.from('bad') });
    expect(result.status).toBe('error');
    expect(result.text).toBe('');
    expect(result.message).toContain('corrupt image');
  });
});
