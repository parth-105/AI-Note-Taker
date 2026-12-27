import { describe, it, expect, vi, afterEach } from 'vitest';
import { createRequire } from 'module';
import request from 'supertest';
import app from '../src/app.js';

const require = createRequire(import.meta.url);
const LectureMaterial = require('../src/models/lectureMaterial.model');
const {
  cleanTableTextForDisplay,
  retrieveEvidence,
  generateAnswer,
  buildMaterialChunks,
} = require('../src/services/answerService');
const { searchTokens, stemToken } = require('../src/services/tfidf');

describe('RAG quality: Groq gate on Render, stopwords, stemming, and table cleanup', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    delete process.env.AI_ENABLED;
    delete process.env.LLM_ENABLED;
    delete process.env.LLM_PROVIDER;
    delete process.env.GROQ_API_KEY;
    delete process.env.GROQ_BASE_URL;
  });

  it('stems plurals and strips conversational filler stopwords like "yes"', () => {
    expect(stemToken('modules')).toBe(stemToken('module'));
    expect(stemToken('methods')).toBe(stemToken('method'));
    const toks = searchTokens('Does file modules was important and yes then explain in easy words');
    expect(toks).not.toContain('yes');
    expect(toks).not.toContain('does');
    expect(toks).not.toContain('was');
    expect(toks).not.toContain('explain');
    expect(toks).not.toContain('easy');
    expect(toks).toContain('file');
    expect(toks).toContain(stemToken('modules'));
  });

  it('cleans raw and flattened Markdown pipe tables into readable text without separators', () => {
    const flattened = '↓ / Want → | Read | Write | |----------|---|---| | None | Yes | Yes | | Read | Yes | No |';
    const cleaned = cleanTableTextForDisplay(flattened);
    expect(cleaned).not.toContain('|---');
    expect(cleaned).not.toContain('||');
    expect(cleaned).toContain('Read');
    expect(cleaned).toContain('Yes');

    const chunks = buildMaterialChunks([
      {
        _id: 'mat1',
        originalName: 'Mad unit.pdf',
        format: 'pdf',
        extraction: {
          status: 'done',
          pages: [
            {
              index: 1,
              text: '## Distributed File Service\n\nA remote file method lets clients read and write files on a server.\n\n| Lock | Read | Write |\n|---|---|---|\n| None | Yes | Yes |\n| Read | Yes | No |',
            },
          ],
        },
      },
    ]);
    expect(chunks.length).toBeGreaterThanOrEqual(2);
    const prose = chunks.find((c) => !c.isTable);
    const table = chunks.find((c) => c.isTable);
    expect(prose.heading).toBe('Distributed File Service');
    expect(table.text).not.toContain('|---');
    expect(table.promptText).toContain('|---|');
  });

  it('still calls Groq when LLM_ENABLED=false (Render 512 MB profile) and skips local transformers on failure', async () => {
    process.env.AI_ENABLED = 'true';
    process.env.LLM_ENABLED = 'false';
    process.env.LLM_PROVIDER = 'groq';
    process.env.GROQ_API_KEY = 'test-groq-key';
    process.env.GROQ_BASE_URL = 'https://mock.groq.invalid/openai/v1';

    const evidence = {
      observations: [
        { observation: { type: 'IMPORTANT', text: 'File method', elapsedSec: 242 }, score: 0.9 },
      ],
      materials: [],
      insights: [],
    };

    const fetchSpy = vi.spyOn(global, 'fetch').mockResolvedValueOnce({
      ok: true,
      json: async () => ({
        choices: [{ message: { content: '### Direct Answer\nYes — a classmate marked File method as Important at 04:02.' } }],
      }),
    });

    const ok = await generateAnswer('Does file modules was important?', evidence);
    expect(ok.provider).toBe('groq');
    expect(ok.answer).toContain('Direct Answer');
    expect(fetchSpy).toHaveBeenCalledTimes(1);
    const sentPrompt = JSON.parse(fetchSpy.mock.calls[0][1].body).messages[0].content;
    expect(sentPrompt).toContain('### Direct Answer');
    expect(sentPrompt).toContain('### What Classmates Marked');

    fetchSpy.mockResolvedValueOnce({
      ok: false,
      status: 429,
      json: async () => ({ error: { message: 'rate limit hit' } }),
    });
    const fallback = await generateAnswer('Does file modules was important?', evidence);
    expect(fallback.provider).toBe('evidence-fallback');
    expect(fallback.generationError).toContain('groq (HTTP 429): rate limit hit');
    expect(fallback.answer).toContain('File method');
  });

  it('ranks actual file-method prose above lock tables matching "yes" and question banks', async () => {
    const faculty = await request(app).post('/api/auth/register').send({
      name: 'RAG Faculty',
      email: 'ragq-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const student = await request(app).post('/api/auth/register').send({
      name: 'RAG Student',
      email: 'ragq-stu@test.com',
      password: 'password123',
      role: 'STUDENT',
    });
    const lec = (await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'Mad', subject: 'DS', topic: 'unit 5' })).body.lecture;
    await request(app)
      .post(`/api/lectures/${lec._id}/start`)
      .set('Authorization', `Bearer ${faculty.body.token}`);
    await request(app)
      .post('/api/lectures/join')
      .set('Authorization', `Bearer ${student.body.token}`)
      .send({ code: lec.sessionCode });

    await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${student.body.token}`)
      .send({ lectureId: lec._id, type: 'IMPORTANT', text: 'File method', elapsedSec: 242 });
    await request(app)
      .post('/api/observations')
      .set('Authorization', `Bearer ${student.body.token}`)
      .send({ lectureId: lec._id, type: 'QUESTION', text: 'Does file module was important', elapsedSec: 330 });

    await LectureMaterial.create({
      lectureId: lec._id,
      uploaderId: faculty.body.user.id,
      filename: 'mad.pdf',
      originalName: 'Mad unit.pdf',
      format: 'pdf',
      extraction: {
        status: 'done',
        pages: [
          {
            index: 4,
            text: '## File Methods in Distributed Systems\n\nA file method defines how clients create, open, read, write, and close remote files transparently across network nodes.',
          },
          {
            index: 11,
            text: '| Already set | Read | Write | Commit |\n|---|---|---|---|\n| None | Yes | Yes | Yes |\n| Read | Yes | No | Yes |\n| Write | No | No | Yes |',
          },
          {
            index: 16,
            text: '| Mechanism | UID | Migration | Free |\n|---|---|---|---|\n| Broadcasting | Any | Yes | No |\n| Expanding ring | Any | Yes | No |',
          },
          {
            index: 21,
            text: '1. Explain distributed file systems.\n2. Discuss the multicopy update problem.\n3. Explain ACID properties.\n4. Define naming in distributed systems.',
          },
        ],
      },
    });

    const ev = await retrieveEvidence(
      lec._id,
      'Does file modules was important and yes then explain in easy words'
    );

    expect(ev.observations.length).toBeGreaterThanOrEqual(2);
    expect(ev.observations.some((o) => o.observation.text === 'File method')).toBe(true);
    expect(ev.materials.length).toBeGreaterThanOrEqual(1);
    expect(ev.materials[0].pageIndex).toBe(4);
    expect(ev.materials[0].text).not.toContain('|---');
  });
});
