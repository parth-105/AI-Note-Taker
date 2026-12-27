# Collective Lecture Intelligence — Backend

Node.js + Express + Socket.IO + MongoDB API for real-time classroom observation capture, semantic clustering, rule-based insights, material extraction, evidence-based note synthesis, and Groq + local AI RAG Q&A.

## Quick start

```bash
npm install
cp .env.example .env
npm run dev
```

Default URL: `http://localhost:4000`.

## Environment

Copy `.env.example` to `.env` and configure:

- `MONGODB_URI` — MongoDB connection string (local or Atlas; uses `maxPoolSize: 10`)
- `JWT_SECRET` — strong random secret (**required in production**; server refuses default placeholders when `NODE_ENV=production`)
- `JWT_EXPIRES_IN` — token lifetime (default `7d`)
- `CORS_ORIGIN` — comma-separated allowed origins in production (empty allows local clients in development)
- `AI_ENABLED` — `true` enables `/api/ai/query` and generative synthesis (enabled by default in `.env.example`)
- `EMBEDDINGS_ENABLED` — `true` enables local `@huggingface/transformers` embeddings (`false` forces TF-IDF cosine fallback; `npm test` sets `false` for fast offline tests)
- `LLM_ENABLED` — `false` forces verbatim evidence-fallback answers
- `LLM_PROVIDER` — `groq` (default; accepts `cloud` alias) uses Groq Cloud LLM first, then falls back to local Transformers (`AI_ANSWER_MODEL`), then `evidence-fallback`
- `NOTE_SYNTHESIS_ENABLED` — `false` disables generative synthesis for collective notes (keeps rule-based sections + fallback summary)
- `GROQ_API_KEY`, `GROQ_BASE_URL`, `GROQ_MODEL`, `GROQ_TIMEOUT_MS`, `GROQ_MAX_TOKENS`, `GROQ_TEMPERATURE` — Groq Cloud LLM settings (default endpoint `https://api.groq.com/openai/v1`, default model `openai/gpt-oss-20b`, optional `openai/gpt-oss-120b`; temperature is clamped `> 0`)
- `AI_ANSWER_MODEL`, `HF_CACHE_DIR` — local `@huggingface/transformers` fallback model (default `Xenova/flan-t5-small`) and cache directory
- `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` — optional Cloudinary media storage (falls back to local `uploads/` when unset)
- `DOCLING_ENABLED`, `DOCLING_API_URL`, `DOCLING_API_KEY`, `DOCLING_TIMEOUT_MS` — optional external IBM Docling microservice (Google Colab + Cloudflare Quick Tunnel; default timeout `90000ms`). Leave `DOCLING_API_URL` blank or stop Colab to fall back automatically to local `pdf-parse` / `jszip` / `tesseract.js`. Dynamic tunnel URLs pushed to `PUT /api/system/docling-url` are stored in MongoDB (`SystemConfig`) and take priority over `.env`.

## Scripts

```bash
npm test                                      # Vitest + Supertest (uses mongodb-memory-server, EMBEDDINGS_ENABLED=false)
npm run lint                                  # ESLint v9 flat config (src, scripts, tests)
node scripts/seed-demo-data.js                # Idempotent demo seed (users, lecture, observations, clusters, insights)
node scripts/simulate-students.js --code CLI-XXXX --students 20 --rounds 2
```

## API overview

```text
GET    /health                                       # liveness check
GET    /health/ready                                 # MongoDB readiness check

POST   /api/auth/register                            # email/password registration (rate-limited)
POST   /api/auth/login                               # email/password login (rate-limited)
GET    /api/auth/me                                  # authenticated

POST   /api/lectures                                 # faculty create (options: allowImages, allowText)
GET    /api/lectures                                 # faculty: own lectures; student: joined lectures (?status=)
POST   /api/lectures/join                            # join ACTIVE lecture by sessionCode
GET    /api/lectures/:id                             # owner faculty or enrolled student
PATCH  /api/lectures/:id                             # owner faculty update (DRAFT/ACTIVE)
DELETE /api/lectures/:id                             # owner faculty delete (DRAFT only, cleans related data)
POST   /api/lectures/:id/start                       # owner faculty (DRAFT -> ACTIVE)
POST   /api/lectures/:id/end                         # owner faculty (ACTIVE -> ENDED)
POST   /api/lectures/:id/archive                     # owner faculty (DRAFT/ENDED -> ARCHIVED)
GET    /api/lectures/:id/participants                # owner sees emails; students see sanitized list
GET    /api/lectures/:id/timeline                    # non-duplicate bucketed timeline (?bucketSec=60)
GET    /api/lectures/:id/analytics                   # live stats, counts, timeline, top clusters, insights

POST   /api/lectures/:id/materials                   # owner faculty upload PDF/PPTX (20 MB cap)
GET    /api/lectures/:id/materials                   # list materials
GET    /api/lectures/:id/materials/:materialId/file  # authenticated download / Cloudinary redirect
DELETE /api/lectures/:id/materials/:materialId       # owner faculty delete + file cleanup

POST   /api/lectures/:id/notes/synthesize            # owner faculty (canonical route)
GET    /api/lectures/:id/notes                       # list synthesized notes (canonical route)
POST   /api/students/:id/synthesize                  # legacy alias for note synthesis
GET    /api/students/:id                             # legacy alias for listing notes

POST   /api/observations                             # JSON or multipart image (8 MB cap, jpeg/png/webp/gif)
GET    /api/observations/lectures/:id                # filters: ?type=&student=&after=

GET    /api/clusters/:id/clusters                    # lecture clusters (access-checked)
GET    /api/clusters/:id/insights                    # REPEATED_QUESTION, CONFUSION_SPIKE, HIGH_ACTIVITY, TOPIC_BURST

GET    /api/students/:id/learning-gaps?lectureId=... # self or owning faculty only
POST   /api/ai/query                                 # material-aware RAG (Groq -> local -> evidence fallback)

GET    /uploads/images/:filename                     # authenticated safe local image serving

PUT    /api/system/docling-url                       # register dynamic Colab Docling URL (x-api-key)
GET    /api/system/docling-status                    # check enabled/url/source/reachable (Faculty JWT or x-api-key)
```

## Socket.IO contract

- Handshake requires JWT in `socket.handshake.auth.token`.
- Room name: `room:<lectureId>`.
- Client → Server events:
  - `lecture:join` (`{ lectureId }`, ack `{ ok, role?, message? }`) — faculty owners join without inserting into `Participant`; students must target an `ACTIVE` lecture (or already be enrolled).
  - `lecture:leave` (`{ lectureId? }`)
  - `participant:ping` (`{ lectureId? }`)
- Server → Client events:
  - `lecture:started`, `lecture:ended`
  - `student:joined`
  - `observation:new` (emits refreshed post-duplicate/post-cluster observation)
  - `cluster:updated` (debounced)
  - `insight:new` (debounced when insights exist)
  - `faculty:counts` (debounced: `onlineStudents`, `totalParticipants`, `totalObservations`, `byType`)

## Notes

- Authentication uses email & password only (`bcryptjs` + JWT).
- AI generation fallback chain: **Groq** (`openai/gpt-oss-20b` default) → local `@huggingface/transformers` (`Xenova/flan-t5-small`) → verbatim `evidence-fallback`.
- Only `ACTIVE` lectures accept observations; `lecture.options.allowImages` and `lecture.options.allowText` are enforced server-side (`403` when disabled).
- Observations are preserved as append-only evidence; semantic duplicates from the same student are flagged (`isDuplicate: true`, `duplicateOf`) rather than deleted.
- Insights (`REPEATED_QUESTION >= 3`, `CONFUSION_SPIKE >= 5`, `HIGH_ACTIVITY`, `TOPIC_BURST`) count distinct non-duplicate students so a single student cannot spam alerts.
- `idempotencyKey` is protected by a partial unique compound index on `{ lectureId, studentId, idempotencyKey }`.
- Collective notes and learning-gap profiles report evidence counts only and explicitly return `understandingClaim: 'not-assessed'`.
