import { describe, it, expect, vi, afterEach } from 'vitest';
import { createRequire } from 'module';
import request from 'supertest';
import app from '../src/app.js';

const require = createRequire(import.meta.url);
const doclingService = require('../src/services/doclingService');
const { formatCloudEvidenceLines } = require('../src/services/cloudLlmService');
const { formatEvidenceForPrompt } = require('../src/services/answerService');

const TINY_PNG = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+ip1sAAAAASUVORK5CYII=',
  'base64'
);

async function setupActiveLecture() {
  const faculty = await request(app).post('/api/auth/register').send({
    name: 'Tag Faculty',
    email: 'tag-fac@test.com',
    password: 'password123',
    role: 'FACULTY',
  });
  const student = await request(app).post('/api/auth/register').send({
    name: 'Tag Student',
    email: 'tag-stu@test.com',
    password: 'password123',
    role: 'STUDENT',
  });
  const lecRes = await request(app)
    .post('/api/lectures')
    .set('Authorization', `Bearer ${faculty.body.token}`)
    .send({ title: 'OS Memory', subject: 'OS' });
  const lecture = lecRes.body.lecture;
  await request(app)
    .post(`/api/lectures/${lecture._id}/start`)
    .set('Authorization', `Bearer ${faculty.body.token}`);
  await request(app)
    .post('/api/lectures/join')
    .set('Authorization', `Bearer ${student.body.token}`)
    .send({ code: lecture.sessionCode });
  return { faculty: faculty.body, student: student.body, lecture };
}

describe('image tag preservation, Docling OCR cleanup, and tag-aware RAG', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    process.env.DOCLING_ENABLED = 'false';
    process.env.DOCLING_API_URL = '';
    process.env.AI_ENABLED = 'false';
    doclingService.invalidateDoclingUrlCache();
  });

  it('strips <!-- image --> comments and excessive blank lines in doclingService', async () => {
    expect(
      doclingService.cleanDoclingText('<!-- image -->\n\nHeading\n\n\n\n<!-- image -->\nBody line  \n\n\nEnd')
    ).toBe('Heading\n\nBody line\n\nEnd');

    process.env.DOCLING_ENABLED = 'true';
    process.env.DOCLING_API_URL = 'https://clean-tunnel.trycloudflare.com';
    vi.spyOn(global, 'fetch').mockResolvedValueOnce({
      ok: true,
      json: async () => ({
        markdown: '<!-- image -->\n\nPaging Formula\n\n\n\nTLB hit ratio',
        pages: [{ index: 1, text: '<!-- image -->\n\nPaging Formula\n\n\n\nTLB hit ratio' }],
        tables_count: 0,
      }),
    });

    const out = await doclingService.extractWithDocling(TINY_PNG, 'note.png', 'image/png');
    expect(out.ok).toBe(true);
    expect(out.fullText).toBe('Paging Formula\n\nTLB hit ratio');
    expect(out.pages[0].text).toBe('Paging Formula\n\nTLB hit ratio');
    expect(out.fullText).not.toContain('<!-- image -->');
  });

  it('preserves explicit tags and captions on image uploads and supports tag-aware AI queries', async () => {
    const tesseract = require('tesseract.js');
    vi.spyOn(tesseract, 'recognize')
      .mockResolvedValueOnce({ data: { text: 'TLB hit ratio formula', confidence: 92 } })
      .mockResolvedValueOnce({ data: { text: 'Page table walk step 2', confidence: 90 } })
      .mockResolvedValueOnce({ data: { text: 'Memory layout diagram', confidence: 88 } });

    const { student, lecture } = await setupActiveLecture();

    const importantUpload = await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${student.token}`)
      .field('lectureId', lecture._id)
      .field('type', 'IMPORTANT')
      .field('text', 'Formula for exam')
      .field('elapsedSec', '255')
      .attach('image', TINY_PNG, { filename: 'formula.png', contentType: 'image/png' });
    expect(importantUpload.status).toBe(201);
    expect(importantUpload.body.observation.type).toBe('IMPORTANT');
    expect(importantUpload.body.observation.effectiveType).toBe('IMPORTANT');
    expect(importantUpload.body.observation.text).toBe('Formula for exam');
    expect(importantUpload.body.observation.image.url).toBeTruthy();

    const questionUpload = await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${student.token}`)
      .field('lectureId', lecture._id)
      .field('tag', 'question')
      .field('text', 'Check step 2')
      .field('elapsedSec', '310')
      .attach('image', TINY_PNG, { filename: 'doubt.png', contentType: 'image/png' });
    expect(questionUpload.status).toBe(201);
    expect(questionUpload.body.observation.type).toBe('QUESTION');
    expect(questionUpload.body.observation.effectiveType).toBe('QUESTION');

    const untaggedUpload = await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${student.token}`)
      .field('lectureId', lecture._id)
      .field('elapsedSec', '360')
      .attach('image', TINY_PNG, { filename: 'plain.png', contentType: 'image/png' });
    expect(untaggedUpload.status).toBe(201);
    expect(untaggedUpload.body.observation.effectiveType).toBe('IMAGE');

    const listRes = await request(app)
      .get(`/api/observations/lectures/${lecture._id}`)
      .set('Authorization', `Bearer ${student.token}`);
    expect(listRes.status).toBe(200);
    const obsList = listRes.body.observations;
    expect(obsList.find((o) => o.text === 'Formula for exam').effectiveType).toBe('IMPORTANT');
    expect(obsList.find((o) => o.text === 'Check step 2').effectiveType).toBe('QUESTION');
    expect(obsList.find((o) => !o.text).effectiveType).toBe('IMAGE');

    // Prompt formatting includes effectiveType, timestamp, and PHOTO indicator
    const sampleEv = { observations: [{ observation: importantUpload.body.observation, score: 1 }], materials: [] };
    expect(formatCloudEvidenceLines(sampleEv)).toContain('[OBSERVATION:IMPORTANT @ 04:15 PHOTO]');
    expect(formatEvidenceForPrompt(sampleEv)).toContain('[OBSERVATION:IMPORTANT @ 04:15 PHOTO]');

    // Tag-aware AI query finds the IMPORTANT photo even without exact OCR keyword overlap
    process.env.AI_ENABLED = 'true';
    process.env.LLM_ENABLED = 'false';
    const aiRes = await request(app)
      .post('/api/ai/query')
      .set('Authorization', `Bearer ${student.token}`)
      .send({ lectureId: lecture._id, question: 'What did students mark as important?' });
    expect(aiRes.status).toBe(200);
    expect(aiRes.body.evidence.observations.length).toBeGreaterThanOrEqual(1);
    expect(aiRes.body.evidence.observations[0].effectiveType).toBe('IMPORTANT');
    expect(aiRes.body.answer.toLowerCase()).toContain('important');
  });
});
