import type { SyncMode } from "../shared/config";
import type { EffectiveSyncMode, VideoSyncReason } from "../shared/messages";

export type VideoKind = "vod" | "live" | "incompatible";

export interface VideoMetadataSnapshot {
  duration: number;
  readyState: number;
  mediaKeysPresent: boolean;
  seekableRangeS?: number;
  hasLiveBadge?: boolean;
  url?: string;
}

export interface VideoClassification {
  kind: VideoKind;
  reason: VideoSyncReason;
}

export interface ResolvedSyncMode {
  effectiveMode: EffectiveSyncMode;
  reason: VideoSyncReason;
  isLiveDetected: boolean;
}

export interface CaptureErrorInfo {
  reason: "drm_protected" | "cors_blocked" | "unsupported";
}

const TWITCH_LIVE_PATH_REGEX = /^\/[a-zA-Z0-9_]+(?:\/)?$/;
const YOUTUBE_LIVE_PATH_REGEX = /^\/live\/[a-zA-Z0-9_-]+/i;

function isLikelyLiveUrl(url: string | undefined): boolean {
  if (!url) return false;
  try {
    const parsed = new URL(url);
    const host = parsed.hostname.toLowerCase();
    if (host.includes("youtube.com") || host.includes("youtu.be")) {
      if (YOUTUBE_LIVE_PATH_REGEX.test(parsed.pathname)) {
        return true;
      }
    }
    if (host === "www.twitch.tv" || host === "twitch.tv") {
      if (
        TWITCH_LIVE_PATH_REGEX.test(parsed.pathname) &&
        !parsed.pathname.startsWith("/videos") &&
        !parsed.pathname.startsWith("/directory")
      ) {
        return true;
      }
    }
  } catch {
    return false;
  }
  return false;
}

export function classifyVideo(metadata: VideoMetadataSnapshot | null): VideoClassification {
  if (!metadata) {
    return { kind: "incompatible", reason: "no_video" };
  }

  if (metadata.mediaKeysPresent) {
    return { kind: "incompatible", reason: "drm_protected" };
  }

  if (metadata.hasLiveBadge) {
    return { kind: "live", reason: "live_stream" };
  }

  if (metadata.duration === Number.POSITIVE_INFINITY) {
    return { kind: "live", reason: "live_stream" };
  }

  if (Number.isNaN(metadata.duration) && metadata.readyState >= 2) {
    return { kind: "live", reason: "live_stream" };
  }

  if (
    !Number.isFinite(metadata.duration) &&
    typeof metadata.seekableRangeS === "number" &&
    metadata.seekableRangeS > 0
  ) {
    return { kind: "live", reason: "live_stream" };
  }

  if (!Number.isFinite(metadata.duration) || metadata.duration <= 0) {
    if (isLikelyLiveUrl(metadata.url)) {
      return { kind: "live", reason: "live_stream" };
    }
    return { kind: "incompatible", reason: "no_video" };
  }

  return { kind: "vod", reason: "ok" };
}

export function resolveEffectiveSyncMode(
  requestedMode: SyncMode,
  classification: VideoClassification,
  captureError?: CaptureErrorInfo,
): ResolvedSyncMode {
  const isLiveDetected = classification.kind === "live";

  if (captureError) {
    return {
      effectiveMode: "live",
      reason: captureError.reason,
      isLiveDetected,
    };
  }

  if (classification.kind === "incompatible") {
    return {
      effectiveMode: "live",
      reason: classification.reason,
      isLiveDetected: false,
    };
  }

  if (requestedMode === "live") {
    return {
      effectiveMode: "live",
      reason: "user_live_mode",
      isLiveDetected,
    };
  }

  if (requestedMode === "auto" && isLiveDetected) {
    return {
      effectiveMode: "live",
      reason: "live_stream",
      isLiveDetected: true,
    };
  }

  return {
    effectiveMode: "sync",
    reason: "ok",
    isLiveDetected,
  };
}

function toEvenDimension(value: number): number {
  const rounded = Math.max(2, Math.round(value));
  return rounded % 2 === 0 ? rounded : rounded - 1;
}

export interface ScaledDimensions {
  width: number;
  height: number;
}

export function computeScaledDimensions(
  videoWidth: number,
  videoHeight: number,
  maxWidth = 1280,
  maxHeight = 720,
): ScaledDimensions {
  if (
    !Number.isFinite(videoWidth) ||
    !Number.isFinite(videoHeight) ||
    videoWidth <= 0 ||
    videoHeight <= 0
  ) {
    return { width: 0, height: 0 };
  }

  const scale = Math.min(1, maxWidth / videoWidth, maxHeight / videoHeight);
  return {
    width: toEvenDimension(videoWidth * scale),
    height: toEvenDimension(videoHeight * scale),
  };
}
