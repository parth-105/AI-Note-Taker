const { Server } = require('socket.io');
const jwt = require('jsonwebtoken');
const config = require('../config');
const Lecture = require('../models/lecture.model');
const Participant = require('../models/participant.model');
const Observation = require('../models/observation.model');
const { isValidObjectId } = require('../utils/objectId');
const { effectiveObsType } = require('../utils/observationType');

let io = null;
const onlineRoomUsers = new Map();

function addOnlineUser(lectureId, userId, socketId) {
  const roomKey = String(lectureId);
  if (!onlineRoomUsers.has(roomKey)) onlineRoomUsers.set(roomKey, new Map());
  const users = onlineRoomUsers.get(roomKey);
  if (!users.has(String(userId))) users.set(String(userId), new Set());
  users.get(String(userId)).add(socketId);
}

function removeOnlineUser(lectureId, userId, socketId) {
  const roomKey = String(lectureId);
  const users = onlineRoomUsers.get(roomKey);
  if (!users) return;
  const sockets = users.get(String(userId));
  if (sockets) {
    sockets.delete(socketId);
    if (!sockets.size) users.delete(String(userId));
  }
  if (!users.size) onlineRoomUsers.delete(roomKey);
}

function getOnlineStudentCount(lectureId) {
  const users = onlineRoomUsers.get(String(lectureId));
  return users ? users.size : 0;
}

async function computeFacultyCounts(lectureId) {
  const [totalParticipants, observations] = await Promise.all([
    Participant.countDocuments({ lectureId }),
    Observation.find({ lectureId, isDuplicate: { $ne: true } }).select('type classification'),
  ]);

  const byType = {};
  for (const obs of observations) {
    const type = effectiveObsType(obs);
    byType[type] = (byType[type] || 0) + 1;
  }

  return {
    lectureId: String(lectureId),
    onlineStudents: getOnlineStudentCount(lectureId),
    totalParticipants,
    totalObservations: observations.length,
    byType,
  };
}

function debouncedEmit(room, event, payload, ms = 800, key = event) {
  if (!io) return;
  const map = (debouncedEmit._map ||= new Map());
  const k = `${room}:${key}`;
  if (map.has(k)) clearTimeout(map.get(k));
  map.set(
    k,
    setTimeout(async () => {
      map.delete(k);
      if (!io) return;
      const data = typeof payload === 'function' ? await payload() : payload;
      io.to(room).emit(event, data);
    }, ms)
  );
}

function scheduleFacultyCounts(lectureId, ms = 400) {
  if (!io || !isValidObjectId(String(lectureId || ''))) return;
  debouncedEmit(
    `room:${lectureId}`,
    'faculty:counts',
    () => computeFacultyCounts(lectureId),
    ms,
    'faculty:counts'
  );
}

function initSockets(server) {
  io = new Server(server, {
    cors: { origin: config.corsOrigin },
    pingInterval: 25000,
    pingTimeout: 20000,
  });

  io.use((socket, next) => {
    const token = socket.handshake.auth?.token;
    if (!token) return next(new Error('Authentication required'));
    try {
      socket.user = jwt.verify(token, config.jwtSecret);
      return next();
    } catch {
      return next(new Error('Invalid token'));
    }
  });

  io.on('connection', (socket) => {
    socket.joinedLectures = new Set();
    console.log(`[socket] connected ${socket.id} user=${socket.user.sub}`);

    socket.on('lecture:join', async (payload, cb) => {
      const lectureId = String(payload?.lectureId || '');
      try {
        if (!isValidObjectId(lectureId)) {
          return cb?.({ ok: false, message: 'Invalid lectureId' });
        }

        const lecture = await Lecture.findById(lectureId);
        if (!lecture) {
          return cb?.({ ok: false, message: 'Lecture not found' });
        }

        const isFaculty = socket.user.role === 'FACULTY';
        if (isFaculty) {
          if (lecture.facultyId.toString() !== socket.user.sub) {
            return cb?.({ ok: false, message: 'Forbidden: not the lecture owner' });
          }
          await socket.join(`room:${lectureId}`);
          socket.joinedLectures.add(lectureId);
          socket.lectureId = lectureId;
          scheduleFacultyCounts(lectureId, 100);
          return cb?.({ ok: true, role: 'FACULTY' });
        }

        const existingParticipant = await Participant.findOne({
          lectureId: lecture._id,
          studentId: socket.user.sub,
        });
        if (lecture.status !== 'ACTIVE' && !existingParticipant) {
          return cb?.({ ok: false, message: 'Lecture is not active' });
        }

        if (existingParticipant) {
          existingParticipant.lastActiveAt = new Date();
          await existingParticipant.save();
        } else {
          await Participant.create({
            lectureId: lecture._id,
            studentId: socket.user.sub,
            joinedAt: new Date(),
            lastActiveAt: new Date(),
          });
          await Lecture.updateOne({ _id: lecture._id }, { $inc: { studentCount: 1 } });
        }

        await socket.join(`room:${lectureId}`);
        socket.joinedLectures.add(lectureId);
        socket.lectureId = lectureId;
        addOnlineUser(lectureId, socket.user.sub, socket.id);

        io.to(`room:${lectureId}`).emit('student:joined', {
          lectureId,
          studentId: socket.user.sub,
        });
        scheduleFacultyCounts(lectureId, 150);
        return cb?.({ ok: true, role: 'STUDENT' });
      } catch (err) {
        return cb?.({ ok: false, message: err.message });
      }
    });

    socket.on('lecture:leave', (payload) => {
      const targetId = payload?.lectureId ? String(payload.lectureId) : socket.lectureId;
      if (!targetId) return;
      socket.leave(`room:${targetId}`);
      socket.joinedLectures.delete(targetId);
      if (socket.user.role === 'STUDENT') {
        removeOnlineUser(targetId, socket.user.sub, socket.id);
      }
      scheduleFacultyCounts(targetId, 150);
    });

    socket.on('participant:ping', async (payload) => {
      const lectureId = String(payload?.lectureId || socket.lectureId || '');
      if (!isValidObjectId(lectureId) || socket.user.role !== 'STUDENT') return;
      try {
        await Participant.updateOne(
          { lectureId, studentId: socket.user.sub },
          { $set: { lastActiveAt: new Date() } }
        );
      } catch (err) {
        console.warn('[socket] participant:ping failed:', err.message);
      }
    });

    socket.on('disconnect', () => {
      for (const lectureId of socket.joinedLectures) {
        if (socket.user.role === 'STUDENT') {
          removeOnlineUser(lectureId, socket.user.sub, socket.id);
          scheduleFacultyCounts(lectureId, 150);
        }
      }
      console.log(`[socket] disconnected ${socket.id}`);
    });
  });

  return io;
}

function getIo() {
  if (!io) return { to: () => ({ emit: () => {} }), emit: () => {} };
  return io;
}

function closeSockets() {
  if (debouncedEmit._map) {
    for (const timer of debouncedEmit._map.values()) clearTimeout(timer);
    debouncedEmit._map.clear();
  }
  onlineRoomUsers.clear();
  if (!io) return Promise.resolve();
  const current = io;
  io = null;
  return new Promise((resolve) => current.close(() => resolve()));
}

module.exports = {
  initSockets,
  closeSockets,
  getIo,
  debouncedEmit,
  scheduleFacultyCounts,
  computeFacultyCounts,
  getOnlineStudentCount,
};
