# Requisitos — Fase 26: Sincronización de vídeo VOD de largo retardo (10–20 s) en la extensión (`extension/src/sync/`)

## Contexto
Esta especificación corresponde a la **Fase 26** (bloque *Exploración y evolución — Perfiles de Alta Calidad en GPU (Servidor Adaptativo)*) definida en `specs/roadmap.md`.

Tras completar la arquitectura multi-perfil del servidor (Fase 23), los backends de Alta Calidad en GPU (Fase 24) y la instalación diferenciada por hardware (Fase 25), el servidor ya anuncia su perfil activo (`cpu-fast`, `gpu-balanced`, `gpu-quality`) y su latencia esperada (`expected_latency_s: { min_s, typical_s, max_s }`) en `GET /health`. Sin embargo, la sincronización de vídeo VOD de la extensión (`extension/src/sync/` y `extension/src/content/video-sync.content.ts`) sigue acotada al rango original de CPU (`MAX_BASE_DELAY_MS = 4500`, `MAX_BUFFER_MS = 5000`, `160` frames `ImageBitmap` sin comprimir), lo que impide sincronizar adecuadamente retardos de 10–20 s sin recortar el retardo ni disparar el consumo de memoria de la pestaña.

El objetivo de esta fase es adaptar de forma transparente y retrocompatible la sincronización de vídeo VOD en la extensión para soportar ventanas de 10–20 s cuando el servidor opere en perfiles de Alta Calidad en GPU (o con latencias altas), manteniendo completamente intactos tanto el comportamiento previo en perfil `cpu-fast` (2–4 s) como la interfaz del popup.

## Alcance
- **Lectura retrocompatible de perfil y latencia del servidor (`extension/src/shared/health.ts` y `extension/src/background/background.ts`):**
  - Ampliar `HealthCheckResult` / `ServerHealthPayload` en `extension/src/shared/health.ts` para parsear los campos opcionales ya expuestos por `GET /health`: `profile` (`string`) y `expected_latency_s` (`{ min_s, typical_s, max_s }`).
  - Mantener 100 % retrocompatibilidad si un servidor antiguo no incluye `profile` ni `expected_latency_s` (asumiendo el perfil base `cpu-fast` con ventana 1.2–4.5 s y buffer 5 s).
  - Derivar automáticamente un perfil de sincronización VOD (`SyncLatencyProfile` o configuración equivalente en `extension/src/sync/delay-estimator.ts`) a partir del resultado de `checkServerHealth` al iniciar el doblaje, sin añadir nuevas peticiones HTTP ni modificar `server/`.
- **Escalado dinámico de `AdaptiveDelayEstimator` (`extension/src/sync/delay-estimator.ts`):**
  - Mantener las constantes y el comportamiento por defecto actuales para `cpu-fast` (`INITIAL_DELAY_MS = 2500`, `MIN_BASE_DELAY_MS = 1200`, `MAX_BASE_DELAY_MS = 4500`, `MAX_BUFFER_MS = 5000`).
  - Añadir un helper puro (p. ej. `resolveDelayProfile(serverHealth)`) y soporte de reconfiguración en `AdaptiveDelayEstimator` (`configure(...)` / constructor parametrizado) para perfiles de largo retardo:
    - En `cpu-fast` (o cuando no se anuncia perfil GPU): rango de estimación `1200–4500 ms`, retardo inicial `2500 ms`, `maxBufferMs = 5000 ms`, paso máximo `500 ms`.
    - En perfiles GPU (`gpu-balanced`, `gpu-quality`) o cuando `expected_latency_s.max_s > 4.5`: escalar dinámicamente `initialDelayMs` a partir de `expected_latency_s.typical_s` (acotado al rango), `minDelayMs` a un suelo razonable (p. ej. `Math.max(1200, min_s * 1000)` o `2000 ms`), `maxDelayMs` hasta `18000–20000 ms` (con holgura sobre `expected_latency_s.max_s` para absorber picos de inferencia en frases largas) y `maxBufferMs = 20000 ms` (incluyendo margen para `syncOffsetMs`), ajustando también `maxStepChangeMs` para converger con suavidad sin saltos bruscos.
  - Propagar `maxBufferMs` (y el modo de retardo si aplica) en los mensajes `CONTENT_SYNC_START` / `CONTENT_SYNC_UPDATE` entre `background.ts` y `video-sync.content.ts` de forma opcional y retrocompatible.
- **Buffer visual adaptativo acotado en memoria (`extension/src/sync/frame-buffer.ts` y `extension/src/content/video-sync.content.ts`):**
  - **Ruta rápida CPU (`maxBufferMs <= 5000 ms`):** mantener exactamente el comportamiento actual con `ImageBitmap` directo a `720p` y hasta `30 fps` (`160` frames máx.) sin overhead de compresión ni regresiones.
  - **Ruta de largo retardo VOD (`maxBufferMs > 5000 ms`, hasta `20000 ms`):**
    - Capturar fotogramas comprimidos (`Blob` JPEG/WebP vía `OffscreenCanvas.convertToBlob` con fallback a `HTMLCanvasElement.toBlob` si `OffscreenCanvas` no está disponible) a calidad controlada (~0.70–0.75) y cadencia acotada (~20–24 fps a hasta `1280×720`), decodificando a `ImageBitmap` únicamente el fotograma seleccionado al renderizar y cerrando (`close()`) inmediatamente el `ImageBitmap` anterior.
    - Imponer un presupuesto estricto de memoria en bytes (`maxBytes`, p. ej. `32–48 MB`) y un límite de fotogramas (`maxFrames`, p. ej. `480–500`) en `FrameDelayBuffer` para garantizar que un retardo de 20 s en VOD consuma ~15–30 MB en la pestaña y nunca desborde la memoria del navegador, descartando fotogramas más antiguos si se alcanza el límite.
    - Manejar de forma segura la decodificación asíncrona sin fugas de `ImageBitmap` ni condiciones de carrera ante `seek`, `stop` o cambio de vídeo (usando `captureGeneration` / `renderGeneration`).
- **Gestión robusta de pausa, reanudación, *seek* y cambios de vídeo en VOD (`extension/src/content/video-sync.content.ts` y `extension/src/sync/frame-buffer.ts`):**
  - Gestionar eventos `pause` y `play` del elemento `<video>`: congelar el avance del reloj lógico del buffer mientras el vídeo está pausado (manteniendo el último fotograma visible sobre el overlay sin caducar ni vaciar el buffer) y reanudar el desplazamiento temporal exacto al pulsar `play` (ajustando el offset acumulado de pausa), evitando saltos o desincronización tras una pausa.
  - Mantener limpieza inmediata y segura ante `seeking`, `emptied`, `ended`, cambio de elemento `<video>` y `stop()` (invalidando capturas/decodificaciones en vuelo, vaciando el buffer y ocultando el overlay hasta que el buffer vuelva a llenarse).
  - Funcionar de forma consistente en reproductores VOD estándar: YouTube, Vimeo y elementos `<video>` HTML5 genéricos.
- **Pruebas unitarias en Vitest (`extension/tests/`):**
  - Ampliar `extension/tests/delay-estimator.test.ts` cubriendo `resolveDelayProfile` (sin perfil, `cpu-fast`, `gpu-balanced`, `gpu-quality`, `expected_latency_s` altos), convergencia en 10–20 s, `computeEffectiveDelayMs` con `maxBufferMs = 20000` y retrocompatibilidad exacta con 2–4 s.
  - Ampliar `extension/tests/frame-buffer.test.ts` cubriendo ventanas de 10–20 s, límite estricto de bytes (`maxBytes`) y de fotogramas (`maxFrames`), pausa/reanudación del reloj lógico (desplazamiento sin expiración prematura), `seek`/retroceso de timestamps y cierre correcto de recursos.
  - Añadir o ampliar tests unitarios de `checkServerHealth` (`profile` y `expected_latency_s`) si procede para validar el parseo retrocompatible.

## Fuera de alcance
- Cambios en la interfaz visual del popup (`extension/src/popup/`) o ampliación del slider manual `syncOffsetMs` (se mantiene `-2000..+2000 ms`, ya que el retardo base 10–20 s se ajusta automáticamente y el indicador existente muestra el retardo efectivo).
- Cambios en el servidor Python (`server/`), instalador (`installer/`) o Android (`android/`).
- Sincronización de retransmisiones en directo (Twitch / YouTube Live) con retardos de 10–20 s ni uso de `WebCodecs` / `MediaRecorder` (corresponde a la **Fase 27**).
- Soporte de contenido protegido por DRM (`mediaKeys`) o bloqueado por CORS.
- Nuevas dependencias npm en `extension/package.json` ni nuevos permisos en `extension/public/manifest.json`.

## Decisiones
1. **UI del popup intacta:** No se añaden controles nuevos ni se cambia el rango del slider `syncOffsetMs` (`-2..+2 s`). El retardo base de 10–20 s se adapta de forma transparente al perfil del servidor y se refleja automáticamente en el estado existente.
2. **Buffer visual comprimido adaptativo para retardos > 5 s:** Cuando `maxBufferMs <= 5000 ms` (`cpu-fast`), se mantiene la ruta directa actual con `ImageBitmap` sin cambios. Cuando `maxBufferMs > 5000 ms` (perfiles GPU / VOD 10–20 s), se almacenan fotogramas comprimidos (`Blob` JPEG/WebP generados con `OffscreenCanvas.convertToBlob` y fallback a `canvas.toBlob`) bajo un límite estricto de memoria (`maxBytes`) y fotogramas, decodificando a `ImageBitmap` solo en el momento de renderizar.
3. **Descubrimiento vía `GET /health` + reloj pausable:** La extensión lee `profile` y `expected_latency_s` del payload existente de `GET /health` (sin llamadas extra a `/capabilities` ni cambios en `server/`). El controlador VOD congela el reloj lógico del buffer durante `pause`/`play` para no perder los fotogramas acumulados y limpia el buffer de forma segura en `seeking`.
4. **Nivel de validación:** Suite automatizada completa (`npm run typecheck`, `npm run test`, `npm run build`, `npm run audit:manifest`) más prueba manual en Chromium (Linux) sobre VOD en YouTube y `<video>` estándar tanto con servidor en perfil GPU como en perfil CPU.

## Restricciones
- **Gobernanza de stack (`specs/tech-stack.md`):** Sin nuevas dependencias en `extension/package.json` y sin permisos adicionales en `manifest.json` (Manifest V3 limpio).
- **Retrocompatibilidad total en `cpu-fast`:** Con el servidor en perfil CPU ligero (o un servidor previo sin campos de perfil en `/health`), los límites (`1200–4500 ms`, buffer `5000 ms`), el uso de `ImageBitmap` directo y el comportamiento visual deben permanecer idénticos.
- **Límite de memoria en la pestaña:** En VOD con retardo de 10–20 s, el buffer de fotogramas comprimidos debe mantenerse acotado por `maxBytes` (objetivo ~15–30 MB típicos, tope estricto configurable ≤ 48 MB) y liberar cada `ImageBitmap` decodificado en cuanto deje de mostrarse.
- **Sin fugas ni carreras en ciclo de vida:** Toda captura asíncrona (`convertToBlob`) y decodificación (`createImageBitmap`) debe verificar `captureGeneration` / `active` antes de encolar o dibujar, cerrando cualquier `ImageBitmap` descartado.

## Entregables
- Actualización de `extension/src/shared/health.ts` (parseo opcional de `profile` y `expected_latency_s`) y `extension/src/shared/messages.ts` (campo opcional `maxBufferMs` en `CONTENT_SYNC_START` / `CONTENT_SYNC_UPDATE`).
- Actualización de `extension/src/sync/delay-estimator.ts` (`ServerLatencyHint` / `DelayEstimatorProfile`, `resolveDelayProfile`, reconfiguración de `AdaptiveDelayEstimator` para 10–20 s manteniendo defaults de CPU).
- Actualización de `extension/src/sync/frame-buffer.ts` (soporte de reconfiguración dinámica de `maxBufferMs`/`maxFrames`/`maxBytes`, tracking de `byteSize` por entrada, soporte de pausa/reanudación de reloj o helpers puros de reloj lógico para evitar expiración durante pausas).
- Actualización de `extension/src/background/background.ts` (configuración de `delayEstimator` con el resultado de `checkServerHealth` al iniciar doblaje y envío de `maxBufferMs` al content script).
- Actualización de `extension/src/content/video-sync.content.ts` (modo adaptativo `ImageBitmap` ≤ 5 s vs. `Blob` comprimido > 5 s con `OffscreenCanvas`/fallback, control de memoria, gestión de `pause`/`play`/`seeking` y decodificación asíncrona segura).
- Tests unitarios en Vitest (`extension/tests/delay-estimator.test.ts`, `extension/tests/frame-buffer.test.ts` y test de parseo en `health.ts`).

## Supuestos abiertos
- Ninguno crítico; si en un navegador Chromium concreto `OffscreenCanvas.convertToBlob` no soporta `image/webp` o falla por driver, el código hará fallback automático a `image/jpeg` y, en última instancia, a `HTMLCanvasElement.toBlob`.
