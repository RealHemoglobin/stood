export const INITIAL_DELAY_MS = 2500;
export const MIN_BASE_DELAY_MS = 1200;
export const MAX_BASE_DELAY_MS = 4500;
export const MAX_BUFFER_MS = 5000;
export const PLAYBACK_LEAD_MS = 250;
export const DEFAULT_EMA_ALPHA = 0.25;
export const MAX_STEP_CHANGE_MS = 500;

function clamp(value: number, min: number, max: number): number {
  if (!Number.isFinite(value)) {
    return min;
  }
  return Math.max(min, Math.min(max, value));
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
  private readonly alpha: number;
  private readonly minDelayMs: number;
  private readonly maxDelayMs: number;
  private readonly playbackLeadMs: number;
  private readonly maxStepChangeMs: number;

  constructor(options?: {
    initialDelayMs?: number;
    alpha?: number;
    minDelayMs?: number;
    maxDelayMs?: number;
    playbackLeadMs?: number;
    maxStepChangeMs?: number;
  }) {
    this.minDelayMs = options?.minDelayMs ?? MIN_BASE_DELAY_MS;
    this.maxDelayMs = options?.maxDelayMs ?? MAX_BASE_DELAY_MS;
    this.alpha = options?.alpha ?? DEFAULT_EMA_ALPHA;
    this.playbackLeadMs = options?.playbackLeadMs ?? PLAYBACK_LEAD_MS;
    this.maxStepChangeMs = options?.maxStepChangeMs ?? MAX_STEP_CHANGE_MS;
    this.currentBaseDelayMs = Math.round(
      clamp(options?.initialDelayMs ?? INITIAL_DELAY_MS, this.minDelayMs, this.maxDelayMs),
    );
  }

  getBaseDelayMs(): number {
    return this.currentBaseDelayMs;
  }

  getSampleCount(): number {
    return this.sampleCount;
  }

  reset(): void {
    this.currentBaseDelayMs = Math.round(clamp(INITIAL_DELAY_MS, this.minDelayMs, this.maxDelayMs));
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
