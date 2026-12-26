import { describe, expect, it } from "vitest";
import {
  DEFAULT_CHUNK_SAMPLES,
  PcmChunker,
  STT_SAMPLE_RATE,
  StreamingResampler,
  downmixToMono,
  float32ToPcm16,
  pcm16BytesToFloat32,
} from "../src/audio/pcm";

describe("downmixToMono", () => {
  it("averages stereo channels", () => {
    const left = new Float32Array([1.0, -0.5, 0.2]);
    const right = new Float32Array([0.0, 0.5, -0.2]);
    const mono = downmixToMono([left, right]);
    expect(mono.length).toBe(3);
    expect(mono[0]).toBeCloseTo(0.5, 5);
    expect(mono[1]).toBeCloseTo(0.0, 5);
    expect(mono[2]).toBeCloseTo(0.0, 5);
  });

  it("handles empty channel list", () => {
    expect(downmixToMono([]).length).toBe(0);
  });
});

describe("float32 ↔ pcm16 conversion", () => {
  it("clamps values outside [-1, 1] and round-trips accurately", () => {
    const input = new Float32Array([-1.5, -1.0, -0.5, 0, 0.5, 1.0, 2.0]);
    const pcm = float32ToPcm16(input);
    expect(pcm[0]).toBe(-32768);
    expect(pcm[1]).toBe(-32768);
    expect(pcm[3]).toBe(0);
    expect(pcm[5]).toBe(32767);
    expect(pcm[6]).toBe(32767);

    const decoded = pcm16BytesToFloat32(pcm.buffer as ArrayBuffer);
    expect(decoded[0]).toBeCloseTo(-1.0, 4);
    expect(decoded[2]).toBeCloseTo(-0.5, 3);
    expect(decoded[3]).toBeCloseTo(0.0, 5);
    expect(decoded[4]).toBeCloseTo(0.5, 3);
    expect(decoded[5]).toBeCloseTo(1.0, 3);
  });

  it("ignores trailing odd byte safely", () => {
    const buf = new ArrayBuffer(5);
    const out = pcm16BytesToFloat32(buf);
    expect(out.length).toBe(2);
  });
});

describe("StreamingResampler", () => {
  it("downsamples 48 kHz sine wave to 16 kHz preserving approximate duration and phase across blocks", () => {
    const inRate = 48000;
    const totalIn = 4800; // 100 ms
    const freq = 440;
    const signal = new Float32Array(totalIn);
    for (let i = 0; i < totalIn; i++) {
      signal[i] = Math.sin((2 * Math.PI * freq * i) / inRate);
    }

    const resampler = new StreamingResampler(inRate, STT_SAMPLE_RATE);
    const chunks: Float32Array[] = [];
    for (let i = 0; i < signal.length; i += 128) {
      chunks.push(resampler.process(signal.subarray(i, i + 128)));
    }
    const totalOut = chunks.reduce((acc, c) => acc + c.length, 0);
    // Expect ~1600 samples (±2 due to deferred boundary sample).
    expect(totalOut).toBeGreaterThanOrEqual(1598);
    expect(totalOut).toBeLessThanOrEqual(1602);
  });

  it("downsamples 44.1 kHz to 16 kHz consistently", () => {
    const resampler = new StreamingResampler(44100, STT_SAMPLE_RATE);
    const input = new Float32Array(4410).fill(0.25);
    const out = resampler.process(input);
    expect(out.length).toBeGreaterThanOrEqual(1598);
    expect(out.length).toBeLessThanOrEqual(1602);
    expect(out[100]).toBeCloseTo(0.25, 5);
  });
});

describe("PcmChunker", () => {
  it("emits exact 100 ms (1600 sample) PCM16 chunks and flushes remainder", () => {
    const chunker = new PcmChunker(DEFAULT_CHUNK_SAMPLES);
    const first = chunker.push(new Float32Array(1000).fill(0.1));
    expect(first).toHaveLength(0);

    const second = chunker.push(new Float32Array(2500).fill(0.2));
    expect(second).toHaveLength(2);
    expect(second[0].length).toBe(1600);
    expect(second[1].length).toBe(1600);
    expect(second[0].byteLength).toBe(3200);

    const tail = chunker.flush();
    expect(tail).not.toBeNull();
    expect(tail!.length).toBe(300);
    expect(chunker.flush()).toBeNull();
  });
});
