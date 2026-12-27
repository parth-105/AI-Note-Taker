const config = require('../config');
const { effectiveObsType, observationText } = require('../utils/observationType');

function cloudLlmConfig() {
  return {
    provider: 'groq',
    apiKey: config.groqApiKey,
    baseUrl: config.groqBaseUrl,
    model: config.groqModel,
    timeoutMs: config.groqTimeoutMs,
  };
}

function hasCloudLlm() {
  return Boolean(cloudLlmConfig().apiKey);
}

function clampGroqTemperature(raw) {
  const value = raw !== undefined && raw !== null && raw !== ''
    ? Number(raw)
    : config.groqTemperature;
  if (!Number.isFinite(value) || value <= 0) return 0.01;
  return value;
}

function isGptOssModel(model) {
  return /^openai\/gpt-oss/i.test(String(model || '').trim());
}

function resolveCompletionTokens(model, requestedTokens) {
  const configured = Number(requestedTokens || config.groqMaxTokens || 2048);
  const safe = Number.isFinite(configured) && configured > 0 ? Math.floor(configured) : 2048;
  return isGptOssModel(model) ? Math.max(1500, safe) : safe;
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

async function callGroqChat(prompt, options = {}) {
  const llmCfg = cloudLlmConfig();
  if (!llmCfg.apiKey) {
    throw new Error('Groq API key is not configured');
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), options.timeoutMs || llmCfg.timeoutMs);

  try {
    const model = options.model || llmCfg.model;
    const body = {
      model,
      messages: [{ role: 'user', content: prompt }],
      temperature: clampGroqTemperature(options.temperature),
      max_completion_tokens: resolveCompletionTokens(model, options.maxTokens),
    };
    if (isGptOssModel(model)) {
      body.reasoning_effort = options.reasoningEffort || config.groqReasoningEffort || 'low';
      body.include_reasoning = false;
    }

    const response = await fetch(`${llmCfg.baseUrl}/chat/completions`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${llmCfg.apiKey}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(body),
      signal: controller.signal,
    });

    const payload = await response.json().catch(() => null);
    if (!response.ok) {
      const message = payload?.error?.message || `Groq request failed with status ${response.status}`;
      const err = new Error(message);
      err.status = response.status;
      throw err;
    }

    const content = payload?.choices?.[0]?.message?.content?.trim();
    if (!content) throw new Error('Groq returned an empty answer');

    const getHeader = (name) => (typeof response.headers?.get === 'function' ? response.headers.get(name) : null);
    const remainingTokens = Number(getHeader('x-ratelimit-remaining-tokens'));

    return {
      content,
      provider: 'groq',
      cloudProvider: 'groq',
      model,
      remainingTokens: Number.isFinite(remainingTokens) ? remainingTokens : null,
    };
  } finally {
    clearTimeout(timer);
  }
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

  const res = await callGroqChat(prompt, options);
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
    'Stay strictly grounded in the text below. Target ~350-550 words of dense, exam-ready bullets.',
    '',
    'Source pages:',
    batchText,
    '',
    'Extracted Study Bullets:',
  ].join('\n');

  return callGroqChat(prompt, {
    ...options,
    maxTokens: options.maxTokens || 1500,
    temperature: options.temperature ?? 0.2,
  });
}

async function generateCloudMasterSynthesis(focusQuestion, batchSummaries, evidence, options = {}) {
  const clusterLines = formatClusterSummaries(evidence.clusters);
  const obsLines = (evidence.observations || []).slice(0, 20).map((item, idx) => {
    const obs = item.observation;
    const type = effectiveObsType(obs);
    const ts = formatElapsedTag(obs?.elapsedSec);
    return `${idx + 1}. [OBSERVATION:${type} @ ${ts}] ${observationText(obs)}`;
  });
  const insightLines = (evidence.insights || []).map((ins) => `- ${ins.title}: ${ins.description}`);
  const summaryText = batchSummaries.map((b, i) => `--- Batch ${i + 1} (${b.pageRange}) ---\n${b.summary}`).join('\n\n');

  const prompt = [
    'You are LecturePulse creating a comprehensive, exam-ready Master Study Guide for mobile screens.',
    'Synthesize ALL provided material batch summaries (covering the full uploaded PDF/slides) together with the classroom observations.',
    'Do NOT invent facts outside the provided evidence. Do NOT skip later batches or later pages.',
    'Do NOT output Markdown tables (| ... |). Use clean headings and concise readable bullets.',
    'Structure the note using these exact headings:',
    '### Lecture Overview',
    '- 3-4 bullets covering the big picture from the first page through the final page.',
    '### Section-by-Section Study Notes',
    '- Group every major topic from ALL batches with definitions, methods, formulas, rules, and page tags like [p.12].',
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
    'Full material summaries (cover ALL batches):',
    summaryText || '(no uploaded material text)',
    '',
    `Focus: ${focusQuestion}`,
    'Master Collective Note:',
  ].filter((line) => line !== '').join('\n');

  const targetMax = Math.max(4096, Number(options.maxTokens || config.groqMaxTokens || 4096));
  const res = await callGroqChat(prompt, {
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

module.exports = {
  cloudLlmConfig,
  hasCloudLlm,
  clampGroqTemperature,
  isGptOssModel,
  resolveCompletionTokens,
  formatElapsedTag,
  formatClusterSummaries,
  callGroqChat,
  generateCloudAnswer,
  generateCloudMapBatch,
  generateCloudMasterSynthesis,
  formatCloudEvidenceLines,
};
