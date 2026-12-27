import { describe, expect, it, vi } from "vitest";
import { FrameDelayBuffer, PausableMediaClock } from "../src/sync/frame-buffer";

function makeFrame(id: number) {
  const close = vi.fn();
  return { id, close };
}

describe("FrameDelayBuffer", () => {
  it("enforces maxFps cadence via shouldCapture", () => {
    const buffer = new FrameDelayBuffer({ maxFps: 30 });
    expect(buffer.shouldCapture(0)).toBe(true);
    buffer.push(0, makeFrame(1));

    expect(buffer.shouldCapture(16)).toBe(false);
    expect(buffer.shouldCapture(33)).toBe(true);
  });

  it("selects frame closest to now - delayMs and closes superseded frames", () => {
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>({ maxFps: 30 });
    const f1 = makeFrame(1);
    const f2 = makeFrame(2);
    const f3 = makeFrame(3);
    const f4 = makeFrame(4);

    buffer.push(1000, f1);
    buffer.push(1100, f2);
    buffer.push(1200, f3);
    buffer.push(1300, f4);

    // Target = 1350 - 200 = 1150 -> f2 (1100) is latest <= 1150
    const selected1 = buffer.consumeForRender(1350, 200);
    expect(selected1).toBe(f2);
    expect(f1.close).toHaveBeenCalledTimes(1);
    expect(f2.close).not.toHaveBeenCalled();

    // Target = 1450 - 200 = 1250 -> f3 replaces f2, closing f2
    const selected2 = buffer.consumeForRender(1450, 200);
    expect(selected2).toBe(f3);
    expect(f2.close).toHaveBeenCalledTimes(1);
    expect(f3.close).not.toHaveBeenCalled();
  });

  it("returns null while buffer is still filling and tracks bufferedMs", () => {
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>();
    const f1 = makeFrame(1);
    const f2 = makeFrame(2);

    buffer.push(1000, f1);
    buffer.push(1500, f2);

    expect(buffer.getBufferedMs()).toBe(500);
    expect(buffer.consumeForRender(1600, 2500)).toBeNull();
    expect(f1.close).not.toHaveBeenCalled();
  });

  it("enforces maxBufferMs and maxFrames by closing expired frames", () => {
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>({
      maxBufferMs: 500,
      maxFrames: 3,
      maxFps: 1000,
    });

    const f1 = makeFrame(1);
    const f2 = makeFrame(2);
    const f3 = makeFrame(3);
    const f4 = makeFrame(4);

    buffer.push(0, f1);
    buffer.push(200, f2);
    buffer.push(400, f3);
    buffer.push(600, f4); // exceeds both maxBufferMs (cutoff 100) and maxFrames (3)

    expect(f1.close).toHaveBeenCalledTimes(1);
    expect(buffer.size()).toBe(3);
  });

  it("closes all queued and retained frames on clear()", () => {
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>();
    const f1 = makeFrame(1);
    const f2 = makeFrame(2);

    buffer.push(1000, f1);
    buffer.push(1100, f2);
    expect(buffer.consumeForRender(1200, 200)).toBe(f1);

    buffer.clear();
    expect(f1.close).toHaveBeenCalledTimes(1);
    expect(f2.close).toHaveBeenCalledTimes(1);
    expect(buffer.size()).toBe(0);
    expect(buffer.hasRenderedFrame()).toBe(false);
  });

  it("supports 20s VOD windows with maxFrames=480", () => {
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>({
      maxBufferMs: 20000,
      maxFrames: 480,
      maxFps: 20,
    });

    for (let i = 0; i <= 400; i += 1) {
      buffer.push(i * 50, makeFrame(i), 50_000);
    }

    expect(buffer.size()).toBe(401);
    expect(buffer.getBufferedMs()).toBe(20000);
    expect(buffer.getBufferedBytes()).toBe(401 * 50_000);

    const frame = buffer.consumeForRender(20000, 15000);
    expect(frame?.id).toBe(100);
    expect(buffer.getBufferedBytes()).toBe(300 * 50_000);
  });

  it("enforces maxBytes budget and keeps byte accounting exact", () => {
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>({
      maxBufferMs: 20000,
      maxFrames: 480,
      maxBytes: 2500,
      maxFps: 1000,
    });

    const f1 = makeFrame(1);
    const f2 = makeFrame(2);
    const f3 = makeFrame(3);
    const f4 = makeFrame(4);

    buffer.push(0, f1, 1000);
    buffer.push(100, f2, 1000);
    buffer.push(200, f3, 1000); // evicts f1 -> total 2000
    expect(f1.close).toHaveBeenCalledTimes(1);
    expect(buffer.size()).toBe(2);
    expect(buffer.getBufferedBytes()).toBe(2000);

    buffer.push(300, f4, 1000); // evicts f2 -> total 2000
    expect(f2.close).toHaveBeenCalledTimes(1);
    expect(buffer.size()).toBe(2);
    expect(buffer.getBufferedBytes()).toBe(2000);

    expect(buffer.consumeForRender(400, 200)).toBe(f3);
    expect(buffer.getBufferedBytes()).toBe(1000);

    buffer.clear();
    expect(buffer.getBufferedBytes()).toBe(0);
    expect(buffer.size()).toBe(0);
  });

  it("reconfigures limits cleanly and drops previous frames", () => {
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>({
      maxBufferMs: 5000,
      maxFrames: 160,
    });
    const f1 = makeFrame(1);
    buffer.push(1000, f1, 500);

    buffer.reconfigure({
      maxBufferMs: 20000,
      maxFrames: 480,
      maxBytes: 1000,
      maxFps: 20,
    });

    expect(f1.close).toHaveBeenCalledTimes(1);
    expect(buffer.size()).toBe(0);
    expect(buffer.getBufferedBytes()).toBe(0);
  });

  it("keeps memory and frame counts strictly bounded across a 5-minute continuous live stream (20s delay)", () => {
    const maxBytes = 40 * 1024 * 1024;
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>({
      maxBufferMs: 20000,
      maxFrames: 480,
      maxBytes,
      maxFps: 20,
    });

    const frames: Array<ReturnType<typeof makeFrame>> = [];
    const totalFrames = 6000; // 5 minutes at 20 fps
    const delayMs = 15000;

    for (let i = 0; i < totalFrames; i += 1) {
      const nowMs = i * 50;
      // Simulate ABR bitrate/resolution fluctuations between 40 KB and 140 KB per JPEG frame
      const byteSize = i % 3 === 0 ? 140_000 : i % 3 === 1 ? 85_000 : 40_000;
      const frame = makeFrame(i);
      frames.push(frame);
      buffer.push(nowMs, frame, byteSize);

      if (nowMs >= delayMs) {
        const rendered = buffer.consumeForRender(nowMs, delayMs);
        expect(rendered).not.toBeNull();
      }

      expect(buffer.size()).toBeLessThanOrEqual(480);
      expect(buffer.getBufferedBytes()).toBeLessThanOrEqual(maxBytes);
    }

    buffer.clear();
    expect(buffer.size()).toBe(0);
    expect(buffer.getBufferedBytes()).toBe(0);
    for (const frame of frames) {
      expect(frame.close).toHaveBeenCalledTimes(1);
    }
  });

  it("handles ABR resolution changes seamlessly within a single live buffer", () => {
    const buffer = new FrameDelayBuffer<{ width: number; height: number; close: () => void }>({
      maxBufferMs: 20000,
      maxFrames: 480,
      maxBytes: 40 * 1024 * 1024,
      maxFps: 20,
    });

    const f1080 = { width: 1280, height: 720, close: vi.fn<() => void>() };
    const f480 = { width: 854, height: 480, close: vi.fn<() => void>() };
    const f720 = { width: 1280, height: 720, close: vi.fn<() => void>() };

    buffer.push(0, f1080, 90_000);
    buffer.push(5000, f480, 38_000);
    buffer.push(10000, f720, 75_000);

    expect(buffer.consumeForRender(12000, 12000)).toBe(f1080);
    expect(buffer.consumeForRender(17000, 12000)).toBe(f480);
    expect(f1080.close).toHaveBeenCalledTimes(1);
    expect(buffer.consumeForRender(22000, 12000)).toBe(f720);
    expect(f480.close).toHaveBeenCalledTimes(1);

    buffer.clear();
    expect(f720.close).toHaveBeenCalledTimes(1);
    expect(buffer.getBufferedBytes()).toBe(0);
  });
});

describe("PausableMediaClock", () => {
  it("freezes logical time across long pauses so buffered frames do not expire", () => {
    const clock = new PausableMediaClock();
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>({
      maxBufferMs: 20000,
      maxFrames: 480,
      maxFps: 20,
    });

    const f1 = makeFrame(1);
    buffer.push(clock.now(1000), f1, 1000);
    buffer.push(clock.now(16000), makeFrame(2), 1000);

    // Pause for 30 seconds (> maxBufferMs)
    clock.pause(16000);
    expect(clock.isPaused()).toBe(true);
    expect(clock.now(46000)).toBe(16000);
    expect(buffer.consumeForRender(clock.now(46000), 15000)).toBe(f1);

    // Resume at 46000: logical time continues from 16000
    clock.resume(46000);
    expect(clock.isPaused()).toBe(false);
    expect(clock.now(46500)).toBe(16500);
  });

  it("preserves buffered live frames across waiting/stalled rebuffering and resumes cleanly", () => {
    const clock = new PausableMediaClock();
    const buffer = new FrameDelayBuffer<ReturnType<typeof makeFrame>>({
      maxBufferMs: 20000,
      maxFrames: 480,
      maxFps: 20,
    });

    const fEarly = makeFrame(1);
    const fMid = makeFrame(2);
    const fAfterStall = makeFrame(3);

    buffer.push(clock.now(0), fEarly, 60_000);
    buffer.push(clock.now(10000), fMid, 60_000);
    buffer.push(clock.now(15000), makeFrame(99), 60_000);

    // Simulate 8s network stall (waiting/stalled)
    clock.pause(15000);
    expect(clock.now(23000)).toBe(15000);
    expect(buffer.size()).toBe(3);

    // Playing resumes at raw 23000 -> logical 15000
    clock.resume(23000);
    buffer.push(clock.now(28000), fAfterStall, 60_000); // logical 20000

    // Target 20000 - 10000 = 10000 -> fMid is still intact and selected
    expect(buffer.consumeForRender(clock.now(28000), 10000)).toBe(fMid);
  });

  it("accumulates multiple pauses and resets cleanly on seek", () => {
    const clock = new PausableMediaClock();
    expect(clock.now(1000)).toBe(1000);

    clock.pause(2000);
    clock.resume(5000); // +3000 paused
    expect(clock.now(6000)).toBe(3000);

    clock.pause(7000);
    clock.resume(12000); // +5000 paused (total 8000)
    expect(clock.now(13000)).toBe(5000);

    clock.reset(false, 20000);
    expect(clock.now(20000)).toBe(20000);
    expect(clock.isPaused()).toBe(false);
  });
});
