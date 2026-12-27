import type { SyncMode } from "../shared/config";
import {
  INITIAL_VIDEO_SYNC_STATE,
  type BackgroundToContentMessage,
  type ContentSyncStatusMessage,
  type VideoSyncState,
} from "../shared/messages";
import { computeEffectiveDelayMs, INITIAL_DELAY_MS, MAX_BUFFER_MS } from "../sync/delay-estimator";
import { FrameDelayBuffer, PausableMediaClock, type ClosableFrame } from "../sync/frame-buffer";
import { SyncStabilityMonitor } from "../sync/sync-monitor";
import {
  classifyVideo,
  computeScaledDimensions,
  resolveEffectiveSyncMode,
  type CaptureErrorInfo,
  type VideoMetadataSnapshot,
} from "../sync/video-classifier";

const MAX_CAPTURE_WIDTH = 1280;
const MAX_CAPTURE_HEIGHT = 720;
const MAX_CAPTURE_FPS = 30;
const CPU_MAX_FRAMES = 160;
const LONG_DELAY_MAX_FPS = 20;
const LONG_DELAY_MAX_FRAMES = 480;
const LONG_DELAY_MAX_BYTES = 40 * 1024 * 1024;
const COMPRESSED_JPEG_QUALITY = 0.72;
const STATUS_REPORT_INTERVAL_MS = 1000;
const DOM_RESCAN_DEBOUNCE_MS = 250;
const OVERLAY_ATTR = "data-stood-dub-overlay";

interface CompressedFrame extends ClosableFrame {
  blob: Blob;
  width: number;
  height: number;
}

class VideoSyncController {
  private active = false;
  private syncMode: SyncMode = "auto";
  private syncOffsetMs = 0;
  private baseDelayMs = INITIAL_DELAY_MS;
  private maxBufferMs = MAX_BUFFER_MS;
  private useCompressedBuffer = false;
  private captureError: CaptureErrorInfo | undefined;

  private video: HTMLVideoElement | null = null;
  private canvas: HTMLCanvasElement | null = null;
  private ctx: CanvasRenderingContext2D | null = null;
  private scratchCanvas: HTMLCanvasElement | null = null;
  private scratchCtx: CanvasRenderingContext2D | null = null;
  private compressOffscreen: OffscreenCanvas | null = null;
  private compressOffscreenCtx: OffscreenCanvasRenderingContext2D | null = null;
  private disableOffscreenCanvas = false;
  private parentWithForcedPosition: HTMLElement | null = null;
  private originalParentPosition = "";
  private resizeObserver: ResizeObserver | null = null;
  private mutationObserver: MutationObserver | null = null;
  private rescanTimer: number | null = null;

  private readonly mediaClock = new PausableMediaClock();
  private readonly stabilityMonitor = new SyncStabilityMonitor();
  private readonly bitmapBuffer = new FrameDelayBuffer<ImageBitmap>({
    maxBufferMs: MAX_BUFFER_MS,
    maxFrames: CPU_MAX_FRAMES,
    maxFps: MAX_CAPTURE_FPS,
  });
  private readonly compressedBuffer = new FrameDelayBuffer<CompressedFrame>({
    maxBufferMs: MAX_BUFFER_MS,
    maxFrames: LONG_DELAY_MAX_FRAMES,
    maxFps: LONG_DELAY_MAX_FPS,
    maxBytes: LONG_DELAY_MAX_BYTES,
  });

  private captureInFlight = false;
  private decodeInFlight = false;
  private pendingCompressedEntry: CompressedFrame | null = null;
  private lastDecodedCompressedEntry: CompressedFrame | null = null;
  private videoFrameCallbackId: number | null = null;
  private renderRafId: number | null = null;
  private captureGeneration = 0;
  private renderGeneration = 0;

  private currentStatus: VideoSyncState = { ...INITIAL_VIDEO_SYNC_STATE };
  private lastStatusSentMs = 0;
  private lastFpsWindowStartMs = 0;
  private lastFrameCapturedAtMs = 0;
  private capturedInWindow = 0;
  private measuredFps = 0;
  private lastDrawnFrame: ImageBitmap | null = null;
  private ownedDecodedBitmap: ImageBitmap | null = null;
  private isBuffering = false;
  private useScratchFallback = false;

  private syncClockPauseState(rawNowMs = performance.now()): void {
    const shouldPause = Boolean(this.video?.paused) || this.isBuffering;
    if (shouldPause) {
      this.mediaClock.pause(rawNowMs);
    } else {
      this.mediaClock.resume(rawNowMs);
    }
  }

  private readonly onPause = (): void => {
    this.syncClockPauseState();
  };

  private readonly onPlay = (): void => {
    if (this.video && this.video.readyState >= 3) {
      this.isBuffering = false;
    }
    this.syncClockPauseState();
  };

  private readonly onWaiting = (): void => {
    this.isBuffering = true;
    this.syncClockPauseState();
  };

  private readonly onStalled = (): void => {
    if (!this.video || this.video.readyState < 3) {
      this.isBuffering = true;
      this.syncClockPauseState();
    }
  };

  private readonly onPlaying = (): void => {
    const now = performance.now();
    this.isBuffering = false;
    this.lastFrameCapturedAtMs = now;
    this.syncClockPauseState(now);
  };

  private readonly onVideoResize = (): void => {
    this.updateOverlayLayout();
  };

  private readonly onSeeking = (): void => {
    this.clearBufferAndHide();
  };

  private readonly onEmptied = (): void => {
    this.clearBufferAndHide();
    this.captureError = undefined;
    this.evaluateAndReport(true);
  };

  private readonly onEnded = (): void => {
    this.clearBufferAndHide();
    this.evaluateAndReport(true);
  };

  private readonly onDurationChange = (): void => {
    this.evaluateAndReport(true);
  };

  private readonly onLoadedMetadata = (): void => {
    this.captureError = undefined;
    this.evaluateAndReport(true);
    this.updateOverlayLayout();
  };

  private readonly onFullscreenChange = (): void => {
    this.updateOverlayLayout();
  };

  private readonly onWindowResize = (): void => {
    this.updateOverlayLayout();
  };

  start(params: {
    syncMode: SyncMode;
    syncOffsetMs: number;
    baseDelayMs: number;
    maxBufferMs?: number;
  }): void {
    this.syncMode = params.syncMode;
    this.syncOffsetMs = params.syncOffsetMs;
    this.baseDelayMs = params.baseDelayMs;
    this.configureBufferMode(params.maxBufferMs);
    this.captureError = undefined;
    this.isBuffering = false;
    this.stabilityMonitor.reset(performance.now());

    if (!this.active) {
      this.active = true;
      this.installGlobalObservers();
      this.lastFpsWindowStartMs = performance.now();
      this.capturedInWindow = 0;
      this.measuredFps = 0;
    }

    this.attachBestVideo();
    this.lastFrameCapturedAtMs = performance.now();
    this.evaluateAndReport(true);
    this.ensureLoopsRunning();
  }

  update(params: {
    syncMode?: SyncMode;
    syncOffsetMs?: number;
    baseDelayMs?: number;
    maxBufferMs?: number;
  }): void {
    if (params.syncMode !== undefined) {
      this.syncMode = params.syncMode;
    }
    if (params.syncOffsetMs !== undefined) {
      this.syncOffsetMs = params.syncOffsetMs;
    }
    if (params.baseDelayMs !== undefined) {
      this.baseDelayMs = params.baseDelayMs;
    }
    if (params.maxBufferMs !== undefined) {
      this.configureBufferMode(params.maxBufferMs);
    }
    if (!this.active) {
      return;
    }
    if (this.syncMode === "live") {
      this.clearBufferAndHide();
    }
    this.evaluateAndReport(true);
    this.ensureLoopsRunning();
  }

  stop(): void {
    this.active = false;
    this.captureGeneration += 1;
    this.renderGeneration += 1;
    this.stopLoops();
    this.removeGlobalObservers();
    this.detachVideo();
    this.clearBuffersAndDecodedState();
    this.mediaClock.reset(false);
    this.isBuffering = false;
    this.captureError = undefined;
    this.stabilityMonitor.reset();
    this.measuredFps = 0;
    this.currentStatus = { ...INITIAL_VIDEO_SYNC_STATE };
    this.sendStatus(this.currentStatus, true);
  }

  private configureBufferMode(nextMaxBufferMs?: number): void {
    const safeMaxBufferMs =
      typeof nextMaxBufferMs === "number" && Number.isFinite(nextMaxBufferMs) && nextMaxBufferMs > 0
        ? Math.round(nextMaxBufferMs)
        : MAX_BUFFER_MS;
    const shouldCompress = safeMaxBufferMs > MAX_BUFFER_MS;

    if (safeMaxBufferMs === this.maxBufferMs && shouldCompress === this.useCompressedBuffer) {
      return;
    }

    this.maxBufferMs = safeMaxBufferMs;
    this.useCompressedBuffer = shouldCompress;
    this.captureGeneration += 1;
    this.renderGeneration += 1;
    this.clearBuffersAndDecodedState();
    this.mediaClock.reset(Boolean(this.video?.paused), performance.now());

    if (shouldCompress) {
      this.compressedBuffer.reconfigure({
        maxBufferMs: safeMaxBufferMs,
        maxFrames: LONG_DELAY_MAX_FRAMES,
        maxFps: LONG_DELAY_MAX_FPS,
        maxBytes: LONG_DELAY_MAX_BYTES,
      });
    } else {
      this.bitmapBuffer.reconfigure({
        maxBufferMs: safeMaxBufferMs,
        maxFrames: CPU_MAX_FRAMES,
        maxFps: MAX_CAPTURE_FPS,
      });
    }
    this.setCanvasVisible(false);
  }

  private closeOwnedDecodedBitmap(): void {
    if (this.ownedDecodedBitmap) {
      try {
        this.ownedDecodedBitmap.close();
      } catch {
        // Ignore if already closed.
      }
      this.ownedDecodedBitmap = null;
    }
  }

  private clearBuffersAndDecodedState(): void {
    this.bitmapBuffer.clear();
    this.compressedBuffer.clear();
    this.pendingCompressedEntry = null;
    this.lastDecodedCompressedEntry = null;
    this.lastDrawnFrame = null;
    this.closeOwnedDecodedBitmap();
  }

  private getEffectiveDelayMs(): number {
    return computeEffectiveDelayMs(this.baseDelayMs, this.syncOffsetMs, this.maxBufferMs);
  }

  private readVideoMetadata(): VideoMetadataSnapshot | null {
    const v = this.video;
    if (!v || !v.isConnected) {
      return null;
    }

    let seekableRangeS: number | undefined;
    try {
      if (v.seekable && v.seekable.length > 0) {
        const start = v.seekable.start(0);
        const end = v.seekable.end(v.seekable.length - 1);
        if (Number.isFinite(start) && Number.isFinite(end) && end >= start) {
          seekableRangeS = end - start;
        }
      }
    } catch {
      seekableRangeS = undefined;
    }

    return {
      duration: v.duration,
      readyState: v.readyState,
      mediaKeysPresent: Boolean(v.mediaKeys),
      seekableRangeS,
      hasLiveBadge: this.detectLiveBadge(),
      url: window.location.href,
    };
  }

  private detectLiveBadge(): boolean {
    const ytLive = document.querySelector(".ytp-live");
    if (ytLive instanceof HTMLElement && ytLive.offsetParent !== null) {
      const style = window.getComputedStyle(ytLive);
      if (style.display !== "none" && style.visibility !== "hidden") {
        return true;
      }
    }
    const twitchLive = document.querySelector('[data-a-target="player-live-indicator"], .live-indicator-container');
    if (twitchLive instanceof HTMLElement && twitchLive.offsetParent !== null) {
      return true;
    }
    return false;
  }

  private selectBestVideo(): HTMLVideoElement | null {
    const videos = Array.from(document.querySelectorAll("video"));
    let best: HTMLVideoElement | null = null;
    let bestScore = -1;

    for (const v of videos) {
      if (!v.isConnected) continue;
      const rect = v.getBoundingClientRect();
      if (rect.width < 120 || rect.height < 80) continue;
      const style = window.getComputedStyle(v);
      if (style.display === "none" || style.visibility === "hidden" || style.opacity === "0") {
        continue;
      }

      const area = rect.width * rect.height;
      const playingBonus = !v.paused && !v.ended ? 1_000_000 : 0;
      const readyBonus = v.readyState >= 2 ? 100_000 : 0;
      const score = area + playingBonus + readyBonus;
      if (score > bestScore) {
        bestScore = score;
        best = v;
      }
    }

    return best;
  }

  private attachBestVideo(): void {
    const candidate = this.selectBestVideo();
    if (candidate === this.video) {
      this.updateOverlayLayout();
      return;
    }
    this.detachVideo();
    if (!candidate) {
      return;
    }

    this.video = candidate;
    this.captureError = undefined;
    this.isBuffering = false;
    const now = performance.now();
    this.stabilityMonitor.reset(now);
    this.mediaClock.reset(candidate.paused, now);

    candidate.addEventListener("pause", this.onPause);
    candidate.addEventListener("play", this.onPlay);
    candidate.addEventListener("waiting", this.onWaiting);
    candidate.addEventListener("stalled", this.onStalled);
    candidate.addEventListener("playing", this.onPlaying);
    candidate.addEventListener("resize", this.onVideoResize);
    candidate.addEventListener("seeking", this.onSeeking);
    candidate.addEventListener("emptied", this.onEmptied);
    candidate.addEventListener("ended", this.onEnded);
    candidate.addEventListener("durationchange", this.onDurationChange);
    candidate.addEventListener("loadedmetadata", this.onLoadedMetadata);

    this.createOverlay(candidate);
    if (this.active) {
      this.scheduleCapture();
    }
  }

  private detachVideo(): void {
    if (this.resizeObserver) {
      this.resizeObserver.disconnect();
      this.resizeObserver = null;
    }
    if (this.video) {
      if (this.videoFrameCallbackId !== null && typeof this.video.cancelVideoFrameCallback === "function") {
        try {
          this.video.cancelVideoFrameCallback(this.videoFrameCallbackId);
        } catch {
          // Ignore.
        }
        this.videoFrameCallbackId = null;
      }
      this.video.removeEventListener("pause", this.onPause);
      this.video.removeEventListener("play", this.onPlay);
      this.video.removeEventListener("waiting", this.onWaiting);
      this.video.removeEventListener("stalled", this.onStalled);
      this.video.removeEventListener("playing", this.onPlaying);
      this.video.removeEventListener("resize", this.onVideoResize);
      this.video.removeEventListener("seeking", this.onSeeking);
      this.video.removeEventListener("emptied", this.onEmptied);
      this.video.removeEventListener("ended", this.onEnded);
      this.video.removeEventListener("durationchange", this.onDurationChange);
      this.video.removeEventListener("loadedmetadata", this.onLoadedMetadata);
      this.video = null;
    }
    if (this.canvas) {
      this.canvas.remove();
      this.canvas = null;
      this.ctx = null;
    }
    if (this.parentWithForcedPosition) {
      this.parentWithForcedPosition.style.position = this.originalParentPosition;
      this.parentWithForcedPosition = null;
      this.originalParentPosition = "";
    }
    this.captureGeneration += 1;
    this.renderGeneration += 1;
    this.clearBuffersAndDecodedState();
    this.mediaClock.reset(false);
    this.isBuffering = false;
    this.stabilityMonitor.reset();
    this.measuredFps = 0;
    this.capturedInWindow = 0;
    this.useScratchFallback = false;
  }

  private createOverlay(video: HTMLVideoElement): void {
    const parent = video.parentElement;
    if (!parent) {
      return;
    }

    // Remove any stale overlay inside the same parent.
    parent.querySelectorAll(`canvas[${OVERLAY_ATTR}]`).forEach((el) => el.remove());

    // Ensure parent acts as the positioning anchor for our absolute overlay.
    if (window.getComputedStyle(parent).position === "static") {
      this.parentWithForcedPosition = parent;
      this.originalParentPosition = parent.style.position;
      parent.style.position = "relative";
    }

    const canvas = document.createElement("canvas");
    canvas.setAttribute(OVERLAY_ATTR, "1");
    canvas.style.position = "absolute";
    canvas.style.pointerEvents = "none";
    canvas.style.background = "transparent";
    canvas.style.display = "none";
    canvas.style.objectFit = "contain";
    canvas.style.zIndex = "1";

    // Place right after the <video> so player controls that follow in DOM stay above it.
    if (video.nextSibling) {
      parent.insertBefore(canvas, video.nextSibling);
    } else {
      parent.appendChild(canvas);
    }

    this.canvas = canvas;
    this.ctx = canvas.getContext("2d", { alpha: false });

    if (typeof ResizeObserver !== "undefined") {
      this.resizeObserver = new ResizeObserver(() => this.updateOverlayLayout());
      this.resizeObserver.observe(video);
      this.resizeObserver.observe(parent);
    }

    this.updateOverlayLayout();
  }

  private updateOverlayLayout(): void {
    const video = this.video;
    const canvas = this.canvas;
    if (!video || !canvas || !canvas.parentElement) {
      return;
    }

    const videoRect = video.getBoundingClientRect();
    const parentRect = canvas.parentElement.getBoundingClientRect();

    if (videoRect.width > 0 && videoRect.height > 0 && parentRect.width > 0 && parentRect.height > 0) {
      canvas.style.left = `${videoRect.left - parentRect.left}px`;
      canvas.style.top = `${videoRect.top - parentRect.top}px`;
      canvas.style.width = `${videoRect.width}px`;
      canvas.style.height = `${videoRect.height}px`;
    } else {
      canvas.style.left = `${video.offsetLeft}px`;
      canvas.style.top = `${video.offsetTop}px`;
      canvas.style.width = `${video.clientWidth}px`;
      canvas.style.height = `${video.clientHeight}px`;
    }
  }

  private setCanvasVisible(visible: boolean): void {
    if (!this.canvas) return;
    const target = visible ? "block" : "none";
    if (this.canvas.style.display !== target) {
      this.canvas.style.display = target;
    }
  }

  private clearBufferAndHide(): void {
    this.captureGeneration += 1;
    this.renderGeneration += 1;
    this.clearBuffersAndDecodedState();
    this.mediaClock.reset(Boolean(this.video?.paused), performance.now());
    this.setCanvasVisible(false);
  }

  private installGlobalObservers(): void {
    document.addEventListener("fullscreenchange", this.onFullscreenChange);
    window.addEventListener("resize", this.onWindowResize);

    if (typeof MutationObserver !== "undefined" && document.documentElement) {
      this.mutationObserver = new MutationObserver(() => {
        if (!this.active) return;
        if (this.rescanTimer !== null) {
          window.clearTimeout(this.rescanTimer);
        }
        this.rescanTimer = window.setTimeout(() => {
          this.rescanTimer = null;
          if (!this.active) return;
          this.attachBestVideo();
          this.evaluateAndReport(false);
        }, DOM_RESCAN_DEBOUNCE_MS);
      });
      this.mutationObserver.observe(document.documentElement, {
        childList: true,
        subtree: true,
      });
    }
  }

  private removeGlobalObservers(): void {
    document.removeEventListener("fullscreenchange", this.onFullscreenChange);
    window.removeEventListener("resize", this.onWindowResize);
    if (this.rescanTimer !== null) {
      window.clearTimeout(this.rescanTimer);
      this.rescanTimer = null;
    }
    if (this.mutationObserver) {
      this.mutationObserver.disconnect();
      this.mutationObserver = null;
    }
  }

  private evaluateAndReport(force: boolean, logicalNowMs?: number): VideoSyncState {
    const metadata = this.readVideoMetadata();
    const classification = classifyVideo(metadata);
    const resolved = resolveEffectiveSyncMode(this.syncMode, classification, this.captureError);
    const rawNow = performance.now();
    const clockNow = logicalNowMs ?? this.mediaClock.now(rawNow);
    const bufferedMs = this.useCompressedBuffer
      ? this.compressedBuffer.getBufferedMs(clockNow)
      : this.bitmapBuffer.getBufferedMs(clockNow);

    const nextStatus: VideoSyncState = {
      active: this.active,
      effectiveMode: resolved.effectiveMode,
      reason: resolved.reason,
      targetDelayMs: resolved.effectiveMode === "sync" ? this.getEffectiveDelayMs() : 0,
      bufferedMs: resolved.effectiveMode === "sync" ? bufferedMs : 0,
      fps: resolved.effectiveMode === "sync" ? this.measuredFps : 0,
      isLiveDetected: resolved.isLiveDetected,
    };

    if (resolved.effectiveMode === "live") {
      if (this.currentStatus.effectiveMode === "sync") {
        this.clearBufferAndHide();
      } else {
        this.setCanvasVisible(false);
      }
    }

    const changed =
      nextStatus.active !== this.currentStatus.active ||
      nextStatus.effectiveMode !== this.currentStatus.effectiveMode ||
      nextStatus.reason !== this.currentStatus.reason ||
      nextStatus.isLiveDetected !== this.currentStatus.isLiveDetected ||
      (nextStatus.bufferedMs > 0) !== (this.currentStatus.bufferedMs > 0) ||
      Math.abs(nextStatus.targetDelayMs - this.currentStatus.targetDelayMs) >= 50 ||
      Math.abs(nextStatus.fps - this.currentStatus.fps) >= 5;

    this.currentStatus = nextStatus;
    if (force || changed || rawNow - this.lastStatusSentMs >= STATUS_REPORT_INTERVAL_MS) {
      this.sendStatus(nextStatus, force || changed);
    }
    return nextStatus;
  }

  private sendStatus(status: VideoSyncState, immediate: boolean): void {
    const now = performance.now();
    if (!immediate && now - this.lastStatusSentMs < STATUS_REPORT_INTERVAL_MS) {
      return;
    }
    this.lastStatusSentMs = now;
    const message: ContentSyncStatusMessage = {
      type: "CONTENT_SYNC_STATUS",
      status,
    };
    try {
      chrome.runtime.sendMessage(message).catch(() => {
        // Service worker might be restarting or inactive.
      });
    } catch {
      // Extension context invalidated.
    }
  }

  private ensureLoopsRunning(): void {
    if (!this.active) return;

    if (this.renderRafId === null) {
      this.renderRafId = window.requestAnimationFrame(this.renderLoop);
    }
    this.scheduleCapture();
  }

  private stopLoops(): void {
    if (this.renderRafId !== null) {
      window.cancelAnimationFrame(this.renderRafId);
      this.renderRafId = null;
    }
    if (this.video && this.videoFrameCallbackId !== null && typeof this.video.cancelVideoFrameCallback === "function") {
      try {
        this.video.cancelVideoFrameCallback(this.videoFrameCallbackId);
      } catch {
        // Ignore.
      }
    }
    this.videoFrameCallbackId = null;
  }

  private scheduleCapture(): void {
    if (!this.active) return;
    if (this.video && typeof this.video.requestVideoFrameCallback === "function") {
      if (this.videoFrameCallbackId !== null) return;
      this.videoFrameCallbackId = this.video.requestVideoFrameCallback(() => {
        this.videoFrameCallbackId = null;
        this.onCaptureTick(performance.now());
        this.scheduleCapture();
      });
    }
  }

  private ensureScratchCanvas(width: number, height: number): CanvasRenderingContext2D {
    if (!this.scratchCanvas) {
      this.scratchCanvas = document.createElement("canvas");
      this.scratchCtx = this.scratchCanvas.getContext("2d", { alpha: false });
    }
    if (!this.scratchCanvas || !this.scratchCtx) {
      throw new Error("Could not create scratch canvas for video capture.");
    }
    if (this.scratchCanvas.width !== width || this.scratchCanvas.height !== height) {
      this.scratchCanvas.width = width;
      this.scratchCanvas.height = height;
    }
    return this.scratchCtx;
  }

  private async captureFrameBitmap(
    videoEl: HTMLVideoElement,
    width: number,
    height: number,
  ): Promise<ImageBitmap> {
    if (!this.useScratchFallback) {
      try {
        return await createImageBitmap(videoEl, {
          resizeWidth: width,
          resizeHeight: height,
          resizeQuality: "medium",
        });
      } catch (err) {
        const name = err instanceof DOMException || err instanceof Error ? err.name : "";
        if (name === "SecurityError") {
          throw err;
        }
        // Fallback to auxiliary canvas draw for drivers/browsers where resize options fail.
        this.useScratchFallback = true;
      }
    }

    const ctx = this.ensureScratchCanvas(width, height);
    ctx.drawImage(videoEl, 0, 0, width, height);
    return await createImageBitmap(this.scratchCanvas!);
  }

  private async captureCompressedFrame(
    videoEl: HTMLVideoElement,
    width: number,
    height: number,
  ): Promise<CompressedFrame> {
    if (!this.disableOffscreenCanvas && typeof OffscreenCanvas !== "undefined") {
      try {
        if (!this.compressOffscreen) {
          this.compressOffscreen = new OffscreenCanvas(width, height);
          this.compressOffscreenCtx = this.compressOffscreen.getContext("2d", { alpha: false });
        }
        if (this.compressOffscreen.width !== width || this.compressOffscreen.height !== height) {
          this.compressOffscreen.width = width;
          this.compressOffscreen.height = height;
        }
        if (!this.compressOffscreenCtx) {
          throw new Error("OffscreenCanvas 2D context unavailable.");
        }
        this.compressOffscreenCtx.drawImage(videoEl, 0, 0, width, height);
        const blob = await this.compressOffscreen.convertToBlob({
          type: "image/jpeg",
          quality: COMPRESSED_JPEG_QUALITY,
        });
        return { blob, width, height };
      } catch (err) {
        const name = err instanceof DOMException || err instanceof Error ? err.name : "";
        if (name === "SecurityError") {
          throw err;
        }
        this.disableOffscreenCanvas = true;
      }
    }

    const ctx = this.ensureScratchCanvas(width, height);
    ctx.drawImage(videoEl, 0, 0, width, height);
    const blob = await new Promise<Blob>((resolve, reject) => {
      this.scratchCanvas!.toBlob(
        (result) => {
          if (result) {
            resolve(result);
          } else {
            reject(new Error("Canvas toBlob returned null."));
          }
        },
        "image/jpeg",
        COMPRESSED_JPEG_QUALITY,
      );
    });
    return { blob, width, height };
  }

  private onCaptureTick(rawNowMs: number): void {
    if (!this.active || !this.video || this.currentStatus.effectiveMode !== "sync") {
      return;
    }
    if (this.video.paused || this.video.ended || this.video.seeking || this.video.readyState < 2) {
      return;
    }
    const logicalNowMs = this.mediaClock.now(rawNowMs);
    const shouldCapture = this.useCompressedBuffer
      ? this.compressedBuffer.shouldCapture(logicalNowMs)
      : this.bitmapBuffer.shouldCapture(logicalNowMs);
    if (this.captureInFlight || !shouldCapture) {
      return;
    }

    const { width, height } = computeScaledDimensions(
      this.video.videoWidth,
      this.video.videoHeight,
      MAX_CAPTURE_WIDTH,
      MAX_CAPTURE_HEIGHT,
    );
    if (width <= 0 || height <= 0) {
      return;
    }

    this.captureInFlight = true;
    const generation = this.captureGeneration;
    const videoEl = this.video;

    if (this.useCompressedBuffer) {
      this.captureCompressedFrame(videoEl, width, height)
        .then((entry) => {
          this.stabilityMonitor.recordCaptureSuccess(rawNowMs);
          if (this.isBuffering && !videoEl.paused && videoEl.readyState >= 2) {
            this.isBuffering = false;
            this.syncClockPauseState(rawNowMs);
          }
          if (!this.active || generation !== this.captureGeneration || this.currentStatus.effectiveMode !== "sync") {
            return;
          }
          this.compressedBuffer.push(logicalNowMs, entry, entry.blob.size);
          this.lastFrameCapturedAtMs = rawNowMs;
          this.recordCapturedFrame(rawNowMs);
        })
        .catch((err: unknown) => {
          this.handleCaptureError(err, videoEl);
        })
        .finally(() => {
          this.captureInFlight = false;
        });
      return;
    }

    this.captureFrameBitmap(videoEl, width, height)
      .then((bitmap) => {
        this.stabilityMonitor.recordCaptureSuccess(rawNowMs);
        if (this.isBuffering && !videoEl.paused && videoEl.readyState >= 2) {
          this.isBuffering = false;
          this.syncClockPauseState(rawNowMs);
        }
        if (!this.active || generation !== this.captureGeneration || this.currentStatus.effectiveMode !== "sync") {
          bitmap.close();
          return;
        }
        this.bitmapBuffer.push(logicalNowMs, bitmap);
        this.lastFrameCapturedAtMs = rawNowMs;
        this.recordCapturedFrame(rawNowMs);
      })
      .catch((err: unknown) => {
        this.handleCaptureError(err, videoEl);
      })
      .finally(() => {
        this.captureInFlight = false;
      });
  }

  private scheduleCompressedDecode(entry: CompressedFrame): void {
    if (entry === this.lastDecodedCompressedEntry && !this.decodeInFlight) {
      return;
    }
    if (this.decodeInFlight) {
      this.pendingCompressedEntry = entry;
      return;
    }

    this.decodeInFlight = true;
    this.pendingCompressedEntry = null;
    this.lastDecodedCompressedEntry = entry;
    const generation = this.renderGeneration;

    createImageBitmap(entry.blob)
      .then((bitmap) => {
        if (
          !this.active ||
          generation !== this.renderGeneration ||
          this.currentStatus.effectiveMode !== "sync" ||
          !this.canvas ||
          !this.ctx
        ) {
          bitmap.close();
          return;
        }
        this.stabilityMonitor.recordDecodeSuccess();
        this.updateOverlayLayout();
        if (this.canvas.width !== bitmap.width || this.canvas.height !== bitmap.height) {
          this.canvas.width = bitmap.width;
          this.canvas.height = bitmap.height;
        }
        this.ctx.drawImage(bitmap, 0, 0, this.canvas.width, this.canvas.height);
        this.closeOwnedDecodedBitmap();
        this.ownedDecodedBitmap = bitmap;
        this.lastDrawnFrame = bitmap;
        this.setCanvasVisible(true);
      })
      .catch(() => {
        const degraded = this.stabilityMonitor.recordDecodeError();
        if (degraded) {
          this.captureError = degraded;
          this.clearBufferAndHide();
          this.evaluateAndReport(true);
        }
      })
      .finally(() => {
        this.decodeInFlight = false;
        if (
          this.pendingCompressedEntry &&
          this.active &&
          generation === this.renderGeneration &&
          this.currentStatus.effectiveMode === "sync"
        ) {
          const next = this.pendingCompressedEntry;
          this.pendingCompressedEntry = null;
          this.scheduleCompressedDecode(next);
        }
      });
  }

  private handleCaptureError(err: unknown, videoEl: HTMLVideoElement): void {
    const name = err instanceof DOMException || err instanceof Error ? err.name : "";
    const degraded = this.stabilityMonitor.recordCaptureError(
      name === "SecurityError",
      Boolean(videoEl.mediaKeys),
    );
    if (degraded) {
      this.captureError = degraded;
      this.clearBufferAndHide();
      this.evaluateAndReport(true);
    }
  }

  private recordCapturedFrame(nowMs: number): void {
    this.capturedInWindow += 1;
    const elapsed = nowMs - this.lastFpsWindowStartMs;
    if (elapsed >= 1000) {
      this.measuredFps = Math.round((this.capturedInWindow * 1000) / elapsed);
      this.capturedInWindow = 0;
      this.lastFpsWindowStartMs = nowMs;
    }
  }

  private readonly renderLoop = (): void => {
    this.renderRafId = null;
    if (!this.active) {
      return;
    }

    if (this.video && !this.video.isConnected) {
      this.attachBestVideo();
    }

    const rawNowMs = performance.now();
    const logicalNowMs = this.mediaClock.now(rawNowMs);

    const isActivelyPlaying = Boolean(
      this.video &&
        !this.video.paused &&
        !this.video.ended &&
        !this.video.seeking &&
        !this.isBuffering &&
        this.video.readyState >= 2,
    );

    if (this.currentStatus.effectiveMode === "sync") {
      const starved = this.stabilityMonitor.checkStarvation(rawNowMs, isActivelyPlaying);
      if (starved) {
        this.captureError = starved;
        this.clearBufferAndHide();
        this.evaluateAndReport(true, logicalNowMs);
      }
    }

    // Capture fallback if requestVideoFrameCallback is unavailable or stalled while playing.
    if (
      isActivelyPlaying &&
      this.video &&
      (typeof this.video.requestVideoFrameCallback !== "function" ||
        rawNowMs - this.lastFrameCapturedAtMs > 500)
    ) {
      this.onCaptureTick(rawNowMs);
    }

    const status = this.evaluateAndReport(false, logicalNowMs);
    if (status.effectiveMode === "sync" && this.canvas && this.ctx && this.video) {
      const effectiveDelayMs = this.getEffectiveDelayMs();
      if (this.useCompressedBuffer) {
        const entry = this.compressedBuffer.consumeForRender(logicalNowMs, effectiveDelayMs);
        if (entry) {
          if (entry !== this.lastDecodedCompressedEntry) {
            this.scheduleCompressedDecode(entry);
          } else if (this.ownedDecodedBitmap) {
            this.updateOverlayLayout();
            this.setCanvasVisible(true);
          }
        } else if (!this.compressedBuffer.hasRenderedFrame() && !this.ownedDecodedBitmap) {
          this.setCanvasVisible(false);
        }
      } else {
        const frame = this.bitmapBuffer.consumeForRender(logicalNowMs, effectiveDelayMs);
        if (frame) {
          this.updateOverlayLayout();
          if (this.canvas.width !== frame.width || this.canvas.height !== frame.height) {
            this.canvas.width = frame.width;
            this.canvas.height = frame.height;
          }
          if (frame !== this.lastDrawnFrame) {
            this.ctx.drawImage(frame, 0, 0, this.canvas.width, this.canvas.height);
            this.lastDrawnFrame = frame;
          }
          this.setCanvasVisible(true);
        } else if (!this.bitmapBuffer.hasRenderedFrame()) {
          this.setCanvasVisible(false);
        }
      }
    }

    this.renderRafId = window.requestAnimationFrame(this.renderLoop);
  };
}

const CONTROLLER_KEY = "__stoodDubVideoSyncController";
type GlobalWithController = typeof globalThis & {
  [CONTROLLER_KEY]?: VideoSyncController;
};

const globalScope = globalThis as GlobalWithController;

if (!globalScope[CONTROLLER_KEY]) {
  const controller = new VideoSyncController();
  globalScope[CONTROLLER_KEY] = controller;

  chrome.runtime.onMessage.addListener((message: unknown) => {
    if (!message || typeof message !== "object" || !("type" in message)) {
      return false;
    }
    const msg = message as BackgroundToContentMessage;
    switch (msg.type) {
      case "CONTENT_SYNC_START":
        controller.start({
          syncMode: msg.syncMode,
          syncOffsetMs: msg.syncOffsetMs,
          baseDelayMs: msg.baseDelayMs,
          maxBufferMs: msg.maxBufferMs,
        });
        break;
      case "CONTENT_SYNC_UPDATE":
        controller.update({
          syncMode: msg.syncMode,
          syncOffsetMs: msg.syncOffsetMs,
          baseDelayMs: msg.baseDelayMs,
          maxBufferMs: msg.maxBufferMs,
        });
        break;
      case "CONTENT_SYNC_STOP":
        controller.stop();
        break;
      default:
        break;
    }
    return false;
  });
}
