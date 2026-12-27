const config = require('../config');
const { effectiveObsType, observationText } = require('../utils/observationType');
const { logWarn } = require('../utils/logger');

const KNOWN_CLOUD_PROVIDERS = ['gemini', 'cerebras', 'groq'];

function getProviderConfig(providerName) {
  const name = String(providerName || 'groq').trim().toLowerCase();
  if (name === 'gemini') {
    return {
      provider: 'gemini',
      apiKey: config.geminiApiKey,
      baseUrl: config.geminiBaseUrl,
      model: config.geminiModel,
      timeoutMs: config.geminiTimeoutMs,
      maxTokens: config.geminiMaxTokens,
    };
  }
  if (name === 'cerebras') {
    return {
      provider: 'cerebras',
      apiKey: config.cerebrasApiKey,
      baseUrl: config.cerebrasBaseUrl,
      model: config.cerebrasModel,
      timeoutMs: config.cerebrasTimeoutMs,
      maxTokens: config.cerebrasMaxTokens,
    };
  }
  return {
    provider: 'groq',
    apiKey: config.groqApiKey,
    baseUrl: config.groqBaseUrl,
    model: config.groqModel,
    timeoutMs: config.groqTimeoutMs,
    maxTokens: config.groqMaxTokens,
  };
}

function cloudLlmConfig() {
  return getProviderConfig('groq');
}

function getConfiguredProviders(task = 'query') {
  const isSynthesis = task === 'synthesis' || task === 'note-synthesis';
  const defaultOrder = isSynthesis
    ? ['gemini', 'cerebras', 'groq']
    : ['cerebras', 'groq', 'gemini'];
  const preferred = config.llmProvider;
  const order = KNOWN_CLOUD_PROVIDERS.includes(preferred)
    ? [preferred, ...defaultOrder.filter((name) => name !== preferred)]
    : defaultOrder;
  return order.filter((name) => Boolean(getProviderConfig(name).apiKey));
}

function hasCloudLlm() {
  return KNOWN_CLOUD_PROVIDERS.some((name) => Boolean(getProviderConfig(name).apiKey));
}

function clampGroqTemperature(raw) {
  const value = raw !== undefined && raw !== null && raw !== ''
    ? Number(raw)
    : config.groqTemperature;
  if (!Number.isFinite(value) || value <= 0) return 0.01;
  return value;
}

function isGptOssModel(model) {
  return /^(?:openai\/)?gpt-oss/i.test(String(model || '').trim());
}

function resolveCompletionTokens(model, requestedTokens) {
  const configured = Number(requestedTokens || config.groqMaxTokens || 2048);
  const safe = Number.isFinite(configured) && configured > 0 ? Math.floor(configured) : 2048;
  return isGptOssModel(model) ? Math.max(1500, safe) : safe;
}

/**
 * Parses Retry-After / x-ratelimit-reset-tokens headers such as "45.074s", "1m12.5s", "500ms", or "12".
 */
function parseDurationMs(raw) {
  if (raw === null || raw === undefined) return null;
  const value = String(raw).trim().toLowerCase();
  if (!value) return null;
  if (/^\d+(?:\.\d+)?$/.test(value)) {
    return Math.round(Number(value) * 1000);
  }
  let totalMs = 0;
  let matched = false;
  const regex = /(\d+(?:\.\d+)?)(ms|h|m|s)/g;
  let match = regex.exec(value);
  while (match) {
    matched = true;
    const amount = Number(match[1]);
    const unit = match[2];
    if (unit === 'ms') totalMs += amount;
    else if (unit === 's') totalMs += amount * 1000;
    else if (unit === 'm') totalMs += amount * 60000;
    else if (unit === 'h') totalMs += amount * 3600000;
    match = regex.exec(value);
  }
  return matched ? Math.round(totalMs) : null;
}

function formatElapsedTag(elapsedSec) {
  const sec = Math.max(0, Math.floor(Number(elapsedSec) || 0));
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

function formatCloudEvidenceLines(evidence) {
  const lines = [];
  for (const item of evidence.observations || []) {
    const obs = item.observation;
    const type = effectiveObsType(obs);
    const ts = formatElapsedTag(obs?.elapsedSec);
    const mediaTag = obs?.image?.url ? ' PHOTO' : '';
    const text = observationText(obs);
    lines.push(`${lines.length + 1}. [OBSERVATION:${type} @ ${ts}${mediaTag}] ${text}`);
  }
  for (const item of evidence.materials || []) {
    const name = item.materialName || 'material';
    const page = item.pageIndex != null ? ` p.${item.pageIndex}` : '';
    const content = item.promptText || item.text;
    lines.push(`${lines.length + 1}. [MATERIAL:${name}${page}] ${content}`);
  }
  return lines.join('\n');
}

function formatClusterSummaries(clusters) {
  if (!Array.isArray(clusters) || !clusters.length) return [];
  return clusters.slice(0, 12).map((cluster) => {
    const label = String(cluster?.label || '').replace(/\s+/g, ' ').trim().slice(0, 140);
    const category = String(cluster?.category || 'TOPIC').toUpperCase();
    const count = Number(cluster?.participantCount) || (Array.isArray(cluster?.studentIds) ? cluster.studentIds.length : 1);
    return `- "${label}" [${category}]: ${count} distinct student${count === 1 ? '' : 's'}`;
  }).filter((line) => line.length > 6);
}

function buildProviderRequestBody(providerName, model, prompt, options = {}) {
  const maxTokens = resolveCompletionTokens(model, options.maxTokens ?? getProviderConfig(providerName).maxTokens);
  const body = {
    model,
    messages: [{ role: 'user', content: prompt }],
    temperature: clampGroqTemperature(options.temperature),
    max_completion_tokens: maxTokens,
  };

  if (providerName === 'groq' && isGptOssModel(model)) {
    body.reasoning_effort = options.reasoningEffort || config.groqReasoningEffort || 'low';
    body.include_reasoning = false;
  } else if (providerName === 'cerebras' && isGptOssModel(model)) {
    body.reasoning_effort = options.reasoningEffort || config.groqReasoningEffort || 'low';
  }
  return body;
}

async function callProviderChat(providerName, prompt, options = {}) {
  const llmCfg = getProviderConfig(providerName);
  if (!llmCfg.apiKey) {
    throw new Error(`${llmCfg.provider} API key is not configured`);
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), options.timeoutMs || llmCfg.timeoutMs);

  try {
    const model = options.model || llmCfg.model;
    const body = buildProviderRequestBody(llmCfg.provider, model, prompt, options);
    const response = await fetch(`${llmCfg.baseUrl}/chat/completions`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${llmCfg.apiKey}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(body),
      signal: controller.signal,
    });

    const getHeader = (name) => (typeof response.headers?.get === 'function' ? response.headers.get(name) : null);
    const retryAfterMs = parseDurationMs(getHeader('retry-after'));
    const resetTokensMs = parseDurationMs(getHeader('x-ratelimit-reset-tokens'));
    const rawRemaining = getHeader('x-ratelimit-remaining-tokens');
    const remainingTokens = rawRemaining !== null && rawRemaining !== undefined && rawRemaining !== ''
      ? Number(rawRemaining)
      : NaN;

    const payload = await response.json().catch(() => null);
    if (!response.ok) {
      const errMsg = payload?.error?.message
        || (Array.isArray(payload) ? payload[0]?.error?.message : null)
        || `${llmCfg.provider} request failed with status ${response.status}`;
      const err = new Error(errMsg);
      err.status = response.status;
      err.provider = llmCfg.provider;
      err.retryAfterMs = retryAfterMs;
      err.resetTokensMs = resetTokensMs;
      throw err;
    }

    const content = payload?.choices?.[0]?.message?.content?.trim();
    if (!content) {
      const err = new Error(`${llmCfg.provider} returned an empty answer`);
      err.provider = llmCfg.provider;
      throw err;
    }

    return {
      content,
      provider: llmCfg.provider,
      cloudProvider: llmCfg.provider,
      model,
      remainingTokens: Number.isFinite(remainingTokens) ? remainingTokens : null,
      resetTokensMs,
    };
  } finally {
    clearTimeout(timer);
  }
}

async function callGroqChat(prompt, options = {}) {
  return callProviderChat('groq', prompt, options);
}

async function callCloudWithFailover(prompt, options = {}) {
  const candidates = options.provider
    ? [options.provider]
    : getConfiguredProviders(options.task || 'query');
  if (!candidates.length) {
    throw new Error('No cloud AI API key configured (GEMINI_API_KEY, CEREBRAS_API_KEY, or GROQ_API_KEY)');
  }

  const errors = [];
  for (let i = 0; i < candidates.length; i += 1) {
    const providerName = candidates[i];
    try {
      return await callProviderChat(providerName, prompt, options);
    } catch (err) {
      const statusLabel = err?.status ? `HTTP ${err.status}` : 'ERR';
      const detail = String(err?.message || err).slice(0, 140);
      errors.push(`${providerName} (${statusLabel}): ${detail}`);
      if (i < candidates.length - 1) {
        logWarn('ai', {
          task: options.task || 'query',
          provider: providerName,
          status: err?.status || undefined,
          fallbackTo: candidates[i + 1],
          reason: detail,
        });
      }
    }
  }

  const aggregated = new Error(errors.join(' | ').slice(0, 320));
  aggregated.errors = errors;
  throw aggregated;
}

function buildMasterPrompt(focusQuestion, bodySection, evidence) {
  const clusterLines = formatClusterSummaries(evidence.clusters);
  const obsLines = (evidence.observations || []).slice(0, 20).map((item, idx) => {
    const obs = item.observation;
    const type = effectiveObsType(obs);
    const ts = formatElapsedTag(obs?.elapsedSec);
    return `${idx + 1}. [OBSERVATION:${type} @ ${ts}] ${observationText(obs)}`;
  });
  const insightLines = (evidence.insights || []).map((ins) => `- ${ins.title}: ${ins.description}`);

  return [
    'You are LecturePulse creating a comprehensive, exam-ready Master Study Guide for mobile screens.',
    'Synthesize ALL provided lecture material (from the first page through the final page) together with the classroom observations.',
    'Do NOT invent facts outside the provided evidence. Do NOT skip later pages or later batches.',
    'Do NOT output Markdown tables (| ... |). Use clean headings and concise readable bullets.',
    'Structure the note using these exact headings:',
    '### Lecture Overview',
    '- 3-4 bullets covering the big picture from the first page through the final page.',
    '### Section-by-Section Study Notes',
    '- Group every major topic across all pages with definitions, methods, formulas, rules, and page tags like [p.12].',
    '### Highlighted by Classmates',
    '- Summarize Important, Repeated Question, and Confusion clusters with exact distinct student counts (e.g., "4 distinct students"). Note clearly that notes do not prove understanding.',
    '### Key Terms & Definitions',
    '- Concise exam glossary of core terms covered.',
    '### Self-Check Questions',
    '- 5-8 short revision questions strictly grounded in the slides and peer questions.',
    '',
    clusterLines.length ? 'Classroom cluster counts (distinct students):' : '',
    clusterLines.join('\n'),
    '',
    obsLines.length ? 'Student observations:' : '',
    obsLines.join('\n'),
    '',
    insightLines.length ? 'Classroom alerts:' : '',
    insightLines.join('\n'),
    '',
    bodySection,
    '',
    `Focus: ${focusQuestion}`,
    'Master Collective Note:',
  ].filter((line) => line !== '').join('\n');
}

async function generateCloudAnswer(question, evidence, options = {}) {
  const evidenceLines = formatCloudEvidenceLines(evidence);
  const clusterLines = formatClusterSummaries(evidence.clusters);
  const insightLines = (evidence.insights || []).map((insight) => `- ${insight.title}: ${insight.description}`);
  const isSynthesis = options.mode === 'synthesis';
  const prompt = isSynthesis
    ? [
      'You are summarizing collective classroom notes for a mobile screen.',
      'Use only the provided lecture evidence. Do not invent facts.',
      'If the evidence is insufficient, clearly say that the lecture evidence is insufficient.',
      'Format cleanly for mobile screens using short headings and concise bullet points.',
      'Do NOT output Markdown tables (| ... |) unless the user explicitly asks for a table.',
      'Cite source labels like [OBSERVATION:IMPORTANT @ 04:15] or [MATERIAL:slides.pdf p.3] when helpful.',
      '',
      clusterLines.length ? 'Classroom cluster counts (distinct students):' : '',
      clusterLines.join('\n'),
      clusterLines.length ? '' : '',
      'Lecture evidence:',
      evidenceLines || '(none)',
      '',
      insightLines.length ? 'Related insights:' : '',
      insightLines.join('\n'),
      '',
      `Synthesis focus: ${question}`,
      'Collective Note:',
    ].filter((line) => line !== '').join('\n')
    : [
      'You are LecturePulse, a helpful collective lecture note-taking assistant on a mobile screen.',
      'Use ONLY the provided lecture evidence. Do not invent facts outside the evidence.',
      'Structure your response cleanly for a small phone screen with short headings:',
      '### Direct Answer',
      '- Answer Yes/No or the core question directly in 1-2 sentences first.',
      '- Explicitly mention if classmates already flagged this or a closely related topic (e.g., "file module" vs "file method") as Important, Question, or Confusion, using distinct student counts from the cluster summary when available.',
      '### What Classmates Marked',
      '- Bullet each matching/related observation concisely (omit this section if none).',
      '### Easy Explanation',
      '- Explain the concept in simple, beginner-friendly words grounded strictly in the slides/observations.',
      '- If the retrieved slides do NOT define the topic clearly, say so plainly and suggest asking the faculty.',
      '### Sources',
      '- List compact source tags like [OBSERVATION:IMPORTANT @ 04:02] or [MATERIAL:slides.pdf p.3].',
      'Do NOT output Markdown tables (| ... |) unless the user explicitly asks for a table.',
      '',
      clusterLines.length ? 'Classroom cluster counts (distinct students):' : '',
      clusterLines.join('\n'),
      clusterLines.length ? '' : '',
      'Lecture evidence:',
      evidenceLines || '(none)',
      '',
      insightLines.length ? 'Related insights:' : '',
      insightLines.join('\n'),
      '',
      `Student question: ${question}`,
      'Answer:',
    ].filter((line) => line !== '').join('\n');

  const res = await callCloudWithFailover(prompt, {
    ...options,
    task: isSynthesis ? 'synthesis' : (options.task || 'query'),
  });
  return {
    answer: res.content,
    provider: res.provider,
    cloudProvider: res.cloudProvider,
    model: res.model,
  };
}

async function generateCloudSingleShotSynthesis(focusQuestion, materialText, evidence, options = {}) {
  const bodySection = [
    'Full extracted lecture material (all pages):',
    materialText || '(no uploaded material text)',
  ].join('\n');
  const prompt = buildMasterPrompt(focusQuestion, bodySection, evidence);
  const providerName = options.provider || 'gemini';
  const targetMax = Math.max(4096, Number(options.maxTokens || getProviderConfig(providerName).maxTokens || 4096));
  const res = await callProviderChat(providerName, prompt, {
    ...options,
    maxTokens: targetMax,
    temperature: options.temperature ?? 0.2,
  });

  return {
    answer: res.content,
    provider: res.provider,
    cloudProvider: res.cloudProvider,
    model: res.model,
  };
}

async function generateCloudMapBatch(batchText, meta = {}, options = {}) {
  const pageRange = meta.pageRange || 'pages';
  const materialLabel = meta.materialName || 'Lecture Material';
  const prompt = [
    `You are extracting detailed study notes from ${materialLabel} (${pageRange}).`,
    'Preserve EVERY distinct topic, heading, definition, method, formula, theorem, and key step from these pages.',
    'Cite page tags like [p.4] next to key items. Skip repetitive footers or blank artifacts.',
    'Use crisp bullet points grouped by heading. Do NOT output Markdown tables (| ... |).',
    'Stay strictly grounded in the text below. Target ~300-450 words of dense, exam-ready bullets.',
    '',
    'Source pages:',
    batchText,
    '',
    'Extracted Study Bullets:',
  ].join('\n');

  const callFn = options.provider
    ? (p, opts) => callProviderChat(options.provider, p, opts)
    : callCloudWithFailover;

  return callFn(prompt, {
    ...options,
    task: 'synthesis',
    maxTokens: options.maxTokens || 1500,
    temperature: options.temperature ?? 0.2,
  });
}

async function generateCloudMasterSynthesis(focusQuestion, batchSummaries, evidence, options = {}) {
  const summaryText = batchSummaries.map((b, i) => `--- Batch ${i + 1} (${b.pageRange}) ---\n${b.summary}`).join('\n\n');
  const bodySection = [
    'Full material summaries (cover ALL batches):',
    summaryText || '(no uploaded material text)',
  ].join('\n');
  const prompt = buildMasterPrompt(focusQuestion, bodySection, evidence);
  const targetMax = Math.max(4096, Number(options.maxTokens || config.groqMaxTokens || 4096));

  const callFn = options.provider
    ? (p, opts) => callProviderChat(options.provider, p, opts)
    : callCloudWithFailover;

  const res = await callFn(prompt, {
    ...options,
    task: 'synthesis',
    maxTokens: targetMax,
    temperature: options.temperature ?? 0.2,
  });

  return {
    answer: res.content,
    provider: res.provider,
    cloudProvider: res.cloudProvider,
    model: res.model,
  };
}

module.exports = {
  KNOWN_CLOUD_PROVIDERS,
  getProviderConfig,
  cloudLlmConfig,
  getConfiguredProviders,
  hasCloudLlm,
  clampGroqTemperature,
  isGptOssModel,
  resolveCompletionTokens,
  parseDurationMs,
  formatElapsedTag,
  formatClusterSummaries,
  buildProviderRequestBody,
  callProviderChat,
  callGroqChat,
  callCloudWithFailover,
  generateCloudAnswer,
  generateCloudSingleShotSynthesis,
  generateCloudMapBatch,
  generateCloudMasterSynthesis,
  formatCloudEvidenceLines,
};
