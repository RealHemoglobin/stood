import {
  DEFAULT_CHUNK_SAMPLES,
  PcmChunker,
  STT_SAMPLE_RATE,
  StreamingResampler,
  downmixToMono,
} from "./pcm";

// Minimal AudioWorklet global declarations so TS compiles cleanly alongside DOM libs.
declare const sampleRate: number;
declare function registerProcessor(
  name: string,
  processorCtor: new (options?: AudioWorkletNodeOptions) => AudioWorkletProcessor,
): void;

declare abstract class AudioWorkletProcessor {
  readonly port: MessagePort;
  constructor(options?: AudioWorkletNodeOptions);
  abstract process(
    inputs: Float32Array[][],
    outputs: Float32Array[][],
    parameters: Record<string, Float32Array>,
  ): boolean;
}

class PcmCaptureWorkletProcessor extends AudioWorkletProcessor {
  private readonly resampler: StreamingResampler;
  private readonly chunker: PcmChunker;
  private stopped = false;

  constructor(options?: AudioWorkletNodeOptions) {
    super(options);
    const chunkSamples = Number(options?.processorOptions?.chunkSamples ?? DEFAULT_CHUNK_SAMPLES);
    this.resampler = new StreamingResampler(sampleRate, STT_SAMPLE_RATE);
    this.chunker = new PcmChunker(chunkSamples);

    this.port.onmessage = (event: MessageEvent<{ type?: string }>) => {
      if (event.data?.type === "stop") {
        this.stopped = true;
        this.resampler.reset();
        this.chunker.reset();
      } else if (event.data?.type === "reset") {
        this.resampler.reset();
        this.chunker.reset();
      }
    };
  }

  override process(inputs: Float32Array[][]): boolean {
    if (this.stopped) {
      return false;
    }

    const inputChannels = inputs[0];
    if (!inputChannels || inputChannels.length === 0 || inputChannels[0].length === 0) {
      return true;
    }

    const mono = downmixToMono(inputChannels);
    const resampled = this.resampler.process(mono);
    const chunks = this.chunker.push(resampled);

    for (const chunk of chunks) {
      const ab = chunk.buffer as ArrayBuffer;
      this.port.postMessage(ab, [ab]);
    }

    return true;
  }
}

registerProcessor("pcm-capture-processor", PcmCaptureWorkletProcessor);
