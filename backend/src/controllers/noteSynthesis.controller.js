const { z } = require('zod');
const SynthesizedNote = require('../models/synthesizedNote.model');
const { asyncHandler } = require('../utils/asyncHandler');
const { ensureLectureAccess } = require('../utils/lectureAccess');
const { buildCollectiveNote } = require('../services/noteSynthesisService');

const synthesizeSchema = z.object({
  question: z.string().trim().min(1).max(500).optional(),
  maxTokens: z.number().int().min(50).max(4096).optional(),
});

exports.synthesize = asyncHandler(async (req, res) => {
  await ensureLectureAccess(req.params.id, req.user, { requireOwner: true });
  const options = synthesizeSchema.parse(req.body || {});
  const note = await buildCollectiveNote(req.params.id, options);
  res.status(201).json(note);
});

exports.list = asyncHandler(async (req, res) => {
  await ensureLectureAccess(req.params.id, req.user);
  const notes = await SynthesizedNote.find({ lectureId: req.params.id }).sort({ createdAt: -1 });
  res.json({ notes });
});
