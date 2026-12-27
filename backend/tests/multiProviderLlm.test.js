import { describe, it, expect, vi, afterEach } from 'vitest';
import { createRequire } from 'module';
import request from 'supertest';
import app from '../src/app.js';

const require = createRequire(import.meta.url);
const LectureMaterial = require('../src/models/lectureMaterial.model');
const {
  getConfiguredProviders,
  parseDurationMs,
  buildProviderRequestBody,
  generateCloudAnswer,
} = require('../src/services/cloudLlmService');
const {
  buildCollectiveNote,
  sanitizeHeadingLine,
} = require('../src/services/noteSynthesisService');

function make21PageMaterial(facultyId, lectureId) {
  const pages = Array.from({ length: 21 }, (_, idx) => {
    const p = idx + 1;
    const extra = p === 21
      ? ' Final Page Concept: Lamport Logical Clocks order distributed events.'
      : ` Distributed systems section ${p} explains file replication, caching, and commit protocols.`;
    return {
      index: p,
      text: `## Topic ${p}\n\n${extra.repeat(4)}`,
    };
  });
  return {
    lectureId,
    uploaderId: facultyId,
    filename: 'ds_21_mp.pdf',
    originalName: 'DS Unit 5.pdf',
    format: 'pdf',
    extraction: {
      status: 'done',
      pages,
      wordCount: 1500,
    },
  };
}

function clearProviderEnv() {
  delete process.env.AI_ENABLED;
  delete process.env.LLM_ENABLED;
  delete process.env.LLM_PROVIDER;
  delete process.env.NOTE_SYNTHESIS_ENABLED;
  delete process.env.GEMINI_API_KEY;
  delete process.env.GEMINI_BASE_URL;
  delete process.env.GEMINI_MODEL;
  delete process.env.CEREBRAS_API_KEY;
  delete process.env.CEREBRAS_BASE_URL;
  delete process.env.CEREBRAS_MODEL;
  delete process.env.GROQ_API_KEY;
  delete process.env.GROQ_BASE_URL;
  delete process.env.GROQ_MODEL;
}

describe('multi-provider free-tier LLM failover (Gemini + Cerebras + Groq)', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    clearProviderEnv();
  });

  it('parses Retry-After and x-ratelimit-reset-tokens duration headers accurately', () => {
    expect(parseDurationMs('45.074s')).toBe(45074);
    expect(parseDurationMs('1m12.5s')).toBe(72500);
    expect(parseDurationMs('500ms')).toBe(500);
    expect(parseDurationMs('12')).toBe(12000);
    expect(parseDurationMs('')).toBeNull();
    expect(parseDurationMs(null)).toBeNull();
    expect(parseDurationMs('invalid')).toBeNull();
  });

  it('orders configured providers per task and honors explicit preference first', () => {
    clearProviderEnv();
    process.env.GEMINI_API_KEY = 'gem-key';
    process.env.CEREBRAS_API_KEY = 'cer-key';
    process.env.GROQ_API_KEY = 'grq-key';
    process.env.LLM_PROVIDER = 'auto';

    expect(getConfiguredProviders('synthesis')).toEqual(['gemini', 'cerebras', 'groq']);
    expect(getConfiguredProviders('query')).toEqual(['cerebras', 'groq', 'gemini']);

    process.env.LLM_PROVIDER = 'groq';
    expect(getConfiguredProviders('synthesis')).toEqual(['groq', 'gemini', 'cerebras']);
    expect(getConfiguredProviders('query')).toEqual(['groq', 'cerebras', 'gemini']);
  });

  it('builds provider-safe payloads without Groq-only include_reasoning on Gemini/Cerebras', () => {
    const groqBody = buildProviderRequestBody('groq', 'openai/gpt-oss-20b', 'hi', { maxTokens: 500 });
    expect(groqBody.include_reasoning).toBe(false);
    expect(groqBody.reasoning_effort).toBe('low');
    expect(groqBody.max_completion_tokens).toBe(1500);

    const cerebrasBody = buildProviderRequestBody('cerebras', 'gpt-oss-120b', 'hi', { maxTokens: 500 });
    expect(cerebrasBody.include_reasoning).toBeUndefined();
    expect(cerebrasBody.reasoning_effort).toBe('low');
    expect(cerebrasBody.max_completion_tokens).toBe(1500);

    const geminiBody = buildProviderRequestBody('gemini', 'gemini-2.5-flash', 'hi', { maxTokens: 2048 });
    expect(geminiBody.include_reasoning).toBeUndefined();
    expect(geminiBody.reasoning_effort).toBeUndefined();
    expect(geminiBody.max_completion_tokens).toBe(2048);
  });

  it('fails over Q&A from Cerebras 429 to Groq cleanly', async () => {
    process.env.LLM_PROVIDER = 'auto';
    process.env.CEREBRAS_API_KEY = 'cer-key';
    process.env.CEREBRAS_BASE_URL = 'https://mock.cerebras.invalid/v1';
    process.env.GROQ_API_KEY = 'grq-key';
    process.env.GROQ_BASE_URL = 'https://mock.groq.invalid/openai/v1';

    const hitUrls = [];
    vi.spyOn(global, 'fetch').mockImplementation(async (url) => {
      hitUrls.push(url);
      if (url.includes('cerebras')) {
        return {
          ok: false,
          status: 429,
          headers: { get: () => null },
          json: async () => ({ error: { message: 'cerebras busy' } }),
        };
      }
      return {
        ok: true,
        headers: { get: () => '6000' },
        json: async () => ({ choices: [{ message: { content: '### Direct Answer\nYes from Groq.' } }] }),
      };
    });

    const res = await generateCloudAnswer('Is file module important?', {
      observations: [],
      materials: [],
      clusters: [],
      insights: [],
    });

    expect(hitUrls).toEqual([
      'https://mock.cerebras.invalid/v1/chat/completions',
      'https://mock.groq.invalid/openai/v1/chat/completions',
    ]);
    expect(res.provider).toBe('groq');
    expect(res.answer).toContain('Yes from Groq.');
  });

  it('uses single-shot Gemini synthesis covering 21/21 pages in 1 call', async () => {
    process.env.AI_ENABLED = 'true';
    process.env.LLM_ENABLED = 'false';
    process.env.LLM_PROVIDER = 'auto';
    process.env.NOTE_SYNTHESIS_ENABLED = 'true';
    process.env.GEMINI_API_KEY = 'gem-key';
    process.env.GEMINI_BASE_URL = 'https://mock.gemini.invalid/v1beta/openai';
    process.env.GROQ_API_KEY = 'grq-key';

    const faculty = await request(app).post('/api/auth/register').send({
      name: 'Gem Fac',
      email: 'gem-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const lec = (await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'DS Gem', subject: 'DS' })).body.lecture;
    await LectureMaterial.create(make21PageMaterial(faculty.body.user.id, lec._id));

    const calls = [];
    vi.spyOn(global, 'fetch').mockImplementation(async (url, init) => {
      calls.push({ url, body: JSON.parse(init.body) });
      return {
        ok: true,
        headers: { get: () => null },
        json: async () => ({
          choices: [{ message: { content: '### Lecture Overview\nFull 21-page Gemini guide incl. Lamport clocks.' } }],
        }),
      };
    });

    const result = await buildCollectiveNote(lec._id);
    expect(calls).toHaveLength(1);
    expect(calls[0].url).toBe('https://mock.gemini.invalid/v1beta/openai/chat/completions');
    expect(calls[0].body.include_reasoning).toBeUndefined();
    expect(calls[0].body.messages[0].content).toContain('Lamport Logical Clocks');
    expect(calls[0].body.messages[0].content).toContain('p.1]');
    expect(calls[0].body.messages[0].content).toContain('p.21]');

    expect(result.note.generation.provider).toBe('gemini');
    expect(result.note.generation.generationError).toBeNull();
    expect(result.note.generation.materialPagesCovered).toBe(21);
    expect(result.note.generation.materialPagesTotal).toBe(21);
    expect(result.note.generation.batchCount).toBe(1);
  });

  it('fails over synthesis from Gemini 429 to Cerebras Map-Reduce and covers 21/21 pages', async () => {
    process.env.AI_ENABLED = 'true';
    process.env.LLM_ENABLED = 'false';
    process.env.LLM_PROVIDER = 'auto';
    process.env.NOTE_SYNTHESIS_ENABLED = 'true';
    process.env.GEMINI_API_KEY = 'gem-key';
    process.env.GEMINI_BASE_URL = 'https://mock.gemini.invalid/v1beta/openai';
    process.env.CEREBRAS_API_KEY = 'cer-key';
    process.env.CEREBRAS_BASE_URL = 'https://mock.cerebras.invalid/v1';

    const faculty = await request(app).post('/api/auth/register').send({
      name: 'Fail Fac',
      email: 'fail-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const lec = (await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'DS Failover', subject: 'DS' })).body.lecture;
    await LectureMaterial.create(make21PageMaterial(faculty.body.user.id, lec._id));

    vi.spyOn(global, 'fetch').mockImplementation(async (url, init) => {
      if (url.includes('gemini')) {
        return {
          ok: false,
          status: 429,
          headers: { get: () => null },
          json: async () => ({ error: { message: 'gemini quota reached' } }),
        };
      }
      const body = JSON.parse(init.body);
      const isMaster = body.messages[0].content.includes('Master Collective Note:');
      return {
        ok: true,
        headers: { get: () => null },
        json: async () => ({
          choices: [{
            message: {
              content: isMaster ? '### Lecture Overview\nCerebras failover master note.' : '- Cerebras batch summary',
            },
          }],
        }),
      };
    });

    const result = await buildCollectiveNote(lec._id);
    expect(result.note.generation.provider).toBe('cerebras');
    expect(result.note.generation.generationError).toBeNull();
    expect(result.note.generation.materialPagesCovered).toBe(21);
    expect(result.note.generation.materialPagesTotal).toBe(21);
    expect(result.note.summary).toContain('Cerebras failover master note');
  });

  it('persists generationError when all configured cloud providers fail', async () => {
    process.env.AI_ENABLED = 'true';
    process.env.LLM_ENABLED = 'false';
    process.env.LLM_PROVIDER = 'auto';
    process.env.NOTE_SYNTHESIS_ENABLED = 'true';
    process.env.GEMINI_API_KEY = 'gem-key';
    process.env.GEMINI_BASE_URL = 'https://mock.gemini.invalid/v1beta/openai';
    process.env.GROQ_API_KEY = 'grq-key';
    process.env.GROQ_BASE_URL = 'https://mock.groq.invalid/openai/v1';

    const faculty = await request(app).post('/api/auth/register').send({
      name: 'Err Fac',
      email: 'err-fac@test.com',
      password: 'password123',
      role: 'FACULTY',
    });
    const lec = (await request(app)
      .post('/api/lectures')
      .set('Authorization', `Bearer ${faculty.body.token}`)
      .send({ title: 'DS Err', subject: 'DS' })).body.lecture;
    await LectureMaterial.create(make21PageMaterial(faculty.body.user.id, lec._id));

    vi.spyOn(global, 'fetch').mockImplementation(async (url) => ({
      ok: false,
      status: 429,
      headers: { get: (k) => (k === 'x-ratelimit-reset-tokens' ? '45s' : null) },
      json: async () => ({ error: { message: url.includes('gemini') ? 'gemini tpm hit' : 'groq tpm hit' } }),
    }));

    const result = await buildCollectiveNote(lec._id);
    expect(result.note.generation.provider).toBe('evidence-fallback');
    expect(result.note.generation.generationError).toContain('gemini');
    expect(result.note.generation.generationError).toContain('groq');
    expect(result.note.generation.generationError).toContain('429');
    expect(result.note.generation.materialPagesCovered).toBe(0);
    expect(result.note.generation.materialPagesTotal).toBe(21);
  });

  it('sanitizes noisy slide heading artifacts cleanly', () => {
    expect(sanitizeHeadingLine('## Distributed File Systems - (Click for assignment)')).toBe('Distributed File Systems');
    expect(sanitizeHeadingLine('Naming -')).toBe('Naming');
  });
});
