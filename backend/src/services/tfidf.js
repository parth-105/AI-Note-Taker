const STOPWORDS = new Set([
  'a', 'an', 'the', 'and', 'or', 'but', 'if', 'then', 'else', 'when', 'where',
  'why', 'how', 'what', 'which', 'who', 'whom', 'this', 'that', 'these', 'those',
  'is', 'am', 'are', 'was', 'were', 'be', 'been', 'being', 'do', 'does', 'did',
  'doing', 'have', 'has', 'had', 'can', 'could', 'will', 'would', 'shall', 'should',
  'may', 'might', 'must', 'to', 'of', 'in', 'on', 'at', 'for', 'from', 'by', 'with',
  'about', 'into', 'through', 'during', 'before', 'after', 'above', 'below', 'between',
  'out', 'off', 'over', 'under', 'again', 'further', 'once', 'here', 'there', 'all',
  'any', 'both', 'each', 'few', 'more', 'most', 'other', 'some', 'such', 'no', 'nor',
  'only', 'own', 'same', 'so', 'than', 'too', 'very', 'just', 'also', 'yes', 'yeah',
  'yep', 'ok', 'okay', 'hi', 'hello', 'pls', 'please', 'tell', 'me', 'my', 'you',
  'your', 'our', 'we', 'us', 'it', 'its', 'they', 'them', 'their', 'he', 'she',
  'his', 'her', 'explain', 'easy', 'simple', 'words', 'word', 'answer', 'give',
  'list', 'show', 'find', 'thing', 'things', 'stuff', 'really', 'kind', 'type',
  'mean', 'means', 'meaning', 'something', 'anything', 'someone', 'right', 'now',
  'like', 'use', 'using', 'used', 'need', 'want', 'know', 'got', 'get', 'doesnt',
]);

function tokenize(text = '') {
  return String(text).toLowerCase().replace(/[^a-z0-9\s]/g, ' ').split(/\s+/).filter(Boolean);
}

function stemToken(word = '') {
  let w = String(word).toLowerCase();
  if (w.length <= 3) return w;
  if (w.endsWith('ies') && w.length > 4) return `${w.slice(0, -3)}y`;
  if (w.endsWith('ization') && w.length > 8) return `${w.slice(0, -7)}iz`;
  if (w.endsWith('ation') && w.length > 6) return `${w.slice(0, -5)}at`;
  if (w.endsWith('tion') && w.length > 5) return `${w.slice(0, -3)}t`;
  if (w.endsWith('ment') && w.length > 6) return w.slice(0, -4);
  if (w.endsWith('ing') && w.length > 5) w = w.slice(0, -3);
  else if (w.endsWith('ed') && w.length > 4) w = w.slice(0, -2);
  else if (w.endsWith('es') && w.length > 4 && /(ch|sh|x|z|s)es$/.test(w)) w = w.slice(0, -2);
  else if (w.endsWith('s') && !w.endsWith('ss') && w.length > 3) w = w.slice(0, -1);
  if (w.endsWith('e') && w.length > 4) return w.slice(0, -1);
  return w;
}

function searchTokens(text = '', options = {}) {
  const extraStop = options.extraStopwords || null;
  return tokenize(text)
    .filter((tok) => tok.length > 1 && !STOPWORDS.has(tok) && !(extraStop && extraStop.has(tok)))
    .map((tok) => (options.stem === false ? tok : stemToken(tok)));
}

function bm25Scores(queryTokens, docTokenLists, options = {}) {
  const k1 = options.k1 ?? 1.2;
  const b = options.b ?? 0.75;
  const N = docTokenLists.length;
  if (!N || !queryTokens.length) return new Array(N).fill(0);

  const uniqueQuery = [...new Set(queryTokens)];
  const docLengths = docTokenLists.map((toks) => toks.length);
  const avgdl = docLengths.reduce((sum, len) => sum + len, 0) / N || 1;

  const df = new Map();
  for (const toks of docTokenLists) {
    const seen = new Set(toks);
    for (const q of uniqueQuery) {
      if (seen.has(q)) df.set(q, (df.get(q) || 0) + 1);
    }
  }

  const raw = docTokenLists.map((toks, i) => {
    if (!toks.length) return 0;
    const tf = new Map();
    for (const t of toks) tf.set(t, (tf.get(t) || 0) + 1);
    let score = 0;
    const dl = docLengths[i];
    for (const q of uniqueQuery) {
      const f = tf.get(q) || 0;
      if (!f) continue;
      const docFreq = df.get(q) || 0;
      const idf = Math.log(1 + (N - docFreq + 0.5) / (docFreq + 0.5));
      const denom = f + k1 * (1 - b + b * (dl / avgdl));
      score += idf * ((f * (k1 + 1)) / denom);
    }
    return score;
  });

  const maxScore = Math.max(...raw, 0);
  if (maxScore <= 0) return raw;
  return raw.map((s) => s / maxScore);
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
  STOPWORDS,
  tokenize,
  stemToken,
  searchTokens,
  bm25Scores,
  buildVocabulary,
  buildDocumentFrequency,
  tfidfVector,
  cosine,
  averageVectors,
};
