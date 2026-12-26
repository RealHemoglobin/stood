export const NATIVE_HOST_NAME = "com.stood.dub_host";

export type NativeHostAction = "version" | "status" | "start" | "stop";

export type NativeHostAvailability =
  | "unknown"
  | "available"
  | "not_installed"
  | "forbidden_origin"
  | "error";

export interface NativeHostRequest {
  action: NativeHostAction;
  server_url?: string;
  timeout_s?: number;
}

export interface NativeHostHealthPayload {
  status?: string;
  version?: string;
  active_sessions?: number;
  rss_mb?: number;
  input_sample_rate?: number;
  output_sample_rate?: number;
}

export interface NativeHostResponse {
  ok: boolean;
  action?: NativeHostAction;
  host_name?: string;
  version?: string;
  platform?: string;
  os?: string;
  managed_by?: string;
  server_url?: string;
  running?: boolean;
  already_running?: boolean;
  pid?: number | null;
  health?: NativeHostHealthPayload | null;
  error_code?: string;
  error?: string;
}

export interface NativeHostCallResult {
  ok: boolean;
  availability: NativeHostAvailability;
  response?: NativeHostResponse;
  errorCode?: string;
  error?: string;
}

const DEFAULT_STATUS_TIMEOUT_MS = 4000;
const DEFAULT_START_TIMEOUT_MS = 20000;
const DEFAULT_STOP_TIMEOUT_MS = 12000;

export function classifyNativeMessagingError(message: string): {
  availability: NativeHostAvailability;
  errorCode: string;
  friendlyMessage: string;
} {
  const lower = message.toLowerCase();

  if (
    lower.includes("specified native messaging host not found") ||
    lower.includes("native messaging host not found")
  ) {
    return {
      availability: "not_installed",
      errorCode: "not_installed",
      friendlyMessage:
        "El control automático no está registrado en este navegador. Regístralo con register-native-host.",
    };
  }

  if (
    lower.includes("access to the specified native messaging host is forbidden") ||
    lower.includes("forbidden")
  ) {
    return {
      availability: "forbidden_origin",
      errorCode: "forbidden_origin",
      friendlyMessage:
        "El ID de esta extensión no está autorizado en allowed_origins del Native Messaging Host.",
    };
  }

  if (lower.includes("native host has exited")) {
    return {
      availability: "error",
      errorCode: "host_exited",
      friendlyMessage: "El helper nativo terminó inesperadamente antes de responder.",
    };
  }

  return {
    availability: "error",
    errorCode: "host_error",
    friendlyMessage: message || "Error al comunicarse con el Native Messaging Host.",
  };
}

export function sendNativeHostCommand(
  request: NativeHostRequest,
  timeoutMs = DEFAULT_STATUS_TIMEOUT_MS,
): Promise<NativeHostCallResult> {
  if (
    typeof chrome === "undefined" ||
    !chrome.runtime ||
    typeof chrome.runtime.sendNativeMessage !== "function"
  ) {
    return Promise.resolve({
      ok: false,
      availability: "not_installed",
      errorCode: "api_unavailable",
      error: "La API chrome.runtime.sendNativeMessage no está disponible en este contexto.",
    });
  }

  return new Promise<NativeHostCallResult>((resolve) => {
    let settled = false;
    const finish = (result: NativeHostCallResult): void => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve(result);
    };

    const timer = setTimeout(() => {
      finish({
        ok: false,
        availability: "available",
        errorCode: "timeout",
        error: "Tiempo de espera agotado esperando respuesta del Native Messaging Host.",
      });
    }, timeoutMs);

    try {
      chrome.runtime.sendNativeMessage(NATIVE_HOST_NAME, request, (rawResponse: unknown) => {
        const lastError = chrome.runtime.lastError;
        if (lastError) {
          const classified = classifyNativeMessagingError(lastError.message ?? "");
          finish({
            ok: false,
            availability: classified.availability,
            errorCode: classified.errorCode,
            error: classified.friendlyMessage,
          });
          return;
        }

        if (!rawResponse || typeof rawResponse !== "object") {
          finish({
            ok: false,
            availability: "error",
            errorCode: "invalid_response",
            error: "Respuesta no válida del Native Messaging Host.",
          });
          return;
        }

        const response = rawResponse as NativeHostResponse;
        if (response.ok) {
          finish({
            ok: true,
            availability: "available",
            response,
          });
          return;
        }

        finish({
          ok: false,
          availability: "available",
          response,
          errorCode: response.error_code ?? "host_error",
          error: response.error ?? "El Native Messaging Host informó un error.",
        });
      });
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      const classified = classifyNativeMessagingError(msg);
      finish({
        ok: false,
        availability: classified.availability,
        errorCode: classified.errorCode,
        error: classified.friendlyMessage,
      });
    }
  });
}

export function queryNativeHostStatus(serverUrl: string): Promise<NativeHostCallResult> {
  return sendNativeHostCommand({ action: "status", server_url: serverUrl }, DEFAULT_STATUS_TIMEOUT_MS);
}

export function startLocalServerViaNativeHost(
  serverUrl: string,
  timeoutS = 15,
): Promise<NativeHostCallResult> {
  const hostTimeoutMs = Math.max(DEFAULT_START_TIMEOUT_MS, (timeoutS + 5) * 1000);
  return sendNativeHostCommand(
    { action: "start", server_url: serverUrl, timeout_s: timeoutS },
    hostTimeoutMs,
  );
}

export function stopLocalServerViaNativeHost(
  serverUrl: string,
  timeoutS = 8,
): Promise<NativeHostCallResult> {
  const hostTimeoutMs = Math.max(DEFAULT_STOP_TIMEOUT_MS, (timeoutS + 4) * 1000);
  return sendNativeHostCommand(
    { action: "stop", server_url: serverUrl, timeout_s: timeoutS },
    hostTimeoutMs,
  );
}
