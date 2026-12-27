const Lecture = require('../models/lecture.model');
const Participant = require('../models/participant.model');
const { ApiError } = require('../middleware/errorHandler');
const { assertObjectId } = require('./objectId');

async function ensureLectureAccess(lectureId, user, options = {}) {
  const { requireOwner = false } = options;
  assertObjectId(String(lectureId || ''), 'lectureId');

  const lecture = await Lecture.findById(lectureId);
  if (!lecture) {
    throw new ApiError(404, 'Lecture not found');
  }

  const isOwner = lecture.facultyId.toString() === String(user?.sub || '');
  if (isOwner) {
    return { lecture, isOwner: true, participant: null };
  }

  if (requireOwner) {
    throw new ApiError(403, 'Forbidden: only the lecture owner can perform this action');
  }

  if (user?.role === 'STUDENT') {
    const participant = await Participant.findOne({
      lectureId: lecture._id,
      studentId: user.sub,
    });
    if (participant) {
      return { lecture, isOwner: false, participant };
    }
  }

  throw new ApiError(403, 'Forbidden: you do not have access to this lecture');
}

module.exports = { ensureLectureAccess };
