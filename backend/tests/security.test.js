import { describe, it, expect } from 'vitest';
import request from 'supertest';
import app from '../src/app.js';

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

describe('security, auth, RBAC, lifecycle, and validation', () => {
  it('removes /api/auth/google and supports email/password register, login, and me', async () => {
    const googleRes = await request(app).post('/api/auth/google').send({
      idToken: 'fake-token',
      email: 'victim@test.com',
    });
    expect(googleRes.status).toBe(404);

    const registered = await register('STUDENT', 'email-only');
    expect(registered.user.email).toBe('email-only@test.com');
    expect(registered.user.role).toBe('STUDENT');

    const badPass = await request(app).post('/api/auth/login').send({
      email: 'email-only@test.com',
      password: 'wrong-password',
    });
    expect(badPass.status).toBe(401);

    const login = await request(app).post('/api/auth/login').send({
      email: 'email-only@test.com',
      password: 'password123',
    });
    expect(login.status).toBe(200);
    expect(login.body.token).toBeTruthy();

    const me = await request(app)
      .get('/api/auth/me')
      .set('Authorization', `Bearer ${login.body.token}`);
    expect(me.status).toBe(200);
    expect(me.body.email).toBe('email-only@test.com');
  });

  it('returns /health/ready ok when DB is connected and 400 on invalid ObjectIds', async () => {
    const ready = await request(app).get('/health/ready');
    expect(ready.status).toBe(200);
    expect(ready.body.ok).toBe(true);
    expect(ready.body.dbState).toBe(1);

    const fac = await register('FACULTY', 'oid-fac');
    const bad = await request(app)
      .get('/api/lectures/not-a-valid-id')
      .set('Authorization', `Bearer ${fac.token}`);
    expect(bad.status).toBe(400);
  });

  it('enforces RBAC, prevents IDOR on learning gaps/lectures/participants, and hides draft lectures from students', async () => {
    const facA = await register('FACULTY', 'fac-a');
    const facB = await register('FACULTY', 'fac-b');
    const stuA = await register('STUDENT', 'stu-a');
    const stuB = await register('STUDENT', 'stu-b');

    const draft = await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${facA.token}`)
      .send({ title: 'Secret Draft', allowImages: false, allowText: true });
    expect(draft.status).toBe(201);
    expect(draft.body.lecture.options.allowImages).toBe(false);
    const lecture = draft.body.lecture;

    // Student cannot see faculty's DRAFT lecture in list or direct get.
    const stuList = await request(app)
      .get('/api/lectures')
      .set('Authorization', `Bearer ${stuA.token}`);
    expect(stuList.body.lectures).toHaveLength(0);

    const stuGetDraft = await request(app)
      .get(`/api/lectures/${lecture._id}`)
      .set('Authorization', `Bearer ${stuA.token}`);
    expect(stuGetDraft.status).toBe(403);

    // Other faculty cannot modify or start facA's lecture.
    const facBStart = await request(app)
      .post(`/api/lectures/${lecture._id}/start`)
      .set('Authorization', `Bearer ${facB.token}`);
    expect(facBStart.status).toBe(403);

    // Start and join with stuA and stuB.
    await request(app)
      .post(`/api/lectures/${lecture._id}/start`)
      .set('Authorization', `Bearer ${facA.token}`);
    await request(app)
      .post('/api/lectures/join')
      .set('Authorization', `Bearer ${stuA.token}`)
      .send({ code: lecture.sessionCode });

    // Rejoin must NOT increment studentCount.
    const rejoin = await request(app)
      .post('/api/lectures/join')
      .set('Authorization', `Bearer ${stuA.token}`)
      .send({ code: lecture.sessionCode });
    expect(rejoin.status).toBe(200);
    expect(rejoin.body.rejoined).toBe(true);
    expect(rejoin.body.lecture.studentCount).toBe(1);

    await request(app)
      .post('/api/lectures/join')
      .set('Authorization', `Bearer ${stuB.token}`)
      .send({ code: lecture.sessionCode });

    // Students do NOT see other students' emails; owner faculty DOES.
    const stuParts = await request(app)
      .get(`/api/lectures/${lecture._id}/participants`)
      .set('Authorization', `Bearer ${stuA.token}`);
    expect(stuParts.status).toBe(200);
    expect(stuParts.body.participants[0].studentId.email).toBeUndefined();

    const facParts = await request(app)
      .get(`/api/lectures/${lecture._id}/participants`)
      .set('Authorization', `Bearer ${facA.token}`);
    expect(facParts.status).toBe(200);
    expect(facParts.body.participants[0].studentId.email).toBeDefined();

    // Enforce allowImages: false.
    const imgDenied = await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${stuA.token}`)
      .send({ lectureId: lecture._id, type: 'IMAGE', text: '', elapsedSec: 10 });
    expect(imgDenied.status).toBe(403);

    // Enforce idempotencyKey replay cleanly.
    const first = await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${stuA.token}`)
      .send({ lectureId: lecture._id, type: 'NOTE', text: 'First note', elapsedSec: 10, idempotencyKey: 'idem-1' });
    expect(first.status).toBe(201);
    const replay = await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${stuA.token}`)
      .send({ lectureId: lecture._id, type: 'NOTE', text: 'First note', elapsedSec: 10, idempotencyKey: 'idem-1' });
    expect(replay.status).toBe(200);
    expect(replay.body.duplicate).toBe(true);

    // IDOR check on learning-gaps.
    const idor = await request(app)
      .get(`/api/students/${stuA.user.id}/learning-gaps?lectureId=${lecture._id}`)
      .set('Authorization', `Bearer ${stuB.token}`);
    expect(idor.status).toBe(403);

    const ownerView = await request(app)
      .get(`/api/students/${stuA.user.id}/learning-gaps?lectureId=${lecture._id}`)
      .set('Authorization', `Bearer ${facA.token}`);
    expect(ownerView.status).toBe(200);

    const otherFacView = await request(app)
      .get(`/api/students/${stuA.user.id}/learning-gaps?lectureId=${lecture._id}`)
      .set('Authorization', `Bearer ${facB.token}`);
    expect(otherFacView.status).toBe(403);

    // Enforce allowText: false after PATCH update.
    const patched = await request(app)
      .patch(`/api/lectures/${lecture._id}`)
      .set('Authorization', `Bearer ${facA.token}`)
      .send({ options: { allowText: false } });
    expect(patched.status).toBe(200);

    const textDenied = await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${stuA.token}`)
      .send({ lectureId: lecture._id, type: 'NOTE', text: 'Blocked text', elapsedSec: 20 });
    expect(textDenied.status).toBe(403);

    // Canonical note synthesis routes work.
    const synth = await request(app)
      .post(`/api/lectures/${lecture._id}/notes/synthesize`)
      .set('Authorization', `Bearer ${facA.token}`)
      .send({});
    expect(synth.status).toBe(201);

    const notes = await request(app)
      .get(`/api/lectures/${lecture._id}/notes`)
      .set('Authorization', `Bearer ${stuA.token}`);
    expect(notes.status).toBe(200);
    expect(notes.body.notes).toHaveLength(1);

    // End & archive lifecycle, plus delete DRAFT.
    await request(app)
      .post(`/api/lectures/${lecture._id}/end`)
      .set('Authorization', `Bearer ${facA.token}`);
    const archived = await request(app)
      .post(`/api/lectures/${lecture._id}/archive`)
      .set('Authorization', `Bearer ${facA.token}`);
    expect(archived.status).toBe(200);
    expect(archived.body.lecture.status).toBe('ARCHIVED');

    const draft2 = await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${facA.token}`)
      .send({ title: 'Temp Draft' });
    const deleted = await request(app)
      .delete(`/api/lectures/${draft2.body.lecture._id}`)
      .set('Authorization', `Bearer ${facA.token}`);
    expect(deleted.status).toBe(200);
    expect(deleted.body.deleted).toBe(true);
  });
});
