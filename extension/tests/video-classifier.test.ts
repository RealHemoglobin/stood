import { describe, expect, it } from "vitest";
import {
  classifyVideo,
  computeScaledDimensions,
  resolveEffectiveSyncMode,
} from "../src/sync/video-classifier";

describe("classifyVideo", () => {
  it("classifies finite positive duration video as vod", () => {
    expect(
      classifyVideo({
        duration: 180,
        readyState: 4,
        mediaKeysPresent: false,
      }),
    ).toEqual({ kind: "vod", reason: "ok" });
  });

  it("classifies missing metadata or zero duration as no_video", () => {
    expect(classifyVideo(null)).toEqual({ kind: "incompatible", reason: "no_video" });
    expect(
      classifyVideo({
        duration: 0,
        readyState: 0,
        mediaKeysPresent: false,
      }),
    ).toEqual({ kind: "incompatible", reason: "no_video" });
  });

  it("classifies DRM protected video as incompatible", () => {
    expect(
      classifyVideo({
        duration: 120,
        readyState: 4,
        mediaKeysPresent: true,
      }),
    ).toEqual({ kind: "incompatible", reason: "drm_protected" });
  });

  it("detects live streams from Infinity duration, live badge, or live URL", () => {
    expect(
      classifyVideo({
        duration: Number.POSITIVE_INFINITY,
        readyState: 4,
        mediaKeysPresent: false,
      }),
    ).toEqual({ kind: "live", reason: "live_stream" });

    expect(
      classifyVideo({
        duration: 3600,
        readyState: 4,
        mediaKeysPresent: false,
        hasLiveBadge: true,
      }),
    ).toEqual({ kind: "live", reason: "live_stream" });

    expect(
      classifyVideo({
        duration: Number.NaN,
        readyState: 3,
        mediaKeysPresent: false,
      }),
    ).toEqual({ kind: "live", reason: "live_stream" });
  });
});

describe("resolveEffectiveSyncMode", () => {
  const vod = { kind: "vod" as const, reason: "ok" as const };
  const live = { kind: "live" as const, reason: "live_stream" as const };
  const drm = { kind: "incompatible" as const, reason: "drm_protected" as const };

  it("uses sync for vod in auto and sync modes", () => {
    expect(resolveEffectiveSyncMode("auto", vod)).toEqual({
      effectiveMode: "sync",
      reason: "ok",
      isLiveDetected: false,
    });
    expect(resolveEffectiveSyncMode("sync", vod)).toEqual({
      effectiveMode: "sync",
      reason: "ok",
      isLiveDetected: false,
    });
  });

  it("falls back to live for live stream in auto mode, allows forcing sync", () => {
    expect(resolveEffectiveSyncMode("auto", live)).toEqual({
      effectiveMode: "live",
      reason: "live_stream",
      isLiveDetected: true,
    });
    expect(resolveEffectiveSyncMode("sync", live)).toEqual({
      effectiveMode: "sync",
      reason: "ok",
      isLiveDetected: true,
    });
  });

  it("respects manual live mode", () => {
    expect(resolveEffectiveSyncMode("live", vod)).toEqual({
      effectiveMode: "live",
      reason: "user_live_mode",
      isLiveDetected: false,
    });
  });

  it("always falls back to live on DRM or capture errors", () => {
    expect(resolveEffectiveSyncMode("sync", drm)).toEqual({
      effectiveMode: "live",
      reason: "drm_protected",
      isLiveDetected: false,
    });
    expect(resolveEffectiveSyncMode("sync", vod, { reason: "cors_blocked" })).toEqual({
      effectiveMode: "live",
      reason: "cors_blocked",
      isLiveDetected: false,
    });
  });
});

describe("computeScaledDimensions", () => {
  it("scales down 1080p/4K video to max 1280x720 keeping aspect ratio and even dimensions", () => {
    expect(computeScaledDimensions(1920, 1080)).toEqual({ width: 1280, height: 720 });
    expect(computeScaledDimensions(3840, 2160)).toEqual({ width: 1280, height: 720 });
    expect(computeScaledDimensions(640, 360)).toEqual({ width: 640, height: 360 });
    expect(computeScaledDimensions(1080, 1920)).toEqual({ width: 404, height: 720 });
    expect(computeScaledDimensions(0, 720)).toEqual({ width: 0, height: 0 });
  });
});
