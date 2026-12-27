const LectureInsight = require('../models/lectureInsight.model');
const Observation = require('../models/observation.model');
const ObservationCluster = require('../models/observationCluster.model');
const { effectiveObsType } = require('../utils/observationType');

function uniqueStudentCount(observations) {
  return new Set(observations.map((o) => String(o.studentId))).size;
}

function findBestWindow(observations, windowSec, minObservations, minStudents) {
  const sorted = [...observations].sort((a, b) => (a.elapsedSec || 0) - (b.elapsedSec || 0));
  let best = null;
  let left = 0;

  for (let right = 0; right < sorted.length; right += 1) {
    const endSec = sorted[right].elapsedSec || 0;
    while (left <= right && endSec - (sorted[left].elapsedSec || 0) > windowSec) {
      left += 1;
    }
    const slice = sorted.slice(left, right + 1);
    const students = uniqueStudentCount(slice);
    if (slice.length >= minObservations && students >= minStudents) {
      if (
        !best
        || slice.length > best.items.length
        || (slice.length === best.items.length && students > best.participantCount)
      ) {
        best = {
          items: slice,
          participantCount: students,
          start: slice[0].elapsedSec || 0,
          end: endSec,
        };
      }
    }
  }

  return best;
}

function buildInsightsFromData(clusters, observations, lectureId) {
  const nonDuplicates = observations.filter((o) => !o.isDuplicate);
  const insights = [];

  for (const cluster of clusters) {
    const clusterIdStr = String(cluster._id || cluster.id || '');
    const items = cluster.items
      ? cluster.items.map((x) => x.obs).filter((o) => !o.isDuplicate)
      : nonDuplicates.filter((o) => String(o.clusterRef || '') === clusterIdStr);

    if (!items.length) continue;

    const questions = items.filter((o) => effectiveObsType(o) === 'QUESTION');
    const confusion = items.filter((o) => effectiveObsType(o) === 'CONFUSION');
    const questionStudents = uniqueStudentCount(questions);
    const confusionStudents = uniqueStudentCount(confusion);

    let emittedSpecificAlert = false;
    if (questionStudents >= 3) {
      emittedSpecificAlert = true;
      const qTimes = questions.map((o) => o.elapsedSec || 0);
      insights.push({
        lectureId,
        type: 'REPEATED_QUESTION',
        title: `Repeated question: ${cluster.label}`,
        description: `${questionStudents} students independently asked about "${cluster.label}"`,
        evidence: {
          observationIds: questions.map((o) => o._id),
          participantCount: questionStudents,
          elapsedSecRange: {
            start: Math.min(...qTimes),
            end: Math.max(...qTimes),
          },
        },
      });
    }

    if (confusionStudents >= 5) {
      emittedSpecificAlert = true;
      const cTimes = confusion.map((o) => o.elapsedSec || 0);
      insights.push({
        lectureId,
        type: 'CONFUSION_SPIKE',
        title: `Confusion spike: ${cluster.label}`,
        description: `${confusionStudents} students independently reported confusion related to "${cluster.label}"`,
        evidence: {
          observationIds: confusion.map((o) => o._id),
          participantCount: confusionStudents,
          elapsedSecRange: {
            start: Math.min(...cTimes),
            end: Math.max(...cTimes),
          },
        },
      });
    }

    // TOPIC_BURST: >= 4 non-duplicate observations from >= 3 distinct students in the same cluster within 180s.
    // Skip when a more specific REPEATED_QUESTION or CONFUSION_SPIKE alert already covers this cluster.
    const burst = emittedSpecificAlert ? null : findBestWindow(items, 180, 4, 3);
    if (burst) {
      insights.push({
        lectureId,
        type: 'TOPIC_BURST',
        title: `Topic burst: ${cluster.label}`,
        description: `${burst.items.length} observations from ${burst.participantCount} students clustered on "${cluster.label}" within 3 minutes`,
        evidence: {
          observationIds: burst.items.map((o) => o._id),
          participantCount: burst.participantCount,
          elapsedSecRange: {
            start: burst.start,
            end: burst.end,
          },
        },
      });
    }
  }

  // HIGH_ACTIVITY: >= 6 non-duplicate observations from >= 3 distinct students within 120s.
  const highActivity = findBestWindow(nonDuplicates, 120, 6, 3);
  if (highActivity) {
    insights.push({
      lectureId,
      type: 'HIGH_ACTIVITY',
      title: 'High classroom activity',
      description: `${highActivity.items.length} observations from ${highActivity.participantCount} students arrived within 2 minutes`,
      evidence: {
        observationIds: highActivity.items.map((o) => o._id),
        participantCount: highActivity.participantCount,
        elapsedSecRange: {
          start: highActivity.start,
          end: highActivity.end,
        },
      },
    });
  }

  return insights;
}

function deriveInsights(clusters) {
  return buildInsightsFromData(clusters, [], undefined).map((insight) => ({
    type: insight.type,
    title: insight.title,
    description: insight.description,
    participantCount: insight.evidence.participantCount,
    elapsedSecRange: insight.evidence.elapsedSecRange,
  }));
}

async function persistInsights(lectureId) {
  const [clusters, observations] = await Promise.all([
    ObservationCluster.find({ lectureId }),
    Observation.find({ lectureId, isDuplicate: { $ne: true } }),
  ]);

  const insights = buildInsightsFromData(clusters, observations, lectureId);
  await LectureInsight.deleteMany({ lectureId });
  if (insights.length) {
    await LectureInsight.insertMany(insights);
  }
  return LectureInsight.find({ lectureId }).sort({ createdAt: -1 });
}

module.exports = {
  deriveInsights,
  persistInsights,
  buildInsightsFromData,
  findBestWindow,
};
