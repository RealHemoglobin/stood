import { describe, expect, it } from "vitest";
import {
  DubPlaybackScheduler,
  type AudioContextLike,
  type ScheduledSourceLike,
} from "../src/audio/playback-queue";

class FakeSource implements ScheduledSourceLike {
  buffer: { duration: number; sampleRate: number; length: number } | null = null;
  onended: (() => void) | null = null;
  startedAt: number | null = null;
  stopped = false;
  disconnected = false;

  connect(_destination: unknown): void {}
  start(when: number): void {
    this.startedAt = when;
  }
  stop(): void {
    this.stopped = true;
  }
  disconnect(): void {
    this.disconnected = true;
  }
}

function createFakeContext() {
  const sources: FakeSource[] = [];
  const ctx: AudioContextLike & { now: number } = {
    now: 1.0,
    get currentTime() {
      return this.now;
    },
    destination: {},
    createBuffer(_channels, length, sampleRate) {
      return {
        length,
        sampleRate,
        duration: length / sampleRate,
        copyToChannel() {},
      };
    },
    createBufferSource() {
      const s = new FakeSource();
      sources.push(s);
      return s;
    },
  };
  return { ctx, sources };
}

function makePcm16Buffer(samples: number): ArrayBuffer {
  return new Int16Array(samples).buffer as ArrayBuffer;
}

describe("DubPlaybackScheduler", () => {
  it("schedules consecutive 24 kHz chunks without gaps or overlaps", () => {
    const { ctx, sources } = createFakeContext();
    const scheduler = new DubPlaybackScheduler(ctx, { leadTimeS: 0.05 });

    // 24000 samples @ 24 kHz = 1.0 s each
    const d1 = scheduler.enqueuePcm16(makePcm16Buffer(24000), 24000);
    const d2 = scheduler.enqueuePcm16(makePcm16Buffer(12000), 24000);

    expect(d1).toBeCloseTo(1.0, 5);
    expect(d2).toBeCloseTo(0.5, 5);
    expect(sources[0].startedAt).toBeCloseTo(1.05, 5);
    expect(sources[1].startedAt).toBeCloseTo(2.05, 5);
    expect(scheduler.queuedDurationS).toBeCloseTo(1.55, 5);
    expect(scheduler.activeCount).toBe(2);
  });

  it("recovers cleanly after idle period", () => {
    const { ctx, sources } = createFakeContext();
    const scheduler = new DubPlaybackScheduler(ctx, { leadTimeS: 0.05 });

    scheduler.enqueuePcm16(makePcm16Buffer(24000), 24000);
    ctx.now = 5.0; // Past scheduled end
    scheduler.enqueuePcm16(makePcm16Buffer(24000), 24000);

    expect(sources[1].startedAt).toBeCloseTo(5.05, 5);
  });

  it("stops and disconnects all queued sources on clear()", () => {
    const { ctx, sources } = createFakeContext();
    const scheduler = new DubPlaybackScheduler(ctx, { leadTimeS: 0.05 });

    scheduler.enqueuePcm16(makePcm16Buffer(24000), 24000);
    scheduler.enqueuePcm16(makePcm16Buffer(24000), 24000);
    scheduler.clear();

    expect(sources[0].stopped).toBe(true);
    expect(sources[1].stopped).toBe(true);
    expect(sources[0].disconnected).toBe(true);
    expect(scheduler.activeCount).toBe(0);
    expect(scheduler.scheduledEndTime).toBe(0);
  });

  it("clears excessive backlog to avoid unbounded latency drift", () => {
    const { ctx, sources } = createFakeContext();
    const scheduler = new DubPlaybackScheduler(ctx, { leadTimeS: 0.05, maxBacklogS: 1.5 });

    scheduler.enqueuePcm16(makePcm16Buffer(24000), 24000); // ends 2.05 (backlog 1.05)
    scheduler.enqueuePcm16(makePcm16Buffer(24000), 24000); // ends 3.05 (backlog 2.05)
    scheduler.enqueuePcm16(makePcm16Buffer(24000), 24000); // triggers clear before scheduling

    expect(sources[0].stopped).toBe(true);
    expect(sources[1].stopped).toBe(true);
    expect(sources[2].startedAt).toBeCloseTo(1.05, 5);
    expect(scheduler.activeCount).toBe(1);
  });
});
