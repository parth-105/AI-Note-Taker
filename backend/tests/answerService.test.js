import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { generateAnswer } from '../src/services/answerService.js';
import { cloudLlmConfig, clampGroqTemperature } from '../src/services/cloudLlmService.js';

describe('answerService (Groq + local fallback)', () => {
  const evidence = {
    observations: [
      {
        observation: {
          type: 'NOTE',
          classification: { type: 'CONFUSION' },
          text: 'BCNF decomposition is unclear.',
          ocrText: '',
        },
        score: 0.92,
      },
    ],
    materials: [],
    insights: [],
  };

  function clearEnv() {
    delete process.env.AI_ENABLED;
    delete process.env.LLM_ENABLED;
    delete process.env.LLM_PROVIDER;
    delete process.env.GROQ_API_KEY;
    delete process.env.GROQ_BASE_URL;
    delete process.env.GROQ_MODEL;
    delete process.env.GROQ_TEMPERATURE;
    delete process.env.CLOUD_LLM_API_KEY;
    delete process.env.CLOUD_LLM_BASE_URL;
  }

  beforeEach(clearEnv);
  afterEach(clearEnv);

  it('defaults cloud LLM configuration to Groq with openai/gpt-oss-20b and clamps temperature > 0', () => {
    const cfg = cloudLlmConfig();
    expect(cfg.provider).toBe('groq');
    expect(cfg.baseUrl).toBe('https://api.groq.com/openai/v1');
    expect(cfg.model).toBe('openai/gpt-oss-20b');
    expect(clampGroqTemperature(0)).toBe(0.01);
    expect(clampGroqTemperature(-0.5)).toBe(0.01);
    expect(clampGroqTemperature(0.3)).toBe(0.3);
  });

  it('uses evidence-grounded fallback when disabled', async () => {
    const result = await generateAnswer('What is unclear?', evidence, { enabled: false });
    expect(result.provider).toBe('evidence-fallback');
    expect(result.answer).toContain('BCNF decomposition is unclear.');
  });

  it('uses Groq when LLM_PROVIDER=groq and GROQ_API_KEY is configured, without unsupported fields', async () => {
    process.env.LLM_PROVIDER = 'groq';
    process.env.GROQ_API_KEY = 'test-groq-key';
    process.env.GROQ_BASE_URL = 'https://mock.groq.invalid/openai/v1';

    let capturedUrl = '';
    let capturedBody = null;
    const originalFetch = global.fetch;
    global.fetch = async (url, init) => {
      capturedUrl = url;
      capturedBody = JSON.parse(init.body);
      return {
        ok: true,
        json: async () => ({
          choices: [
            {
              message: {
                content: 'The lecture evidence says BCNF decomposition is unclear.',
              },
            },
          ],
        }),
      };
    };

    try {
      const result = await generateAnswer('What is unclear?', evidence, {
        enabled: true,
        cloud: { temperature: 0, maxTokens: 400, mode: 'synthesis' },
      });
      expect(capturedUrl).toBe('https://mock.groq.invalid/openai/v1/chat/completions');
      expect(capturedBody.model).toBe('openai/gpt-oss-20b');
      expect(capturedBody.temperature).toBe(0.01);
      expect(capturedBody.max_tokens).toBeUndefined();
      expect(capturedBody.max_completion_tokens).toBe(1500);
      expect(capturedBody.reasoning_effort).toBe('low');
      expect(capturedBody.include_reasoning).toBe(false);
      expect(capturedBody.reasoning_format).toBeUndefined();
      expect(capturedBody.messages[0].content).toContain('Do NOT output Markdown tables');
      expect(capturedBody.logprobs).toBeUndefined();
      expect(capturedBody.logit_bias).toBeUndefined();
      expect(capturedBody.top_logprobs).toBeUndefined();
      expect(result.provider).toBe('groq');
      expect(result.model).toBe('openai/gpt-oss-20b');
      expect(result.answer).toContain('BCNF decomposition is unclear.');
    } finally {
      global.fetch = originalFetch;
    }
  });

  it('falls back safely when Groq fails', async () => {
    process.env.LLM_PROVIDER = 'cloud';
    process.env.GROQ_API_KEY = 'test-groq-key';
    process.env.GROQ_BASE_URL = 'https://mock.groq.invalid/openai/v1';

    const originalFetch = global.fetch;
    global.fetch = async () => ({
      ok: false,
      status: 500,
      json: async () => ({ error: { message: 'mock groq failure' } }),
    });

    try {
      const result = await generateAnswer('What is unclear?', evidence, {
        enabled: true,
        preferCloud: true,
      });
      expect(['local-transformers', 'evidence-fallback']).toContain(result.provider);
      expect(result.generationError).toBeTruthy();
      expect(result.answer).toBeTruthy();
      if (result.provider === 'evidence-fallback') {
        expect(result.answer).toContain('BCNF decomposition is unclear.');
      }
    } finally {
      global.fetch = originalFetch;
    }
  });
});
