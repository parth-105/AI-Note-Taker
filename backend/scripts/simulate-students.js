/* Simulated-student load & realtime test harness.
 * Usage:
 *   node scripts/simulate-students.js --code CLI-XXXX [--students 20] [--url http://localhost:4000] [--rounds 2] [--intervalMs 250]
 * Or via env vars: SESSION_CODE, SIM_STUDENTS, SIM_URL, SIM_ROUNDS, SIM_INTERVAL_MS
 */
const { io } = require('socket.io-client');

function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i += 1) {
    const token = argv[i];
    if (token.startsWith('--')) {
      const key = token.slice(2);
      const next = argv[i + 1];
      if (next && !next.startsWith('--')) {
        args[key] = next;
        i += 1;
      } else {
        args[key] = 'true';
      }
    }
  }
  return args;
}

const SAMPLE_MESSAGES = [
  { type: 'QUESTION', text: 'How do B-tree indexes handle range queries?' },
  { type: 'CONFUSION', text: 'I am confused by BCNF decomposition steps.' },
  { type: 'IMPORTANT', text: 'Key point for the exam: functional dependencies.' },
  { type: 'NOTE', text: 'Composite index order affects query selectivity.' },
  { type: 'EXAMPLE', text: 'Student(id, dept) splits cleanly on dependency closure.' },
];

async function httpJson(url, options = {}) {
  const res = await fetch(url, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...(options.headers || {}),
    },
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(`${options.method || 'GET'} ${url} -> ${res.status}: ${body.message || 'request failed'}`);
  }
  return body;
}

async function loginOrRegisterStudent(baseUrl, idx) {
  const email = `sim-student-${idx}@demo.com`;
  const password = 'password123';
  try {
    return await httpJson(`${baseUrl}/api/auth/login`, {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    });
  } catch {
    return httpJson(`${baseUrl}/api/auth/register`, {
      method: 'POST',
      body: JSON.stringify({
        name: `Sim Student ${idx}`,
        email,
        password,
        role: 'STUDENT',
      }),
    });
  }
}

function percentile(values, p) {
  if (!values.length) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  const idx = Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1);
  return Number(sorted[idx].toFixed(1));
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  const baseUrl = String(args.url || process.env.SIM_URL || 'http://localhost:4000').replace(/\/$/, '');
  const sessionCode = String(args.code || process.env.SESSION_CODE || '').trim().toUpperCase();
  const studentCount = Math.max(1, Number(args.students || process.env.SIM_STUDENTS || 15));
  const rounds = Math.max(1, Number(args.rounds || process.env.SIM_ROUNDS || 2));
  const intervalMs = Math.max(0, Number(args.intervalMs || process.env.SIM_INTERVAL_MS || 200));

  if (!sessionCode) {
    throw new Error('Missing session code. Pass --code CLI-XXXX or set SESSION_CODE.');
  }

  console.log(`[sim] target=${baseUrl} code=${sessionCode} students=${studentCount} rounds=${rounds}`);

  const clients = [];
  const postLatencies = [];
  let socketObsEvents = 0;
  let socketClusterEvents = 0;
  let socketInsightEvents = 0;
  let errors = 0;

  try {
    let lectureId = null;
    for (let i = 1; i <= studentCount; i += 1) {
      const auth = await loginOrRegisterStudent(baseUrl, i);
      const join = await httpJson(`${baseUrl}/api/lectures/join`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${auth.token}` },
        body: JSON.stringify({ code: sessionCode }),
      });
      lectureId = String(join.lecture._id);

      const socket = io(baseUrl, {
        auth: { token: auth.token },
        transports: ['websocket'],
      });
      socket.on('observation:new', () => { socketObsEvents += 1; });
      socket.on('cluster:updated', () => { socketClusterEvents += 1; });
      socket.on('insight:new', () => { socketInsightEvents += 1; });

      await new Promise((resolve, reject) => {
        const timer = setTimeout(() => reject(new Error(`Socket connect timeout for student ${i}`)), 8000);
        socket.once('connect', () => {
          clearTimeout(timer);
          socket.emit('lecture:join', { lectureId }, (ack) => {
            if (!ack?.ok) return reject(new Error(ack?.message || 'lecture:join failed'));
            return resolve();
          });
        });
        socket.once('connect_error', (err) => {
          clearTimeout(timer);
          reject(err);
        });
      });

      clients.push({ idx: i, token: auth.token, socket });
    }

    const runId = Date.now();
    for (let r = 0; r < rounds; r += 1) {
      await Promise.all(
        clients.map(async (client) => {
          const sample = SAMPLE_MESSAGES[(client.idx + r) % SAMPLE_MESSAGES.length];
          const startedAt = Date.now();
          try {
            await httpJson(`${baseUrl}/api/observations`, {
              method: 'POST',
              headers: { Authorization: `Bearer ${client.token}` },
              body: JSON.stringify({
                lectureId,
                type: sample.type,
                text: sample.text,
                elapsedSec: r * 30 + client.idx,
                idempotencyKey: `sim-${runId}-${client.idx}-${r}`,
              }),
            });
            postLatencies.push(Date.now() - startedAt);
          } catch (err) {
            errors += 1;
            console.warn(`[sim] student ${client.idx} round ${r} error:`, err.message);
          }
        })
      );
      if (intervalMs > 0 && r + 1 < rounds) await sleep(intervalMs);
    }

    await sleep(600);
    console.log(JSON.stringify({
      lectureId,
      students: clients.length,
      rounds,
      totalPosts: postLatencies.length,
      errors,
      postLatencyMs: {
        p50: percentile(postLatencies, 50),
        p95: percentile(postLatencies, 95),
        max: postLatencies.length ? Math.max(...postLatencies) : 0,
      },
      socketEventsReceived: {
        observationNew: socketObsEvents,
        clusterUpdated: socketClusterEvents,
        insightNew: socketInsightEvents,
      },
    }, null, 2));
  } finally {
    for (const client of clients) {
      client.socket.disconnect();
    }
  }
}

main().catch((err) => {
  console.error('[sim] failed:', err.message);
  process.exit(1);
});
