import {
  clampSyncOffsetMs,
  clampVolume,
  isValidSyncMode,
  loadSettings,
  saveSettings,
} from "../shared/config";
import { checkServerHealth } from "../shared/health";
import {
  INITIAL_SERVER_CONTROL_STATE,
  INITIAL_SESSION_STATE,
  INITIAL_VIDEO_SYNC_STATE,
  type BackgroundResponse,
  type BackgroundToContentMessage,
  type BackgroundToOffscreenMessage,
  type ContentSyncStatusMessage,
  type OffscreenToBackgroundMessage,
  type PopupToBackgroundMessage,
  type ServerControlBroadcastMessage,
  type ServerControlState,
  type SessionState,
  type StateBroadcastMessage,
} from "../shared/messages";
import {
  queryNativeHostStatus,
  startLocalServerViaNativeHost,
  stopLocalServerViaNativeHost,
} from "../shared/native-host";
import { AdaptiveDelayEstimator, resolveDelayProfile } from "../sync/delay-estimator";

const OFFSCREEN_DOCUMENT_PATH = "offscreen.html";
const CONTENT_SCRIPT_PATH = "video-sync.content.js";
const MIN_DELAY_UPDATE_DELTA_MS = 80;

let creatingOffscreen: Promise<void> | null = null;
let serverStartInFlight: Promise<ServerControlState> | null = null;
let serverStopInFlight: Promise<ServerControlState> | null = null;
let serverControlState: ServerControlState = { ...INITIAL_SERVER_CONTROL_STATE };
let sessionState: SessionState = {
  ...INITIAL_SESSION_STATE,
  videoSync: { ...INITIAL_VIDEO_SYNC_STATE },
};
const delayEstimator = new AdaptiveDelayEstimator();
let lastSentBaseDelayMs = delayEstimator.getBaseDelayMs();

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

function setServerControlState(patch: Partial<ServerControlState>): ServerControlState {
  serverControlState = { ...serverControlState, ...patch };
  const broadcast: ServerControlBroadcastMessage = {
    type: "SERVER_CONTROL_UPDATED",
    control: serverControlState,
  };
  chrome.runtime.sendMessage(broadcast).catch(() => {
    // Popup might not be open.
  });
  return serverControlState;
}

async function refreshNativeHostStatus(serverUrl?: string): Promise<ServerControlState> {
  const settings = await loadSettings();
  const targetUrl = serverUrl ?? settings.serverUrl;
  const result = await queryNativeHostStatus(targetUrl);

  if (result.ok && result.response) {
    return setServerControlState({
      availability: "available",
      transition: "idle",
      running: Boolean(result.response.running),
      managedBy: result.response.managed_by ?? null,
      hostVersion: result.response.version ?? null,
      error: null,
    });
  }

  return setServerControlState({
    availability: result.availability,
    transition: "idle",
    running: result.response?.running ?? null,
    managedBy: result.response?.managed_by ?? null,
    hostVersion: result.response?.version ?? null,
    error: result.error ?? null,
  });
}

async function startLocalServer(serverUrl?: string): Promise<ServerControlState> {
  if (serverStartInFlight) {
    return serverStartInFlight;
  }

  const run = async (): Promise<ServerControlState> => {
    const settings = await loadSettings();
    const targetUrl = serverUrl ?? settings.serverUrl;
    setServerControlState({ transition: "starting", error: null });

    const result = await startLocalServerViaNativeHost(targetUrl);
    if (result.ok && result.response) {
      return setServerControlState({
        availability: "available",
        transition: "idle",
        running: Boolean(result.response.running),
        managedBy: result.response.managed_by ?? null,
        error: null,
      });
    }

    return setServerControlState({
      availability: result.availability,
      transition: "idle",
      running: result.response?.running ?? false,
      error: result.error ?? "No se pudo iniciar el servidor local.",
    });
  };

  serverStartInFlight = run().finally(() => {
    serverStartInFlight = null;
  });
  return serverStartInFlight;
}

async function stopLocalServer(serverUrl?: string): Promise<ServerControlState> {
  if (serverStopInFlight) {
    return serverStopInFlight;
  }

  const run = async (): Promise<ServerControlState> => {
    const settings = await loadSettings();
    const targetUrl = serverUrl ?? settings.serverUrl;

    // Stop any active dubbing session cleanly before shutting down the server.
    if (sessionState.phase !== "idle" && sessionState.phase !== "error") {
      await stopDubbing(false);
    } else if (await hasOffscreenDocument()) {
      await stopDubbing(false);
    }

    setServerControlState({ transition: "stopping", error: null });
    const result = await stopLocalServerViaNativeHost(targetUrl);
    if (result.ok && result.response) {
      return setServerControlState({
        availability: "available",
        transition: "idle",
        running: Boolean(result.response.running),
        managedBy: result.response.managed_by ?? null,
        error: null,
      });
    }

    return setServerControlState({
      availability: result.availability,
      transition: "idle",
      running: result.response?.running ?? null,
      error: result.error ?? "No se pudo detener el servidor local.",
    });
  };

  serverStopInFlight = run().finally(() => {
    serverStopInFlight = null;
  });
  return serverStopInFlight;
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

async function sendToContent(tabId: number, message: BackgroundToContentMessage): Promise<boolean> {
  try {
    await chrome.tabs.sendMessage(tabId, message);
    return true;
  } catch {
    // Tab might have closed or content script is not injected.
    return false;
  }
}

async function injectAndStartVideoSync(
  tabId: number,
  syncMode: import("../shared/config").SyncMode,
  syncOffsetMs: number,
): Promise<void> {
  delayEstimator.reset();
  lastSentBaseDelayMs = delayEstimator.getBaseDelayMs();
  const maxBufferMs = delayEstimator.getMaxBufferMs();
  try {
    await chrome.scripting.executeScript({
      target: { tabId },
      files: [CONTENT_SCRIPT_PATH],
    });
    await sendToContent(tabId, {
      type: "CONTENT_SYNC_START",
      syncMode,
      syncOffsetMs,
      baseDelayMs: lastSentBaseDelayMs,
      maxBufferMs,
    });
  } catch {
    // Degrade cleanly to no-buffer mode if the tab disallows script injection.
    setSessionState({
      videoSync: {
        active: true,
        effectiveMode: "live",
        reason: "unsupported",
        targetDelayMs: 0,
        bufferedMs: 0,
        fps: 0,
        isLiveDetected: false,
      },
    });
  }
}

async function stopVideoSync(tabId: number | null): Promise<void> {
  delayEstimator.configure(resolveDelayProfile());
  lastSentBaseDelayMs = delayEstimator.getBaseDelayMs();
  if (tabId !== null) {
    await sendToContent(tabId, { type: "CONTENT_SYNC_STOP" });
  }
}

async function stopDubbing(keepError = false): Promise<SessionState> {
  const prevError = keepError ? sessionState.errorMessage : null;
  const tabId = sessionState.activeTabId;
  await stopVideoSync(tabId);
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
    videoSync: { ...INITIAL_VIDEO_SYNC_STATE },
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

  let health = await checkServerHealth(settings.serverUrl);
  if (!health.online) {
    if (settings.autoStartServer) {
      setSessionState({
        ...INITIAL_SESSION_STATE,
        phase: "starting",
        activeTabId: tabId,
        activeTabTitle: tabTitle ?? tab.title ?? "Pestaña activa",
        errorMessage: null,
      });
      const control = await startLocalServer(settings.serverUrl);
      if (control.running) {
        health = await checkServerHealth(settings.serverUrl, 3000);
      }
      if (!health.online) {
        const msg =
          control.error ??
          health.error ??
          "El servidor local no está disponible y no se pudo iniciar automáticamente.";
        setSessionState({ ...INITIAL_SESSION_STATE, phase: "error", errorMessage: msg });
        throw new Error(msg);
      }
    } else {
      const msg = health.error ?? "El servidor local no está disponible.";
      setSessionState({ ...INITIAL_SESSION_STATE, phase: "error", errorMessage: msg });
      throw new Error(msg);
    }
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

  const delayProfile = resolveDelayProfile({
    profile: health.profile,
    expectedLatencyS: health.expectedLatencyS,
  });
  delayEstimator.configure(delayProfile);
  void injectAndStartVideoSync(tabId, settings.syncMode, settings.syncOffsetMs);

  return sessionState;
}

async function handlePopupMessage(
  message: PopupToBackgroundMessage,
): Promise<BackgroundResponse> {
  try {
    switch (message.type) {
      case "GET_STATE":
        return { ok: true, data: sessionState };

      case "GET_NATIVE_HOST_STATUS": {
        const control = await refreshNativeHostStatus();
        return { ok: true, data: control };
      }

      case "START_LOCAL_SERVER": {
        const control = await startLocalServer();
        if (!control.running) {
          return { ok: false, error: control.error ?? "No se pudo iniciar el servidor local." };
        }
        return { ok: true, data: control };
      }

      case "STOP_LOCAL_SERVER": {
        const control = await stopLocalServer();
        if (control.error && control.running !== false) {
          return { ok: false, error: control.error };
        }
        return { ok: true, data: control };
      }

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
          if (message.patch.dubVolume !== undefined) {
            await sendToOffscreen({
              type: "OFFSCREEN_SET_DUB_VOLUME",
              volume: clampVolume(next.dubVolume),
            }).catch(() => {});
          }
          if (
            (message.patch.syncMode !== undefined || message.patch.syncOffsetMs !== undefined) &&
            sessionState.activeTabId !== null
          ) {
            await sendToContent(sessionState.activeTabId, {
              type: "CONTENT_SYNC_UPDATE",
              syncMode: next.syncMode,
              syncOffsetMs: next.syncOffsetMs,
              maxBufferMs: delayEstimator.getMaxBufferMs(),
            });
          }
        }
        return { ok: true, data: next };
      }

      case "SET_SYNC_SETTINGS": {
        const patch: Partial<import("../shared/config").ExtensionSettings> = {};
        if (message.syncMode !== undefined && isValidSyncMode(message.syncMode)) {
          patch.syncMode = message.syncMode;
        }
        if (message.syncOffsetMs !== undefined) {
          patch.syncOffsetMs = clampSyncOffsetMs(message.syncOffsetMs);
        }
        const next = await saveSettings(patch);
        if (
          sessionState.phase !== "idle" &&
          sessionState.phase !== "error" &&
          sessionState.activeTabId !== null
        ) {
          const delivered = await sendToContent(sessionState.activeTabId, {
            type: "CONTENT_SYNC_UPDATE",
            syncMode: next.syncMode,
            syncOffsetMs: next.syncOffsetMs,
            maxBufferMs: delayEstimator.getMaxBufferMs(),
          });
          if (!delivered) {
            await injectAndStartVideoSync(
              sessionState.activeTabId,
              next.syncMode,
              next.syncOffsetMs,
            );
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

      case "SET_DUB_VOLUME": {
        const volume = clampVolume(message.volume);
        const next = await saveSettings({ dubVolume: volume });
        if (sessionState.phase !== "idle" && sessionState.phase !== "error") {
          await sendToOffscreen({
            type: "OFFSCREEN_SET_DUB_VOLUME",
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
    case "OFFSCREEN_STATE": {
      setSessionState(message.state);
      const segment = message.state.lastSegment;
      if (segment && sessionState.activeTabId !== null) {
        const nextBaseDelayMs = delayEstimator.recordSegment(segment.totalS);
        if (Math.abs(nextBaseDelayMs - lastSentBaseDelayMs) >= MIN_DELAY_UPDATE_DELTA_MS) {
          lastSentBaseDelayMs = nextBaseDelayMs;
          void sendToContent(sessionState.activeTabId, {
            type: "CONTENT_SYNC_UPDATE",
            baseDelayMs: nextBaseDelayMs,
            maxBufferMs: delayEstimator.getMaxBufferMs(),
          });
        }
      }
      break;
    }

    case "OFFSCREEN_ERROR":
      setSessionState({
        phase: "error",
        errorMessage: message.message,
      });
      break;

    case "OFFSCREEN_STOPPED": {
      const keepError = sessionState.phase === "error" && Boolean(sessionState.errorMessage);
      const errorMessage = keepError ? sessionState.errorMessage : null;
      const tabId = sessionState.activeTabId;
      void stopVideoSync(tabId);
      setSessionState({
        ...INITIAL_SESSION_STATE,
        videoSync: { ...INITIAL_VIDEO_SYNC_STATE },
        phase: keepError ? "error" : "idle",
        errorMessage,
      });
      void closeOffscreenDocument();
      break;
    }
  }
}

function handleContentStatusMessage(
  message: ContentSyncStatusMessage,
  sender: chrome.runtime.MessageSender,
): void {
  if (sessionState.phase === "idle" || sessionState.phase === "error") {
    return;
  }
  if (
    sessionState.activeTabId !== null &&
    sender.tab?.id !== undefined &&
    sender.tab.id !== sessionState.activeTabId
  ) {
    return;
  }
  setSessionState({ videoSync: message.status });
}

chrome.runtime.onMessage.addListener((message: unknown, sender, sendResponse) => {
  if (!message || typeof message !== "object" || !("type" in message)) {
    return false;
  }
  const type = String((message as { type: unknown }).type);

  if (type === "CONTENT_SYNC_STATUS") {
    handleContentStatusMessage(message as ContentSyncStatusMessage, sender);
    return false;
  }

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
    type === "GET_NATIVE_HOST_STATUS" ||
    type === "START_LOCAL_SERVER" ||
    type === "STOP_LOCAL_SERVER" ||
    type === "START_DUBBING" ||
    type === "STOP_DUBBING" ||
    type === "UPDATE_SETTINGS" ||
    type === "SET_VOLUME" ||
    type === "SET_DUB_VOLUME" ||
    type === "SET_SYNC_SETTINGS" ||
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
