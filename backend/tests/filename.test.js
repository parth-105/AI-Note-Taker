import { describe, it, expect } from 'vitest';
import { createRequire } from 'module';

const require = createRequire(import.meta.url);
const { decodeUploadFilename } = require('../src/utils/filename');

describe('decodeUploadFilename', () => {
  it('decodes Latin-1 misdecoded UTF-8 en-dash and em-dash filenames', () => {
    const original = 'Cloud Computing – Exam Notes (Units 2–5).pdf';
    const mojibake = Buffer.from(original, 'utf8').toString('latin1');
    expect(mojibake).not.toBe(original);
    expect(decodeUploadFilename(mojibake)).toBe(original);
  });

  it('keeps normal ASCII, valid Unicode, and true Latin-1 filenames intact', () => {
    expect(decodeUploadFilename('lecture_slides_1.pptx')).toBe('lecture_slides_1.pptx');
    expect(decodeUploadFilename('Cloud Computing – Notes.pdf')).toBe('Cloud Computing – Notes.pdf');
    expect(decodeUploadFilename('café.pdf')).toBe('café.pdf');
    expect(decodeUploadFilename('')).toBe('');
  });
});
