import type { CaptureErrorInfo } from "./video-classifier";

export interface SyncStabilityMonitorOptions {
  maxConsecutiveCaptureErrors?: number;
  maxConsecutiveDecodeErrors?: number;
  captureStarvationMs?: number;
}

export const DEFAULT_MAX_CONSECUTIVE_CAPTURE_ERRORS = 5;
export const DEFAULT_MAX_CONSECUTIVE_DECODE_ERRORS = 5;
export const DEFAULT_CAPTURE_STARVATION_MS = 6000;

/**
 * Tracks capture/decode failures and playback capture starvation so continuous
 * live sessions cleanly fall back to "live" mode instead of freezing overlays.
 */
export class SyncStabilityMonitor {
  private readonly maxCaptureErrors: number;
  private readonly maxDecodeErrors: number;
  private readonly captureStarvationMs: number;

  private consecutiveCaptureErrors = 0;
  private consecutiveDecodeErrors = 0;
  private activeWindowStartMs: number | null = null;
  private lastCaptureSuccessMs: number | null = null;

  constructor(options?: SyncStabilityMonitorOptions) {
    this.maxCaptureErrors = options?.maxConsecutiveCaptureErrors ?? DEFAULT_MAX_CONSECUTIVE_CAPTURE_ERRORS;
    this.maxDecodeErrors = options?.maxConsecutiveDecodeErrors ?? DEFAULT_MAX_CONSECUTIVE_DECODE_ERRORS;
    this.captureStarvationMs = options?.captureStarvationMs ?? DEFAULT_CAPTURE_STARVATION_MS;
  }

  reset(nowMs?: number): void {
    this.consecutiveCaptureErrors = 0;
    this.consecutiveDecodeErrors = 0;
    const validNow = typeof nowMs === "number" && Number.isFinite(nowMs) ? nowMs : null;
    this.activeWindowStartMs = validNow;
    this.lastCaptureSuccessMs = validNow;
  }

  recordCaptureSuccess(nowMs: number): void {
    this.consecutiveCaptureErrors = 0;
    if (Number.isFinite(nowMs)) {
      this.lastCaptureSuccessMs = nowMs;
      this.activeWindowStartMs = nowMs;
    }
  }

  recordDecodeSuccess(): void {
    this.consecutiveDecodeErrors = 0;
  }

  recordCaptureError(isSecurityError: boolean, mediaKeysPresent: boolean): CaptureErrorInfo | null {
    if (isSecurityError) {
      return {
        reason: mediaKeysPresent ? "drm_protected" : "cors_blocked",
      };
    }
    this.consecutiveCaptureErrors += 1;
    if (this.consecutiveCaptureErrors >= this.maxCaptureErrors) {
      return { reason: "unsupported" };
    }
    return null;
  }

  recordDecodeError(): CaptureErrorInfo | null {
    this.consecutiveDecodeErrors += 1;
    if (this.consecutiveDecodeErrors >= this.maxDecodeErrors) {
      return { reason: "unsupported" };
    }
    return null;
  }

  /**
   * Checks whether active playback has gone too long without a captured frame.
   * When playback is paused or buffering (`isActivelyPlaying === false`), the
   * starvation timer is suspended so network stalls never trigger false fallbacks.
   */
  checkStarvation(nowMs: number, isActivelyPlaying: boolean): CaptureErrorInfo | null {
    if (!Number.isFinite(nowMs) || !isActivelyPlaying) {
      this.activeWindowStartMs = null;
      return null;
    }

    if (this.activeWindowStartMs === null) {
      this.activeWindowStartMs = nowMs;
      return null;
    }

    const referenceMs =
      this.lastCaptureSuccessMs !== null && this.lastCaptureSuccessMs >= this.activeWindowStartMs
        ? this.lastCaptureSuccessMs
        : this.activeWindowStartMs;

    if (nowMs - referenceMs >= this.captureStarvationMs) {
      return { reason: "unsupported" };
    }

    return null;
  }

  getConsecutiveCaptureErrors(): number {
    return this.consecutiveCaptureErrors;
  }

  getConsecutiveDecodeErrors(): number {
    return this.consecutiveDecodeErrors;
  }
}
