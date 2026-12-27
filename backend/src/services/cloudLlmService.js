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

async function generateCloudAnswer(question, evidence, options = {}) {
  const llmCfg = cloudLlmConfig();
  if (!llmCfg.apiKey) {
    throw new Error('Groq API key is not configured');
  }

  const evidenceLines = formatCloudEvidenceLines(evidence);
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
      '- Explicitly mention if classmates already flagged this or a closely related topic (e.g., "file module" vs "file method") as Important, Question, or Confusion, with timestamps.',
      '### What Classmates Marked',
      '- Bullet each matching/related observation concisely (omit this section if none).',
      '### Easy Explanation',
      '- Explain the concept in simple, beginner-friendly words grounded strictly in the slides/observations.',
      '- If the retrieved slides do NOT define the topic clearly, say so plainly and suggest asking the faculty.',
      '### Sources',
      '- List compact source tags like [OBSERVATION:IMPORTANT @ 04:02] or [MATERIAL:slides.pdf p.3].',
      'Do NOT output Markdown tables (| ... |) unless the user explicitly asks for a table.',
      '',
      'Lecture evidence:',
      evidenceLines || '(none)',
      '',
      insightLines.length ? 'Related insights:' : '',
      insightLines.join('\n'),
      '',
      `Student question: ${question}`,
      'Answer:',
    ].filter((line) => line !== '').join('\n');

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), llmCfg.timeoutMs);

  try {
    const model = options.model || llmCfg.model;
    const body = {
      model,
      messages: [{ role: 'user', content: prompt }],
      temperature: clampGroqTemperature(options.temperature),
      max_completion_tokens: resolveCompletionTokens(model, options.maxTokens),
    };
    if (isGptOssModel(model)) {
      body.reasoning_effort = config.groqReasoningEffort || 'low';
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
      throw new Error(message);
    }

    const answer = payload?.choices?.[0]?.message?.content?.trim();
    if (!answer) throw new Error('Groq returned an empty answer');

    return {
      answer,
      provider: 'groq',
      cloudProvider: 'groq',
      model: options.model || llmCfg.model,
    };
  } finally {
    clearTimeout(timer);
  }
}

module.exports = {
  cloudLlmConfig,
  hasCloudLlm,
  clampGroqTemperature,
  isGptOssModel,
  resolveCompletionTokens,
  formatElapsedTag,
  generateCloudAnswer,
  formatCloudEvidenceLines,
};
