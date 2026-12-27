import { describe, it, expect, vi, afterEach } from 'vitest';
import { createRequire } from 'module';
import request from 'supertest';
import app from '../src/app.js';

const require = createRequire(import.meta.url);
const LectureMaterial = require('../src/models/lectureMaterial.model');
const { buildMaterialBatches, buildCollectiveNote } = require('../src/services/noteSynthesisService');
const { generateCloudAnswer } = require('../src/services/cloudLlmService');
const { retrieveEvidence } = require('../src/services/answerService');

function make21PageMaterial(facultyId, lectureId) {
  const pages = Array.from({ length: 21 }, (_, idx) => {
    const p = idx + 1;
    const extra = p === 21
      ? ' Final Page Concept: Quorum Consensus Protocol prevents split-brain updates across replicas.'
      : ` Distributed systems section ${p} covers replication, coordination, and fault tolerance mechanics.`;
    return {
      index: p,
      text: `## Topic ${p}\n\n${extra.repeat(6)}`,
    };
  });
  return {
    lectureId,
    uploaderId: facultyId,
    filename: 'ds_21.pdf',
    originalName: 'DS Unit 5.pdf',
    format: 'pdf',
    extraction: {
      status: 'done',
      pages,
      wordCount: 1800,
    },
  };
}

describe('Option C: Budgeted Map-Reduce synthesis, distinct cluster counts, and confusion intent', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    delete process.env.AI_ENABLED;
    delete process.env.LLM_ENABLED;
    delete process.env.LLM_PROVIDER;
    delete process.env.NOTE_SYNTHESIS_ENABLED;
    delete process.env.GROQ_API_KEY;
    delete process.env.GROQ_BASE_URL;
  });

  it('batches all 21 pages into <= 5 balanced batches without dropping page 21', () => {
    const fakeMat = make21PageMaterial('u1', 'l1');
    const { batches, totalPages } = buildMaterialBatches([fakeMat], { maxBatches: 5, targetChars: 3500 });
    expect(totalPages).toBe(21);
    expect(batches.length).toBeGreaterThanOrEqual(2);
    expect(batches.length).toBeLessThanOrEqual(5);
    const allCombined = batches.map((b) => b.text).join('\n');
    expect(allCombined).toContain('p.1]');
    expect(allCombined).toContain('p.21]');
    expect(allCombined).toContain('Quorum Consensus Protocol');
    expect(batches.reduce((sum, b) => sum + b.pageCount, 0)).toBe(21);
  });

  it('runs Map-Reduce across all 21 pages with 4096 master tokens and distinct student cluster counts', async () => {
    process.env.AI_ENABLED = 'true';
    process.env.LLM_ENABLED = 'false';
    process.env.LLM_PROVIDER = 'groq';
    process.env.NOTE_SYNTHESIS_ENABLED = 'true';
    process.env.GROQ_API_KEY = 'test-groq-key';
    process.env.GROQ_BASE_URL = 'https://mock.groq.invalid/openai/v1';

    const faculty = await request(app).post('/api/auth/register').send({
      name: 'MR Faculty',
      email: 'mr-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const lec = (await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'Distributed Systems', subject: 'DS', topic: 'unit 5' })).body.lecture;
    await request(app)
      .post(`/api/lectures/${lec._id}/start`)
      .set('Authorization', `Bearer ${faculty.body.token}`);

    // 4 distinct students mark File method as IMPORTANT
    for (let i = 1; i <= 4; i += 1) {
      const stu = await request(app).post('/api/auth/register').send({
        name: `Stu ${i}`,
        email: `mr-s${i}@test.com`,
        password: 'password123',
        role: 'STUDENT',
      });
      await request(app)
        .post('/api/lectures/join')
        .set('Authorization', `Bearer ${stu.body.token}`)
        .send({ code: lec.sessionCode });
      await request(app)
        .post('/api/observations')
        .set('Authorization', `Bearer ${stu.body.token}`)
        .send({ lectureId: lec._id, type: 'IMPORTANT', text: 'File method', elapsedSec: 200 + i * 10 });
    }

    await LectureMaterial.create(make21PageMaterial(faculty.body.user.id, lec._id));

    const calls = [];
    vi.spyOn(global, 'fetch').mockImplementation(async (url, init) => {
      const body = JSON.parse(init.body);
      calls.push(body);
      const isMaster = body.messages[0].content.includes('Master Collective Note:');
      return {
        ok: true,
        headers: { get: () => '5000' },
        json: async () => ({
          choices: [{
            message: {
              content: isMaster
                ? '### Lecture Overview\nCovers p.1 to p.21 including Quorum Consensus Protocol.\n### Highlighted by Classmates\nFile method: 4 distinct students.'
                : `- Summary for batch covering ${body.messages[0].content.slice(0, 60)}`,
            },
          }],
        }),
      };
    });

    const result = await buildCollectiveNote(lec._id);
    expect(calls.length).toBeGreaterThanOrEqual(3); // >= 2 map calls + 1 master reduce call
    const masterCall = calls[calls.length - 1];
    expect(masterCall.max_completion_tokens).toBe(4096);
    expect(masterCall.messages[0].content).toContain('4 distinct students');
    expect(calls.slice(0, -1).some((c) => c.messages[0].content.includes('Quorum Consensus Protocol'))).toBe(true);

    expect(result.note.generation.provider).toBe('groq');
    expect(result.note.generation.materialPagesCovered).toBe(21);
    expect(result.note.generation.materialPagesTotal).toBe(21);
    expect(result.note.generation.batchCount).toBe(calls.length - 1);
  });

  it('survives a single batch 429 error during Map stage and still finishes Master Reduce', async () => {
    process.env.AI_ENABLED = 'true';
    process.env.LLM_ENABLED = 'false';
    process.env.LLM_PROVIDER = 'groq';
    process.env.NOTE_SYNTHESIS_ENABLED = 'true';
    process.env.GROQ_API_KEY = 'test-groq-key';
    process.env.GROQ_BASE_URL = 'https://mock.groq.invalid/openai/v1';

    const faculty = await request(app).post('/api/auth/register').send({
      name: 'MR Retry Fac',
      email: 'mr-r-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const lec = (await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'DS Retry', subject: 'DS' })).body.lecture;
    await LectureMaterial.create(make21PageMaterial(faculty.body.user.id, lec._id));

    let callIdx = 0;
    vi.spyOn(global, 'fetch').mockImplementation(async (url, init) => {
      callIdx += 1;
      const body = JSON.parse(init.body);
      const isMaster = body.messages[0].content.includes('Master Collective Note:');
      if (!isMaster && callIdx === 2) {
        return { ok: false, status: 429, json: async () => ({ error: { message: 'rate limit' } }) };
      }
      return {
        ok: true,
        headers: { get: () => '4000' },
        json: async () => ({
          choices: [{ message: { content: isMaster ? '### Lecture Overview\nComplete fallback synthesis.' : '- Batch bullets' } }],
        }),
      };
    });

    const result = await buildCollectiveNote(lec._id);
    expect(result.note.generation.provider).toBe('groq');
    expect(result.note.summary).toContain('Complete fallback synthesis');
    expect(result.note.generation.materialPagesCovered).toBe(21);
  });

  it('includes anonymized cluster participantCount in Ask AI prompt and detects "do not understand"', async () => {
    process.env.GROQ_API_KEY = 'test-groq-key';
    process.env.GROQ_BASE_URL = 'https://mock.groq.invalid/openai/v1';

    const faculty = await request(app).post('/api/auth/register').send({
      name: 'Ask Fac',
      email: 'askc-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const stu = await request(app).post('/api/auth/register').send({
      name: 'Ask Stu',
      email: 'askc-stu@test.com',
      password: 'password123',
      role: 'STUDENT',
    });
    const lec = (await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'OS', subject: 'OS' })).body.lecture;
    await request(app).post(`/api/lectures/${lec._id}/start`).set('Authorization', `Bearer ${faculty.body.token}`);
    await request(app).post('/api/lectures/join').set('Authorization', `Bearer ${stu.body.token}`).send({ code: lec.sessionCode });
    await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${stu.body.token}`)
      .send({ lectureId: lec._id, type: 'CONFUSION', text: 'Thrashing page faults', elapsedSec: 120 });

    const ev = await retrieveEvidence(lec._id, 'I do not understand thrashing, was it flagged?');
    expect(ev.observations.length).toBeGreaterThanOrEqual(1);
    expect(ev.observations[0].observation.text).toBe('Thrashing page faults');

    let capturedPrompt = '';
    vi.spyOn(global, 'fetch').mockImplementationOnce(async (url, init) => {
      capturedPrompt = JSON.parse(init.body).messages[0].content;
      return {
        ok: true,
        headers: { get: () => '5000' },
        json: async () => ({ choices: [{ message: { content: '### Direct Answer\nYes.' } }] }),
      };
    });

    await generateCloudAnswer('Is File method important?', {
      observations: [],
      materials: [],
      clusters: [{ label: 'File method', category: 'IMPORTANT', participantCount: 4 }],
      insights: [],
    });
    expect(capturedPrompt).toContain('"File method" [IMPORTANT]: 4 distinct students');
  });
});
