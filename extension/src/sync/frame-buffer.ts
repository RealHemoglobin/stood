export interface ClosableFrame {
  close?: () => void;
}

interface BufferedFrame<TFrame extends ClosableFrame> {
  timestampMs: number;
  frame: TFrame;
}

export interface FrameDelayBufferOptions {
  maxBufferMs?: number;
  maxFrames?: number;
  maxFps?: number;
}

export const DEFAULT_MAX_BUFFER_MS = 5000;
export const DEFAULT_MAX_FRAMES = 160;
export const DEFAULT_MAX_FPS = 30;

function closeFrame(frame: ClosableFrame | null | undefined): void {
  if (frame && typeof frame.close === "function") {
    try {
      frame.close();
    } catch {
      // Ignore errors if already closed.
    }
  }
}

export class FrameDelayBuffer<TFrame extends ClosableFrame> {
  private readonly maxBufferMs: number;
  private readonly maxFrames: number;
  private readonly minCaptureIntervalMs: number;
  private readonly queue: BufferedFrame<TFrame>[] = [];
  private lastCaptureMs: number | null = null;
  private lastRendered: BufferedFrame<TFrame> | null = null;

  constructor(options?: FrameDelayBufferOptions) {
    this.maxBufferMs = options?.maxBufferMs ?? DEFAULT_MAX_BUFFER_MS;
    this.maxFrames = options?.maxFrames ?? DEFAULT_MAX_FRAMES;
    const maxFps = options?.maxFps ?? DEFAULT_MAX_FPS;
    this.minCaptureIntervalMs = maxFps > 0 ? 1000 / maxFps : 0;
  }

  size(): number {
    return this.queue.length;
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

  push(timestampMs: number, frame: TFrame): void {
    if (!Number.isFinite(timestampMs)) {
      closeFrame(frame);
      return;
    }

    // If timestamps jump backwards (e.g. seek/clock reset), drop old queued frames.
    if (this.queue.length > 0 && timestampMs < this.queue[this.queue.length - 1].timestampMs) {
      this.clearQueueOnly();
    }

    this.queue.push({ timestampMs, frame });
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
      const distNext = Math.abs(this.queue[chosenIdx + 1].timestampMs - targetTimeMs);
      if (distNext < distCurrent && distNext <= this.minCaptureIntervalMs * 0.5) {
        chosenIdx += 1;
      }
    }

    // Discard and close all frames strictly before chosenIdx.
    for (let i = 0; i < chosenIdx; i += 1) {
      closeFrame(this.queue[i].frame);
    }

    const nextEntry = this.queue[chosenIdx];
    this.queue.splice(0, chosenIdx + 1);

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
  }

  private pruneExpired(referenceNowMs: number): void {
    const cutoffMs = referenceNowMs - this.maxBufferMs;
    while (this.queue.length > 0 && this.queue[0].timestampMs < cutoffMs) {
      const removed = this.queue.shift();
      closeFrame(removed?.frame);
    }
    while (this.queue.length > this.maxFrames) {
      const removed = this.queue.shift();
      closeFrame(removed?.frame);
    }
  }
}
