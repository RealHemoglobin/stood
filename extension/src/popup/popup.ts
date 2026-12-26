import {
  clampSyncOffsetMs,
  loadSettings,
  saveSettings,
  validateLocalServerUrl,
  type ExtensionSettings,
  type SyncMode,
} from "../shared/config";
import { checkServerHealth, type HealthCheckResult } from "../shared/health";
import { SOURCE_LANGUAGE_OPTIONS, SUPPORTED_LANGUAGES } from "../shared/languages";
import {
  INITIAL_SESSION_STATE,
  type BackgroundResponse,
  type PopupToBackgroundMessage,
  type SessionState,
  type StateBroadcastMessage,
} from "../shared/messages";

const serverPill = document.getElementById("serverPill") as HTMLButtonElement;
const serverPillText = document.getElementById("serverPillText") as HTMLSpanElement;
const offlineBanner = document.getElementById("offlineBanner") as HTMLElement;
const offlineDetail = document.getElementById("offlineDetail") as HTMLElement;
const retryHealthBtn = document.getElementById("retryHealthBtn") as HTMLButtonElement;
const sessionErrorBanner = document.getElementById("sessionErrorBanner") as HTMLElement;
const sessionErrorText = document.getElementById("sessionErrorText") as HTMLElement;

const sourceLangSelect = document.getElementById("sourceLangSelect") as HTMLSelectElement;
const targetLangSelect = document.getElementById("targetLangSelect") as HTMLSelectElement;
const swapLangBtn = document.getElementById("swapLangBtn") as HTMLButtonElement;
const originalVolumeSlider = document.getElementById("originalVolumeSlider") as HTMLInputElement;
const originalVolumeLabel = document.getElementById("originalVolumeLabel") as HTMLSpanElement;

const syncModeButtons = Array.from(
  document.querySelectorAll<HTMLButtonElement>("[data-sync-mode]"),
);
const syncStatusBadge = document.getElementById("syncStatusBadge") as HTMLSpanElement;
const syncOffsetGroup = document.getElementById("syncOffsetGroup") as HTMLElement;
const syncOffsetSlider = document.getElementById("syncOffsetSlider") as HTMLInputElement;
const syncOffsetLabel = document.getElementById("syncOffsetLabel") as HTMLSpanElement;
const resetOffsetBtn = document.getElementById("resetOffsetBtn") as HTMLButtonElement;
const syncHintText = document.getElementById("syncHintText") as HTMLParagraphElement;

const sessionCard = document.getElementById("sessionCard") as HTMLElement;
const sessionPhaseBadge = document.getElementById("sessionPhaseBadge") as HTMLSpanElement;
const sessionLatency = document.getElementById("sessionLatency") as HTMLSpanElement;
const sessionTabLabel = document.getElementById("sessionTabLabel") as HTMLElement;
const sessionNote = document.getElementById("sessionNote") as HTMLElement;
const sessionTranscript = document.getElementById("sessionTranscript") as HTMLElement;

const toggleBtn = document.getElementById("toggleBtn") as HTMLButtonElement;
const recaptureBtn = document.getElementById("recaptureBtn") as HTMLButtonElement;

const serverUrlInput = document.getElementById("serverUrlInput") as HTMLInputElement;
const saveServerUrlBtn = document.getElementById("saveServerUrlBtn") as HTMLButtonElement;
const serverUrlError = document.getElementById("serverUrlError") as HTMLElement;
const serverMeta = document.getElementById("serverMeta") as HTMLElement;

let currentTab: chrome.tabs.Tab | null = null;
let currentSettings: ExtensionSettings | null = null;
let currentState: SessionState = { ...INITIAL_SESSION_STATE };
let serverOnline = false;
let isBusy = false;

async function sendBg<T = unknown>(message: PopupToBackgroundMessage): Promise<BackgroundResponse<T>> {
  return (await chrome.runtime.sendMessage(message)) as BackgroundResponse<T>;
}

function populateLanguageSelects(): void {
  sourceLangSelect.innerHTML = "";
  for (const lang of SOURCE_LANGUAGE_OPTIONS) {
    const opt = document.createElement("option");
    opt.value = lang.code;
    opt.textContent = lang.label;
    sourceLangSelect.appendChild(opt);
  }

  targetLangSelect.innerHTML = "";
  for (const lang of SUPPORTED_LANGUAGES) {
    const opt = document.createElement("option");
    opt.value = lang.code;
    opt.textContent = lang.label;
    targetLangSelect.appendChild(opt);
  }
}

function formatVolumeLabel(pct: number): string {
  return pct <= 0 ? "Silenciado (0 %)" : `${pct} %`;
}

function formatOffsetLabel(offsetMs: number): string {
  if (offsetMs === 0) return "0 ms";
  const sign = offsetMs > 0 ? "+" : "-";
  const abs = Math.abs(offsetMs);
  if (abs >= 1000) {
    return `${sign}${(abs / 1000).toFixed(1).replace(".", ",")} s`;
  }
  return `${sign}${abs} ms`;
}

function formatDelayShort(delayMs: number): string {
  return `${(delayMs / 1000).toFixed(1).replace(".", ",")} s`;
}

function renderSyncModeButtons(mode: SyncMode): void {
  for (const btn of syncModeButtons) {
    const active = btn.dataset.syncMode === mode;
    btn.classList.toggle("active", active);
    btn.setAttribute("aria-pressed", String(active));
  }
}

function renderSyncStatus(active: boolean): void {
  const mode = currentSettings?.syncMode ?? "auto";
  const offsetMs = currentSettings?.syncOffsetMs ?? 0;
  renderSyncModeButtons(mode);
  syncOffsetSlider.value = String(offsetMs);
  syncOffsetLabel.textContent = formatOffsetLabel(offsetMs);
  resetOffsetBtn.disabled = offsetMs === 0;

  if (!active) {
    syncStatusBadge.classList.add("hidden");
    syncStatusBadge.classList.remove("sync-status-warn");
    syncOffsetGroup.classList.toggle("is-dimmed", mode === "live");
    if (mode === "live") {
      syncHintText.textContent = "Preajuste guardado (sin buffer en modo Directo).";
      syncHintText.classList.remove("hidden");
    } else {
      syncHintText.classList.add("hidden");
    }
    return;
  }

  const vs = currentState.videoSync;
  syncStatusBadge.classList.remove("hidden", "sync-status-warn");

  if (vs.effectiveMode === "sync") {
    if (vs.bufferedMs > 0) {
      const fpsSuffix = vs.fps > 0 ? ` (${vs.fps} fps)` : "";
      syncStatusBadge.textContent = `Buffer: ${formatDelayShort(vs.targetDelayMs)}${fpsSuffix}`;
    } else {
      syncStatusBadge.textContent = `Llenando buffer… (${formatDelayShort(vs.targetDelayMs)})`;
    }
    syncOffsetGroup.classList.remove("is-dimmed");
    syncHintText.classList.add("hidden");
    return;
  }

  syncStatusBadge.classList.add("sync-status-warn");
  syncOffsetGroup.classList.add("is-dimmed");

  switch (vs.reason) {
    case "live_stream":
      syncStatusBadge.textContent = "Directo detectado";
      syncHintText.textContent = "Modo directo detectado (sin buffer visual).";
      break;
    case "drm_protected":
      syncStatusBadge.textContent = "Sin buffer (DRM)";
      syncHintText.textContent = "Vídeo protegido/DRM: fallback automático sin buffer.";
      break;
    case "cors_blocked":
      syncStatusBadge.textContent = "Sin buffer (CORS)";
      syncHintText.textContent = "El reproductor bloquea lectura de frames (sin buffer).";
      break;
    case "no_video":
      syncStatusBadge.textContent = "Sin vídeo detectado";
      syncHintText.textContent = "No se encontró un <video> compatible en la pestaña.";
      break;
    case "unsupported":
      syncStatusBadge.textContent = "Sin buffer";
      syncHintText.textContent = "Esta página no admite sincronización visual.";
      break;
    case "user_live_mode":
    default:
      syncStatusBadge.textContent = "Modo directo";
      syncHintText.textContent = "Buffer desactivado manualmente (retardo natural).";
      break;
  }
  syncHintText.classList.remove("hidden");
}

function updateSwapButtonState(): void {
  swapLangBtn.disabled = sourceLangSelect.value === "auto";
}

function applyHealthUI(health: HealthCheckResult): void {
  serverOnline = health.online;
  serverPill.classList.remove("status-online", "status-offline", "status-checking");

  if (health.online) {
    serverPill.classList.add("status-online");
    serverPillText.textContent = "Conectado";
    offlineBanner.classList.add("hidden");
    const parts: string[] = [];
    if (health.version) parts.push(`v${health.version}`);
    if (typeof health.activeSessions === "number") {
      parts.push(`sesiones: ${health.activeSessions}`);
    }
    if (typeof health.rssMb === "number") {
      parts.push(`RAM: ${Math.round(health.rssMb)} MB`);
    }
    serverMeta.textContent = parts.join(" · ");
  } else {
    serverPill.classList.add("status-offline");
    serverPillText.textContent = "Desconectado";
    offlineDetail.textContent = health.error ?? "Inicia el servidor en tu equipo y pulsa Reintentar.";
    offlineBanner.classList.remove("hidden");
    serverMeta.textContent = "";
  }

  renderSessionState();
}

async function refreshHealth(): Promise<void> {
  if (!currentSettings) return;
  serverPill.classList.remove("status-online", "status-offline");
  serverPill.classList.add("status-checking");
  serverPillText.textContent = "Comprobando...";

  const result = await checkServerHealth(currentSettings.serverUrl);
  applyHealthUI(result);
}

function isActivePhase(phase: SessionState["phase"]): boolean {
  return phase === "starting" || phase === "capturing_reference" || phase === "dubbing";
}

function renderSessionState(): void {
  const active = isActivePhase(currentState.phase);
  const viewingOtherTab =
    active &&
    currentState.activeTabId !== null &&
    currentTab?.id !== undefined &&
    currentState.activeTabId !== currentTab.id;

  // Error banner (only show session error if server is online or error differs)
  if (currentState.phase === "error" && currentState.errorMessage && serverOnline) {
    sessionErrorText.textContent = currentState.errorMessage;
    sessionErrorBanner.classList.remove("hidden");
  } else {
    sessionErrorBanner.classList.add("hidden");
  }

  // Session card
  if (active) {
    sessionCard.classList.remove("hidden");
    if (currentState.phase === "starting") {
      sessionPhaseBadge.textContent = "Iniciando captura...";
    } else if (currentState.phase === "capturing_reference") {
      sessionPhaseBadge.textContent = "Capturando voz (~5 s)...";
    } else {
      sessionPhaseBadge.textContent = "Doblando en vivo";
    }

    sessionTabLabel.textContent = currentState.activeTabTitle ?? "Pestaña activa";

    if (viewingOtherTab) {
      sessionNote.textContent = "Doblando esta pestaña en segundo plano.";
      sessionNote.classList.remove("hidden");
    } else {
      sessionNote.classList.add("hidden");
    }

    if (currentState.lastSegment) {
      sessionLatency.textContent = `${currentState.lastSegment.totalS.toFixed(2)} s`;
      if (currentState.lastSegment.translatedText) {
        sessionTranscript.textContent = currentState.lastSegment.translatedText;
        sessionTranscript.classList.remove("hidden");
      } else {
        sessionTranscript.classList.add("hidden");
      }
    } else {
      sessionLatency.textContent = "";
      sessionTranscript.classList.add("hidden");
    }
  } else {
    sessionCard.classList.add("hidden");
  }

  // Buttons
  toggleBtn.classList.toggle("btn-stop", active);
  if (active) {
    toggleBtn.textContent = viewingOtherTab ? "Detener doblaje activo" : "Desactivar doblaje";
    toggleBtn.disabled = isBusy;
  } else {
    toggleBtn.textContent = "Activar doblaje";
    toggleBtn.disabled = isBusy || !serverOnline || currentTab?.id === undefined;
  }

  recaptureBtn.disabled =
    isBusy || !(currentState.phase === "capturing_reference" || currentState.phase === "dubbing");

  renderSyncStatus(active);
}

function wireEvents(): void {
  serverPill.addEventListener("click", () => void refreshHealth());
  retryHealthBtn.addEventListener("click", () => void refreshHealth());

  sourceLangSelect.addEventListener("change", () => {
    updateSwapButtonState();
    const sourceLang = sourceLangSelect.value;
    if (currentSettings) currentSettings.sourceLang = sourceLang;
    void sendBg({ type: "UPDATE_SETTINGS", patch: { sourceLang } });
  });

  targetLangSelect.addEventListener("change", () => {
    const targetLang = targetLangSelect.value;
    if (currentSettings) currentSettings.targetLang = targetLang;
    void sendBg({ type: "UPDATE_SETTINGS", patch: { targetLang } });
  });

  swapLangBtn.addEventListener("click", () => {
    const prevSource = sourceLangSelect.value;
    const prevTarget = targetLangSelect.value;
    if (prevSource === "auto") return;
    sourceLangSelect.value = prevTarget;
    targetLangSelect.value = prevSource;
    if (currentSettings) {
      currentSettings.sourceLang = prevTarget;
      currentSettings.targetLang = prevSource;
    }
    void sendBg({
      type: "UPDATE_SETTINGS",
      patch: { sourceLang: prevTarget, targetLang: prevSource },
    });
  });

  originalVolumeSlider.addEventListener("input", () => {
    const pct = Number(originalVolumeSlider.value);
    originalVolumeLabel.textContent = formatVolumeLabel(pct);
    const volume = pct / 100;
    if (currentSettings) currentSettings.originalVolume = volume;
    void sendBg({ type: "SET_VOLUME", volume });
  });

  for (const btn of syncModeButtons) {
    btn.addEventListener("click", () => {
      const mode = btn.dataset.syncMode as SyncMode | undefined;
      if (!mode) return;
      if (currentSettings) currentSettings.syncMode = mode;
      renderSyncStatus(isActivePhase(currentState.phase));
      void sendBg({ type: "SET_SYNC_SETTINGS", syncMode: mode });
    });
  }

  syncOffsetSlider.addEventListener("input", () => {
    const offsetMs = clampSyncOffsetMs(Number(syncOffsetSlider.value));
    if (currentSettings) currentSettings.syncOffsetMs = offsetMs;
    syncOffsetLabel.textContent = formatOffsetLabel(offsetMs);
    resetOffsetBtn.disabled = offsetMs === 0;
    void sendBg({ type: "SET_SYNC_SETTINGS", syncOffsetMs: offsetMs });
  });

  resetOffsetBtn.addEventListener("click", () => {
    if (currentSettings) currentSettings.syncOffsetMs = 0;
    syncOffsetSlider.value = "0";
    syncOffsetLabel.textContent = formatOffsetLabel(0);
    resetOffsetBtn.disabled = true;
    void sendBg({ type: "SET_SYNC_SETTINGS", syncOffsetMs: 0 });
  });

  toggleBtn.addEventListener("click", async () => {
    if (isBusy) return;
    isBusy = true;
    renderSessionState();

    try {
      if (isActivePhase(currentState.phase)) {
        const res = await sendBg<SessionState>({ type: "STOP_DUBBING" });
        if (res.ok) {
          currentState = res.data;
        }
      } else if (currentTab?.id !== undefined) {
        const res = await sendBg<SessionState>({
          type: "START_DUBBING",
          tabId: currentTab.id,
          tabTitle: currentTab.title,
          settings: currentSettings ?? undefined,
        });
        if (res.ok) {
          currentState = res.data;
        } else {
          currentState = {
            ...INITIAL_SESSION_STATE,
            phase: "error",
            errorMessage: res.error,
          };
        }
      }
    } finally {
      isBusy = false;
      renderSessionState();
    }
  });

  recaptureBtn.addEventListener("click", async () => {
    if (isBusy) return;
    await sendBg({ type: "RECAPTURE_VOICE" });
  });

  saveServerUrlBtn.addEventListener("click", async () => {
    const check = validateLocalServerUrl(serverUrlInput.value);
    if (!check.valid) {
      serverUrlError.textContent = check.error ?? "URL local no válida.";
      serverUrlError.classList.remove("hidden");
      return;
    }
    serverUrlError.classList.add("hidden");
    serverUrlInput.value = check.normalizedUrl;
    currentSettings = await saveSettings({ serverUrl: check.normalizedUrl });
    await refreshHealth();
  });

  chrome.runtime.onMessage.addListener((message: unknown) => {
    if (
      message &&
      typeof message === "object" &&
      (message as StateBroadcastMessage).type === "STATE_UPDATED"
    ) {
      currentState = (message as StateBroadcastMessage).state;
      renderSessionState();
    }
  });
}

async function init(): Promise<void> {
  populateLanguageSelects();
  wireEvents();

  const [tabs, settings, stateRes] = await Promise.all([
    chrome.tabs.query({ active: true, currentWindow: true }),
    loadSettings(),
    sendBg<SessionState>({ type: "GET_STATE" }),
  ]);

  currentTab = tabs[0] ?? null;
  currentSettings = settings;
  if (stateRes.ok && stateRes.data) {
    currentState = stateRes.data;
  }

  sourceLangSelect.value = settings.sourceLang;
  targetLangSelect.value = settings.targetLang;
  updateSwapButtonState();

  const pct = Math.round(settings.originalVolume * 100);
  originalVolumeSlider.value = String(pct);
  originalVolumeLabel.textContent = formatVolumeLabel(pct);
  serverUrlInput.value = settings.serverUrl;

  renderSessionState();
  await refreshHealth();
}

void init();
