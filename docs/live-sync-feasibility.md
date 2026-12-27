# Estudio de Viabilidad — Sincronización de Vídeo en Directos (Twitch / YouTube Live)

> **Fase:** 27 — Estudio de viabilidad y sincronización en directos  
> **Ámbito:** Extensión Chromium MV3 (`extension/src/sync/`, `extension/src/content/video-sync.content.ts`)  
> **Restricciones:** Sin nuevas dependencias npm, sin nuevos permisos en `manifest.json`, presupuesto estricto de memoria (`≤ 40–48 MB` en perfiles GPU de 10–20 s) y sin bloquear nunca el directo ni el audio doblado.

---

## 1. Resumen ejecutivo y decisión técnica

Tras evaluar las tres alternativas nativas de Chromium para mantener un buffer visual continuo de **10–20 s** sobre retransmisiones en directo (**Twitch**, **YouTube Live**, streams HLS/LL-HLS) y analizar la interacción con el DVR nativo y `chrome.tabCapture`, la conclusión técnica es:

1. **La sincronización visual en directos compatibles (sin DRM ni CORS) ES viable** reutilizando y endureciendo el **motor de buffer comprimido `Blob` JPEG en `OffscreenCanvas` (Opción A, base de Fase 26)** para retardos largos (`10–20 s` en perfiles GPU) y `ImageBitmap` directo para retardos cortos (`2–4 s` en `cpu-fast`).
2. **Se descarta `WebCodecs` (Opción B)** para producción en Content Scripts por el riesgo de agotar sesiones de codificación/decodificación hardware en Chromium Linux/Windows, la fragilidad ante cambios frecuentes de resolución ABR (que obligan a vaciar y reconfigurar encoder/decoder) y la complejidad de recorte circular sobre GOPs/keyframes.
3. **Se descarta `MediaRecorder` + MSE (Opción C)** por latencia de segmentación inestable (`1–5 s` dependiente de keyframes), errores de cuota en `SourceBuffer` y rotura en cambios de resolución ABR.
4. **El DVR nativo (YouTube Live DVR) no sustituye al buffer visual** porque `chrome.tabCapture` captura el audio en el punto exacto de reproducción del `<video>`.
5. **Política adoptada en modo `Auto`:** activar automáticamente la sincronización visual (`effectiveMode: "sync"`, manteniendo `isLiveDetected: true`) en directos sin DRM (`mediaKeys`) ni bloqueo CORS (`SecurityError`), incorporando endurecimiento específico para directos (`waiting`/`stalled`, cambios de resolución ABR, cambios de `<video>` en anuncios, vigilancia de inanición/errores de captura y degradación) con **fallback automático y limpio a modo `"live"`** si el entorno no puede sostener el buffer.

---

## 2. Comparativa de arquitecturas de buffer visual (10–20 s continuos)

### 2.1 Referencia base: `ImageBitmap` sin comprimir (solo viable en `cpu-fast`, 2–4 s)
- Un fotograma RGBA `1280×720` ocupa $1280 \times 720 \times 4 \approx 3{,}69\text{ MB}$ en memoria de GPU/RAM.
- En `cpu-fast` (máx. `4,5 s` a `30 fps`, acotado a `160` frames), el consumo es asumible en ventanas cortas.
- En GPU con retardo de `20 s` a `20 fps` (`400` frames), `ImageBitmap` sin comprimir requeriría **~1,47 GB** por pestaña, provocando OOM o expulsión de la pestaña.

### 2.2 Opción A — Buffer comprimido `Blob` JPEG/WebP (`OffscreenCanvas.convertToBlob`, base de Fase 26) — **SELECCIONADA**
- **Mecanismo:** cada tick de captura (limitado a `20 fps`, resolución máxima `1280×720` escalada manteniendo relación de aspecto y dimensiones pares) dibuja el `<video>` sobre un `OffscreenCanvas` reutilizado (con fallback a `HTMLCanvasElement.toBlob`) y serializa a `image/jpeg` (`quality = 0.72`). Al renderizar el fotograma objetivo (`now - delay`), decodifica un único `ImageBitmap` bajo demanda vía `createImageBitmap(blob)` y cierra inmediatamente el anterior (`close()`).
- **Cálculo de RAM en 20 s (`400` frames a `20 fps`):**
  - A `1280×720` JPEG `q=0.72`, el tamaño típico de un fotograma de streaming (Twitch/YouTube con compresión H.264/VP9 previa) oscila entre **35 KB y 85 KB** (escenas de alto movimiento/texto hasta ~100 KB).
  - En ventana de `20 s`: $400 \times 60\text{ KB} \approx 24\text{ MB}$ de media (rango típico `14–34 MB`), estrictamente acotado por `maxBytes = 40 MB` y `maxFrames = 480`.
  - Si se redujera a `960×540` o `15 fps`, el consumo baja a `10–20 MB`, pero `720p @ 20 fps` con techo estricto de `40 MB` ya mantiene un margen amplio sin sacrificar nitidez en directos con texto/HUD.
  - En GPU solo coexiste **1 `ImageBitmap` decodificado** simultáneamente (`~3,7 MB`), evitando cualquier acumulación de texturas.
- **Latencia y coste CPU:**
  - `drawImage` + `convertToBlob("image/jpeg", 0.72)`: ~3–8 ms en hilo de fondo/worker interno de Blink; la codificación JPEG en libjpeg-turbo es altamente optimizada y no compite por sesiones NVENC/VA-API.
  - `createImageBitmap(blob)`: ~2–5 ms asíncrono, con guard `decodeInFlight` + `pendingCompressedEntry` para no apilar decodificaciones si un frame tarda más de 50 ms.
- **Comportamiento en directos (ABR, anuncios, `waiting`):**
  - Cada fotograma es **independiente (intra-frame)**. Un cambio de resolución ABR (p. ej. `1080p → 480p → 720p`) simplemente actualiza las dimensiones escaladas del canvas auxiliar en el siguiente frame sin reiniciar ningún pipeline ni perder los `15 s` ya almacenados.
  - Un corte `waiting`/`stalled` congela el reloj lógico (`PausableMediaClock`) y reanuda exactamente donde se quedó al recibir `playing`.
  - Un anuncio que sustituye el `<video>` dispara la detección de cambio de elemento / `emptied`, vacía limpiamente el buffer y retoma la sincronización sin fugas.
- **JPEG vs. WebP en `convertToBlob`:**
  - `image/webp` reduce ~15–25 % el tamaño del `Blob`, pero su codificación en CPU en Chromium es ~2–3× más lenta que `image/jpeg`, incrementando la presión de CPU en directos continuos. Dado que JPEG `q=0.72` ya se mantiene muy por debajo del presupuesto de `40 MB`, **JPEG ofrece mejor equilibrio latencia/CPU/RAM**.

### 2.3 Opción B — `WebCodecs` (`VideoEncoder` / `VideoDecoder` con `EncodedVideoChunk`) — **DESCARTADA**
- **Mecanismo:** capturar `VideoFrame(video)`, codificar a H.264 o VP8 con `VideoEncoder` insertando *keyframes* cada 1–2 s, almacenar `EncodedVideoChunk` en una cola circular de 20 s y decodificar con `VideoDecoder` al alcanzar `now - delay`.
- **Ventaja principal:** menor consumo de RAM para 20 s (~5–8 MB a 2–3 Mbps gracias a compresión inter-frame).
- **Inconvenientes críticos en directos de navegador:**
  1. **Recorte circular sobre GOPs y saltos:** no se puede expulsar un chunk arbitrario sin invalidar los P-frames dependientes; además, si hay un ajuste de `syncOffsetMs` o recuperación tras *stall*, el `VideoDecoder` debe re-decodificar en ráfaga desde el último *keyframe* anterior, introduciendo picos de CPU/GPU y tartamudeo.
  2. **Cambios de resolución ABR:** Twitch y YouTube Live cambian la resolución del `<video>` dinámicamente según ancho de banda. En `WebCodecs`, un cambio de dimensiones exige `encoder.flush()` + `encoder.configure(...)` y coordinar metadatos de configuración por segmento para reconfigurar el `VideoDecoder`, duplicando la complejidad de estados y generando cortes visuales.
  3. **Agotamiento de sesiones hardware en Chromium (especialmente Linux):** el navegador ya usa decodificación hardware para el `<video>` principal; abrir un `VideoEncoder` + `VideoDecoder` hardware adicionales puede exceder los límites de sesiones concurrentes de drivers NVIDIA/VA-API o caer silenciosamente a codificación software (alto uso de CPU).
  4. **Beneficio marginal insuficiente:** ahorrar ~15–20 MB de RAM sobre un techo ya controlado de `≤ 40 MB` no compensa el riesgo de estabilidad en directos largos ni la complejidad de mantenimiento.

### 2.4 Opción C — `MediaRecorder` + `MediaSource` (MSE) — **DESCARTADA**
- **Mecanismo:** capturar `video.captureStream()`, grabar segmentos WebM con `MediaRecorder(stream, { timeslice })` e inyectarlos con retardo en un segundo `<video>` respaldado por `MediaSource`.
- **Inconvenientes críticos:**
  1. **Latencia y granularidad de chunking:** `MediaRecorder` solo emite clusters limpiamente reproducibles en límites de *keyframe* (1–5 s de granularidad), haciendo imposible ajustar con precisión milimétrica el retardo adaptativo (`baseDelayMs + syncOffsetMs`).
  2. **Inestabilidad en sesiones largas:** gestionar el recorte continuo de `SourceBuffer` (`remove()`) y errores `QuotaExceededError` en directos de horas es propenso a bloqueos del pipeline MSE.
  3. **Rotura con ABR y DRM/captureStream:** `captureStream()` falla en fuentes con restricciones de origen y los cambios de resolución en mitad de un stream WebM suelen corromper el `SourceBuffer`.

### 2.5 Tabla comparativa resumen

| Criterio | Opción A: `Blob` JPEG (`OffscreenCanvas`) | Opción B: `WebCodecs` (`Encoder`/`Decoder`) | Opción C: `MediaRecorder` + MSE |
| :--- | :--- | :--- | :--- |
| **RAM estimada (20 s @ 720p, 20 fps)** | **14–34 MB** (techo estricto `40 MB`) | ~5–8 MB | ~10–25 MB (+ buffers MSE) |
| **Dependencias / permisos nuevos** | Ninguno | Ninguno | Ninguno |
| **Tolerancia a cambios ABR** | **Alta** (cada frame es independiente) | Baja (requiere `flush` + `configure` por GOP) | Muy baja (rompe `SourceBuffer`) |
| **Precisión de retardo (`syncOffsetMs`)** | **Alta** (~50 ms por frame) | Media-Alta (coste de re-decode desde keyframe) | Baja (1–5 s por cluster) |
| **Riesgo de sesiones HW en Linux/Win** | **Nulo** (JPEG en CPU + 1 `ImageBitmap`) | Alto (NVENC/VA-API concurrentes) | Medio-Alto |
| **Complejidad de pausa / `waiting`** | **Baja** (`PausableMediaClock`) | Alta (estado de colas encoder/decoder) | Alta |
| **Veredicto** | **Elegida para producción** | Descartada | Descartada |

---

## 3. Análisis del DVR nativo vs. `chrome.tabCapture`

Una hipótesis recurrente en directos (especialmente en **YouTube Live con DVR habilitado**) es si bastaría con retroceder `video.currentTime` 15 segundos para conseguir la sincronización sin buffer visual.

**Por qué NO funciona:**
- `chrome.tabCapture` captura la mezcla de audio que la pestaña **está reproduciendo en tiempo real**, es decir, el audio correspondiente al instante $t_{\text{play}}$ actual del elemento `<video>`.
- Si el usuario o la extensión retroceden el reproductor YouTube Live DVR 15 segundos hacia atrás ($t_{\text{play}}' = t_{\text{live}} - 15\text{ s}$):
  - El vídeo mostrado en pantalla pasa a estar en $t_{\text{live}} - 15\text{ s}$.
  - El audio que sale del `<video>` y captura `chrome.tabCapture` **también** pasa a estar en $t_{\text{live}} - 15\text{ s}$.
  - El servidor de doblaje recibe ese audio, tarda $D \in [10, 20]\text{ s}$ en transcribir, traducir y sintetizar, y reproduce la voz doblada en $t_{\text{play}}' + D$.
- **Resultado:** el desfase entre imagen y voz doblada sigue siendo exactamente $D$ segundos. Retroceder en el DVR solo aumenta el retraso respecto al directo real sin desacoplar audio y vídeo.
- Además, **Twitch no dispone de DVR** en retransmisiones en directo (salvo acceso a VOD en curso).
- **Conclusión:** la única forma viable en una extensión Chromium de desacoplar el vídeo respecto al audio capturado por `chrome.tabCapture` es **retener los fotogramas renderizados del `<video>` durante $D$ segundos** mediante un overlay sincronizado.

---

## 4. Matriz de plataformas y restricciones

| Plataforma / Stream | Detección de directo | DRM (`mediaKeys`) | CORS / Tainted Canvas | ABR (cambio de resolución) | Anuncios / cambio de `<video>` | Comportamiento esperado en modo `Auto` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **YouTube Live (público)** | `.ytp-live`, `/live/`, `duration === Infinity` o `NaN` | No habitual (solo eventos/películas protegidas) | **Compatible** (mismo origen / CORS permitido en `<video>` YouTube) | Frecuente (`360p`–`1080p`) | Pre-roll / mid-roll (mismo `<video>` con `durationchange`/`emptied` o cambio de fuente) | **Sincronización automática (`effectiveMode: "sync"`, `isLiveDetected: true`)** con buffer comprimido 10–20 s en GPU (o `ImageBitmap` 2–4 s en CPU). |
| **Twitch (directo estándar)** | `[data-a-target="player-live-indicator"]`, URL `/<canal>`, `duration === Infinity` | No habitual en canales estándar | **Generalmente compatible** (si el CDN/player restringe lectura → `SecurityError` → fallback inmediato `cors_blocked`) | Muy frecuente (LL-HLS / Auto quality) | Pre-roll / mid-roll (puede variar resolución o sustituir/recargar `<video>`) | **Sincronización automática** si la captura está permitida; **fallback inmediato a `"live"`** si `SecurityError` o degradación sostenida. |
| **Streams HLS / LL-HLS genéricos** | `duration === Infinity`, `NaN` con `readyState >= 2`, `seekableRangeS > 0` | Depende del proveedor | Depende de cabeceras `Access-Control-Allow-Origin` del segmento HLS | Frecuente | Depende del player | **Sincronización automática** si no hay DRM ni CORS; **fallback automático a `"live"`** (`drm_protected` / `cors_blocked` / `unsupported`) si falla. |
| **Directos con DRM (EME)** | `video.mediaKeys != null` | **Sí** | Bloqueado por EME | N/A | N/A | **Fallback inmediato a `"live"`** (`reason: "drm_protected"`), audio doblado continuo sin overlay. |

---

## 5. Diseño del endurecimiento para directos continuos

Sobre la Opción A seleccionada, se aplican las siguientes mejoras en `extension/src/sync/` y `extension/src/content/video-sync.content.ts`:

1. **Política `Auto` para directos compatibles (`extension/src/sync/video-classifier.ts`):**
   - `classifyVideo` mantiene intacta la detección de directos (`kind: "live"`, `isLiveDetected: true`).
   - `resolveEffectiveSyncMode` en modo `"auto"` resuelve los directos compatibles (sin `mediaKeys` ni `captureError`) a `effectiveMode: "sync"`, `reason: "ok"`, `isLiveDetected: true`.
   - Mantiene `effectiveMode: "live"` siempre que:
     - el usuario seleccione `syncMode === "live"` (`reason: "user_live_mode"`),
     - el vídeo sea `incompatible` (`no_video`, `drm_protected`), o
     - exista `captureError` (`drm_protected`, `cors_blocked`, `unsupported`).
2. **Estado claro en el popup (`extension/src/popup/popup.ts`):**
   - Cuando `effectiveMode === "sync"` e `isLiveDetected === true`, mostrar explícitamente que el directo está sincronizado (p. ej. `Directo: 12,0 s (20 fps)` o `Directo · llenando buffer…`).
   - Cuando cae a `effectiveMode === "live"`, mantener los avisos claros de motivo (`Sin buffer (DRM)`, `Sin buffer (CORS)`, `Modo directo`, `Sin buffer`).
3. **Gestión de `waiting` / `stalled` / `playing`:**
   - Escuchar `waiting`, `stalled` y `playing` en el `<video>`.
   - Al entrar en `waiting` o `stalled` (rebuffering de red), congelar el reloj lógico (`mediaClock.pause(...)`) para que el buffer acumulado de 10–20 s no expire en bloque durante un microcorte de 2–5 s.
   - Al recibir `playing`, reanudar el reloj lógico (`mediaClock.resume(...)`) siempre que el vídeo no esté pausado manualmente.
4. **Cambios de resolución ABR (`resize`) y cambios de `<video>` (anuncios):**
   - Escuchar el evento `resize` del `<video>` para actualizar el layout del overlay inmediatamente.
   - En cada captura comprimida o directa, recalcular `computeScaledDimensions(videoWidth, videoHeight)` y redimensionar el canvas auxiliar (`OffscreenCanvas` / `scratchCanvas`) solo cuando cambien las dimensiones, sin vaciar el buffer acumulado ni generar excepciones.
   - Si el `<video>` desaparece del DOM (`!video.isConnected`) o es reemplazado por un anuncio/nuevo reproductor, `MutationObserver` + `attachBestVideo()` limpian buffers, cancelan decodificaciones en vuelo (`captureGeneration`/`renderGeneration`), ocultan el overlay y reenganchan al nuevo `<video>`.
5. **Protección de estabilidad, memoria y fallback automático en sesiones largas:**
   - Mantener estrictamente acotados `maxBytes = 40 MB` y `maxFrames = 480` en el buffer comprimido, y cerrar siempre `ImageBitmap` sustituidos o descartados.
   - **Vigilancia de fallos de decodificación (`consecutiveDecodeErrors`):** además de `consecutiveCaptureErrors >= 5`, contabilizar fallos consecutivos de `createImageBitmap(blob)` (umbral `>= 5`) para activar fallback automático a `"live"` (`reason: "unsupported"`).
   - **Vigilancia de inanición de captura en directos (`live_starvation`):** si el vídeo está reproduciéndose (`!paused && !ended && readyState >= 2 && !isBuffering`) en modo `"sync"` durante más de `6000 ms` sin lograr capturar ningún fotograma válido, activar fallback limpio a `"live"` (`reason: "unsupported"`) para evitar que el overlay quede congelado o inoperante.

---

## 6. Mediciones y resultados de validación

### 6.1 Modelo cuantitativo y validación unitaria automatizada
- **Presupuesto teórico y verificado en tests (`extension/tests/frame-buffer.test.ts`):**
  - Ventana continua de 20 s a 20 fps (`400` frames) simulada durante 5 minutos continuos (`6000` frames en flujo continuo):
    - `size()` acotado en `<= 401` frames (`<= maxFrames = 480`).
    - `getBufferedBytes()` estrictamente acotado a `<= 40 MB` (`maxBytes = 40 * 1024 * 1024`), sin crecimiento monotónico ni deriva contable tras expulsiones y consumos continuos.
  - Microcortes `waiting`/`stalled` de 5–15 s: `PausableMediaClock` congela el reloj lógico y preserva los fotogramas del buffer sin expiración masiva; al volver `playing` reanuda sin saltos.
  - Cambios de resolución ABR (`1920×1080 → 854×480 → 1280×720`) y sustitución de `<video>`: limpieza determinista de recursos (`close()` invocado en el 100 % de frames descartados/reemplazados).

### 6.2 Mediciones manuales en Chromium (Linux) — Twitch y YouTube Live

> *Nota:* Las pruebas manuales interactivas en Chromium contra emisiones en directo reales (Twitch y YouTube Live) requieren ejecución manual por el usuario en su navegador con el servidor local activo. La tabla siguiente queda preparada para registrar las lecturas del Administrador de tareas de Chrome / DevTools Memory durante la verificación manual.

| Escenario (Chromium Linux) | Perfil servidor | Retardo objetivo | RAM pestaña inicial | RAM pestaña (+5 min) | FPS efectivo | Cambios ABR / Anuncios / `waiting` | Estado |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| YouTube Live (modo `Auto`) | GPU (`10–20 s`) | 10–20 s | *Pendiente medición manual* | *Pendiente medición manual* | *Pendiente* | *Pendiente* | Pendiente verificación manual |
| Twitch Live (modo `Auto`) | GPU (`10–20 s`) | 10–20 s | *Pendiente medición manual* | *Pendiente medición manual* | *Pendiente* | *Pendiente* | Pendiente verificación manual |
| Cambio manual `Directo` ↔ `Auto` | GPU (`10–20 s`) | 0 s ↔ 10–20 s | *Pendiente medición manual* | *Pendiente medición manual* | *Pendiente* | Overlay oculto/liberado al instante | Pendiente verificación manual |
| Regresión YouTube VOD | CPU (`cpu-fast`) | 2–4 s | *Pendiente medición manual* | *Pendiente medición manual* | *Pendiente* | Sin regresiones | Pendiente verificación manual |
