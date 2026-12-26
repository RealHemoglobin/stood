import { describe, expect, it } from "vitest";
import {
  AdaptiveDelayEstimator,
  computeEffectiveDelayMs,
  INITIAL_DELAY_MS,
  MAX_BASE_DELAY_MS,
  MAX_BUFFER_MS,
  MIN_BASE_DELAY_MS,
} from "../src/sync/delay-estimator";

describe("AdaptiveDelayEstimator", () => {
  it("starts at INITIAL_DELAY_MS and resets cleanly", () => {
    const estimator = new AdaptiveDelayEstimator();
    expect(estimator.getBaseDelayMs()).toBe(INITIAL_DELAY_MS);
    expect(estimator.getSampleCount()).toBe(0);

    estimator.recordSegment(4.0);
    expect(estimator.getSampleCount()).toBe(1);
    expect(estimator.getBaseDelayMs()).toBeGreaterThan(INITIAL_DELAY_MS);

    estimator.reset();
    expect(estimator.getBaseDelayMs()).toBe(INITIAL_DELAY_MS);
    expect(estimator.getSampleCount()).toBe(0);
  });

  it("converges smoothly with EMA and avoids abrupt jumps", () => {
    const estimator = new AdaptiveDelayEstimator();
    const first = estimator.recordSegment(4.2);
    expect(first - INITIAL_DELAY_MS).toBeLessThanOrEqual(500);

    let last = first;
    for (let i = 0; i < 20; i += 1) {
      last = estimator.recordSegment(3.0);
    }
    // 3.0s + 250ms playback lead = 3250ms
    expect(Math.abs(last - 3250)).toBeLessThanOrEqual(50);
  });

  it("bounds estimated base delay to [MIN_BASE_DELAY_MS, MAX_BASE_DELAY_MS]", () => {
    const lowEstimator = new AdaptiveDelayEstimator();
    for (let i = 0; i < 30; i += 1) {
      lowEstimator.recordSegment(0.1);
    }
    expect(lowEstimator.getBaseDelayMs()).toBeGreaterThanOrEqual(MIN_BASE_DELAY_MS);
    expect(lowEstimator.getBaseDelayMs()).toBeLessThanOrEqual(MIN_BASE_DELAY_MS + 5);

    const highEstimator = new AdaptiveDelayEstimator();
    for (let i = 0; i < 30; i += 1) {
      highEstimator.recordSegment(12.0);
    }
    expect(highEstimator.getBaseDelayMs()).toBeLessThanOrEqual(MAX_BASE_DELAY_MS);
    expect(highEstimator.getBaseDelayMs()).toBeGreaterThanOrEqual(MAX_BASE_DELAY_MS - 5);
  });

  it("ignores invalid segment durations", () => {
    const estimator = new AdaptiveDelayEstimator();
    expect(estimator.recordSegment(0)).toBe(INITIAL_DELAY_MS);
    expect(estimator.recordSegment(-2)).toBe(INITIAL_DELAY_MS);
    expect(estimator.recordSegment(Number.NaN)).toBe(INITIAL_DELAY_MS);
    expect(estimator.getSampleCount()).toBe(0);
  });
});

describe("computeEffectiveDelayMs", () => {
  it("combines base delay and offset clamped to [0, maxBufferMs]", () => {
    expect(computeEffectiveDelayMs(2500, 0)).toBe(2500);
    expect(computeEffectiveDelayMs(2500, -500)).toBe(2000);
    expect(computeEffectiveDelayMs(2500, 1200)).toBe(3700);
    expect(computeEffectiveDelayMs(1200, -2000)).toBe(0);
    expect(computeEffectiveDelayMs(4500, 2000)).toBe(MAX_BUFFER_MS);
    expect(computeEffectiveDelayMs(4000, 1000, 3500)).toBe(3500);
  });
});
