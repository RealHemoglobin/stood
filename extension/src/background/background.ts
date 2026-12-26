import { clampVolume, loadSettings, saveSettings } from "../shared/config";
import { checkServerHealth } from "../shared/health";
import {
  INITIAL_SESSION_STATE,
  type BackgroundResponse,
  type BackgroundToOffscreenMessage,
  type OffscreenToBackgroundMessage,
  type PopupToBackgroundMessage,
  type SessionState,
  type StateBroadcastMessage,
} from "../shared/messages";

const OFFSCREEN_DOCUMENT_PATH = "offscreen.html";
let creatingOffscreen: Promise<void> | null = null;
let sessionState: SessionState = { ...INITIAL_SESSION_STATE };

const UNCAPTURABLE_PREFIXES = [
  "chrome://",
  "chrome-extension://",
  "edge://",
  "brave://",
  "about:",
  "devtools://",
  "view-source:",
];

function isCapturableUrl(url: string | undefined): boolean {
  if (!url) {
    return true;
  }
  const lower = url.toLowerCase();
  return !UNCAPTURABLE_PREFIXES.some((prefix) => lower.startsWith(prefix));
}

function updateBadge(state: SessionState): void {
  let text = "";
  let color = "#0F766E";

  switch (state.phase) {
    case "starting":
    case "capturing_reference":
      text = "...";
      color = "#0D9488";
      break;
    case "dubbing":
      text = "ON";
      color = "#0F766E";
      break;
    case "error":
      text = "!";
      color = "#DC2626";
      break;
    case "idle":
    default:
      text = "";
      break;
  }

  void chrome.action.setBadgeText({ text });
  if (text) {
    void chrome.action.setBadgeBackgroundColor({ color });
  }
}

function setSessionState(patch: Partial<SessionState>): SessionState {
  sessionState = { ...sessionState, ...patch };
  updateBadge(sessionState);
  const broadcast: StateBroadcastMessage = {
    type: "STATE_UPDATED",
    state: sessionState,
  };
  chrome.runtime.sendMessage(broadcast).catch(() => {
    // Popup might not be open.
  });
  return sessionState;
}

async function hasOffscreenDocument(): Promise<boolean> {
  if (typeof chrome.runtime.getContexts === "function") {
    const offscreenUrl = chrome.runtime.getURL(OFFSCREEN_DOCUMENT_PATH);
    const contexts = await chrome.runtime.getContexts({
      contextTypes: [chrome.runtime.ContextType.OFFSCREEN_DOCUMENT],
      documentUrls: [offscreenUrl],
    });
    return contexts.length > 0;
  }
  return false;
}

async function ensureOffscreenDocument(): Promise<void> {
  if (await hasOffscreenDocument()) {
    return;
  }
  if (creatingOffscreen) {
    await creatingOffscreen;
    return;
  }
  creatingOffscreen = chrome.offscreen
    .createDocument({
      url: OFFSCREEN_DOCUMENT_PATH,
      reasons: [
        chrome.offscreen.Reason.USER_MEDIA,
        chrome.offscreen.Reason.AUDIO_PLAYBACK,
      ],
      justification: "Captura de audio de la pestaña activa y reproducción del audio doblado local.",
    })
    .finally(() => {
      creatingOffscreen = null;
    });
  await creatingOffscreen;
}

async function closeOffscreenDocument(): Promise<void> {
  if (await hasOffscreenDocument()) {
    await chrome.offscreen.closeDocument().catch(() => {
      // Ignore if already closed.
    });
  }
}

async function sendToOffscreen(message: BackgroundToOffscreenMessage): Promise<void> {
  await chrome.runtime.sendMessage(message);
}

async function stopDubbing(keepError = false): Promise<SessionState> {
  const prevError = keepError ? sessionState.errorMessage : null;
  if (await hasOffscreenDocument()) {
    try {
      await sendToOffscreen({ type: "OFFSCREEN_STOP" });
    } catch {
      // Offscreen document may already be tearing down.
    }
  }
  await closeOffscreenDocument();
  return setSessionState({
    ...INITIAL_SESSION_STATE,
    phase: prevError ? "error" : "idle",
    errorMessage: prevError,
  });
}

async function startDubbing(
  tabId: number,
  tabTitle?: string,
  settingsPatch?: Parameters<typeof saveSettings>[0],
): Promise<SessionState> {
  let tab: chrome.tabs.Tab | undefined;
  try {
    tab = await chrome.tabs.get(tabId);
  } catch {
    throw new Error("No se encontró la pestaña seleccionada.");
  }

  if (!isCapturableUrl(tab.url)) {
    throw new Error("Esta página del navegador no permite capturar audio. Abre un vídeo web normal.");
  }

  const settings = settingsPatch ? await saveSettings(settingsPatch) : await loadSettings();

  const health = await checkServerHealth(settings.serverUrl);
  if (!health.online) {
    const msg = health.error ?? "El servidor local no está disponible.";
    setSessionState({ ...INITIAL_SESSION_STATE, phase: "error", errorMessage: msg });
    throw new Error(msg);
  }

  // Only one active dubbed tab at a time.
  if (sessionState.activeTabId !== null || (await hasOffscreenDocument())) {
    await stopDubbing(false);
  }

  setSessionState({
    ...INITIAL_SESSION_STATE,
    phase: "starting",
    activeTabId: tabId,
    activeTabTitle: tabTitle ?? tab.title ?? "Pestaña activa",
    errorMessage: null,
  });

  let streamId: string;
  try {
    streamId = await new Promise<string>((resolve, reject) => {
      chrome.tabCapture.getMediaStreamId({ targetTabId: tabId }, (id) => {
        const lastError = chrome.runtime.lastError;
        if (lastError) {
          reject(new Error(lastError.message));
          return;
        }
        if (!id) {
          reject(new Error("No se obtuvo un streamId válido para esta pestaña."));
          return;
        }
        resolve(id);
      });
    });
  } catch (err) {
    const message = err instanceof Error
      ? err.message
      : "No se pudo obtener permiso de captura para esta pestaña.";
    setSessionState({ ...INITIAL_SESSION_STATE, phase: "error", errorMessage: message });
    throw new Error(message);
  }

  try {
    await ensureOffscreenDocument();
    await sendToOffscreen({
      type: "OFFSCREEN_START",
      tabId,
      streamId,
      settings,
    });
  } catch (err) {
    const message = err instanceof Error
      ? err.message
      : "Error al iniciar el documento de audio.";
    await stopDubbing(false);
    setSessionState({ ...INITIAL_SESSION_STATE, phase: "error", errorMessage: message });
    throw new Error(message);
  }

  return sessionState;
}

async function handlePopupMessage(
  message: PopupToBackgroundMessage,
): Promise<BackgroundResponse> {
  try {
    switch (message.type) {
      case "GET_STATE":
        return { ok: true, data: sessionState };

      case "START_DUBBING": {
        const state = await startDubbing(message.tabId, message.tabTitle, message.settings);
        return { ok: true, data: state };
      }

      case "STOP_DUBBING": {
        const state = await stopDubbing(false);
        return { ok: true, data: state };
      }

      case "UPDATE_SETTINGS": {
        const next = await saveSettings(message.patch);
        if (sessionState.phase !== "idle" && sessionState.phase !== "error") {
          if (message.patch.sourceLang !== undefined || message.patch.targetLang !== undefined) {
            await sendToOffscreen({
              type: "OFFSCREEN_UPDATE_CONFIG",
              sourceLang: next.sourceLang,
              targetLang: next.targetLang,
            }).catch(() => {});
          }
          if (message.patch.originalVolume !== undefined) {
            await sendToOffscreen({
              type: "OFFSCREEN_SET_VOLUME",
              volume: clampVolume(next.originalVolume),
            }).catch(() => {});
          }
        }
        return { ok: true, data: next };
      }

      case "SET_VOLUME": {
        const volume = clampVolume(message.volume);
        const next = await saveSettings({ originalVolume: volume });
        if (sessionState.phase !== "idle" && sessionState.phase !== "error") {
          await sendToOffscreen({
            type: "OFFSCREEN_SET_VOLUME",
            volume,
          }).catch(() => {});
        }
        return { ok: true, data: next };
      }

      case "RECAPTURE_VOICE": {
        if (sessionState.phase === "capturing_reference" || sessionState.phase === "dubbing") {
          await sendToOffscreen({ type: "OFFSCREEN_RECAPTURE" });
        }
        return { ok: true, data: sessionState };
      }
    }
  } catch (err) {
    return {
      ok: false,
      error: err instanceof Error ? err.message : "Error inesperado en la extensión.",
    };
  }
}

function handleOffscreenMessage(message: OffscreenToBackgroundMessage): void {
  switch (message.type) {
    case "OFFSCREEN_STATE":
      setSessionState(message.state);
      break;

    case "OFFSCREEN_ERROR":
      setSessionState({
        phase: "error",
        errorMessage: message.message,
      });
      break;

    case "OFFSCREEN_STOPPED": {
      const keepError = sessionState.phase === "error" && Boolean(sessionState.errorMessage);
      const errorMessage = keepError ? sessionState.errorMessage : null;
      setSessionState({
        ...INITIAL_SESSION_STATE,
        phase: keepError ? "error" : "idle",
        errorMessage,
      });
      void closeOffscreenDocument();
      break;
    }
  }
}

chrome.runtime.onMessage.addListener((message: unknown, _sender, sendResponse) => {
  if (!message || typeof message !== "object" || !("type" in message)) {
    return false;
  }
  const type = String((message as { type: unknown }).type);

  if (
    type === "OFFSCREEN_STATE" ||
    type === "OFFSCREEN_ERROR" ||
    type === "OFFSCREEN_STOPPED"
  ) {
    handleOffscreenMessage(message as OffscreenToBackgroundMessage);
    return false;
  }

  if (
    type === "GET_STATE" ||
    type === "START_DUBBING" ||
    type === "STOP_DUBBING" ||
    type === "UPDATE_SETTINGS" ||
    type === "SET_VOLUME" ||
    type === "RECAPTURE_VOICE"
  ) {
    void handlePopupMessage(message as PopupToBackgroundMessage).then(sendResponse);
    return true;
  }

  return false;
});

chrome.tabs.onRemoved.addListener((tabId) => {
  if (sessionState.activeTabId === tabId) {
    void stopDubbing(false);
  }
});

chrome.runtime.onInstalled.addListener(() => {
  updateBadge(sessionState);
});
