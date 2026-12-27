function tokenize(text = '') {
  return String(text).toLowerCase().replace(/[^a-z0-9\s]/g, ' ').split(/\s+/).filter(Boolean);
}

function buildVocabulary(docs) {
  const vocab = new Map();
  for (const doc of docs) {
    for (const tok of tokenize(doc)) {
      if (!vocab.has(tok)) vocab.set(tok, vocab.size);
    }
  }
  return vocab;
}

function buildDocumentFrequency(docs) {
  const df = new Map();
  for (const doc of docs) {
    for (const tok of new Set(tokenize(doc))) {
      df.set(tok, (df.get(tok) || 0) + 1);
    }
  }
  return { df, N: docs.length || 1 };
}

function tfidfVector(text, vocab, df) {
  const tokens = tokenize(text);
  if (!tokens.length) return new Array(vocab.size).fill(0);
  const tf = new Map();
  for (const t of tokens) tf.set(t, (tf.get(t) || 0) + 1);
  const vec = new Array(vocab.size).fill(0);
  const N = df.N || 1;
  for (const [t, count] of tf) {
    const idx = vocab.get(t);
    if (idx === undefined) continue;
    const idf = Math.log((1 + N) / (1 + (df.df.get(t) || 0))) + 1;
    vec[idx] = (count / tokens.length) * idf;
  }
  return vec;
}

function cosine(a, b) {
  if (!Array.isArray(a) || !Array.isArray(b) || !a.length || a.length !== b.length) {
    return 0;
  }
  let dot = 0;
  let na = 0;
  let nb = 0;
  for (let i = 0; i < a.length; i += 1) {
    dot += a[i] * b[i];
    na += a[i] * a[i];
    nb += b[i] * b[i];
  }
  if (na === 0 || nb === 0) return 0;
  return dot / Math.sqrt(na * nb);
}

function averageVectors(vectors) {
  const valid = vectors.filter((v) => Array.isArray(v) && v.length > 0);
  if (!valid.length) return [];
  const dim = valid[0].length;
  const aligned = valid.filter((v) => v.length === dim);
  if (!aligned.length) return [];
  const out = new Array(dim).fill(0);
  for (const vec of aligned) {
    for (let i = 0; i < dim; i += 1) out[i] += vec[i];
  }
  for (let i = 0; i < dim; i += 1) out[i] /= aligned.length;
  return out;
}

module.exports = {
  tokenize,
  buildVocabulary,
  buildDocumentFrequency,
  tfidfVector,
  cosine,
  averageVectors,
};
