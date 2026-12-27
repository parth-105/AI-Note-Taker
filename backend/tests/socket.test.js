import http from 'http';
import { createRequire } from 'module';
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import request from 'supertest';
import { io as ioClient } from 'socket.io-client';

const require = createRequire(import.meta.url);
const app = require('../src/app.js');
const Participant = require('../src/models/participant.model.js');
const { initSockets, closeSockets } = require('../src/services/socketService.js');

function waitForEvent(socket, event, timeoutMs = 4000) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`Timed out waiting for ${event}`)), timeoutMs);
    socket.once(event, (payload) => {
      clearTimeout(timer);
      resolve(payload);
    });
  });
}

function connectSocket(port, token) {
  return new Promise((resolve, reject) => {
    const socket = ioClient(`http://127.0.0.1:${port}`, {
      auth: token ? { token } : undefined,
      transports: ['websocket'],
      reconnection: false,
    });
    const timer = setTimeout(() => {
      socket.disconnect();
      reject(new Error('Socket connect timeout'));
    }, 4000);
    socket.once('connect', () => {
      clearTimeout(timer);
      resolve(socket);
    });
    socket.once('connect_error', (err) => {
      clearTimeout(timer);
      reject(err);
    });
  });
}

function emitJoin(socket, lectureId) {
  return new Promise((resolve) => {
    socket.emit('lecture:join', { lectureId }, (ack) => resolve(ack));
  });
}

describe('Socket.IO real-time integration', () => {
  let server;
  let port;
  const openSockets = [];

  beforeEach(async () => {
    server = http.createServer(app);
    initSockets(server);
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    port = server.address().port;
  });

  afterEach(async () => {
    while (openSockets.length) {
      openSockets.pop().disconnect();
    }
    await closeSockets();
    await new Promise((resolve) => server.close(() => resolve()));
  });

  it('rejects unauthenticated sockets, keeps faculty out of Participant, and broadcasts live updates', async () => {
    await expect(connectSocket(port, null)).rejects.toThrow(/Authentication required/);

    const fac = await request(app).post('/api/auth/register').send({
      name: 'Socket Fac',
      email: 'sock-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const stu = await request(app).post('/api/auth/register').send({
      name: 'Socket Stu',
      email: 'sock-stu@test.com',
      password: 'password123',
      role: 'STUDENT',
    });

    const created = await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${fac.body.token}`)
      .send({ title: 'Socket Room Lecture' });
    const lecture = created.body.lecture;
    await request(app)
      .post(`/api/lectures/${lecture._id}/start`)
      .set('Authorization', `Bearer ${fac.body.token}`);

    const facSocket = await connectSocket(port, fac.body.token);
    openSockets.push(facSocket);
    const facInitialCounts = waitForEvent(facSocket, 'faculty:counts');
    const facAck = await emitJoin(facSocket, String(lecture._id));
    expect(facAck).toEqual({ ok: true, role: 'FACULTY' });
    await facInitialCounts;
    expect(await Participant.countDocuments({ lectureId: lecture._id })).toBe(0);

    const stuSocket = await connectSocket(port, stu.body.token);
    openSockets.push(stuSocket);

    const stuCountsPromise = waitForEvent(facSocket, 'faculty:counts');
    const joinedPromise = waitForEvent(facSocket, 'student:joined');
    const stuAck = await emitJoin(stuSocket, String(lecture._id));
    expect(stuAck).toEqual({ ok: true, role: 'STUDENT' });

    const [joined, joinCounts] = await Promise.all([joinedPromise, stuCountsPromise]);
    expect(String(joined.studentId)).toBe(String(stu.body.user.id));
    expect(joinCounts.onlineStudents).toBe(1);
    expect(joinCounts.totalParticipants).toBe(1);

    const obsPromise = waitForEvent(facSocket, 'observation:new');
    const clusterPromise = waitForEvent(facSocket, 'cluster:updated');
    const obsCountsPromise = waitForEvent(facSocket, 'faculty:counts');
    const postObs = await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${stu.body.token}`)
      .send({
        lectureId: lecture._id,
        type: 'NOTE',
        text: 'I am confused by socket rooms',
        elapsedSec: 25,
      });
    expect(postObs.status).toBe(201);

    const [obsEvent, clusterEvent, obsCounts] = await Promise.all([
      obsPromise,
      clusterPromise,
      obsCountsPromise,
    ]);
    expect(obsEvent.observation.effectiveType).toBe('CONFUSION');
    expect(obsEvent.observation.clusterRef).toBeTruthy();
    expect(clusterEvent.clusters).toHaveLength(1);
    expect(obsCounts.totalObservations).toBe(1);
    expect(obsCounts.byType.CONFUSION).toBe(1);

    const leaveCountsPromise = waitForEvent(facSocket, 'faculty:counts');
    stuSocket.emit('lecture:leave', { lectureId: String(lecture._id) });
    const leaveCounts = await leaveCountsPromise;
    expect(leaveCounts.onlineStudents).toBe(0);
  });
});
