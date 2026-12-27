import {
  clampSyncOffsetMs,
  loadSettings,
  saveSettings,
  SERVER_RELEASES_URL,
  validateLocalServerUrl,
  type ExtensionSettings,
  type SyncMode,
} from "../shared/config";
import { checkServerHealth, type HealthCheckResult } from "../shared/health";
import { SOURCE_LANGUAGE_OPTIONS, SUPPORTED_LANGUAGES } from "../shared/languages";
import {
  INITIAL_SERVER_CONTROL_STATE,
  INITIAL_SESSION_STATE,
  type BackgroundResponse,
  type PopupToBackgroundMessage,
  type ServerControlBroadcastMessage,
  type ServerControlState,
  type SessionState,
  type StateBroadcastMessage,
} from "../shared/messages";

const serverPill = document.getElementById("serverPill") as HTMLButtonElement;
const serverPillText = document.getElementById("serverPillText") as HTMLSpanElement;
const offlineBanner = document.getElementById("offlineBanner") as HTMLElement;
const offlineDetail = document.getElementById("offlineDetail") as HTMLElement;
const nativeHostHint = document.getElementById("nativeHostHint") as HTMLElement;
const offlineManualCmd = document.getElementById("offlineManualCmd") as HTMLElement;
const startServerBtn = document.getElementById("startServerBtn") as HTMLButtonElement;
const retryHealthBtn = document.getElementById("retryHealthBtn") as HTMLButtonElement;
const openSetupBtn = document.getElementById("openSetupBtn") as HTMLButtonElement;
const sessionErrorBanner = document.getElementById("sessionErrorBanner") as HTMLElement;
const sessionErrorText = document.getElementById("sessionErrorText") as HTMLElement;

const sourceLangSelect = document.getElementById("sourceLangSelect") as HTMLSelectElement;
const targetLangSelect = document.getElementById("targetLangSelect") as HTMLSelectElement;
const swapLangBtn = document.getElementById("swapLangBtn") as HTMLButtonElement;
const originalVolumeSlider = document.getElementById("originalVolumeSlider") as HTMLInputElement;
const originalVolumeLabel = document.getElementById("originalVolumeLabel") as HTMLSpanElement;
const dubVolumeSlider = document.getElementById("dubVolumeSlider") as HTMLInputElement;
const dubVolumeLabel = document.getElementById("dubVolumeLabel") as HTMLSpanElement;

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

const serverDetails = document.getElementById("serverDetails") as HTMLDetailsElement;
const serverUrlInput = document.getElementById("serverUrlInput") as HTMLInputElement;
const saveServerUrlBtn = document.getElementById("saveServerUrlBtn") as HTMLButtonElement;
const serverUrlError = document.getElementById("serverUrlError") as HTMLElement;
const autoStartToggle = document.getElementById("autoStartToggle") as HTMLInputElement;
const stopServerBtn = document.getElementById("stopServerBtn") as HTMLButtonElement;
const serverMeta = document.getElementById("serverMeta") as HTMLElement;
const extensionIdCode = document.getElementById("extensionIdCode") as HTMLElement;
const copyExtIdBtn = document.getElementById("copyExtIdBtn") as HTMLButtonElement;
const nativeHostStatusText = document.getElementById("nativeHostStatusText") as HTMLElement;
const downloadServerLink = document.getElementById("downloadServerLink") as HTMLAnchorElement;
const downloadServerSettingsLink = document.getElementById(
  "downloadServerSettingsLink",
) as HTMLAnchorElement;
const extensionVersionLabel = document.getElementById("extensionVersionLabel") as HTMLSpanElement;

let currentTab: chrome.tabs.Tab | null = null;
let currentSettings: ExtensionSettings | null = null;
let currentState: SessionState = { ...INITIAL_SESSION_STATE };
let serverControl: ServerControlState = { ...INITIAL_SERVER_CONTROL_STATE };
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
      const prefix = vs.isLiveDetected ? "Directo" : "Buffer";
      syncStatusBadge.textContent = `${prefix}: ${formatDelayShort(vs.targetDelayMs)}${fpsSuffix}`;
    } else {
      const prefix = vs.isLiveDetected ? "Directo · llenando buffer…" : "Llenando buffer…";
      syncStatusBadge.textContent = `${prefix} (${formatDelayShort(vs.targetDelayMs)})`;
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

function renderServerControlUI(): void {
  const hostAvailable = serverControl.availability === "available";
  const isStarting = serverControl.transition === "starting";
  const isStopping = serverControl.transition === "stopping";
  const hostMissing =
    serverControl.availability === "not_installed" ||
    serverControl.availability === "forbidden_origin";

  // Start button inside offline banner
  if (!serverOnline && hostAvailable) {
    startServerBtn.classList.remove("hidden");
    startServerBtn.disabled = isStarting || isStopping;
    startServerBtn.textContent = isStarting ? "Iniciando servidor..." : "Iniciar servidor";
    nativeHostHint.classList.add("hidden");
    openSetupBtn.classList.add("hidden");
    offlineManualCmd.classList.add("hidden");
  } else {
    startServerBtn.classList.add("hidden");
    offlineManualCmd.classList.remove("hidden");
    if (!serverOnline && hostMissing) {
      nativeHostHint.textContent =
        serverControl.availability === "forbidden_origin"
          ? "El ID de esta extensión no está autorizado en el helper nativo."
          : "Control automático no registrado. Puedes arrancar manualmente o registrar el helper en Ajustes.";
      nativeHostHint.classList.remove("hidden");
      openSetupBtn.classList.remove("hidden");
    } else {
      nativeHostHint.classList.add("hidden");
      openSetupBtn.classList.add("hidden");
    }
  }

  // Stop button inside Server details
  if (serverOnline && hostAvailable) {
    stopServerBtn.classList.remove("hidden");
    stopServerBtn.disabled = isStarting || isStopping;
    stopServerBtn.textContent = isStopping ? "Deteniendo..." : "Detener servidor";
  } else {
    stopServerBtn.classList.add("hidden");
  }

  // Status summary in setup box
  if (hostAvailable) {
    const modeLabel = serverControl.managedBy ? ` (${serverControl.managedBy})` : "";
    nativeHostStatusText.textContent = `Helper nativo activo${modeLabel}.`;
  } else if (serverControl.availability === "forbidden_origin") {
    nativeHostStatusText.textContent =
      "ID no autorizado. Re-ejecuta register-native-host con este ID.";
  } else if (serverControl.availability === "not_installed") {
    nativeHostStatusText.textContent =
      "Helper nativo no registrado. Ejecuta register-native-host con el ID de arriba.";
  } else if (serverControl.availability === "error") {
    nativeHostStatusText.textContent = serverControl.error ?? "No se pudo consultar el helper nativo.";
  } else {
    nativeHostStatusText.textContent = "Comprobando helper nativo...";
  }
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

  renderServerControlUI();
  renderSessionState();
}

async function refreshNativeHostStatus(): Promise<void> {
  const res = await sendBg<ServerControlState>({ type: "GET_NATIVE_HOST_STATUS" });
  if (res.ok && res.data) {
    serverControl = res.data;
    renderServerControlUI();
    renderSessionState();
  }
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

  // Error banner (show session error when online, or when auto-start failed)
  if (
    currentState.phase === "error" &&
    currentState.errorMessage &&
    (serverOnline || Boolean(currentSettings?.autoStartServer))
  ) {
    sessionErrorText.textContent = currentState.errorMessage;
    sessionErrorBanner.classList.remove("hidden");
  } else {
    sessionErrorBanner.classList.add("hidden");
  }

  // Session card
  if (active) {
    sessionCard.classList.remove("hidden");
    if (currentState.phase === "starting") {
      sessionPhaseBadge.textContent =
        serverControl.transition === "starting"
          ? "Iniciando servidor local..."
          : "Iniciando captura...";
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
  const canAutoStart =
    !serverOnline &&
    Boolean(currentSettings?.autoStartServer) &&
    serverControl.availability === "available";
  toggleBtn.classList.toggle("btn-stop", active);
  if (active) {
    toggleBtn.textContent = viewingOtherTab ? "Detener doblaje activo" : "Desactivar doblaje";
    toggleBtn.disabled = isBusy;
  } else {
    toggleBtn.textContent = "Activar doblaje";
    toggleBtn.disabled = isBusy || (!serverOnline && !canAutoStart) || currentTab?.id === undefined;
  }

  recaptureBtn.disabled =
    isBusy || !(currentState.phase === "capturing_reference" || currentState.phase === "dubbing");

  renderSyncStatus(active);
}

function wireEvents(): void {
  serverPill.addEventListener("click", () => {
    void refreshHealth();
    void refreshNativeHostStatus();
  });
  retryHealthBtn.addEventListener("click", () => {
    void refreshHealth();
    void refreshNativeHostStatus();
  });
  openSetupBtn.addEventListener("click", () => {
    serverDetails.open = true;
    serverDetails.scrollIntoView({ behavior: "smooth", block: "nearest" });
  });

  startServerBtn.addEventListener("click", async () => {
    if (serverControl.transition !== "idle") return;
    serverControl = { ...serverControl, transition: "starting", error: null };
    renderServerControlUI();
    renderSessionState();

    const res = await sendBg<ServerControlState>({ type: "START_LOCAL_SERVER" });
    if (res.ok && res.data) {
      serverControl = res.data;
      await refreshHealth();
    } else {
      serverControl = {
        ...serverControl,
        transition: "idle",
        error: res.ok ? null : res.error,
      };
      if (!res.ok) {
        offlineDetail.textContent = res.error;
      }
      renderServerControlUI();
      renderSessionState();
    }
  });

  stopServerBtn.addEventListener("click", async () => {
    if (serverControl.transition !== "idle") return;
    serverControl = { ...serverControl, transition: "stopping", error: null };
    renderServerControlUI();
    renderSessionState();

    const res = await sendBg<ServerControlState>({ type: "STOP_LOCAL_SERVER" });
    if (res.ok && res.data) {
      serverControl = res.data;
      await refreshHealth();
    } else {
      serverControl = {
        ...serverControl,
        transition: "idle",
        error: res.ok ? null : res.error,
      };
      renderServerControlUI();
      renderSessionState();
    }
  });

  autoStartToggle.addEventListener("change", () => {
    const autoStartServer = autoStartToggle.checked;
    if (currentSettings) currentSettings.autoStartServer = autoStartServer;
    void sendBg({ type: "UPDATE_SETTINGS", patch: { autoStartServer } });
    renderSessionState();
  });

  copyExtIdBtn.addEventListener("click", async () => {
    const extId = chrome.runtime.id;
    if (!extId) return;
    try {
      await navigator.clipboard.writeText(extId);
      const prev = copyExtIdBtn.textContent;
      copyExtIdBtn.textContent = "Copiado";
      setTimeout(() => {
        copyExtIdBtn.textContent = prev;
      }, 1500);
    } catch {
      // Fallback selection handled by user-select: all on code element
    }
  });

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

  dubVolumeSlider.addEventListener("input", () => {
    const pct = Number(dubVolumeSlider.value);
    dubVolumeLabel.textContent = formatVolumeLabel(pct);
    const volume = pct / 100;
    if (currentSettings) currentSettings.dubVolume = volume;
    void sendBg({ type: "SET_DUB_VOLUME", volume });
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
          if (!serverOnline) {
            await refreshHealth();
          }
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
    if (!message || typeof message !== "object" || !("type" in message)) {
      return;
    }
    const type = (message as { type: unknown }).type;
    if (type === "STATE_UPDATED") {
      currentState = (message as StateBroadcastMessage).state;
      renderSessionState();
    } else if (type === "SERVER_CONTROL_UPDATED") {
      serverControl = (message as ServerControlBroadcastMessage).control;
      renderServerControlUI();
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
  const dubPct = Math.round(settings.dubVolume * 100);
  dubVolumeSlider.value = String(dubPct);
  dubVolumeLabel.textContent = formatVolumeLabel(dubPct);
  serverUrlInput.value = settings.serverUrl;
  autoStartToggle.checked = settings.autoStartServer;
  extensionIdCode.textContent = chrome.runtime.id || "(sin ID)";
  downloadServerLink.href = SERVER_RELEASES_URL;
  downloadServerSettingsLink.href = SERVER_RELEASES_URL;
  const manifestVersion = chrome.runtime.getManifest?.().version;
  extensionVersionLabel.textContent = manifestVersion ? `v${manifestVersion}` : "";

  renderServerControlUI();
  renderSessionState();
  await Promise.all([refreshHealth(), refreshNativeHostStatus()]);
}

void init();
