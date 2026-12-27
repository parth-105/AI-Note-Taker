const EXPLICIT_SEMANTIC_TAGS = new Set(['IMPORTANT', 'QUESTION', 'CONFUSION', 'EXAMPLE']);

function effectiveObsType(observation, fallback = 'NOTE') {
  const rawType = observation?.type ? String(observation.type).toUpperCase() : '';
  if (EXPLICIT_SEMANTIC_TAGS.has(rawType)) {
    return rawType;
  }
  const classified = observation?.classification?.type;
  if (classified === 'QUESTION' || classified === 'CONFUSION' || classified === 'IMPORTANT') {
    return classified;
  }
  return rawType || fallback;
}

function observationText(observation) {
  return `${observation?.text || ''} ${observation?.ocrText || ''}`.trim();
}

module.exports = { effectiveObsType, observationText, EXPLICIT_SEMANTIC_TAGS };
