export const STT_SAMPLE_RATE = 16000;
export const TTS_SAMPLE_RATE = 24000;
export const DEFAULT_CHUNK_SAMPLES = 1600; // 100 ms at 16 kHz (3200 bytes int16)

/**
 * Downmix one or more planar Float32 audio channels into a single mono Float32Array.
 */
export function downmixToMono(channels: readonly Float32Array[]): Float32Array {
  if (channels.length === 0) {
    return new Float32Array(0);
  }
  const first = channels[0];
  if (channels.length === 1) {
    return new Float32Array(first);
  }
  const length = first.length;
  const mono = new Float32Array(length);
  const invCount = 1 / channels.length;
  for (let i = 0; i < length; i++) {
    let sum = 0;
    for (let ch = 0; ch < channels.length; ch++) {
      sum += channels[ch][i] ?? 0;
    }
    mono[i] = sum * invCount;
  }
  return mono;
}

/**
 * Stateful linear resampler preserving fractional phase across consecutive blocks
 * to avoid clicks or pitch drift between AudioWorklet quanta.
 */
export class StreamingResampler {
  private readonly inputRate: number;
  private readonly outputRate: number;
  private readonly ratio: number;
  private fractionalPos = 0;
  private prevSample = 0;
  private hasPrev = false;

  constructor(inputRate: number, outputRate: number = STT_SAMPLE_RATE) {
    if (!Number.isFinite(inputRate) || inputRate <= 0) {
      throw new Error(`Invalid input sample rate: ${inputRate}`);
    }
    if (!Number.isFinite(outputRate) || outputRate <= 0) {
      throw new Error(`Invalid output sample rate: ${outputRate}`);
    }
    this.inputRate = inputRate;
    this.outputRate = outputRate;
    this.ratio = inputRate / outputRate;
  }

  get sourceRate(): number {
    return this.inputRate;
  }

  get targetRate(): number {
    return this.outputRate;
  }

  reset(): void {
    this.fractionalPos = 0;
    this.prevSample = 0;
    this.hasPrev = false;
  }

  process(input: Float32Array): Float32Array {
    if (input.length === 0) {
      return new Float32Array(0);
    }

    if (this.inputRate === this.outputRate) {
      return new Float32Array(input);
    }

    const out: number[] = [];
    let pos = this.fractionalPos;

    while (pos < input.length) {
      const idx = Math.floor(pos);
      const frac = pos - idx;

      let s0: number;
      if (idx < 0) {
        s0 = this.hasPrev ? this.prevSample : input[0];
      } else {
        s0 = input[idx];
      }

      const nextIdx = idx + 1;
      let sample: number;
      if (nextIdx >= input.length) {
        // Defer interpolation requiring the first sample of the next block.
        break;
      }
      const s1 = input[nextIdx];
      sample = s0 + (s1 - s0) * frac;
      out.push(sample);
      pos += this.ratio;
    }

    this.prevSample = input[input.length - 1];
    this.hasPrev = true;
    this.fractionalPos = pos - input.length;

    return Float32Array.from(out);
  }
}

/**
 * Convert normalized Float32 audio [-1, 1] to little-endian signed 16-bit PCM.
 */
export function float32ToPcm16(samples: Float32Array): Int16Array {
  const out = new Int16Array(samples.length);
  for (let i = 0; i < samples.length; i++) {
    const s = Math.max(-1, Math.min(1, samples[i]));
    out[i] = s < 0 ? Math.round(s * 32768) : Math.round(s * 32767);
  }
  return out;
}

/**
 * Convert little-endian signed 16-bit PCM bytes into normalized Float32 samples [-1, 1].
 */
export function pcm16BytesToFloat32(buffer: ArrayBuffer): Float32Array {
  const byteLength = buffer.byteLength - (buffer.byteLength % 2);
  if (byteLength === 0) {
    return new Float32Array(0);
  }
  const view = new DataView(buffer, 0, byteLength);
  const count = byteLength / 2;
  const out = new Float32Array(count);
  for (let i = 0; i < count; i++) {
    out[i] = view.getInt16(i * 2, true) / 32768;
  }
  return out;
}

/**
 * Accumulates arbitrary Float32 sample blocks and emits fixed-size PCM16 Int16Array chunks.
 */
export class PcmChunker {
  private readonly chunkSamples: number;
  private buffer: Int16Array;
  private writeOffset = 0;

  constructor(chunkSamples: number = DEFAULT_CHUNK_SAMPLES) {
    if (!Number.isInteger(chunkSamples) || chunkSamples <= 0) {
      throw new Error(`Invalid chunkSamples: ${chunkSamples}`);
    }
    this.chunkSamples = chunkSamples;
    this.buffer = new Int16Array(chunkSamples);
  }

  push(samples: Float32Array): Int16Array[] {
    if (samples.length === 0) {
      return [];
    }
    const pcm = float32ToPcm16(samples);
    const emitted: Int16Array[] = [];
    let readOffset = 0;

    while (readOffset < pcm.length) {
      const remainingSpace = this.chunkSamples - this.writeOffset;
      const toCopy = Math.min(remainingSpace, pcm.length - readOffset);
      this.buffer.set(pcm.subarray(readOffset, readOffset + toCopy), this.writeOffset);
      this.writeOffset += toCopy;
      readOffset += toCopy;

      if (this.writeOffset === this.chunkSamples) {
        emitted.push(this.buffer);
        this.buffer = new Int16Array(this.chunkSamples);
        this.writeOffset = 0;
      }
    }

    return emitted;
  }

  flush(): Int16Array | null {
    if (this.writeOffset === 0) {
      return null;
    }
    const partial = this.buffer.slice(0, this.writeOffset);
    this.buffer = new Int16Array(this.chunkSamples);
    this.writeOffset = 0;
    return partial;
  }

  reset(): void {
    this.buffer = new Int16Array(this.chunkSamples);
    this.writeOffset = 0;
  }
}
