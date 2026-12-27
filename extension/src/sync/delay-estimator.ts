import type { ServerExpectedLatency } from "../shared/health";

export const INITIAL_DELAY_MS = 2500;
export const MIN_BASE_DELAY_MS = 1200;
export const MAX_BASE_DELAY_MS = 4500;
export const MAX_BUFFER_MS = 5000;
export const PLAYBACK_LEAD_MS = 250;
export const DEFAULT_EMA_ALPHA = 0.25;
export const MAX_STEP_CHANGE_MS = 500;

export const LONG_DELAY_MAX_BUFFER_MS = 20000;
export const LONG_DELAY_MIN_BASE_DELAY_MS = 2000;
export const LONG_DELAY_MAX_BASE_DELAY_MS = 18000;
export const LONG_DELAY_MIN_MAX_DELAY_MS = 10000;
export const LONG_DELAY_MAX_STEP_CHANGE_MS = 1200;
export const LONG_DELAY_DEFAULT_INITIAL_MS = 10000;

export interface ServerDelayHint {
  profile?: string;
  expectedLatencyS?: ServerExpectedLatency;
}

export interface DelayProfileConfig {
  profile: string;
  maxBufferMs: number;
  minDelayMs: number;
  maxDelayMs: number;
  initialDelayMs: number;
  maxStepChangeMs: number;
  isLongDelay: boolean;
}

export interface DelayEstimatorOptions {
  initialDelayMs?: number;
  alpha?: number;
  minDelayMs?: number;
  maxDelayMs?: number;
  maxBufferMs?: number;
  playbackLeadMs?: number;
  maxStepChangeMs?: number;
}

function clamp(value: number, min: number, max: number): number {
  if (!Number.isFinite(value)) {
    return min;
  }
  return Math.max(min, Math.min(max, value));
}

export function resolveDelayProfile(hint?: ServerDelayHint): DelayProfileConfig {
  const profileName = hint?.profile?.trim() || "cpu-fast";
  const latency = hint?.expectedLatencyS;
  const isGpuProfile = profileName === "gpu-balanced" || profileName === "gpu-quality";
  const hasHighLatency =
    latency !== undefined &&
    Number.isFinite(latency.maxS) &&
    latency.maxS > MAX_BASE_DELAY_MS / 1000;

  if (!isGpuProfile && !hasHighLatency) {
    return {
      profile: profileName,
      maxBufferMs: MAX_BUFFER_MS,
      minDelayMs: MIN_BASE_DELAY_MS,
      maxDelayMs: MAX_BASE_DELAY_MS,
      initialDelayMs: INITIAL_DELAY_MS,
      maxStepChangeMs: MAX_STEP_CHANGE_MS,
      isLongDelay: false,
    };
  }

  const minDelayMs = latency && Number.isFinite(latency.minS) && latency.minS > 0
    ? Math.round(clamp(latency.minS * 1000, MIN_BASE_DELAY_MS, 6000))
    : LONG_DELAY_MIN_BASE_DELAY_MS;

  const rawMaxDelayMs = latency && Number.isFinite(latency.maxS) && latency.maxS > 0
    ? Math.max(latency.maxS * 1000 + 2000, 14000)
    : LONG_DELAY_MAX_BASE_DELAY_MS;

  const maxDelayMs = Math.round(
    clamp(rawMaxDelayMs, Math.max(minDelayMs, LONG_DELAY_MIN_MAX_DELAY_MS), LONG_DELAY_MAX_BASE_DELAY_MS),
  );

  const rawInitialMs = latency && Number.isFinite(latency.typicalS) && latency.typicalS > 0
    ? latency.typicalS * 1000 + PLAYBACK_LEAD_MS
    : LONG_DELAY_DEFAULT_INITIAL_MS;

  const initialDelayMs = Math.round(clamp(rawInitialMs, minDelayMs, maxDelayMs));

  return {
    profile: profileName,
    maxBufferMs: LONG_DELAY_MAX_BUFFER_MS,
    minDelayMs,
    maxDelayMs,
    initialDelayMs,
    maxStepChangeMs: LONG_DELAY_MAX_STEP_CHANGE_MS,
    isLongDelay: true,
  };
}

export function computeEffectiveDelayMs(
  baseDelayMs: number,
  offsetMs: number,
  maxBufferMs = MAX_BUFFER_MS,
): number {
  const safeBase = Number.isFinite(baseDelayMs) ? baseDelayMs : INITIAL_DELAY_MS;
  const safeOffset = Number.isFinite(offsetMs) ? offsetMs : 0;
  const safeMax = Number.isFinite(maxBufferMs) && maxBufferMs > 0 ? maxBufferMs : MAX_BUFFER_MS;
  return Math.round(clamp(safeBase + safeOffset, 0, safeMax));
}

export class AdaptiveDelayEstimator {
  private currentBaseDelayMs: number;
  private sampleCount = 0;
  private alpha: number;
  private minDelayMs: number;
  private maxDelayMs: number;
  private initialDelayMs: number;
  private maxBufferMs: number;
  private playbackLeadMs: number;
  private maxStepChangeMs: number;

  constructor(options?: DelayEstimatorOptions) {
    this.minDelayMs = MIN_BASE_DELAY_MS;
    this.maxDelayMs = MAX_BASE_DELAY_MS;
    this.initialDelayMs = INITIAL_DELAY_MS;
    this.maxBufferMs = MAX_BUFFER_MS;
    this.alpha = DEFAULT_EMA_ALPHA;
    this.playbackLeadMs = PLAYBACK_LEAD_MS;
    this.maxStepChangeMs = MAX_STEP_CHANGE_MS;
    this.currentBaseDelayMs = INITIAL_DELAY_MS;
    this.configure(options);
  }

  configure(options?: DelayEstimatorOptions): void {
    this.minDelayMs = options?.minDelayMs ?? MIN_BASE_DELAY_MS;
    this.maxDelayMs = options?.maxDelayMs ?? MAX_BASE_DELAY_MS;
    this.initialDelayMs = options?.initialDelayMs ?? INITIAL_DELAY_MS;
    this.maxBufferMs = options?.maxBufferMs ?? MAX_BUFFER_MS;
    this.alpha = options?.alpha ?? DEFAULT_EMA_ALPHA;
    this.playbackLeadMs = options?.playbackLeadMs ?? PLAYBACK_LEAD_MS;
    this.maxStepChangeMs = options?.maxStepChangeMs ?? MAX_STEP_CHANGE_MS;
    this.reset();
  }

  getBaseDelayMs(): number {
    return this.currentBaseDelayMs;
  }

  getInitialDelayMs(): number {
    return this.initialDelayMs;
  }

  getMaxBufferMs(): number {
    return this.maxBufferMs;
  }

  getSampleCount(): number {
    return this.sampleCount;
  }

  reset(): void {
    this.currentBaseDelayMs = Math.round(
      clamp(this.initialDelayMs, this.minDelayMs, this.maxDelayMs),
    );
    this.sampleCount = 0;
  }

  /**
   * Feeds a segment's server pipeline latency (in seconds) and returns the
   * smoothed, bounded base delay estimate in milliseconds.
   */
  recordSegment(totalS: number): number {
    if (!Number.isFinite(totalS) || totalS <= 0) {
      return this.currentBaseDelayMs;
    }

    const observedMs = clamp(
      totalS * 1000 + this.playbackLeadMs,
      this.minDelayMs,
      this.maxDelayMs,
    );

    const emaTarget = this.currentBaseDelayMs * (1 - this.alpha) + observedMs * this.alpha;

    const delta = clamp(
      emaTarget - this.currentBaseDelayMs,
      -this.maxStepChangeMs,
      this.maxStepChangeMs,
    );

    this.currentBaseDelayMs = Math.round(
      clamp(this.currentBaseDelayMs + delta, this.minDelayMs, this.maxDelayMs),
    );
    this.sampleCount += 1;
    return this.currentBaseDelayMs;
  }
}
