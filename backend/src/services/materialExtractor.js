const pdfParseModule = require('pdf-parse');
const JSZip = require('jszip');
const { XMLParser } = require('fast-xml-parser');
const { extractWithDocling } = require('./doclingService');
const { logInfo } = require('../utils/logger');

function normalizeWhitespace(text) {
  return String(text || '')
    .replace(/[ \t]+/g, ' ')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

async function extractFromPdf(buffer) {
  let parser = null;
  try {
    if (typeof pdfParseModule.PDFParse === 'function') {
      parser = new pdfParseModule.PDFParse({ data: buffer });
      const data = await parser.getText();
      const rawPages = Array.isArray(data?.pages) ? data.pages : [];
      const pages = rawPages
        .map((page, idx) => ({
          index: Number.isFinite(page?.num) ? page.num : idx + 1,
          text: normalizeWhitespace(page?.text || ''),
        }))
        .filter((page) => page.text);
      const fullText = normalizeWhitespace(
        pages.length ? pages.map((p) => p.text).join('\n\n') : (data?.text || '')
      );
      if (!fullText) {
        return { status: 'no-text-found', pages: [], fullText: '', wordCount: 0 };
      }
      return {
        status: 'done',
        pages,
        fullText,
        wordCount: fullText.split(/\s+/).filter(Boolean).length,
      };
    }

    if (typeof pdfParseModule === 'function') {
      const data = await pdfParseModule(buffer);
      const rawPages = (data?.text || '').split(/\f/).map(normalizeWhitespace).filter(Boolean);
      const fullText = normalizeWhitespace(data?.text || '');
      if (!fullText) {
        return { status: 'no-text-found', pages: [], fullText: '', wordCount: 0 };
      }
      return {
        status: 'done',
        pages: rawPages.map((text, index) => ({ index: index + 1, text })),
        fullText,
        wordCount: fullText.split(/\s+/).filter(Boolean).length,
      };
    }

    return { status: 'error', pages: [], fullText: '', wordCount: 0, message: 'Unsupported pdf-parse module API' };
  } catch (err) {
    return { status: 'error', pages: [], fullText: '', wordCount: 0, message: String(err && err.message) };
  } finally {
    if (parser && typeof parser.destroy === 'function') {
      await parser.destroy().catch((err) => {
        console.warn('[materialExtractor] failed to destroy PDF parser:', err?.message || err);
      });
    }
  }
}

function slideNumber(filePath) {
  const match = filePath.match(/slide(\d+)\.xml$/i);
  return match ? Number(match[1]) : Number.MAX_SAFE_INTEGER;
}

function extractText(node) {
  if (node == null) return '';
  if (typeof node === 'string' || typeof node === 'number') return String(node);
  if (Array.isArray(node)) {
    return node.map(extractText).filter(Boolean).join(' ');
  }
  if (typeof node !== 'object') return '';

  const parts = [];
  for (const [k, v] of Object.entries(node)) {
    if (k.startsWith('@_')) continue;
    if (k === 'a:t' || k.split(':').pop() === 't') {
      const text = extractText(v);
      if (text.trim()) parts.push(text.trim());
    } else if (k === 'a:p' || k.split(':').pop() === 'p') {
      const paragraphs = Array.isArray(v) ? v : [v];
      for (const p of paragraphs) {
        const line = normalizeWhitespace(extractText(p));
        if (line) parts.push(`\n${line}\n`);
      }
    } else if (typeof v === 'object') {
      const nested = extractText(v);
      if (nested.trim()) parts.push(nested);
    }
  }
  return parts.join(' ').replace(/ *\n */g, '\n');
}

async function extractFromPptx(buffer) {
  try {
    const zip = await JSZip.loadAsync(buffer);
    const files = Object.keys(zip.files)
      .filter((f) => /^ppt\/slides\/slide\d+\.xml$/i.test(f))
      .sort((a, b) => slideNumber(a) - slideNumber(b));
    const parser = new XMLParser({ ignoreAttributes: false, parseTagValue: false, trimValues: false });
    const pages = [];
    for (const file of files.slice(0, 60)) {
      const xml = await zip.file(file).async('string');
      const json = parser.parse(xml);
      const text = normalizeWhitespace(extractText(json));
      if (text) pages.push({ index: slideNumber(file), text });
    }
    const fullText = normalizeWhitespace(pages.map((p) => p.text).join('\n\n'));
    if (!fullText) return { status: 'no-text-found', pages: [], fullText: '', wordCount: 0 };
    return {
      status: 'done',
      pages,
      fullText,
      wordCount: fullText.split(/\s+/).filter(Boolean).length,
    };
  } catch (err) {
    return { status: 'error', pages: [], fullText: '', wordCount: 0, message: String(err && err.message) };
  }
}

async function extractMaterial(filename, buffer) {
  const startedAt = Date.now();
  const displayName = filename || 'document';
  const isPdf = /\.pdf$/i.test(displayName);
  const isPpt = /\.(pptx?)$/i.test(displayName);
  if (!isPdf && !isPpt) {
    const result = { status: 'no-text-found', pages: [], fullText: '', wordCount: 0, message: 'Unsupported format' };
    logInfo('material', {
      file: displayName,
      parser: 'unsupported',
      status: result.status,
      pages: 0,
      words: 0,
      tables: 0,
      durationMs: Date.now() - startedAt,
    });
    return result;
  }

  const mime = isPdf
    ? 'application/pdf'
    : 'application/vnd.openxmlformats-officedocument.presentationml.presentation';

  const docling = await extractWithDocling(buffer, filename || (isPdf ? 'document.pdf' : 'slides.pptx'), mime);
  if (docling && docling.ok && docling.fullText) {
    const result = {
      status: 'done',
      pages: docling.pages,
      fullText: docling.fullText,
      wordCount: docling.wordCount,
      provider: 'docling',
      tablesCount: docling.tablesCount || 0,
    };
    logInfo('material', {
      file: displayName,
      parser: 'docling',
      status: result.status,
      pages: result.pages.length,
      words: result.wordCount,
      tables: result.tablesCount,
      durationMs: Date.now() - startedAt,
    });
    return result;
  }

  const fallbackReason = docling
    ? (docling.ok ? 'docling-empty-text' : docling.error || 'docling-failed')
    : undefined;

  const local = isPdf ? await extractFromPdf(buffer) : await extractFromPptx(buffer);
  const parser = isPdf ? 'local-pdf' : 'local-pptx';
  const result = { ...local, provider: parser, tablesCount: 0 };
  logInfo('material', {
    file: displayName,
    parser,
    status: result.status,
    pages: result.pages.length,
    words: result.wordCount,
    tables: 0,
    durationMs: Date.now() - startedAt,
    fallbackReason,
  });
  return result;
}

module.exports = {
  extractMaterial,
  extractFromPdf,
  extractFromPptx,
  extractText,
};
