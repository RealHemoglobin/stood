export interface ClosableFrame {
  close?: () => void;
}

interface BufferedFrame<TFrame extends ClosableFrame> {
  timestampMs: number;
  frame: TFrame;
  byteSize: number;
}

export interface FrameDelayBufferOptions {
  maxBufferMs?: number;
  maxFrames?: number;
  maxFps?: number;
  maxBytes?: number;
}

export const DEFAULT_MAX_BUFFER_MS = 5000;
export const DEFAULT_MAX_FRAMES = 160;
export const DEFAULT_MAX_FPS = 30;
export const DEFAULT_MAX_BYTES = 0;

function closeFrame(frame: ClosableFrame | null | undefined): void {
  if (frame && typeof frame.close === "function") {
    try {
      frame.close();
    } catch {
      // Ignore errors if already closed.
    }
  }
}

function normalizeByteSize(byteSize: number | undefined): number {
  if (typeof byteSize !== "number" || !Number.isFinite(byteSize) || byteSize <= 0) {
    return 0;
  }
  return Math.round(byteSize);
}

/**
 * Translates raw monotonic timestamps (e.g. performance.now()) into a logical
 * media clock that freezes while the <video> is paused, preventing buffered
 * frames from expiring during user pauses.
 */
export class PausableMediaClock {
  private paused = false;
  private pauseStartedAtMs: number | null = null;
  private pausedAccumulatedMs = 0;
  private lastLogicalMs = 0;

  now(rawNowMs: number): number {
    if (!Number.isFinite(rawNowMs)) {
      return this.lastLogicalMs;
    }
    if (this.paused) {
      if (this.pauseStartedAtMs === null) {
        this.pauseStartedAtMs = rawNowMs;
      }
      this.lastLogicalMs = Math.max(0, this.pauseStartedAtMs - this.pausedAccumulatedMs);
      return this.lastLogicalMs;
    }
    this.lastLogicalMs = Math.max(0, rawNowMs - this.pausedAccumulatedMs);
    return this.lastLogicalMs;
  }

  pause(rawNowMs: number): void {
    if (this.paused) {
      return;
    }
    this.paused = true;
    this.pauseStartedAtMs = Number.isFinite(rawNowMs) ? rawNowMs : null;
  }

  resume(rawNowMs: number): void {
    if (!this.paused) {
      return;
    }
    if (this.pauseStartedAtMs !== null && Number.isFinite(rawNowMs) && rawNowMs >= this.pauseStartedAtMs) {
      this.pausedAccumulatedMs += rawNowMs - this.pauseStartedAtMs;
    }
    this.paused = false;
    this.pauseStartedAtMs = null;
  }

  isPaused(): boolean {
    return this.paused;
  }

  reset(isCurrentlyPaused = false, rawNowMs?: number): void {
    this.pausedAccumulatedMs = 0;
    this.paused = isCurrentlyPaused;
    this.pauseStartedAtMs = isCurrentlyPaused && typeof rawNowMs === "number" && Number.isFinite(rawNowMs)
      ? rawNowMs
      : null;
    this.lastLogicalMs = typeof rawNowMs === "number" && Number.isFinite(rawNowMs)
      ? Math.max(0, rawNowMs)
      : 0;
  }
}

export class FrameDelayBuffer<TFrame extends ClosableFrame> {
  private maxBufferMs: number;
  private maxFrames: number;
  private maxBytes: number;
  private minCaptureIntervalMs: number;
  private readonly queue: BufferedFrame<TFrame>[] = [];
  private totalBytes = 0;
  private lastCaptureMs: number | null = null;
  private lastRendered: BufferedFrame<TFrame> | null = null;

  constructor(options?: FrameDelayBufferOptions) {
    this.maxBufferMs = options?.maxBufferMs ?? DEFAULT_MAX_BUFFER_MS;
    this.maxFrames = options?.maxFrames ?? DEFAULT_MAX_FRAMES;
    this.maxBytes = normalizeByteSize(options?.maxBytes ?? DEFAULT_MAX_BYTES);
    const maxFps = options?.maxFps ?? DEFAULT_MAX_FPS;
    this.minCaptureIntervalMs = maxFps > 0 ? 1000 / maxFps : 0;
  }

  reconfigure(options: FrameDelayBufferOptions): void {
    this.clear();
    if (options.maxBufferMs !== undefined) {
      this.maxBufferMs = options.maxBufferMs;
    }
    if (options.maxFrames !== undefined) {
      this.maxFrames = options.maxFrames;
    }
    if (options.maxBytes !== undefined) {
      this.maxBytes = normalizeByteSize(options.maxBytes);
    }
    if (options.maxFps !== undefined) {
      this.minCaptureIntervalMs = options.maxFps > 0 ? 1000 / options.maxFps : 0;
    }
  }

  size(): number {
    return this.queue.length;
  }

  getBufferedBytes(): number {
    return this.totalBytes;
  }

  hasRenderedFrame(): boolean {
    return this.lastRendered !== null;
  }

  shouldCapture(nowMs: number): boolean {
    if (!Number.isFinite(nowMs)) {
      return false;
    }
    if (this.lastCaptureMs === null) {
      return true;
    }
    // Handle non-monotonic clocks safely
    if (nowMs < this.lastCaptureMs) {
      return true;
    }
    // Slight tolerance (0.5 ms) so 30fps callbacks don't skip frames unnecessarily.
    return nowMs - this.lastCaptureMs >= this.minCaptureIntervalMs - 0.5;
  }

  push(timestampMs: number, frame: TFrame, byteSize = 0): void {
    if (!Number.isFinite(timestampMs)) {
      closeFrame(frame);
      return;
    }

    // If timestamps jump backwards (e.g. seek/clock reset), drop old queued frames.
    if (this.queue.length > 0 && timestampMs < this.queue[this.queue.length - 1].timestampMs) {
      this.clearQueueOnly();
    }

    const safeBytes = normalizeByteSize(byteSize);
    this.queue.push({ timestampMs, frame, byteSize: safeBytes });
    this.totalBytes += safeBytes;
    this.lastCaptureMs = timestampMs;
    this.pruneExpired(timestampMs);
  }

  /**
   * Returns the frame closest to (nowMs - delayMs) without closing the currently
   * retained frame until a newer one replaces it or clear() is called.
   * Any older frames that will never be rendered again are closed and evicted.
   */
  consumeForRender(nowMs: number, delayMs: number): TFrame | null {
    if (!Number.isFinite(nowMs)) {
      return this.lastRendered?.frame ?? null;
    }

    const safeDelay = Number.isFinite(delayMs) ? Math.max(0, Math.min(this.maxBufferMs, delayMs)) : 0;
    const targetTimeMs = nowMs - safeDelay;

    if (this.queue.length === 0) {
      return this.lastRendered?.frame ?? null;
    }

    // Evict frames strictly older than maxBufferMs from nowMs.
    this.pruneExpired(nowMs);
    if (this.queue.length === 0) {
      return this.lastRendered?.frame ?? null;
    }

    // If even the oldest queued frame is newer than targetTimeMs, the buffer is still filling.
    if (this.queue[0].timestampMs > targetTimeMs) {
      return this.lastRendered?.frame ?? null;
    }

    // Find the latest frame whose timestampMs <= targetTimeMs.
    let chosenIdx = 0;
    for (let i = 1; i < this.queue.length; i += 1) {
      if (this.queue[i].timestampMs <= targetTimeMs) {
        chosenIdx = i;
      } else {
        break;
      }
    }

    // Prefer the next frame only if it is significantly closer to targetTimeMs.
    if (chosenIdx + 1 < this.queue.length) {
      const distCurrent = Math.abs(targetTimeMs - this.queue[chosenIdx].timestampMs);
      const distNext = Math.abs(targetTimeMs - this.queue[chosenIdx + 1].timestampMs);
      if (distNext < distCurrent && distNext <= this.minCaptureIntervalMs * 0.5) {
        chosenIdx += 1;
      }
    }

    // Discard and close all frames strictly before chosenIdx.
    for (let i = 0; i < chosenIdx; i += 1) {
      closeFrame(this.queue[i].frame);
    }

    const nextEntry = this.queue[chosenIdx];
    const removed = this.queue.splice(0, chosenIdx + 1);
    for (const entry of removed) {
      this.totalBytes = Math.max(0, this.totalBytes - entry.byteSize);
    }

    if (this.lastRendered && this.lastRendered.frame !== nextEntry.frame) {
      closeFrame(this.lastRendered.frame);
    }
    this.lastRendered = nextEntry;
    return nextEntry.frame;
  }

  getBufferedMs(nowMs?: number): number {
    if (this.queue.length === 0) {
      return 0;
    }
    const oldest = this.queue[0].timestampMs;
    const newest = this.queue[this.queue.length - 1].timestampMs;
    const refEnd = typeof nowMs === "number" && Number.isFinite(nowMs)
      ? Math.max(newest, nowMs)
      : newest;
    return Math.max(0, Math.round(refEnd - oldest));
  }

  clear(): void {
    this.clearQueueOnly();
    if (this.lastRendered) {
      closeFrame(this.lastRendered.frame);
      this.lastRendered = null;
    }
    this.lastCaptureMs = null;
  }

  private clearQueueOnly(): void {
    for (const entry of this.queue) {
      closeFrame(entry.frame);
    }
    this.queue.length = 0;
    this.totalBytes = 0;
  }

  private pruneExpired(referenceNowMs: number): void {
    const cutoffMs = referenceNowMs - this.maxBufferMs;
    while (this.queue.length > 0 && this.queue[0].timestampMs < cutoffMs) {
      const removed = this.queue.shift();
      if (removed) {
        this.totalBytes = Math.max(0, this.totalBytes - removed.byteSize);
        closeFrame(removed.frame);
      }
    }
    while (this.queue.length > this.maxFrames) {
      const removed = this.queue.shift();
      if (removed) {
        this.totalBytes = Math.max(0, this.totalBytes - removed.byteSize);
        closeFrame(removed.frame);
      }
    }
    while (this.maxBytes > 0 && this.queue.length > 0 && this.totalBytes > this.maxBytes) {
      const removed = this.queue.shift();
      if (removed) {
        this.totalBytes = Math.max(0, this.totalBytes - removed.byteSize);
        closeFrame(removed.frame);
      }
    }
  }
}
