import { describe, expect, it, vi } from "vitest";
import { DubWebSocketClient, type WebSocketLike } from "../src/ws/dub-client";

class FakeWebSocket implements WebSocketLike {
  binaryType: BinaryType = "blob";
  readyState = 0;
  sent: Array<string | ArrayBuffer | ArrayBufferView> = [];
  onopen: ((ev: Event) => void) | null = null;
  onmessage: ((ev: MessageEvent) => void) | null = null;
  onerror: ((ev: Event) => void) | null = null;
  onclose: ((ev: CloseEvent) => void) | null = null;

  send(data: string | ArrayBuffer | ArrayBufferView): void {
    this.sent.push(data);
  }

  close(code = 1000, reason = ""): void {
    this.readyState = 3;
    this.onclose?.({ code, reason, wasClean: true } as CloseEvent);
  }

  simulateOpen(): void {
    this.readyState = 1;
    this.onopen?.(new Event("open"));
  }

  simulateJson(payload: unknown): void {
    this.onmessage?.({ data: JSON.stringify(payload) } as MessageEvent);
  }

  simulateBinary(buffer: ArrayBuffer): void {
    this.onmessage?.({ data: buffer } as MessageEvent);
  }
}

describe("DubWebSocketClient", () => {
  it("completes handshake, sends config/recapture, and pairs segment metadata with binary audio", async () => {
    let socket!: FakeWebSocket;
    const onReady = vi.fn();
    const onReferenceReady = vi.fn();
    const onSegmentAudio = vi.fn();

    const client = new DubWebSocketClient({
      wsUrl: "ws://127.0.0.1:8765/ws/dub",
      sourceLang: "en",
      targetLang: "es",
      wsFactory: () => {
        socket = new FakeWebSocket();
        return socket;
      },
      handlers: {
        onReady,
        onReferenceReady,
        onSegmentAudio,
      },
    });

    const connecting = client.connect();
    socket.simulateOpen();
    await connecting;

    expect(socket.binaryType).toBe("arraybuffer");
    expect(JSON.parse(socket.sent[0] as string)).toEqual({
      type: "start",
      source_lang: "en",
      target_lang: "es",
    });

    socket.simulateJson({
      type: "ready",
      session_id: "abc123",
      input_sample_rate: 16000,
      output_sample_rate: 24000,
      sample_format: "pcm_s16le",
      source_lang: "en",
      target_lang: "es",
      ref_min_seconds: 5,
    });
    expect(onReady).toHaveBeenCalledTimes(1);
    // Should not send duplicate `start` after `ready`.
    expect(socket.sent).toHaveLength(1);

    socket.simulateJson({
      type: "reference_ready",
      session_id: "abc123",
      source: "auto",
      duration_s: 5.2,
      language: "en",
      ref_text: "Hello world",
      encode_s: 0.4,
    });
    expect(onReferenceReady).toHaveBeenCalledTimes(1);

    const pcmOut = new Int16Array([100, -100, 200]).buffer as ArrayBuffer;
    socket.simulateJson({
      type: "segment",
      session_id: "abc123",
      segment_index: 0,
      start_s: 0,
      end_s: 2.1,
      source_text: "Hello",
      translated_text: "Hola",
      detected_lang: "en",
      stt_s: 0.2,
      translate_s: 0.1,
      tts_s: 0.3,
      total_s: 0.6,
      sample_rate: 24000,
      audio_bytes: pcmOut.byteLength,
      duration_s: 0.0001,
      queue_size: 0,
    });
    expect(onSegmentAudio).not.toHaveBeenCalled();

    socket.simulateBinary(pcmOut);
    expect(onSegmentAudio).toHaveBeenCalledTimes(1);
    expect(onSegmentAudio.mock.calls[0][0].translated_text).toBe("Hola");
    expect(onSegmentAudio.mock.calls[0][1]).toBe(pcmOut);

    client.updateConfig("fr", "es");
    client.recaptureReference();
    expect(JSON.parse(socket.sent[1] as string)).toEqual({
      type: "config",
      source_lang: "fr",
      target_lang: "es",
    });
    expect(JSON.parse(socket.sent[2] as string)).toEqual({
      type: "recapture_reference",
    });

    client.stop();
    expect(JSON.parse(socket.sent[3] as string)).toEqual({ type: "stop" });
    expect(client.isOpen).toBe(false);
  });

  it("reports recoverable server errors cleanly", async () => {
    let socket!: FakeWebSocket;
    const onError = vi.fn();

    const client = new DubWebSocketClient({
      wsUrl: "ws://127.0.0.1:8765/ws/dub",
      sourceLang: "auto",
      targetLang: "es",
      wsFactory: () => {
        socket = new FakeWebSocket();
        return socket;
      },
      handlers: { onError },
    });

    const p = client.connect();
    socket.simulateOpen();
    await p;

    socket.simulateJson({
      type: "error",
      code: "processing_error",
      message: "Temporary error",
      recoverable: true,
    });
    expect(onError).toHaveBeenCalledWith(
      expect.objectContaining({ code: "processing_error", recoverable: true }),
    );
    client.close();
  });
});
