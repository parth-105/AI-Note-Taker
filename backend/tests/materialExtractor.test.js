import { describe, it, expect, vi, afterEach } from 'vitest';
import { createRequire } from 'module';
import JSZip from 'jszip';
import request from 'supertest';
import app from '../src/app.js';
import { extractMaterial, extractFromPdf, extractFromPptx } from '../src/services/materialExtractor.js';

const require = createRequire(import.meta.url);
const LectureMaterial = require('../src/models/lectureMaterial.model');

function createMinimalPdfBuffer(text = 'Hello PDF World') {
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
  pdf += `xref\n0 ${objects.length + 1}\n`;
  pdf += '0000000000 65535 f \n';
  for (let i = 1; i <= objects.length; i += 1) {
    pdf += `${String(offsets[i]).padStart(10, '0')} 00000 n \n`;
  }
  pdf += `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xrefPos}\n%%EOF\n`;
  return Buffer.from(pdf, 'utf8');
}

async function createSamplePptxBuffer() {
  const zip = new JSZip();
  const makeSlide = (lines) =>
    `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>`
    + `<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">`
    + `<p:cSld><p:spTree><p:sp><p:txBody>`
    + lines.map((runs) => `<a:p>${runs.map((r) => `<a:r><a:t>${r}</a:t></a:r>`).join('')}</a:p>`).join('')
    + `</p:txBody></p:sp></p:spTree></p:cSld></p:sld>`;

  zip.file('ppt/slides/slide10.xml', makeSlide([['Slide', 'Ten', 'Summary']]));
  zip.file('ppt/slides/slide2.xml', makeSlide([['Slide', 'Two'], ['Normalization', 'Rules']]));
  zip.file('ppt/slides/slide1.xml', makeSlide([['Intro', 'Lecture']]));
  return zip.generateAsync({ type: 'nodebuffer' });
}

describe('materialExtractor and material endpoints', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('extracts text from a minimal valid PDF using pdf-parse v2', async () => {
    const buffer = createMinimalPdfBuffer('Database Normalization BCNF');
    const result = await extractFromPdf(buffer);
    expect(result.status).toBe('done');
    expect(result.fullText).toContain('Database Normalization BCNF');
    expect(result.pages.length).toBeGreaterThanOrEqual(1);
    expect(result.wordCount).toBeGreaterThanOrEqual(3);
  });

  it('sorts PPTX slides numerically and separates text runs with spaces/newlines', async () => {
    const buffer = await createSamplePptxBuffer();
    const result = await extractFromPptx(buffer);
    expect(result.status).toBe('done');
    expect(result.pages.map((p) => p.index)).toEqual([1, 2, 10]);
    expect(result.pages[0].text).toContain('Intro Lecture');
    expect(result.pages[1].text).toContain('Slide Two');
    expect(result.pages[1].text).toContain('Normalization Rules');
    expect(result.pages[2].text).toContain('Slide Ten Summary');
  });

  it('rejects unsupported file formats in extractor', async () => {
    const result = await extractMaterial('notes.exe', Buffer.from('binary'));
    expect(result.status).toBe('no-text-found');
  });

  it('supports material upload, list, download, delete, and rejects invalid file types', async () => {
    const faculty = await request(app).post('/api/auth/register').send({
      name: 'Mat Faculty',
      email: 'mat-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const student = await request(app).post('/api/auth/register').send({
      name: 'Mat Student',
      email: 'mat-stu@test.com',
      password: 'password123',
      role: 'STUDENT',
    });
    const created = await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'Material Lecture', subject: 'DBMS' });
    const lecture = created.body.lecture;
    await request(app)
      .post(`/api/lectures/${lecture._id}/start`)
      .set('Authorization', `Bearer ${faculty.body.token}`);
    await request(app)
      .post('/api/lectures/join')
      .set('Authorization', `Bearer ${student.body.token}`)
      .send({ code: lecture.sessionCode });

    const invalid = await request(app)
      .post(`/api/lectures/${lecture._id}/materials`)
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .attach('file', Buffer.from('not a slide'), { filename: 'evil.txt', contentType: 'text/plain' });
    expect(invalid.status).toBe(400);

    const pptxBuf = await createSamplePptxBuffer();
    const upload = await request(app)
      .post(`/api/lectures/${lecture._id}/materials`)
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .attach('file', pptxBuf, {
        filename: '../weird name slides.pptx',
        contentType: 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
      });
    expect(upload.status).toBe(201);
    const mat = upload.body.material;
    expect(mat.format).toBe('pptx');
    expect(mat.extraction.status).toBe('done');
    expect(mat.filename).not.toContain('..');
    expect(mat.filename).not.toContain('/');

    const listed = await request(app)
      .get(`/api/lectures/${lecture._id}/materials`)
      .set('Authorization', `Bearer ${student.body.token}`);
    expect(listed.status).toBe(200);
    expect(listed.body.materials).toHaveLength(1);

    const dl = await request(app)
      .get(`/api/lectures/${lecture._id}/materials/${mat._id}/file`)
      .set('Authorization', `Bearer ${student.body.token}`);
    expect(dl.status).toBe(200);

    const forbiddenDel = await request(app)
      .delete(`/api/lectures/${lecture._id}/materials/${mat._id}`)
      .set('Authorization', `Bearer ${student.body.token}`);
    expect(forbiddenDel.status).toBe(403);

    const del = await request(app)
      .delete(`/api/lectures/${lecture._id}/materials/${mat._id}`)
      .set('Authorization', `Bearer ${faculty.body.token}`);
    expect(del.status).toBe(200);
    expect(del.body.deleted).toBe(true);
  });

  it('proxies Cloudinary material downloads, converts upstream 401 to 502, and blocks untrusted hosts', async () => {
    const faculty = await request(app).post('/api/auth/register').send({
      name: 'Cloud Mat Fac',
      email: 'cmat-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const lec = (await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'Cloud Mat', subject: 'DS' })).body.lecture;

    const denied = await LectureMaterial.create({
      lectureId: lec._id,
      uploaderId: faculty.body.user.id,
      filename: 'collective-lecture/materials/mad.pdf',
      originalName: 'Mad unit.pdf',
      mime: 'application/pdf',
      format: 'pdf',
      storageUrl: 'https://res.cloudinary.com/demo/raw/upload/v1/mad.pdf',
      extraction: { status: 'done', pages: [], wordCount: 0 },
    });

    const badHost = await LectureMaterial.create({
      lectureId: lec._id,
      uploaderId: faculty.body.user.id,
      filename: 'evil.pdf',
      originalName: 'evil.pdf',
      mime: 'application/pdf',
      format: 'pdf',
      storageUrl: 'http://127.0.0.1:9999/secret.pdf',
      extraction: { status: 'done', pages: [], wordCount: 0 },
    });

    vi.spyOn(global, 'fetch').mockResolvedValueOnce({
      ok: false,
      status: 401,
      headers: { get: () => null },
    });
    const errRes = await request(app)
      .get(`/api/lectures/${lec._id}/materials/${denied._id}/file`)
      .set('Authorization', `Bearer ${faculty.body.token}`);
    expect(errRes.status).toBe(502);
    expect(errRes.body.message).toContain('Cloudinary');

    const pdfBytes = Buffer.from('%PDF-1.4\n%test\n');
    vi.spyOn(global, 'fetch').mockResolvedValueOnce({
      ok: true,
      status: 200,
      headers: { get: (k) => (k === 'content-type' ? 'application/pdf' : String(pdfBytes.length)) },
      arrayBuffer: async () => pdfBytes,
      body: null,
    });
    const okRes = await request(app)
      .get(`/api/lectures/${lec._id}/materials/${denied._id}/file`)
      .set('Authorization', `Bearer ${faculty.body.token}`);
    expect(okRes.status).toBe(200);
    expect(okRes.headers['x-content-type-options']).toBe('nosniff');
    expect(okRes.headers['content-disposition']).toContain('Mad unit.pdf');

    const ssrfRes = await request(app)
      .get(`/api/lectures/${lec._id}/materials/${badHost._id}/file`)
      .set('Authorization', `Bearer ${faculty.body.token}`);
    expect(ssrfRes.status).toBe(502);
  });
});
