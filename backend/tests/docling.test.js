import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { createRequire } from 'module';
import request from 'supertest';
import JSZip from 'jszip';
import app from '../src/app.js';

const require = createRequire(import.meta.url);
const doclingService = require('../src/services/doclingService');
const { extractTextFromImage } = require('../src/services/ocrService');
const { extractMaterial } = require('../src/services/materialExtractor');
const SystemConfig = require('../src/models/systemConfig.model');

function createMinimalPdfBuffer(text = 'Local PDF Fallback') {
  const escaped = text.replace(/\\/g, '\\\\').replace(/\(/g, '\\(').replace(/\)/g, '\\)');
  const stream = `BT\n/F1 18 Tf\n50 700 Td\n(${escaped}) Tj\nET`;
  const objects = [
    '1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n',
    '2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n',
    '3 0 obj\n<< /Type /Page /Parent 2 0 R /Resources << /Font << /F1 4 0 R >> >> /MediaBox [0 0 612 792] /Contents 5 0 R >>\nendobj\n',
    '4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n',
    `5 0 obj\n<< /Length ${Buffer.byteLength(stream, 'utf8')} >>\nstream\n${stream}\nendstream\nendobj\n`,
  ];
  let pdf = '%PDF-1.4\n';
  const offsets = [0];
  for (const obj of objects) {
    offsets.push(Buffer.byteLength(pdf, 'utf8'));
    pdf += obj;
  }
  const xrefPos = Buffer.byteLength(pdf, 'utf8');
  pdf += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  for (let i = 1; i <= objects.length; i += 1) {
    pdf += `${String(offsets[i]).padStart(10, '0')} 00000 n \n`;
  }
  pdf += `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xrefPos}\n%%EOF\n`;
  return Buffer.from(pdf, 'utf8');
}

async function createSamplePptxBuffer() {
  const zip = new JSZip();
  zip.file(
    'ppt/slides/slide1.xml',
    '<?xml version="1.0" encoding="UTF-8"?><p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Local PPTX Slide</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>'
  );
  return zip.generateAsync({ type: 'nodebuffer' });
}

describe('IBM Docling integration & system config routes', () => {
  beforeEach(() => {
    process.env.DOCLING_ENABLED = 'false';
    process.env.DOCLING_API_URL = '';
    process.env.DOCLING_API_KEY = '';
    process.env.DOCLING_TIMEOUT_MS = '5000';
    doclingService.invalidateDoclingUrlCache();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    process.env.DOCLING_ENABLED = 'false';
    process.env.DOCLING_API_URL = '';
    process.env.DOCLING_API_KEY = '';
    doclingService.invalidateDoclingUrlCache();
  });

  it('normalizes valid URLs and rejects insecure non-local URLs', () => {
    expect(doclingService.normalizeDoclingBaseUrl('https://abc-123.trycloudflare.com/extract/'))
      .toBe('https://abc-123.trycloudflare.com');
    expect(doclingService.normalizeDoclingBaseUrl('https://abc-123.trycloudflare.com/health'))
      .toBe('https://abc-123.trycloudflare.com');
    expect(doclingService.normalizeDoclingBaseUrl('http://localhost:8000/'))
      .toBe('http://localhost:8000');
    expect(doclingService.normalizeDoclingBaseUrl('http://127.0.0.1:8000/extract'))
      .toBe('http://127.0.0.1:8000');
    expect(doclingService.normalizeDoclingBaseUrl('http://evil.example.com')).toBe('');
    expect(doclingService.normalizeDoclingBaseUrl('ftp://abc.example.com')).toBe('');
    expect(doclingService.normalizeDoclingBaseUrl('not-a-url')).toBe('');
  });

  it('protects PUT /api/system/docling-url with API key and stores normalized URL in MongoDB', async () => {
    const noKey = await request(app)
      .put('/api/system/docling-url')
      .send({ url: 'https://demo.trycloudflare.com' });
    expect(noKey.status).toBe(503);

    process.env.DOCLING_API_KEY = 'secret-demo-key';

    const wrongKey = await request(app)
      .put('/api/system/docling-url')
      .set('x-api-key', 'wrong-key')
      .send({ url: 'https://demo.trycloudflare.com' });
    expect(wrongKey.status).toBe(401);

    const badUrl = await request(app)
      .put('/api/system/docling-url')
      .set('x-api-key', 'secret-demo-key')
      .send({ url: 'http://insecure.example.com' });
    expect(badUrl.status).toBe(400);

    const ok = await request(app)
      .put('/api/system/docling-url')
      .set('x-api-key', 'secret-demo-key')
      .send({ url: 'https://fresh-tunnel.trycloudflare.com/extract/' });
    expect(ok.status).toBe(200);
    expect(ok.body).toEqual({
      ok: true,
      doclingUrl: 'https://fresh-tunnel.trycloudflare.com',
    });

    const saved = await SystemConfig.findOne({ key: 'docling_api_url' }).lean();
    expect(saved.value).toBe('https://fresh-tunnel.trycloudflare.com');
  });

  it('allows FACULTY JWT to update and clear Docling URL while blocking STUDENT and enforcing allowlist', async () => {
    const prevNodeEnv = process.env.NODE_ENV;
    const prevAllowed = process.env.DOCLING_ALLOWED_HOSTS;
    delete process.env.DOCLING_API_KEY;

    const faculty = await request(app).post('/api/auth/register').send({
      name: 'Url Faculty',
      email: 'url-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const student = await request(app).post('/api/auth/register').send({
      name: 'Url Student',
      email: 'url-stu@test.com',
      password: 'password123',
      role: 'STUDENT',
    });

    const badJwt = await request(app)
      .put('/api/system/docling-url')
      .set('Authorization', 'Bearer not-a-valid-jwt')
      .send({ url: 'https://demo.trycloudflare.com' });
    expect(badJwt.status).toBe(401);

    const stuPut = await request(app)
      .put('/api/system/docling-url')
      .set('Authorization', `Bearer ${student.body.token}`)
      .send({ url: 'https://demo.trycloudflare.com' });
    expect(stuPut.status).toBe(403);

    const stuDel = await request(app)
      .delete('/api/system/docling-url')
      .set('Authorization', `Bearer ${student.body.token}`);
    expect(stuDel.status).toBe(403);

    try {
      process.env.DOCLING_ALLOWED_HOSTS = '.trycloudflare.com';
      process.env.NODE_ENV = 'production';

      expect(doclingService.normalizeDoclingBaseUrl('http://localhost:8000')).toBe('');
      expect(doclingService.normalizeDoclingBaseUrl('https://eviltrycloudflare.com')).toBe('');

      const blocked = await request(app)
        .put('/api/system/docling-url')
        .set('Authorization', `Bearer ${faculty.body.token}`)
        .send({ url: 'https://arbitrary.example.com' });
      expect(blocked.status).toBe(400);

      const allowed = await request(app)
        .put('/api/system/docling-url')
        .set('Authorization', `Bearer ${faculty.body.token}`)
        .send({ url: 'https://app-updated.trycloudflare.com/extract' });
      expect(allowed.status).toBe(200);
      expect(allowed.body).toEqual({
        ok: true,
        doclingUrl: 'https://app-updated.trycloudflare.com',
      });

      const cleared = await request(app)
        .delete('/api/system/docling-url')
        .set('Authorization', `Bearer ${faculty.body.token}`);
      expect(cleared.status).toBe(200);
      expect(cleared.body).toEqual({
        ok: true,
        doclingUrl: null,
        source: 'none',
      });
    } finally {
      process.env.NODE_ENV = prevNodeEnv;
      if (prevAllowed === undefined) delete process.env.DOCLING_ALLOWED_HOSTS;
      else process.env.DOCLING_ALLOWED_HOSTS = prevAllowed;
    }
  });

  it('enforces auth on GET /api/system/docling-status and reports db/env/none sources', async () => {
    process.env.DOCLING_API_KEY = 'secret-demo-key';
    process.env.DOCLING_ENABLED = 'true';

    const unauth = await request(app).get('/api/system/docling-status');
    expect(unauth.status).toBe(401);

    const faculty = await request(app).post('/api/auth/register').send({
      name: 'Doc Faculty',
      email: 'doc-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const student = await request(app).post('/api/auth/register').send({
      name: 'Doc Student',
      email: 'doc-stu@test.com',
      password: 'password123',
      role: 'STUDENT',
    });

    const forbidden = await request(app)
      .get('/api/system/docling-status')
      .set('Authorization', `Bearer ${student.body.token}`);
    expect(forbidden.status).toBe(403);

    const noneStatus = await request(app)
      .get('/api/system/docling-status')
      .set('Authorization', `Bearer ${faculty.body.token}`);
    expect(noneStatus.status).toBe(200);
    expect(noneStatus.body).toEqual({
      enabled: true,
      configuredUrl: null,
      source: 'none',
      reachable: false,
    });

    process.env.DOCLING_API_URL = 'https://env-tunnel.trycloudflare.com';
    const fetchSpy = vi.spyOn(global, 'fetch').mockResolvedValue({ ok: true, status: 200 });

    const envStatus = await request(app)
      .get('/api/system/docling-status')
      .set('x-api-key', 'secret-demo-key');
    expect(envStatus.status).toBe(200);
    expect(envStatus.body).toEqual({
      enabled: true,
      configuredUrl: 'https://env-tunnel.trycloudflare.com',
      source: 'env',
      reachable: true,
    });
    expect(fetchSpy).toHaveBeenCalledWith(
      'https://env-tunnel.trycloudflare.com/health',
      expect.objectContaining({ method: 'GET' })
    );

    await request(app)
      .put('/api/system/docling-url')
      .set('x-api-key', 'secret-demo-key')
      .send({ url: 'https://db-tunnel.trycloudflare.com' });

    fetchSpy.mockResolvedValueOnce({ ok: false, status: 502 });
    const dbStatus = await request(app)
      .get('/api/system/docling-status')
      .set('Authorization', `Bearer ${faculty.body.token}`);
    expect(dbStatus.status).toBe(200);
    expect(dbStatus.body).toEqual({
      enabled: true,
      configuredUrl: 'https://db-tunnel.trycloudflare.com',
      source: 'db',
      reachable: false,
    });
  });

  it('extractWithDocling normalizes response and handles disabled/error cleanly', async () => {
    expect(await doclingService.extractWithDocling(Buffer.from('x'), 'a.pdf', 'application/pdf')).toBeNull();

    process.env.DOCLING_ENABLED = 'true';
    process.env.DOCLING_API_URL = 'https://live-tunnel.trycloudflare.com';
    process.env.DOCLING_API_KEY = 'secret-demo-key';

    const fetchSpy = vi.spyOn(global, 'fetch').mockResolvedValueOnce({
      ok: true,
      status: 200,
      json: async () => ({
        filename: 'slides.pdf',
        markdown: '# Title\n\nTable content',
        text: 'Title Table content',
        pages: [{ index: 1, text: '# Title' }, { index: 2, text: 'Table content' }],
        tables_count: 2,
      }),
    });

    const ok = await doclingService.extractWithDocling(Buffer.from('pdf'), 'slides.pdf', 'application/pdf');
    expect(ok).toMatchObject({
      ok: true,
      provider: 'docling',
      tablesCount: 2,
      fullText: '# Title\n\nTable content',
      pages: [
        { index: 1, text: '# Title' },
        { index: 2, text: 'Table content' },
      ],
    });
    expect(ok.wordCount).toBe(4);
    expect(fetchSpy).toHaveBeenCalledWith(
      'https://live-tunnel.trycloudflare.com/extract',
      expect.objectContaining({
        method: 'POST',
        headers: { 'x-api-key': 'secret-demo-key' },
      })
    );

    fetchSpy.mockResolvedValueOnce({ ok: false, status: 500 });
    const fail = await doclingService.extractWithDocling(Buffer.from('pdf'), 'slides.pdf', 'application/pdf');
    expect(fail.ok).toBe(false);
    expect(fail.error).toContain('500');

    fetchSpy.mockRejectedValueOnce(new Error('network down'));
    const errRes = await doclingService.extractWithDocling(Buffer.from('pdf'), 'slides.pdf', 'application/pdf');
    expect(errRes.ok).toBe(false);
    expect(errRes.error).toContain('network down');
  });

  it('ocrService uses Docling first and falls back to tesseract.js on failure', async () => {
    process.env.DOCLING_ENABLED = 'true';
    process.env.DOCLING_API_URL = 'https://ocr-tunnel.trycloudflare.com';
    const fetchSpy = vi.spyOn(global, 'fetch');
    const tesseract = require('tesseract.js');
    const tessSpy = vi.spyOn(tesseract, 'recognize').mockResolvedValue({
      data: { text: 'Fallback OCR', confidence: 77 },
    });

    fetchSpy.mockResolvedValueOnce({
      ok: true,
      json: async () => ({ markdown: 'Whiteboard Equation: E = mc^2', pages: [{ index: 1, text: 'Whiteboard Equation: E = mc^2' }] }),
    });
    const primary = await extractTextFromImage({
      buffer: Buffer.from('img'),
      originalname: 'board.png',
      mimetype: 'image/png',
    });
    expect(primary).toEqual({
      text: 'Whiteboard Equation: E = mc^2',
      provider: 'docling',
      status: 'done',
      confidence: 95,
    });
    expect(tessSpy).not.toHaveBeenCalled();

    fetchSpy.mockRejectedValueOnce(new Error('tunnel closed'));
    const fallback = await extractTextFromImage({
      buffer: Buffer.from('img'),
      originalname: 'board.png',
      mimetype: 'image/png',
    });
    expect(tessSpy).toHaveBeenCalledTimes(1);
    expect(fallback).toMatchObject({
      text: 'Fallback OCR',
      provider: 'tesseract.js',
      status: 'done',
      confidence: 77,
    });
  });

  it('materialExtractor uses Docling first and falls back to local pdf-parse and jszip', async () => {
    process.env.DOCLING_ENABLED = 'true';
    process.env.DOCLING_API_URL = 'https://mat-tunnel.trycloudflare.com';
    const fetchSpy = vi.spyOn(global, 'fetch');

    const pdfBuf = createMinimalPdfBuffer('Local PDF Fallback');
    fetchSpy.mockResolvedValueOnce({
      ok: true,
      json: async () => ({
        markdown: 'Docling Scanned Table',
        pages: [{ index: 1, text: 'Docling Scanned Table' }],
        tables_count: 3,
      }),
    });
    const docPdf = await extractMaterial('scanned.pdf', pdfBuf);
    expect(docPdf).toMatchObject({
      status: 'done',
      provider: 'docling',
      tablesCount: 3,
      fullText: 'Docling Scanned Table',
    });

    fetchSpy.mockResolvedValueOnce({ ok: false, status: 503 });
    const localPdf = await extractMaterial('scanned.pdf', pdfBuf);
    expect(localPdf.status).toBe('done');
    expect(localPdf.provider).toBe('local-pdf');
    expect(localPdf.fullText).toContain('Local PDF Fallback');

    const pptxBuf = await createSamplePptxBuffer();
    fetchSpy.mockRejectedValueOnce(new Error('timeout'));
    const localPptx = await extractMaterial('deck.pptx', pptxBuf);
    expect(localPptx.status).toBe('done');
    expect(localPptx.provider).toBe('local-pptx');
    expect(localPptx.fullText).toContain('Local PPTX Slide');
  });
});
