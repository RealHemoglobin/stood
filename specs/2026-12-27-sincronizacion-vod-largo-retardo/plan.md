# Plan de Implementación — Fase 26: Sincronización de vídeo VOD de largo retardo (10–20 s) en la extensión (`extension/src/sync/`)

## Orden de ejecución y tareas

### 1. Extender `health.ts` y `messages.ts` con metadatos de perfil/latencia y `maxBufferMs`
- En `extension/src/shared/health.ts`:
  - Definir `ServerExpectedLatency { minS: number; typicalS: number; maxS: number }`.
  - Añadir campos opcionales `profile?: string` y `expectedLatencyS?: ServerExpectedLatency` a `HealthCheckResult`, parseando `profile` y `expected_latency_s` (`min_s`, `typical_s`, `max_s`) desde la respuesta de `GET /health` únicamente cuando sean números finitos positivos.
- En `extension/src/shared/messages.ts`:
  - Añadir `maxBufferMs?: number` a `CONTENT_SYNC_START` y `CONTENT_SYNC_UPDATE` manteniendo 100 % compatibilidad con mensajes sin ese campo.

### 2. Escalar `AdaptiveDelayEstimator` para ventanas de 10–20 s con retrocompatibilidad CPU (`extension/src/sync/delay-estimator.ts`)
- Mantener sin cambios las constantes base de CPU (`INITIAL_DELAY_MS = 2500`, `MIN_BASE_DELAY_MS = 1200`, `MAX_BASE_DELAY_MS = 4500`, `MAX_BUFFER_MS = 5000`, `MAX_STEP_CHANGE_MS = 500`).
- Añadir constantes para largo retardo VOD (`LONG_DELAY_MAX_BUFFER_MS = 20000`, `LONG_DELAY_MAX_BASE_DELAY_MS = 18000`, `LONG_DELAY_MAX_STEP_CHANGE_MS = 1200`) y el tipo `DelayProfileConfig`.
- Implementar `resolveDelayProfile(hint?: { profile?: string; expectedLatencyS?: ServerExpectedLatency }): DelayProfileConfig`:
  - Si no hay `hint`, o si `profile === "cpu-fast"` (y `expectedLatencyS.maxS <= 4.5`), devolver exactamente la configuración CPU actual (`maxBufferMs: 5000`, `minDelayMs: 1200`, `maxDelayMs: 4500`, `initialDelayMs: 2500`, `maxStepChangeMs: 500`).
  - Si `profile` es `gpu-balanced` / `gpu-quality` o `expectedLatencyS.maxS > 4.5`, calcular una ventana de largo retardo:
    - `maxBufferMs = 20000` (reservando `2000 ms` para el `syncOffsetMs` positivo sobre `maxDelayMs = 18000`, o acotado a `20000`).
    - `minDelayMs`: suelo seguro (ej. `clamp(minS * 1000, 1200, 6000)` o `2000 ms` por defecto).
    - `maxDelayMs`: `clamp(Math.max(maxS * 1000 + 2000, 14000), 10000, 18000)` para cubrir picos reales de 10–18 s + `syncOffsetMs` hasta 20 s.
    - `initialDelayMs`: `clamp(typicalS * 1000 + PLAYBACK_LEAD_MS, minDelayMs, maxDelayMs)`.
    - `maxStepChangeMs`: `1200 ms` para converger rápidamente sin saltos abruptos.
- Añadir método `configure(options)` (y `getMaxBufferMs()` / `getInitialDelayMs()`) en `AdaptiveDelayEstimator` para que `reset()` respete el `initialDelayMs` del perfil activo y no sobrescriba al valor fijo de CPU cuando esté en modo GPU.

### 3. Ampliar `FrameDelayBuffer` con presupuesto en bytes y reloj pausable (`extension/src/sync/frame-buffer.ts`)
- Añadir soporte opcional de `maxBytes` en `FrameDelayBufferOptions` y parámetro opcional `byteSize` en `push(timestampMs, frame, byteSize = 0)`:
  - Llevar la cuenta exacta `totalBytes` de los fotogramas en cola (`getBufferedBytes()`).
  - En `pruneExpired`, además de recortar por `maxBufferMs` y `maxFrames`, expulsar y cerrar los fotogramas más antiguos cuando `maxBytes > 0 && totalBytes > maxBytes`.
  - Asegurar que `consumeForRender` y `clear` actualizan `totalBytes` sin desajustes.
- Añadir método `reconfigure(options: FrameDelayBufferOptions)` (o permitir re-crear/reconfigurar limpiamente cuando cambia `maxBufferMs`) sin perder la simplicidad del buffer.
- Añadir un helper puro `PausableMediaClock` (en `extension/src/sync/frame-buffer.ts` o en un pequeño módulo `extension/src/sync/media-clock.ts` exportado desde `sync/`) que traduzca `performance.now()` a un tiempo lógico monotónico congelable durante `pause`/`play`, de modo que pausar un VOD durante 30 s no haga caducar los 15 s de vídeo ya almacenados en el buffer.

### 4. Conectar `background.ts` con el perfil detectado en `/health`
- En `extension/src/background/background.ts`:
  - Al iniciar el doblaje (`startDubbing`), pasar el `HealthCheckResult` ya obtenido (de `checkServerHealth`) a `resolveDelayProfile(...)` y configurar `delayEstimator.configure(profile)` antes de inyectar e iniciar el content script.
  - Enviar `maxBufferMs: profile.maxBufferMs` en `CONTENT_SYNC_START` (y en `CONTENT_SYNC_UPDATE` si cambia) y usarlo en el cálculo de `lastSentBaseDelayMs`.
  - Mantener el comportamiento existente ante fallos de inyección o desconexiones, reseteando el estimador al perfil base al detener la sesión.

### 5. Implementar modo de buffer comprimido adaptativo y gestión de pausa/seek en `video-sync.content.ts`
- En `extension/src/content/video-sync.content.ts`:
  - Guardar `maxBufferMs` recibido en `start`/`update` (defecto `MAX_BUFFER_MS = 5000`) y elegir automáticamente estrategia de captura:
    - **Modo CPU (`maxBufferMs <= 5000`):** mantener `FrameDelayBuffer<ImageBitmap>` tal como funciona hoy (`1280×720`, `30 fps`, `160` frames), sin compresión ni overhead extra.
    - **Modo VOD largo retardo (`maxBufferMs > 5000`):** usar un `FrameDelayBuffer<CompressedFrame>` (donde cada entrada guarda `{ blob: Blob, width: number, height: number }`) con `maxBufferMs` hasta `20000`, `maxFps = 20` (o `24`), `maxFrames = 480` y `maxBytes = 40 * 1024 * 1024` (40 MB).
  - Implementar captura comprimida con `OffscreenCanvas` (`convertToBlob({ type: "image/jpeg", quality: 0.72 })`, con fallback seguro a `HTMLCanvasElement.toBlob` si `OffscreenCanvas` falla o no está disponible), reutilizando el canvas auxiliar sin recrearlo por fotograma.
  - En el bucle de render del modo comprimido: cuando `consumeForRender` devuelva un `CompressedFrame` distinto al último decodificado, lanzar `createImageBitmap(entry.blob)` evitando decodificaciones concurrentes acumuladas (`decodeInFlight` + `pendingEntry`), verificando `renderGeneration` / `active`, dibujando en el overlay y llamando a `close()` sobre el `ImageBitmap` reemplazado.
  - Integrar `PausableMediaClock` enlazado a los eventos `pause` y `play` del `<video>` (y estado inicial `video.paused`):
    - Al pausar, congelar el reloj lógico para conservar el buffer intacto y mantener visible el último fotograma sincronizado.
    - Al reanudar (`play`), continuar desde el instante lógico exacto.
    - Al hacer `seeking`, `emptied`, `ended` o cambiar de `<video>`, incrementar `captureGeneration` y `renderGeneration`, vaciar el buffer activo, resetear el reloj lógico y ocultar el overlay hasta que lleguen fotogramas nuevos.
  - Usar `this.maxBufferMs` en `getEffectiveDelayMs()` en lugar de la constante fija `MAX_BUFFER_MS`.

### 6. Pruebas unitarias en Vitest y verificación automatizada + manual
- Ampliar `extension/tests/delay-estimator.test.ts`:
  - Tests de `resolveDelayProfile` para servidor sin `profile`, `cpu-fast`, `gpu-balanced`, `gpu-quality` y latencias personalizadas.
  - Tests de convergencia de `AdaptiveDelayEstimator` con segmentos de 8–16 s y límites de 10–20 s.
  - Tests de regresión confirmando comportamiento idéntico para 2–4 s en `cpu-fast`.
- Ampliar `extension/tests/frame-buffer.test.ts`:
  - Tests de buffer de 10–20 s (`maxBufferMs = 20000`, `maxFrames = 480`).
  - Tests de expulsión por `maxBytes` y precisión de `getBufferedBytes()` tras `push`, `consumeForRender` y `clear`.
  - Tests de `PausableMediaClock` (pausa prolongada > `maxBufferMs` sin expirar fotogramas, múltiples pausas, reset en seek).
- Añadir test unitario de `checkServerHealth` en `extension/tests/health.test.ts` verificando parseo de `profile` y `expected_latency_s` y fallback cuando faltan.
- Ejecutar la suite automatizada completa en `extension/` (`npm run typecheck`, `npm run test`, `npm run build`, `npm run audit:manifest`) y realizar validación manual en Chromium (Linux) con YouTube y `<video>` estándar en perfil GPU y CPU, documentando evidencias en `validation.md`.
