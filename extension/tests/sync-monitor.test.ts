import { describe, expect, it } from "vitest";
import { SyncStabilityMonitor } from "../src/sync/sync-monitor";

describe("SyncStabilityMonitor", () => {
  it("reports drm_protected or cors_blocked immediately on SecurityError", () => {
    const monitor = new SyncStabilityMonitor();

    expect(monitor.recordCaptureError(true, true)).toEqual({ reason: "drm_protected" });
    expect(monitor.recordCaptureError(true, false)).toEqual({ reason: "cors_blocked" });
  });

  it("triggers unsupported fallback after consecutive capture errors and resets on success", () => {
    const monitor = new SyncStabilityMonitor({ maxConsecutiveCaptureErrors: 3 });

    expect(monitor.recordCaptureError(false, false)).toBeNull();
    expect(monitor.recordCaptureError(false, false)).toBeNull();
    monitor.recordCaptureSuccess(1000);
    expect(monitor.getConsecutiveCaptureErrors()).toBe(0);

    expect(monitor.recordCaptureError(false, false)).toBeNull();
    expect(monitor.recordCaptureError(false, false)).toBeNull();
    expect(monitor.recordCaptureError(false, false)).toEqual({ reason: "unsupported" });
  });

  it("triggers unsupported fallback after consecutive decode errors and resets on success", () => {
    const monitor = new SyncStabilityMonitor({ maxConsecutiveDecodeErrors: 3 });

    expect(monitor.recordDecodeError()).toBeNull();
    expect(monitor.recordDecodeError()).toBeNull();
    monitor.recordDecodeSuccess();
    expect(monitor.getConsecutiveDecodeErrors()).toBe(0);

    expect(monitor.recordDecodeError()).toBeNull();
    expect(monitor.recordDecodeError()).toBeNull();
    expect(monitor.recordDecodeError()).toEqual({ reason: "unsupported" });
  });

  it("detects capture starvation during active playback but suspends timer while buffering or paused", () => {
    const monitor = new SyncStabilityMonitor({ captureStarvationMs: 6000 });
    monitor.reset(1000);

    expect(monitor.checkStarvation(4000, true)).toBeNull();

    // Pause / waiting suspends starvation tracking
    expect(monitor.checkStarvation(15000, false)).toBeNull();

    // Resuming starts a fresh active window at 15000
    expect(monitor.checkStarvation(15000, true)).toBeNull();
    expect(monitor.checkStarvation(20999, true)).toBeNull();

    // A successful capture at 20500 extends the window
    monitor.recordCaptureSuccess(20500);
    expect(monitor.checkStarvation(26000, true)).toBeNull();
    expect(monitor.checkStarvation(26500, true)).toEqual({ reason: "unsupported" });
  });
});
