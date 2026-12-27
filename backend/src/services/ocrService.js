const fs = require('fs');
const { extractWithDocling, hasDoclingConfigured } = require('./doclingService');
const { logInfo } = require('../utils/logger');

let tesseractModule = null;

async function loadTesseract() {
  if (tesseractModule) return tesseractModule;
  try {
    tesseractModule = require('tesseract.js');
    return tesseractModule;
  } catch (err) {
    console.warn('[ocr] tesseract.js unavailable:', err?.message || err);
    return null;
  }
}

function hasOcr() {
  return Boolean(tesseractModule);
}

async function extractTextFromImage(file, options = {}) {
  const startedAt = Date.now();
  const displayName = file?.originalname || (file?.path ? file.path.split(/[\\/]/).pop() : 'image');
  if (!file?.path && !file?.buffer) {
    logInfo('ocr', {
      file: displayName,
      parser: 'none',
      status: 'skipped',
      chars: 0,
      durationMs: Date.now() - startedAt,
    });
    return { text: '', provider: 'none', status: 'skipped', confidence: null };
  }

  let fallbackReason;
  // Primary: external IBM Docling microservice when enabled and configured.
  if (await hasDoclingConfigured()) {
    let buffer = file.buffer || null;
    if (!buffer && file.path) {
      try {
        buffer = await fs.promises.readFile(file.path);
      } catch (err) {
        fallbackReason = `read-failed:${err?.code || err?.message || err}`;
      }
    }
    if (buffer) {
      const docling = await extractWithDocling(
        buffer,
        file.originalname || 'image.png',
        file.mimetype || 'image/png'
      );
      if (docling && docling.ok && docling.fullText) {
        const result = {
          text: docling.fullText,
          provider: 'docling',
          status: 'done',
          confidence: 95,
        };
        logInfo('ocr', {
          file: displayName,
          parser: 'docling',
          status: result.status,
          chars: result.text.length,
          durationMs: Date.now() - startedAt,
        });
        return result;
      }
      fallbackReason = docling
        ? (docling.ok ? 'docling-empty-text' : docling.error || 'docling-failed')
        : 'docling-disabled';
    }
  }

  const tesseract = await loadTesseract();
  if (!tesseract) {
    logInfo('ocr', {
      file: displayName,
      parser: 'unavailable',
      status: 'unavailable',
      chars: 0,
      durationMs: Date.now() - startedAt,
      fallbackReason,
    });
    return {
      text: '',
      provider: 'unavailable',
      status: 'unavailable',
      confidence: null,
      message: 'OCR dependency is not installed. Install tesseract.js to enable OCR.',
    };
  }

  try {
    const language = options.language || 'eng';
    const source = file.path || file.buffer;
    const result = await tesseract.recognize(source, language);
    const rawConfidence = result?.data?.confidence;
    const confidence = typeof rawConfidence === 'number' && Number.isFinite(rawConfidence)
      ? Math.max(0, Math.min(100, rawConfidence))
      : null;
    const text = (result?.data?.text || '').trim();
    logInfo('ocr', {
      file: displayName,
      parser: 'tesseract.js',
      status: 'done',
      chars: text.length,
      durationMs: Date.now() - startedAt,
      fallbackReason,
    });
    return {
      text,
      provider: 'tesseract.js',
      status: 'done',
      confidence,
    };
  } catch (err) {
    logInfo('ocr', {
      file: displayName,
      parser: 'tesseract.js',
      status: 'error',
      chars: 0,
      durationMs: Date.now() - startedAt,
      fallbackReason,
    });
    return {
      text: '',
      provider: 'tesseract.js',
      status: 'error',
      confidence: null,
      message: String(err && err.message),
    };
  }
}

module.exports = {
  extractTextFromImage,
  hasOcr,
};
