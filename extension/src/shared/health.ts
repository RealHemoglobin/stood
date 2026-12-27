import { validateLocalServerUrl } from "./config";

export interface ServerExpectedLatency {
  minS: number;
  typicalS: number;
  maxS: number;
}

export interface HealthCheckResult {
  online: boolean;
  serverUrl: string;
  version?: string;
  activeSessions?: number;
  rssMb?: number;
  inputSampleRate?: number;
  outputSampleRate?: number;
  profile?: string;
  expectedLatencyS?: ServerExpectedLatency;
  error?: string;
}

interface ServerExpectedLatencyPayload {
  min?: unknown;
  typical?: unknown;
  max?: unknown;
  min_s?: unknown;
  typical_s?: unknown;
  max_s?: unknown;
}

interface ServerHealthPayload {
  status?: string;
  version?: string;
  active_sessions?: number;
  rss_mb?: number;
  input_sample_rate?: number;
  output_sample_rate?: number;
  profile?: unknown;
  expected_latency_s?: ServerExpectedLatencyPayload;
}

function isPositiveFiniteNumber(value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value) && value > 0;
}

function parseExpectedLatency(payload: ServerExpectedLatencyPayload | undefined): ServerExpectedLatency | undefined {
  if (!payload || typeof payload !== "object") {
    return undefined;
  }
  const minVal = payload.min ?? payload.min_s;
  const typicalVal = payload.typical ?? payload.typical_s;
  const maxVal = payload.max ?? payload.max_s;
  if (
    !isPositiveFiniteNumber(minVal) ||
    !isPositiveFiniteNumber(typicalVal) ||
    !isPositiveFiniteNumber(maxVal)
  ) {
    return undefined;
  }
  return {
    minS: minVal,
    typicalS: typicalVal,
    maxS: maxVal,
  };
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

    const profile =
      typeof payload.profile === "string" && payload.profile.trim().length > 0
        ? payload.profile.trim()
        : undefined;
    const expectedLatencyS = parseExpectedLatency(payload.expected_latency_s);

    return {
      online: true,
      serverUrl: check.normalizedUrl,
      version: payload.version,
      activeSessions: payload.active_sessions,
      rssMb: payload.rss_mb,
      inputSampleRate: payload.input_sample_rate,
      outputSampleRate: payload.output_sample_rate,
      profile,
      expectedLatencyS,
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
