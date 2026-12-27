import { isValidSourceLang, isValidTargetLang } from "./languages";

export type SyncMode = "auto" | "sync" | "live";

export const MIN_SYNC_OFFSET_MS = -2000;
export const MAX_SYNC_OFFSET_MS = 2000;
export const SYNC_OFFSET_STEP_MS = 100;

export interface ExtensionSettings {
  serverUrl: string;
  sourceLang: string;
  targetLang: string;
  originalVolume: number; // 0.0 to 1.0
  dubVolume: number; // 0.0 to 1.0
  syncMode: SyncMode;
  syncOffsetMs: number; // -2000 to +2000
  autoStartServer: boolean;
}

export const DEFAULT_SERVER_URL = "http://127.0.0.1:8765";
export const DEFAULT_SERVER_RELEASES_URL =
  "https://github.com/RealHemoglobin/stood/releases/latest";

export function resolveServerReleasesUrl(raw?: string): string {
  const candidate = raw?.trim();
  if (!candidate) {
    return DEFAULT_SERVER_RELEASES_URL;
  }
  try {
    const parsed = new URL(candidate);
    if (parsed.protocol !== "https:" || parsed.username || parsed.password) {
      return DEFAULT_SERVER_RELEASES_URL;
    }
    return parsed.toString();
  } catch {
    return DEFAULT_SERVER_RELEASES_URL;
  }
}

const configuredReleasesUrl = (
  import.meta as ImportMeta & { env?: Record<string, string | undefined> }
).env?.VITE_STOOD_DUB_RELEASES_URL;

export const SERVER_RELEASES_URL = resolveServerReleasesUrl(configuredReleasesUrl);

export const DEFAULT_SETTINGS: Readonly<ExtensionSettings> = {
  serverUrl: DEFAULT_SERVER_URL,
  sourceLang: "auto",
  targetLang: "es",
  originalVolume: 0,
  dubVolume: 0.7,
  syncMode: "auto",
  syncOffsetMs: 0,
  autoStartServer: true,
};

const STORAGE_KEY = "stoodDubSettings";
const ALLOWED_HOSTS = new Set(["127.0.0.1", "localhost"]);

export interface ServerUrlValidationResult {
  valid: boolean;
  normalizedUrl: string;
  error?: string;
}

export function validateLocalServerUrl(raw: string): ServerUrlValidationResult {
  const trimmed = raw.trim();
  if (!trimmed) {
    return {
      valid: false,
      normalizedUrl: "",
      error: "Introduce la URL del servidor local (ej. http://127.0.0.1:8765).",
    };
  }

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return {
      valid: false,
      normalizedUrl: "",
      error: "Formato de URL no válido. Usa http://127.0.0.1:8765 o http://localhost:8765.",
    };
  }

  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
    return {
      valid: false,
      normalizedUrl: "",
      error: "Solo se permite el protocolo http:// para el servidor local.",
    };
  }

  if (parsed.protocol === "https:") {
    return {
      valid: false,
      normalizedUrl: "",
      error: "Usa http:// para conectar con el servidor local (ej. http://127.0.0.1:8765).",
    };
  }

  if (!ALLOWED_HOSTS.has(parsed.hostname.toLowerCase())) {
    return {
      valid: false,
      normalizedUrl: "",
      error: "Por privacidad, solo se permiten conexiones locales a 127.0.0.1 o localhost.",
    };
  }

  if (parsed.username || parsed.password) {
    return {
      valid: false,
      normalizedUrl: "",
      error: "La URL del servidor local no debe incluir credenciales.",
    };
  }

  if (parsed.search || parsed.hash) {
    return {
      valid: false,
      normalizedUrl: "",
      error: "La URL del servidor local no debe incluir parámetros ni fragmentos.",
    };
  }

  const pathname = parsed.pathname === "/" ? "" : parsed.pathname.replace(/\/+$/, "");
  if (pathname) {
    return {
      valid: false,
      normalizedUrl: "",
      error: "Usa solo el origen local sin ruta (ej. http://127.0.0.1:8765).",
    };
  }

  const port = parsed.port || "80";
  const numericPort = Number(port);
  if (!Number.isInteger(numericPort) || numericPort < 1 || numericPort > 65535) {
    return {
      valid: false,
      normalizedUrl: "",
      error: "El puerto debe estar entre 1 y 65535.",
    };
  }

  const normalizedUrl = parsed.port
    ? `http://${parsed.hostname.toLowerCase()}:${parsed.port}`
    : `http://${parsed.hostname.toLowerCase()}`;

  return { valid: true, normalizedUrl };
}

export function toWebSocketDubUrl(serverUrl: string): string {
  const result = validateLocalServerUrl(serverUrl);
  if (!result.valid) {
    throw new Error(result.error ?? "Invalid local server URL.");
  }
  const parsed = new URL(result.normalizedUrl);
  const portSuffix = parsed.port ? `:${parsed.port}` : "";
  return `ws://${parsed.hostname}${portSuffix}/ws/dub`;
}

const VALID_SYNC_MODES = new Set<SyncMode>(["auto", "sync", "live"]);

export function isValidSyncMode(value: unknown): value is SyncMode {
  return typeof value === "string" && VALID_SYNC_MODES.has(value as SyncMode);
}

export function clampSyncOffsetMs(value: number): number {
  if (!Number.isFinite(value)) {
    return 0;
  }
  const clamped = Math.max(MIN_SYNC_OFFSET_MS, Math.min(MAX_SYNC_OFFSET_MS, value));
  return Math.round(clamped / SYNC_OFFSET_STEP_MS) * SYNC_OFFSET_STEP_MS;
}

export function clampVolume(value: number): number {
  if (!Number.isFinite(value)) {
    return 0;
  }
  return Math.max(0, Math.min(1, value));
}

export function sanitizeSettings(raw: Partial<ExtensionSettings> | undefined): ExtensionSettings {
  const urlCheck = validateLocalServerUrl(raw?.serverUrl ?? DEFAULT_SETTINGS.serverUrl);
  const sourceLang = raw?.sourceLang && isValidSourceLang(raw.sourceLang)
    ? raw.sourceLang
    : DEFAULT_SETTINGS.sourceLang;
  const targetLang = raw?.targetLang && isValidTargetLang(raw.targetLang)
    ? raw.targetLang
    : DEFAULT_SETTINGS.targetLang;
  const originalVolume = typeof raw?.originalVolume === "number"
    ? clampVolume(raw.originalVolume)
    : DEFAULT_SETTINGS.originalVolume;
  const dubVolume = typeof raw?.dubVolume === "number"
    ? clampVolume(raw.dubVolume)
    : DEFAULT_SETTINGS.dubVolume;
  const syncMode = isValidSyncMode(raw?.syncMode) ? raw.syncMode : DEFAULT_SETTINGS.syncMode;
  const syncOffsetMs = typeof raw?.syncOffsetMs === "number"
    ? clampSyncOffsetMs(raw.syncOffsetMs)
    : DEFAULT_SETTINGS.syncOffsetMs;
  const autoStartServer = typeof raw?.autoStartServer === "boolean"
    ? raw.autoStartServer
    : DEFAULT_SETTINGS.autoStartServer;

  return {
    serverUrl: urlCheck.valid ? urlCheck.normalizedUrl : DEFAULT_SETTINGS.serverUrl,
    sourceLang,
    targetLang,
    originalVolume,
    dubVolume,
    syncMode,
    syncOffsetMs,
    autoStartServer,
  };
}

export async function loadSettings(): Promise<ExtensionSettings> {
  const stored = await chrome.storage.local.get(STORAGE_KEY);
  return sanitizeSettings(stored[STORAGE_KEY] as Partial<ExtensionSettings> | undefined);
}

export async function saveSettings(patch: Partial<ExtensionSettings>): Promise<ExtensionSettings> {
  const current = await loadSettings();
  const next = sanitizeSettings({ ...current, ...patch });
  await chrome.storage.local.set({ [STORAGE_KEY]: next });
  return next;
}
