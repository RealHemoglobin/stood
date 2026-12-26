import { TTS_SAMPLE_RATE, pcm16BytesToFloat32 } from "./pcm";

export interface ScheduledSourceLike {
  buffer: AudioBufferLike | null;
  onended: ((...args: any[]) => unknown) | null;
  connect(destination: unknown): void;
  start(when: number): void;
  stop(when?: number): void;
  disconnect(): void;
}

export interface AudioBufferLike {
  readonly duration: number;
  readonly sampleRate: number;
  readonly length: number;
}

export interface AudioContextLike {
  readonly currentTime: number;
  readonly destination: unknown;
  createBuffer(numberOfChannels: number, length: number, sampleRate: number): {
    readonly duration: number;
    readonly sampleRate: number;
    readonly length: number;
    copyToChannel(source: Float32Array, channelNumber: number): void;
  };
  createBufferSource(): ScheduledSourceLike;
}

export interface SchedulerOptions {
  /** Small safety lead time (seconds) before starting playback after idle. */
  leadTimeS?: number;
  /** Maximum queued future audio (seconds) before older/excess backlog is cleared. */
  maxBacklogS?: number;
  /** Optional output GainNode or destination override. */
  outputNode?: unknown;
}

/**
 * Schedules sequential PCM16 24 kHz dubbed segments on an AudioContext
 * without gaps or overlaps, with immediate cancel/clear support.
 */
export class DubPlaybackScheduler {
  private readonly context: AudioContextLike;
  private readonly leadTimeS: number;
  private readonly maxBacklogS: number;
  private readonly outputNode: unknown;
  private readonly activeSources = new Set<ScheduledSourceLike>();
  private nextStartTime = 0;

  constructor(context: AudioContextLike, options: SchedulerOptions = {}) {
    this.context = context;
    this.leadTimeS = options.leadTimeS ?? 0.06;
    this.maxBacklogS = options.maxBacklogS ?? 20.0;
    this.outputNode = options.outputNode ?? context.destination;
  }

  get scheduledEndTime(): number {
    return this.nextStartTime;
  }

  get activeCount(): number {
    return this.activeSources.size;
  }

  get queuedDurationS(): number {
    return Math.max(0, this.nextStartTime - this.context.currentTime);
  }

  enqueuePcm16(buffer: ArrayBuffer, sampleRate: number = TTS_SAMPLE_RATE): number {
    const samples = pcm16BytesToFloat32(buffer);
    if (samples.length === 0) {
      return 0;
    }

    const audioBuffer = this.context.createBuffer(1, samples.length, sampleRate);
    audioBuffer.copyToChannel(samples, 0);

    const now = this.context.currentTime;
    const backlog = this.nextStartTime - now;

    // Prevent unbounded latency drift if audio piles up faster than real time.
    if (backlog > this.maxBacklogS) {
      this.clear();
    }

    const startTime = Math.max(this.context.currentTime + this.leadTimeS, this.nextStartTime);
    const source = this.context.createBufferSource();
    source.buffer = audioBuffer;
    source.connect(this.outputNode);

    this.activeSources.add(source);
    source.onended = () => {
      this.activeSources.delete(source);
      try {
        source.disconnect();
      } catch {
        // Ignore already-disconnected source nodes.
      }
    };

    source.start(startTime);
    this.nextStartTime = startTime + audioBuffer.duration;
    return audioBuffer.duration;
  }

  clear(): void {
    for (const source of this.activeSources) {
      source.onended = null;
      try {
        source.stop();
      } catch {
        // Ignore nodes that have not started or already stopped.
      }
      try {
        source.disconnect();
      } catch {
        // Ignore already-disconnected nodes.
      }
    }
    this.activeSources.clear();
    this.nextStartTime = 0;
  }
}
