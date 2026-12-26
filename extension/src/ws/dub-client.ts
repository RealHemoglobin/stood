export interface ReadyEvent {
  type: "ready";
  session_id: string;
  input_sample_rate: number;
  output_sample_rate: number;
  sample_format: string;
  source_lang: string;
  target_lang: string;
  ref_min_seconds: number;
}

export interface ReferenceReadyEvent {
  type: "reference_ready";
  session_id: string;
  source: string;
  duration_s: number;
  language: string;
  ref_text: string;
  encode_s: number;
}

export interface SegmentEvent {
  type: "segment";
  session_id: string;
  segment_index: number;
  start_s: number;
  end_s: number;
  source_text: string;
  translated_text: string;
  detected_lang: string;
  stt_s: number;
  translate_s: number;
  tts_s: number;
  total_s: number;
  sample_rate: number;
  audio_bytes: number;
  duration_s: number;
  queue_size: number;
}

export interface StatusEvent {
  type: "status";
  session_id: string;
  state: string;
  dropped_segments?: number;
  queue_size?: number;
  target_seconds?: number;
  source_lang?: string;
  target_lang?: string;
}

export interface PongEvent {
  type: "pong";
  session_id: string;
  rss_mb?: number;
}

export interface ErrorEvent {
  type: "error";
  session_id?: string;
  code: string;
  message: string;
  recoverable: boolean;
}

export type ServerJsonEvent =
  | ReadyEvent
  | ReferenceReadyEvent
  | SegmentEvent
  | StatusEvent
  | PongEvent
  | ErrorEvent;

export interface WebSocketLike {
  binaryType: BinaryType;
  readonly readyState: number;
  onopen: ((ev: Event) => void) | null;
  onmessage: ((ev: MessageEvent) => void) | null;
  onerror: ((ev: Event) => void) | null;
  onclose: ((ev: CloseEvent) => void) | null;
  send(data: string | ArrayBuffer | ArrayBufferView): void;
  close(code?: number, reason?: string): void;
}

export interface DubClientHandlers {
  onReady?: (event: ReadyEvent) => void;
  onReferenceReady?: (event: ReferenceReadyEvent) => void;
  onSegmentAudio?: (meta: SegmentEvent, pcm16: ArrayBuffer) => void;
  onStatus?: (event: StatusEvent) => void;
  onPong?: (event: PongEvent) => void;
  onError?: (event: ErrorEvent) => void;
  onClose?: (info: { code: number; reason: string; clean: boolean }) => void;
}

export interface DubClientConfig {
  wsUrl: string;
  sourceLang: string;
  targetLang: string;
  handlers: DubClientHandlers;
  wsFactory?: (url: string) => WebSocketLike;
}

const WS_OPEN = 1;
const WS_CONNECTING = 0;

/**
 * Typed client for Stood Dub Server's bidirectional /ws/dub WebSocket.
 * Pairs each JSON `segment` metadata message with the immediately following binary PCM16 frame.
 */
export class DubWebSocketClient {
  private readonly wsUrl: string;
  private readonly handlers: DubClientHandlers;
  private readonly wsFactory: (url: string) => WebSocketLike;
  private sourceLang: string;
  private targetLang: string;
  private ws: WebSocketLike | null = null;
  private pendingSegment: SegmentEvent | null = null;
  private startSent = false;
  private closedByClient = false;

  constructor(config: DubClientConfig) {
    this.wsUrl = config.wsUrl;
    this.sourceLang = config.sourceLang;
    this.targetLang = config.targetLang;
    this.handlers = config.handlers;
    this.wsFactory = config.wsFactory ?? ((url) => new WebSocket(url));
  }

  get isOpen(): boolean {
    return this.ws !== null && this.ws.readyState === WS_OPEN;
  }

  connect(): Promise<void> {
    if (this.ws !== null) {
      return Promise.resolve();
    }
    this.closedByClient = false;
    this.startSent = false;
    this.pendingSegment = null;

    return new Promise<void>((resolve, reject) => {
      let settled = false;
      const socket = this.wsFactory(this.wsUrl);
      socket.binaryType = "arraybuffer";
      this.ws = socket;

      socket.onopen = () => {
        if (!settled) {
          settled = true;
          resolve();
        }
        // Send start only if server hasn't already triggered it via `ready`.
        this.sendStartOnce();
      };

      socket.onmessage = (event: MessageEvent) => {
        this.handleMessage(event.data);
      };

      socket.onerror = () => {
        if (!settled) {
          settled = true;
          reject(new Error("No se pudo abrir la conexión WebSocket con el servidor local."));
        } else {
          this.handlers.onError?.({
            type: "error",
            code: "websocket_error",
            message: "Error de conexión WebSocket con el servidor local.",
            recoverable: false,
          });
        }
      };

      socket.onclose = (event: CloseEvent) => {
        this.ws = null;
        this.pendingSegment = null;
        this.startSent = false;
        if (!settled) {
          settled = true;
          reject(new Error(event.reason || "Conexión cerrada antes de iniciar."));
        }
        this.handlers.onClose?.({
          code: event.code,
          reason: event.reason,
          clean: this.closedByClient || event.wasClean,
        });
      };
    });
  }

  private sendStartOnce(): void {
    if (this.startSent || !this.isOpen) {
      return;
    }
    this.startSent = true;
    this.sendJson({
      type: "start",
      source_lang: this.sourceLang,
      target_lang: this.targetLang,
    });
  }

  private sendJson(payload: Record<string, unknown>): void {
    if (!this.isOpen || !this.ws) {
      return;
    }
    this.ws.send(JSON.stringify(payload));
  }

  sendAudioChunk(pcm16Buffer: ArrayBuffer): void {
    if (!this.isOpen || !this.ws || pcm16Buffer.byteLength === 0) {
      return;
    }
    this.ws.send(pcm16Buffer);
  }

  updateConfig(sourceLang: string, targetLang: string): void {
    this.sourceLang = sourceLang;
    this.targetLang = targetLang;
    this.sendJson({
      type: "config",
      source_lang: sourceLang,
      target_lang: targetLang,
    });
  }

  recaptureReference(): void {
    this.sendJson({ type: "recapture_reference" });
  }

  ping(): void {
    this.sendJson({ type: "ping" });
  }

  stop(): void {
    this.closedByClient = true;
    if (this.isOpen) {
      this.sendJson({ type: "stop" });
    }
    this.close();
  }

  close(): void {
    this.closedByClient = true;
    const socket = this.ws;
    this.ws = null;
    this.pendingSegment = null;
    this.startSent = false;
    if (socket && (socket.readyState === WS_OPEN || socket.readyState === WS_CONNECTING)) {
      socket.close(1000, "client_stop");
    }
  }

  private handleMessage(data: unknown): void {
    if (data instanceof ArrayBuffer) {
      if (this.pendingSegment) {
        const meta = this.pendingSegment;
        this.pendingSegment = null;
        this.handlers.onSegmentAudio?.(meta, data);
      }
      return;
    }

    if (typeof data !== "string") {
      return;
    }

    let parsed: ServerJsonEvent;
    try {
      parsed = JSON.parse(data) as ServerJsonEvent;
    } catch {
      this.handlers.onError?.({
        type: "error",
        code: "invalid_server_json",
        message: "Respuesta JSON no válida desde el servidor.",
        recoverable: true,
      });
      return;
    }

    switch (parsed.type) {
      case "ready":
        this.handlers.onReady?.(parsed);
        this.sendStartOnce();
        break;
      case "reference_ready":
        this.handlers.onReferenceReady?.(parsed);
        break;
      case "segment":
        if (parsed.audio_bytes > 0) {
          this.pendingSegment = parsed;
        } else {
          this.handlers.onSegmentAudio?.(parsed, new ArrayBuffer(0));
        }
        break;
      case "status":
        this.handlers.onStatus?.(parsed);
        break;
      case "pong":
        this.handlers.onPong?.(parsed);
        break;
      case "error":
        this.handlers.onError?.(parsed);
        break;
    }
  }
}
