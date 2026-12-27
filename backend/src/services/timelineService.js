const { effectiveObsType } = require('../utils/observationType');

function buildTimeline(observations, options = {}) {
  const bucketSec = Math.max(10, Number(options.bucketSec) || 60);
  const bucketMap = new Map();

  for (const o of observations) {
    if (o.isDuplicate) continue;
    const elapsed = Number(o.elapsedSec);
    if (!Number.isFinite(elapsed) || elapsed < 0) continue;

    const bucket = Math.floor(elapsed / bucketSec);
    if (!bucketMap.has(bucket)) {
      bucketMap.set(bucket, {
        bucket,
        minute: Math.floor((bucket * bucketSec) / 60),
        startSec: bucket * bucketSec,
        endSec: (bucket + 1) * bucketSec - 1,
        count: 0,
        studentIds: new Set(),
        types: {},
      });
    }

    const entry = bucketMap.get(bucket);
    entry.count += 1;
    if (o.studentId) entry.studentIds.add(String(o.studentId));
    const effType = effectiveObsType(o);
    entry.types[effType] = (entry.types[effType] || 0) + 1;
  }

  return [...bucketMap.values()]
    .sort((a, b) => a.bucket - b.bucket)
    .map(({ studentIds, ...rest }) => ({
      ...rest,
      uniqueStudents: studentIds.size,
    }));
}

module.exports = { buildTimeline };
