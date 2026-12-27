/* Idempotent demo seed: upserts faculty, students, active lecture, participants,
 * observations, clusters, and insights.
 * Usage: node scripts/seed-demo-data.js
 */
const bcrypt = require('bcryptjs');
const config = require('../src/config');
const { connectDb, disconnectDb } = require('../src/config/db');
const User = require('../src/models/user.model');
const Lecture = require('../src/models/lecture.model');
const Participant = require('../src/models/participant.model');
const Observation = require('../src/models/observation.model');
const { generateSessionCode } = require('../src/utils/sessionCode');
const { classifyText } = require('../src/services/classificationService');
const { markDuplicatesForStudent } = require('../src/services/duplicateService');
const { syncObservationClusters } = require('../src/services/clusterService');
const { persistInsights } = require('../src/services/insightService');

const DEMO_LECTURE_TITLE = 'Database Normalization';

async function upsertUser({ name, email, passwordHash, role }) {
  const existing = await User.findOne({ email });
  if (existing) {
    existing.name = name;
    existing.role = role;
    await existing.save();
    return existing;
  }
  return User.create({ name, email, passwordHash, role });
}

async function main() {
  await connectDb(config.mongoUri);

  const passwordHash = await bcrypt.hash('password123', 10);
  const faculty = await upsertUser({
    name: 'Dr. Demo',
    email: 'faculty@demo.com',
    passwordHash,
    role: 'FACULTY',
  });

  const students = [];
  for (let i = 1; i <= 5; i += 1) {
    const student = await upsertUser({
      name: `Student ${i}`,
      email: `student${i}@demo.com`,
      passwordHash,
      role: 'STUDENT',
    });
    students.push(student);
  }

  let lecture = await Lecture.findOne({ facultyId: faculty._id, title: DEMO_LECTURE_TITLE });
  if (!lecture) {
    lecture = await Lecture.create({
      title: DEMO_LECTURE_TITLE,
      subject: 'DBMS',
      topic: 'BCNF',
      description: 'Seeded demo lecture for local testing',
      facultyId: faculty._id,
      sessionCode: generateSessionCode(),
      status: 'ACTIVE',
      startTime: new Date(),
      options: { allowImages: true, allowText: true },
    });
  } else if (lecture.status === 'DRAFT') {
    lecture.status = 'ACTIVE';
    lecture.startTime = lecture.startTime || new Date();
    await lecture.save();
  }

  for (const student of students) {
    await Participant.findOneAndUpdate(
      { lectureId: lecture._id, studentId: student._id },
      { $setOnInsert: { joinedAt: new Date() }, $set: { lastActiveAt: new Date() } },
      { upsert: true, new: true }
    );
  }

  const sampleObservations = [
    { studentIdx: 0, type: 'IMPORTANT', text: 'BCNF removes redundancy from transitive and partial dependencies.', elapsedSec: 40, key: 'seed-obs-1' },
    { studentIdx: 1, type: 'QUESTION', text: 'How do B-tree indexes compare to hash indexes?', elapsedSec: 90, key: 'seed-obs-2' },
    { studentIdx: 2, type: 'QUESTION', text: 'How do B-tree indexes compare to hash indexes?', elapsedSec: 110, key: 'seed-obs-3' },
    { studentIdx: 3, type: 'QUESTION', text: 'How do B-tree indexes compare to hash indexes?', elapsedSec: 125, key: 'seed-obs-4' },
    { studentIdx: 0, type: 'NOTE', text: 'I am confused by BCNF decomposition steps.', elapsedSec: 180, key: 'seed-obs-5' },
    { studentIdx: 1, type: 'CONFUSION', text: 'I am confused by BCNF decomposition steps.', elapsedSec: 195, key: 'seed-obs-6' },
    { studentIdx: 2, type: 'CONFUSION', text: 'I am confused by BCNF decomposition steps.', elapsedSec: 210, key: 'seed-obs-7' },
    { studentIdx: 3, type: 'CONFUSION', text: 'I am confused by BCNF decomposition steps.', elapsedSec: 225, key: 'seed-obs-8' },
    { studentIdx: 4, type: 'CONFUSION', text: 'I am confused by BCNF decomposition steps.', elapsedSec: 240, key: 'seed-obs-9' },
  ];

  for (const item of sampleObservations) {
    const student = students[item.studentIdx];
    const exists = await Observation.findOne({
      lectureId: lecture._id,
      studentId: student._id,
      idempotencyKey: item.key,
    });
    if (exists) continue;
    const classification = classifyText(item.text);
    await Observation.create({
      lectureId: lecture._id,
      studentId: student._id,
      type: item.type,
      text: item.text,
      classification: { ...classification, classifiedAt: new Date() },
      elapsedSec: item.elapsedSec,
      idempotencyKey: item.key,
      source: 'simulator',
    });
  }

  for (const student of students) {
    await markDuplicatesForStudent(lecture._id, student._id);
  }
  const clusters = await syncObservationClusters(lecture._id);
  const insights = await persistInsights(lecture._id);

  const allObs = await Observation.find({ lectureId: lecture._id });
  const typeCounts = {};
  for (const obs of allObs) {
    typeCounts[obs.type] = (typeCounts[obs.type] || 0) + 1;
  }
  const participantCount = await Participant.countDocuments({ lectureId: lecture._id });
  const activeStudents = await Observation.distinct('studentId', { lectureId: lecture._id });

  await Lecture.updateOne(
    { _id: lecture._id },
    {
      $set: {
        studentCount: participantCount,
        'statistics.totalObservations': allObs.length,
        'statistics.observationTypeCounts': typeCounts,
        'statistics.participationCount': activeStudents.length,
      },
    }
  );

  console.log('Seeded demo data (idempotent)');
  console.log({
    faculty: faculty.email,
    students: students.map((s) => s.email),
    lectureId: String(lecture._id),
    sessionCode: lecture.sessionCode,
    observationCount: allObs.length,
    clusterCount: clusters.length,
    insightCount: insights.length,
  });
}

main()
  .catch((err) => {
    console.error(err);
    process.exitCode = 1;
  })
  .finally(async () => {
    await disconnectDb();
  });
