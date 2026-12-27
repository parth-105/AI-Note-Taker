const { z } = require('zod');
const config = require('../config');
const { asyncHandler } = require('../utils/asyncHandler');
const { ApiError } = require('../middleware/errorHandler');
const { ensureLectureAccess } = require('../utils/lectureAccess');
const { effectiveObsType } = require('../utils/observationType');
const { retrieveEvidence, generateAnswer } = require('../services/answerService');

const querySchema = z.object({
  lectureId: z.string().trim().min(1, 'lectureId is required'),
  question: z.string().trim().min(1, 'question is required').max(500),
});

exports.query = asyncHandler(async (req, res) => {
  if (!config.aiEnabled) {
    throw new ApiError(503, 'AI is disabled. Set AI_ENABLED=true to use RAG answers.');
  }

  const { lectureId, question } = querySchema.parse(req.body || {});
  await ensureLectureAccess(lectureId, req.user);

  const evidence = await retrieveEvidence(lectureId, question);
  const cloudModes = new Set(['auto', 'cloud', 'groq', 'gemini', 'cerebras']);
  const generated = await generateAnswer(question, evidence, {
    enabled: config.aiEnabled,
    allowLocal: config.llmEnabled,
    preferCloud: cloudModes.has(config.llmProvider),
    cloud: {
      maxTokens: config.groqMaxTokens,
      temperature: config.groqTemperature,
    },
  });

  res.json({
    answer: generated.answer,
    provider: generated.provider,
    model: generated.model,
    generationError: generated.generationError,
    evidence: {
      lectureId,
      question,
      observations: evidence.observations.map(({ observation, score }) => ({
        _id: observation._id,
        type: observation.type,
        effectiveType: effectiveObsType(observation),
        text: observation.text,
        ocrText: observation.ocrText,
        clusterRef: observation.clusterRef,
        elapsedSec: observation.elapsedSec,
        score,
      })),
      materials: evidence.materials.map((chunk) => ({
        materialId: chunk.materialId,
        materialName: chunk.materialName,
        format: chunk.format,
        pageIndex: chunk.pageIndex,
        text: chunk.text,
        score: chunk.score,
      })),
      observationCount: evidence.observationCount,
      materialChunkCount: evidence.materialChunkCount,
      clusters: evidence.clusters,
      insights: evidence.insights,
    },
  });
});
