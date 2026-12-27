import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import request from 'supertest';
import mongoose from 'mongoose';
import app from '../src/app.js';
import Observation from '../src/models/observation.model.js';
import LectureMaterial from '../src/models/lectureMaterial.model.js';
import { markDuplicates } from '../src/services/duplicateService.js';
import { syncObservationClusters, buildClusterLabel } from '../src/services/clusterService.js';
import { persistInsights } from '../src/services/insightService.js';
import { buildTimeline } from '../src/services/timelineService.js';
import { retrieveEvidence, generateAnswer } from '../src/services/answerService.js';

async function register(role, suffix) {
  const res = await request(app).post('/api/auth/register').send({
    name: `${role} ${suffix}`,
    email: `${suffix}@test.com`,
    password: 'password123',
    role,
  });
  expect(res.status).toBe(201);
  return res.body;
}

async function createActiveLecture(faculty) {
  const res = await request(app)
    .post('/api/lectures')
    .set('Authorization', `Bearer ${faculty.token}`)
    .send({ title: 'Intelligence Test', subject: 'DBMS', topic: 'Indexing' });
  const lecture = res.body.lecture;
  await request(app)
    .post(`/api/lectures/${lecture._id}/start`)
    .set('Authorization', `Bearer ${faculty.token}`);
  return lecture;
}

describe('intelligence pipeline (duplicates, clustering, insights, timeline, RAG)', () => {
  beforeEach(() => {
    delete process.env.LLM_PROVIDER;
    delete process.env.GROQ_API_KEY;
    delete process.env.GROQ_BASE_URL;
    delete process.env.CLOUD_LLM_API_KEY;
    delete process.env.CLOUD_LLM_BASE_URL;
  });

  afterEach(() => {
    delete process.env.LLM_PROVIDER;
    delete process.env.GROQ_API_KEY;
    delete process.env.GROQ_BASE_URL;
    delete process.env.CLOUD_LLM_API_KEY;
    delete process.env.CLOUD_LLM_BASE_URL;
  });

  it('prevents false duplicate flags on empty image observations and avoids redundant saves', async () => {
    const lectureId = new mongoose.Types.ObjectId();
    const studentId = new mongoose.Types.ObjectId();

    const obs1 = await Observation.create({
      lectureId, studentId, type: 'IMAGE', text: '', ocrText: '', elapsedSec: 10,
    });
    const obs2 = await Observation.create({
      lectureId, studentId, type: 'IMAGE', text: '', ocrText: '', elapsedSec: 20,
    });

    const emptyRes = await markDuplicates([obs1, obs2]);
    expect(emptyRes.changed).toHaveLength(0);
    expect(obs2.isDuplicate).toBe(false);

    const t1 = await Observation.create({
      lectureId, studentId, type: 'QUESTION', text: 'What is BCNF?', elapsedSec: 30,
    });
    const t2 = await Observation.create({
      lectureId, studentId, type: 'QUESTION', text: 'What is BCNF?', elapsedSec: 35,
    });

    const firstPass = await markDuplicates([t1, t2]);
    expect(firstPass.changed).toHaveLength(1);
    expect(t2.isDuplicate).toBe(true);

    const secondPass = await markDuplicates([t1, t2]);
    expect(secondPass.changed).toHaveLength(0);
  });

  it('excludes duplicates from clusters and prevents single-student insight spam', async () => {
    const faculty = await register('FACULTY', 'spam-fac');
    const student = await register('STUDENT', 'spam-stu');
    const lecture = await createActiveLecture(faculty);

    await request(app)
      .post('/api/lectures/join')
      .set('Authorization', `Bearer ${student.token}`)
      .send({ code: lecture.sessionCode });

    for (let i = 0; i < 6; i += 1) {
      await Observation.create({
        lectureId: lecture._id,
        studentId: student.user.id,
        type: 'CONFUSION',
        text: 'I am confused about BCNF',
        elapsedSec: i * 10,
        isDuplicate: i > 0,
      });
    }

    const clusters = await syncObservationClusters(lecture._id);
    expect(clusters).toHaveLength(1);
    expect(clusters[0].memberIds).toHaveLength(1);
    expect(clusters[0].participantCount).toBe(1);

    const insights = await persistInsights(lecture._id);
    expect(insights).toHaveLength(0);
  });

  it('generates HIGH_ACTIVITY and TOPIC_BURST insights from distinct students', async () => {
    const faculty = await register('FACULTY', 'burst-fac');
    const lecture = await createActiveLecture(faculty);
    const students = [];
    for (let i = 0; i < 3; i += 1) {
      const s = await register('STUDENT', `burst-s${i}`);
      students.push(s);
      await request(app)
        .post('/api/lectures/join')
        .set('Authorization', `Bearer ${s.token}`)
        .send({ code: lecture.sessionCode });
    }

    for (let i = 0; i < 6; i += 1) {
      await Observation.create({
        lectureId: lecture._id,
        studentId: students[i % 3].user.id,
        type: 'IMPORTANT',
        text: 'B-tree leaf node splitting algorithm',
        elapsedSec: 100 + i * 15,
      });
    }

    await syncObservationClusters(lecture._id);
    const insights = await persistInsights(lecture._id);
    const types = insights.map((ins) => ins.type);
    expect(types).toContain('TOPIC_BURST');
    expect(types).toContain('HIGH_ACTIVITY');
  });

  it('uses OCR text for image-only cluster labels', () => {
    expect(buildClusterLabel({ type: 'IMAGE', text: '', ocrText: '  Primary Key vs Foreign Key  ' })).toBe('Primary Key vs Foreign Key');
    expect(buildClusterLabel({ type: 'IMAGE', text: '', ocrText: '' })).toBe('IMAGE');
  });

  it('builds bucketed timeline excluding duplicates and exposes timeline & analytics endpoints', async () => {
    const rows = [
      { elapsedSec: 10, studentId: 's1', type: 'NOTE', classification: { type: 'CONFUSION' }, isDuplicate: false },
      { elapsedSec: 25, studentId: 's2', type: 'QUESTION', isDuplicate: false },
      { elapsedSec: 40, studentId: 's1', type: 'NOTE', isDuplicate: true },
      { elapsedSec: 125, studentId: 's3', type: 'IMPORTANT', isDuplicate: false },
    ];
    const timeline = buildTimeline(rows, { bucketSec: 60 });
    expect(timeline).toHaveLength(2);
    expect(timeline[0].count).toBe(2);
    expect(timeline[0].uniqueStudents).toBe(2);
    expect(timeline[0].types.CONFUSION).toBe(1);

    const faculty = await register('FACULTY', 'tl-fac');
    const student = await register('STUDENT', 'tl-stu');
    const lecture = await createActiveLecture(faculty);
    await request(app)
      .post('/api/lectures/join')
      .set('Authorization', `Bearer ${student.token}`)
      .send({ code: lecture.sessionCode });
    await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${student.token}`)
      .send({ lectureId: lecture._id, type: 'NOTE', text: 'Indexes speed up lookups', elapsedSec: 65 });

    const tlRes = await request(app)
      .get(`/api/lectures/${lecture._id}/timeline?bucketSec=60`)
      .set('Authorization', `Bearer ${faculty.token}`);
    expect(tlRes.status).toBe(200);
    expect(tlRes.body.timeline).toHaveLength(1);
    expect(tlRes.body.timeline[0].uniqueStudents).toBe(1);

    const anRes = await request(app)
      .get(`/api/lectures/${lecture._id}/analytics`)
      .set('Authorization', `Bearer ${faculty.token}`);
    expect(anRes.status).toBe(200);
    expect(anRes.body.counts.totalObservations).toBe(1);
    expect(anRes.body.topClusters).toHaveLength(1);
  });

  it('retrieves across >12 observations and includes extracted LectureMaterial chunks', async () => {
    const faculty = await register('FACULTY', 'rag-fac');
    const lecture = await createActiveLecture(faculty);

    await Observation.create({
      lectureId: lecture._id,
      studentId: faculty.user.id,
      type: 'IMPORTANT',
      text: 'Zeta concurrency theorem governs serializability.',
      elapsedSec: 5,
    });
    for (let i = 1; i <= 15; i += 1) {
      await Observation.create({
        lectureId: lecture._id,
        studentId: faculty.user.id,
        type: 'NOTE',
        text: `Unrelated filler observation number ${i}`,
        elapsedSec: 100 + i,
      });
    }
    await LectureMaterial.create({
      lectureId: lecture._id,
      uploaderId: faculty.user.id,
      filename: 'slides.pdf',
      originalName: 'slides.pdf',
      format: 'pdf',
      extraction: {
        status: 'done',
        pages: [{ index: 3, text: 'Zeta concurrency theorem proves conflict serializability using precedence graphs.' }],
        fullText: 'Zeta concurrency theorem proves conflict serializability using precedence graphs.',
        wordCount: 10,
      },
    });

    const evidence = await retrieveEvidence(lecture._id, 'Explain zeta concurrency theorem');
    expect(evidence.observationCount).toBe(16);
    expect(evidence.observations.some((x) => x.observation.text.includes('Zeta concurrency'))).toBe(true);
    expect(evidence.materials).toHaveLength(1);
    expect(evidence.materials[0].pageIndex).toBe(3);

    // Groq cloud LLM must NOT fire when enabled is false even if preferCloud & API key are set.
    process.env.LLM_PROVIDER = 'groq';
    process.env.GROQ_API_KEY = 'secret-test-key';
    const originalFetch = global.fetch;
    let fetchCalled = false;
    global.fetch = async () => {
      fetchCalled = true;
      throw new Error('should not be called');
    };
    try {
      const answer = await generateAnswer('Explain zeta concurrency', evidence, {
        enabled: false,
        preferCloud: true,
      });
      expect(fetchCalled).toBe(false);
      expect(answer.provider).toBe('evidence-fallback');
      expect(answer.answer).toContain('[MATERIAL:slides.pdf p.3]');
    } finally {
      global.fetch = originalFetch;
    }
  });
});
