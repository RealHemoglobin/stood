import { describe, expect, it, vi } from "vitest";
import { FrameDelayBuffer } from "../src/sync/frame-buffer";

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
});
