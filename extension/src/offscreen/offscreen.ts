import { DubPlaybackScheduler } from "../audio/playback-queue";
import { clampVolume, toWebSocketDubUrl } from "../shared/config";
import type {
  BackgroundToOffscreenMessage,
  OffscreenToBackgroundMessage,
  SessionState,
} from "../shared/messages";
import { DubWebSocketClient } from "../ws/dub-client";

interface ActiveAudioSession {
  tabId: number;
  stream: MediaStream;
  audioContext: AudioContext;
  sourceNode: MediaStreamAudioSourceNode;
  originalGainNode: GainNode;
  dubGainNode: GainNode;
  silentSinkGain: GainNode;
  workletNode: AudioWorkletNode;
  scheduler: DubPlaybackScheduler;
  wsClient: DubWebSocketClient;
  queueDrops: number;
}

let activeSession: ActiveAudioSession | null = null;
let isStopping = false;

function sendToBackground(message: OffscreenToBackgroundMessage): void {
  chrome.runtime.sendMessage(message).catch(() => {
    // Service worker may be asleep or popup closed; ignore transient rejection.
  });
}

function sendState(state: Partial<SessionState>): void {
  sendToBackground({ type: "OFFSCREEN_STATE", state });
}

async function stopSession(reason?: string): Promise<void> {
  if (isStopping) {
    return;
  }
  isStopping = true;
  const session = activeSession;
  activeSession = null;

  if (!session) {
    isStopping = false;
    return;
  }

  try {
    session.workletNode.port.onmessage = null;
    session.workletNode.port.postMessage({ type: "stop" });
  } catch {
    // Ignore worklet shutdown errors.
  }

  try {
    session.scheduler.clear();
  } catch {
    // Ignore scheduler clear errors.
  }

  try {
    session.wsClient.stop();
  } catch {
    // Ignore WebSocket shutdown errors.
  }

  try {
    session.sourceNode.disconnect();
    session.workletNode.disconnect();
    session.originalGainNode.disconnect();
    session.dubGainNode.disconnect();
    session.silentSinkGain.disconnect();
  } catch {
    // Ignore node disconnect errors.
  }

  for (const track of session.stream.getTracks()) {
    track.onended = null;
    try {
      track.stop();
    } catch {
      // Ignore track stop errors.
    }
  }

  try {
    if (session.audioContext.state !== "closed") {
      await session.audioContext.close();
    }
  } catch {
    // Ignore AudioContext close errors.
  }

  isStopping = false;
  sendToBackground({ type: "OFFSCREEN_STOPPED", reason });
}

async function startSession(
  msg: Extract<BackgroundToOffscreenMessage, { type: "OFFSCREEN_START" }>,
): Promise<void> {
  if (activeSession) {
    await stopSession("replaced");
  }

  const wsUrl = toWebSocketDubUrl(msg.settings.serverUrl);

  const tabConstraints = {
    audio: {
      mandatory: {
        chromeMediaSource: "tab",
        chromeMediaSourceId: msg.streamId,
      },
    } as unknown as MediaTrackConstraints,
    video: false,
  };

  let stream: MediaStream;
  try {
    stream = await navigator.mediaDevices.getUserMedia(tabConstraints);
  } catch (err) {
    const message = err instanceof Error ? err.message : "No se pudo capturar el audio de la pestaña.";
    sendToBackground({ type: "OFFSCREEN_ERROR", message, recoverable: false });
    await stopSession("capture_failed");
    return;
  }

  const audioContext = new AudioContext();
  try {
    if (audioContext.state === "suspended") {
      await audioContext.resume();
    }
    await audioContext.audioWorklet.addModule(chrome.runtime.getURL("pcm-capture.worklet.js"));
  } catch (err) {
    for (const track of stream.getTracks()) {
      track.stop();
    }
    await audioContext.close().catch(() => {});
    const message = err instanceof Error ? err.message : "No se pudo inicializar Web Audio Worklet.";
    sendToBackground({ type: "OFFSCREEN_ERROR", message, recoverable: false });
    await stopSession("worklet_failed");
    return;
  }

  const sourceNode = audioContext.createMediaStreamSource(stream);
  const originalGainNode = audioContext.createGain();
  originalGainNode.gain.value = clampVolume(msg.settings.originalVolume);

  const dubGainNode = audioContext.createGain();
  dubGainNode.gain.value = clampVolume(msg.settings.dubVolume);
  dubGainNode.connect(audioContext.destination);

  // Silent sink keeps Chromium pulling process() on the worklet even when original volume is 0.
  const silentSinkGain = audioContext.createGain();
  silentSinkGain.gain.value = 0;

  const workletNode = new AudioWorkletNode(audioContext, "pcm-capture-processor", {
    numberOfInputs: 1,
    numberOfOutputs: 1,
    outputChannelCount: [1],
    processorOptions: {
      chunkSamples: 1600, // 100 ms @ 16 kHz
    },
  });

  const scheduler = new DubPlaybackScheduler(audioContext, {
    leadTimeS: 0.06,
    maxBacklogS: 20.0,
    outputNode: dubGainNode,
  });

  let queueDrops = 0;

  const wsClient = new DubWebSocketClient({
    wsUrl,
    sourceLang: msg.settings.sourceLang,
    targetLang: msg.settings.targetLang,
    handlers: {
      onReady: (ev) => {
        sendState({
          phase: "capturing_reference",
          sessionId: ev.session_id,
          referenceReady: false,
          errorMessage: null,
        });
      },
      onReferenceReady: (ev) => {
        sendState({
          phase: "dubbing",
          referenceReady: true,
          referenceDurationS: ev.duration_s,
          errorMessage: null,
        });
      },
      onSegmentAudio: (meta, pcm16) => {
        if (pcm16.byteLength > 0) {
          scheduler.enqueuePcm16(pcm16, meta.sample_rate || 24000);
        }
        sendState({
          phase: "dubbing",
          referenceReady: true,
          lastSegment: {
            segmentIndex: meta.segment_index,
            sourceText: meta.source_text,
            translatedText: meta.translated_text,
            detectedLang: meta.detected_lang,
            totalS: meta.total_s,
            durationS: meta.duration_s,
          },
          errorMessage: null,
        });
      },
      onStatus: (ev) => {
        if (ev.state === "capturing_reference") {
          sendState({
            phase: "capturing_reference",
            referenceReady: false,
          });
        } else if (ev.state === "queue_drop") {
          queueDrops = ev.dropped_segments ?? queueDrops + 1;
          sendState({ queueDrops });
        }
      },
      onError: (ev) => {
        if (ev.recoverable) {
          sendState({ errorMessage: ev.message });
        } else {
          sendToBackground({ type: "OFFSCREEN_ERROR", message: ev.message, recoverable: false });
          void stopSession("server_error");
        }
      },
      onClose: (info) => {
        if (!isStopping && activeSession) {
          if (!info.clean) {
            sendToBackground({
              type: "OFFSCREEN_ERROR",
              message: "Se perdió la conexión con el servidor local.",
              recoverable: false,
            });
          }
          void stopSession("ws_closed");
        }
      },
    },
  });

  activeSession = {
    tabId: msg.tabId,
    stream,
    audioContext,
    sourceNode,
    originalGainNode,
    dubGainNode,
    silentSinkGain,
    workletNode,
    scheduler,
    wsClient,
    queueDrops,
  };

  for (const track of stream.getTracks()) {
    track.onended = () => {
      void stopSession("track_ended");
    };
  }

  // Connect original audio ducking branch
  sourceNode.connect(originalGainNode);
  originalGainNode.connect(audioContext.destination);

  // Connect capture branch
  sourceNode.connect(workletNode);
  workletNode.connect(silentSinkGain);
  silentSinkGain.connect(audioContext.destination);

  try {
    await wsClient.connect();
  } catch (err) {
    const message = err instanceof Error
      ? err.message
      : "No se pudo conectar con el servidor WebSocket local.";
    sendToBackground({ type: "OFFSCREEN_ERROR", message, recoverable: false });
    await stopSession("ws_connect_failed");
    return;
  }

  workletNode.port.onmessage = (event: MessageEvent<ArrayBuffer>) => {
    if (activeSession && event.data instanceof ArrayBuffer) {
      activeSession.wsClient.sendAudioChunk(event.data);
    }
  };

  sendState({
    phase: "capturing_reference",
    errorMessage: null,
  });
}

chrome.runtime.onMessage.addListener(
  (message: BackgroundToOffscreenMessage, _sender, sendResponse) => {
    if (!message || typeof message.type !== "string" || !message.type.startsWith("OFFSCREEN_")) {
      return false;
    }

    switch (message.type) {
      case "OFFSCREEN_START":
        void startSession(message).then(
          () => sendResponse({ ok: true }),
          (err: unknown) => sendResponse({ ok: false, error: String(err) }),
        );
        return true;

      case "OFFSCREEN_STOP":
        void stopSession("user_stop").then(() => sendResponse({ ok: true }));
        return true;

      case "OFFSCREEN_SET_VOLUME":
        if (activeSession) {
          const vol = clampVolume(message.volume);
          activeSession.originalGainNode.gain.setTargetAtTime(
            vol,
            activeSession.audioContext.currentTime,
            0.02,
          );
        }
        sendResponse({ ok: true });
        return false;

      case "OFFSCREEN_SET_DUB_VOLUME":
        if (activeSession) {
          const vol = clampVolume(message.volume);
          activeSession.dubGainNode.gain.setTargetAtTime(
            vol,
            activeSession.audioContext.currentTime,
            0.02,
          );
        }
        sendResponse({ ok: true });
        return false;

      case "OFFSCREEN_UPDATE_CONFIG":
        if (activeSession) {
          activeSession.wsClient.updateConfig(message.sourceLang, message.targetLang);
        }
        sendResponse({ ok: true });
        return false;

      case "OFFSCREEN_RECAPTURE":
        if (activeSession) {
          activeSession.scheduler.clear();
          activeSession.wsClient.recaptureReference();
          sendState({
            phase: "capturing_reference",
            referenceReady: false,
            lastSegment: null,
          });
        }
        sendResponse({ ok: true });
        return false;
    }

    return false;
  },
);
