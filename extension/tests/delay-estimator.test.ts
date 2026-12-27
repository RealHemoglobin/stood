import { describe, expect, it } from "vitest";
import {
  AdaptiveDelayEstimator,
  computeEffectiveDelayMs,
  INITIAL_DELAY_MS,
  LONG_DELAY_MAX_BASE_DELAY_MS,
  LONG_DELAY_MAX_BUFFER_MS,
  LONG_DELAY_MAX_STEP_CHANGE_MS,
  MAX_BASE_DELAY_MS,
  MAX_BUFFER_MS,
  MAX_STEP_CHANGE_MS,
  MIN_BASE_DELAY_MS,
  resolveDelayProfile,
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
    expect(computeEffectiveDelayMs(15000, 2000, LONG_DELAY_MAX_BUFFER_MS)).toBe(17000);
    expect(computeEffectiveDelayMs(19000, 2000, LONG_DELAY_MAX_BUFFER_MS)).toBe(LONG_DELAY_MAX_BUFFER_MS);
  });
});

describe("resolveDelayProfile", () => {
  it("keeps exact CPU defaults when hint is missing or cpu-fast", () => {
    expect(resolveDelayProfile()).toEqual({
      profile: "cpu-fast",
      maxBufferMs: MAX_BUFFER_MS,
      minDelayMs: MIN_BASE_DELAY_MS,
      maxDelayMs: MAX_BASE_DELAY_MS,
      initialDelayMs: INITIAL_DELAY_MS,
      maxStepChangeMs: MAX_STEP_CHANGE_MS,
      isLongDelay: false,
    });

    const cpu = resolveDelayProfile({
      profile: "cpu-fast",
      expectedLatencyS: { minS: 1.5, typicalS: 2.5, maxS: 4.2 },
    });
    expect(cpu.isLongDelay).toBe(false);
    expect(cpu.maxBufferMs).toBe(MAX_BUFFER_MS);
    expect(cpu.maxDelayMs).toBe(MAX_BASE_DELAY_MS);
    expect(cpu.initialDelayMs).toBe(INITIAL_DELAY_MS);
  });

  it("scales to long-delay window (10-20s) for gpu-balanced and gpu-quality", () => {
    const balanced = resolveDelayProfile({
      profile: "gpu-balanced",
      expectedLatencyS: { minS: 3.0, typicalS: 7.0, maxS: 12.0 },
    });
    expect(balanced.isLongDelay).toBe(true);
    expect(balanced.maxBufferMs).toBe(LONG_DELAY_MAX_BUFFER_MS);
    expect(balanced.minDelayMs).toBe(3000);
    expect(balanced.maxDelayMs).toBe(14000);
    expect(balanced.initialDelayMs).toBe(7250);
    expect(balanced.maxStepChangeMs).toBe(LONG_DELAY_MAX_STEP_CHANGE_MS);

    const quality = resolveDelayProfile({
      profile: "gpu-quality",
      expectedLatencyS: { minS: 4.0, typicalS: 11.0, maxS: 17.5 },
    });
    expect(quality.isLongDelay).toBe(true);
    expect(quality.maxBufferMs).toBe(LONG_DELAY_MAX_BUFFER_MS);
    expect(quality.minDelayMs).toBe(4000);
    expect(quality.maxDelayMs).toBe(LONG_DELAY_MAX_BASE_DELAY_MS);
    expect(quality.initialDelayMs).toBe(11250);
  });

  it("activates long-delay window when expectedLatencyS.maxS exceeds 4.5s even on unknown profile", () => {
    const custom = resolveDelayProfile({
      profile: "custom-profile",
      expectedLatencyS: { minS: 2.0, typicalS: 8.0, maxS: 13.0 },
    });
    expect(custom.isLongDelay).toBe(true);
    expect(custom.maxBufferMs).toBe(LONG_DELAY_MAX_BUFFER_MS);
    expect(custom.maxDelayMs).toBe(15000);
  });

  it("configures AdaptiveDelayEstimator for 10-20s segments and preserves initialDelayMs on reset()", () => {
    const profile = resolveDelayProfile({
      profile: "gpu-quality",
      expectedLatencyS: { minS: 3.5, typicalS: 10.0, maxS: 16.0 },
    });
    const estimator = new AdaptiveDelayEstimator(profile);
    expect(estimator.getBaseDelayMs()).toBe(10250);
    expect(estimator.getMaxBufferMs()).toBe(LONG_DELAY_MAX_BUFFER_MS);

    const first = estimator.recordSegment(15.0);
    expect(first - 10250).toBeLessThanOrEqual(LONG_DELAY_MAX_STEP_CHANGE_MS);

    let last = first;
    for (let i = 0; i < 25; i += 1) {
      last = estimator.recordSegment(14.0);
    }
    // 14.0s + 250ms playback lead = 14250ms
    expect(Math.abs(last - 14250)).toBeLessThanOrEqual(60);

    estimator.reset();
    expect(estimator.getBaseDelayMs()).toBe(10250);
    expect(estimator.getSampleCount()).toBe(0);
  });
});
