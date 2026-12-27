import { describe, it, expect } from 'vitest';
import { classifyText } from '../src/services/classificationService.js';
import { effectiveObsType } from '../src/utils/observationType.js';

describe('classificationService and observationType utility', () => {
  it('detects fixed confusion patterns including contractions and phrases', () => {
    expect(classifyText("He doesn't understand this proof").type).toBe('CONFUSION');
    expect(classifyText('I do not understand BCNF').type).toBe('CONFUSION');
    expect(classifyText("I can't follow the derivation").type).toBe('CONFUSION');
    expect(classifyText('I cannot follow step 3').type).toBe('CONFUSION');
    expect(classifyText('This formula makes no sense').type).toBe('CONFUSION');
    expect(classifyText('Having doubts about joins').type).toBe('CONFUSION');
  });

  it('detects question marks anywhere in sentences and OCR text', () => {
    expect(classifyText('Wait, is that lossless? Please verify.').type).toBe('QUESTION');
    expect(classifyText('', 'Why does B+ tree link leaves?').type).toBe('QUESTION');
  });

  it('detects important markers and falls back to neutral', () => {
    expect(classifyText('Key point for the final exam').type).toBe('IMPORTANT');
    expect(classifyText('Slide discusses relational algebra').type).toBe('NEUTRAL');
    expect(classifyText('', '').type).toBe('NEUTRAL');
  });

  it('computes effectiveObsType from classification override or raw type', () => {
    expect(effectiveObsType({ type: 'NOTE', classification: { type: 'CONFUSION' } })).toBe('CONFUSION');
    expect(effectiveObsType({ type: 'EXAMPLE', classification: { type: 'NEUTRAL' } })).toBe('EXAMPLE');
    expect(effectiveObsType({})).toBe('NOTE');
    expect(effectiveObsType({}, 'TOPIC')).toBe('TOPIC');
  });
});
