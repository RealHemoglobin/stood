import { validateLocalServerUrl } from "./config";

export interface HealthCheckResult {
  online: boolean;
  serverUrl: string;
  version?: string;
  activeSessions?: number;
  rssMb?: number;
  inputSampleRate?: number;
  outputSampleRate?: number;
  error?: string;
}

interface ServerHealthPayload {
  status?: string;
  version?: string;
  active_sessions?: number;
  rss_mb?: number;
  input_sample_rate?: number;
  output_sample_rate?: number;
}

export async function checkServerHealth(
  serverUrl: string,
  timeoutMs = 2500,
): Promise<HealthCheckResult> {
  const check = validateLocalServerUrl(serverUrl);
  if (!check.valid) {
    return {
      online: false,
      serverUrl,
      error: check.error ?? "URL del servidor no válida.",
    };
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);

  try {
    const response = await fetch(`${check.normalizedUrl}/health`, {
      method: "GET",
      signal: controller.signal,
      cache: "no-store",
    });

    if (!response.ok) {
      return {
        online: false,
        serverUrl: check.normalizedUrl,
        error: `El servidor respondió con HTTP ${response.status}.`,
      };
    }

    const payload = (await response.json()) as ServerHealthPayload;
    if (payload.status !== "ok") {
      return {
        online: false,
        serverUrl: check.normalizedUrl,
        error: `Estado inesperado del servidor: ${payload.status ?? "desconocido"}.`,
      };
    }

    return {
      online: true,
      serverUrl: check.normalizedUrl,
      version: payload.version,
      activeSessions: payload.active_sessions,
      rssMb: payload.rss_mb,
      inputSampleRate: payload.input_sample_rate,
      outputSampleRate: payload.output_sample_rate,
    };
  } catch (err) {
    const isAbort = err instanceof DOMException && err.name === "AbortError";
    return {
      online: false,
      serverUrl: check.normalizedUrl,
      error: isAbort
        ? "Tiempo de espera agotado al conectar con el servidor local."
        : "No se pudo conectar con el servidor local.",
    };
  } finally {
    clearTimeout(timer);
  }
}
