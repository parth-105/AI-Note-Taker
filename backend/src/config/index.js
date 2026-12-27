const path = require('path');
require('dotenv').config({ path: path.resolve(__dirname, '../../.env') });

const DEFAULT_DEV_JWT_SECRET = 'dev_secret_change_me';
const INSECURE_PLACEHOLDER_SECRETS = new Set([
  '',
  DEFAULT_DEV_JWT_SECRET,
  'change_me_in_production',
]);

if (process.env.NODE_ENV === 'production') {
  const secret = (process.env.JWT_SECRET || '').trim();
  if (INSECURE_PLACEHOLDER_SECRETS.has(secret)) {
    throw new Error('Fatal: JWT_SECRET must be set to a strong non-default value in production');
  }
}

function parseCorsOrigins(raw) {
  const value = (raw || '').trim();
  if (!value) {
    return process.env.NODE_ENV === 'production' ? false : true;
  }
  if (value === '*') return '*';
  return value.split(',').map((origin) => origin.trim()).filter(Boolean);
}

const config = {
  get nodeEnv() {
    return process.env.NODE_ENV || 'development';
  },
  port: Number(process.env.PORT) || 4000,
  mongoUri: process.env.MONGODB_URI || 'mongodb://127.0.0.1:27017/collective_lecture',
  jwtSecret: process.env.JWT_SECRET || DEFAULT_DEV_JWT_SECRET,
  jwtExpiresIn: process.env.JWT_EXPIRES_IN || '7d',
  get corsOrigin() {
    return parseCorsOrigins(process.env.CORS_ORIGIN);
  },
  get aiEnabled() {
    return process.env.AI_ENABLED === 'true';
  },
  get llmEnabled() {
    return process.env.LLM_ENABLED !== 'false';
  },
  get noteSynthesisEnabled() {
    return process.env.NOTE_SYNTHESIS_ENABLED !== 'false';
  },
  get embeddingsEnabled() {
    return process.env.EMBEDDINGS_ENABLED !== 'false';
  },
  get llmProvider() {
    return (process.env.LLM_PROVIDER || 'auto').trim().toLowerCase();
  },
  get geminiApiKey() {
    return (process.env.GEMINI_API_KEY || '').trim();
  },
  get geminiBaseUrl() {
    return (process.env.GEMINI_BASE_URL || 'https://generativelanguage.googleapis.com/v1beta/openai')
      .trim()
      .replace(/\/$/, '');
  },
  get geminiModel() {
    return (process.env.GEMINI_MODEL || 'gemini-2.5-flash').trim();
  },
  get geminiTimeoutMs() {
    const val = Number(process.env.GEMINI_TIMEOUT_MS || 60000);
    return Number.isFinite(val) && val > 0 ? val : 60000;
  },
  get geminiMaxTokens() {
    const val = process.env.GEMINI_MAX_TOKENS ? Number(process.env.GEMINI_MAX_TOKENS) : 4096;
    return Number.isFinite(val) && val > 0 ? Math.floor(val) : 4096;
  },
  get cerebrasApiKey() {
    return (process.env.CEREBRAS_API_KEY || '').trim();
  },
  get cerebrasBaseUrl() {
    return (process.env.CEREBRAS_BASE_URL || 'https://api.cerebras.ai/v1')
      .trim()
      .replace(/\/$/, '');
  },
  get cerebrasModel() {
    return (process.env.CEREBRAS_MODEL || 'gpt-oss-120b').trim();
  },
  get cerebrasTimeoutMs() {
    const val = Number(process.env.CEREBRAS_TIMEOUT_MS || 30000);
    return Number.isFinite(val) && val > 0 ? val : 30000;
  },
  get cerebrasMaxTokens() {
    const val = process.env.CEREBRAS_MAX_TOKENS ? Number(process.env.CEREBRAS_MAX_TOKENS) : 4096;
    return Number.isFinite(val) && val > 0 ? Math.floor(val) : 4096;
  },
  get groqApiKey() {
    return (process.env.GROQ_API_KEY || process.env.CLOUD_LLM_API_KEY || '').trim();
  },
  get groqBaseUrl() {
    return (process.env.GROQ_BASE_URL || process.env.CLOUD_LLM_BASE_URL || 'https://api.groq.com/openai/v1')
      .trim()
      .replace(/\/$/, '');
  },
  get groqModel() {
    return (process.env.GROQ_MODEL || process.env.CLOUD_LLM_MODEL || 'openai/gpt-oss-20b').trim();
  },
  get groqTimeoutMs() {
    return Number(process.env.GROQ_TIMEOUT_MS || process.env.CLOUD_LLM_TIMEOUT_MS || 30000);
  },
  get groqMaxTokens() {
    const raw = process.env.GROQ_MAX_TOKENS || process.env.CLOUD_LLM_MAX_TOKENS;
    const value = raw ? Number(raw) : 2048;
    return Number.isFinite(value) && value > 0 ? Math.floor(value) : 2048;
  },
  get groqReasoningEffort() {
    const raw = (process.env.GROQ_REASONING_EFFORT || 'low').trim().toLowerCase();
    return ['low', 'medium', 'high'].includes(raw) ? raw : 'low';
  },
  get groqTemperature() {
    const raw = process.env.GROQ_TEMPERATURE ?? process.env.CLOUD_LLM_TEMPERATURE;
    const value = raw !== undefined && raw !== '' ? Number(raw) : 0.2;
    if (!Number.isFinite(value) || value <= 0) return 0.01;
    return value;
  },
  get hfCacheDir() {
    return process.env.HF_CACHE_DIR || path.resolve(__dirname, '../../.cache/huggingface');
  },
  get doclingEnabled() {
    return process.env.DOCLING_ENABLED !== 'false';
  },
  get doclingApiUrl() {
    return (process.env.DOCLING_API_URL || '').trim();
  },
  get doclingApiKey() {
    return (process.env.DOCLING_API_KEY || '').trim();
  },
  get doclingAllowedHosts() {
    const raw = (process.env.DOCLING_ALLOWED_HOSTS || '').trim();
    if (!raw) return [];
    return raw
      .split(',')
      .map((entry) => entry.trim().toLowerCase())
      .filter(Boolean);
  },
  get doclingTimeoutMs() {
    const val = Number(process.env.DOCLING_TIMEOUT_MS || 90000);
    return Number.isFinite(val) && val > 0 ? val : 90000;
  },
  get cloudinary() {
    return {
      cloudName: (process.env.CLOUDINARY_CLOUD_NAME || '').trim(),
      apiKey: (process.env.CLOUDINARY_API_KEY || '').trim(),
      apiSecret: (process.env.CLOUDINARY_API_SECRET || '').trim(),
    };
  },
};

module.exports = config;
