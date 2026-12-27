# Plan de Implementación — Fase 27: Estudio de viabilidad y sincronización en directos (Twitch / YouTube Live)

## Orden de ejecución y tareas

### 1. Análisis técnico y pruebas comparativas (Buffer `Blob` JPEG/WebP vs. `WebCodecs` vs. `MediaRecorder` y DVR)
- Analizar en detalle el comportamiento actual de `extension/src/content/video-sync.content.ts` y `extension/src/sync/` sobre flujos continuos de 10–20 s.
- Comparar de forma estructurada y cuantitativa las alternativas nativas de Chromium sin dependencias externas:
  - **Opción A — Buffer comprimido `Blob` JPEG/WebP (`OffscreenCanvas.convertToBlob`, base de Fase 26):** estimación y medición real de tamaño por fotograma a `720p`/`540p` y `15–20 fps`, RAM acumulada en 20 s, latencia de codificación/decodificación y coste en hilo principal/compositor.
  - **Opción B — `WebCodecs` (`VideoEncoder` / `VideoDecoder` con `EncodedVideoChunk` en cola circular):** coste de RAM en 20 s (H.264/VP8 con keyframe cada 1–2 s), complejidad de *seeking*/recorte sobre GOPs, manejo de cambios de resolución ABR (requiere reconfigurar encoder/decoder) y riesgo de agotar sesiones de decodificación hardware en Chromium.
  - **Opción C — `MediaRecorder` + MSE:** latencia mínima de chunking, overhead de contenedor WebM y fragilidad al cambiar resolución o pausar.
  - **Análisis de DVR nativo (YouTube Live DVR vs. Twitch):** documentar por qué buscar atrás en el `<video>` no desacopla la captura de `chrome.tabCapture` respecto a la imagen reproducida.
- Documentar los hallazgos preliminares y la matriz de plataformas (Twitch, YouTube Live, HLS/LL-HLS, DRM, CORS, anuncios y ABR) en `docs/live-sync-feasibility.md`, dejando seleccionada la arquitectura a implementar en los pasos siguientes.

### 2. Actualizar la clasificación y resolución de modo para directos compatibles (`extension/src/sync/video-classifier.ts`)
- Revisar `classifyVideo` y `resolveEffectiveSyncMode` en `extension/src/sync/video-classifier.ts`:
  - Mantener la detección precisa de directos (`isLiveDetected: true`) para Twitch, YouTube Live (`hasLiveBadge`, `/live/`, `duration === Infinity`, `NaN` con `readyState >= 2`, etc.).
  - Permitir que en modo `"auto"` los directos sin `mediaKeys` (DRM) ni `captureError` (CORS / unsupported / degradación) resuelvan a `effectiveMode: "sync"` con `isLiveDetected: true` (si el estudio del paso 1 confirma viabilidad), manteniendo `effectiveMode: "live"` cuando:
    - el usuario selecciona explícitamente `syncMode === "live"`,
    - el vídeo es incompatible (`no_video`, `drm_protected`), o
    - existe un error/fallback de captura (`drm_protected`, `cors_blocked`, `unsupported` o fallo de rendimiento/memoria en directo).
- Comprobar compatibilidad con `extension/src/shared/messages.ts` y `extension/src/popup/popup.ts` para que el texto de estado en el popup informe con claridad tanto cuando un directo está sincronizado (p. ej. "Directo sincronizado") como cuando cae a modo directo sin retardo.

### 3. Endurecer el buffer y el controlador de sincronización para directos continuos (`extension/src/sync/` y `extension/src/content/video-sync.content.ts`)
- Implementar las mejoras definidas por el estudio del paso 1 sobre el motor seleccionado (buffer comprimido adaptativo de Fase 26 o `WebCodecs` con fallback):
  - **Gestión de `waiting` / `stalled` / `playing`:** pausar el avance del reloj lógico durante cortes de red breves y reanudar limpiamente al volver `playing`, evitando que el overlay quede congelado con frames obsoletos o que el buffer expire en bloque.
  - **Cambios de resolución ABR y cambios de `<video>` (anuncios Twitch/YouTube Live):** detectar cambios de `videoWidth`/`videoHeight` (`resize` / dimensiones en captura) y cambios de elemento `<video>` en el DOM, ajustando el canvas auxiliar y el layout del overlay sin fugas ni excepciones.
  - **Protección de estabilidad y memoria en sesiones largas:** mantener acotados `maxBytes` y `maxFrames`, vigilar fallos consecutivos de captura/codificación/decodificación o inanición de captura en directos, y activar fallback automático y limpio a modo `"live"` (ocultando el overlay y liberando todos los recursos) si el entorno no sostiene la sincronización.
  - **Preservar intacto el comportamiento VOD y CPU:** asegurar que los VOD (Fase 16 y Fase 26) y el perfil `cpu-fast` (2–4 s con `ImageBitmap` directo) no sufran regresiones.

### 4. Actualizar y ampliar la suite de tests unitarios (`extension/tests/`)
- Actualizar `extension/tests/video-classifier.test.ts` para reflejar la nueva política de modo `"auto"` en directos compatibles, el respeto al modo manual `"live"` y los casos de fallback (DRM, CORS, degradación).
- Ampliar `extension/tests/frame-buffer.test.ts` (y añadir tests unitarios dedicados si se crea un helper nuevo en `extension/src/sync/`) cubriendo:
  - Estabilidad de `totalBytes` y expulsión en flujos continuos largos de 10–20 s.
  - Pausas por `waiting`/`stalled` y reanudación en directos.
  - Cambios de tamaño/resolución de fotogramas y limpieza de recursos sin fugas.

### 5. Verificación automatizada, pruebas manuales en Twitch / YouTube Live y cierre del informe
- Ejecutar en `extension/`:
  - `npm run typecheck`
  - `npm run test`
  - `npm run build`
  - `npm run audit:manifest`
- Ejecutar validación manual en Chromium (Linux) sobre **Twitch** y **YouTube Live** (en perfil GPU con retardo 10–20 s y comprobación de regresión en perfil CPU / VOD), midiendo memoria de la pestaña (Administrador de tareas de Chrome / DevTools Memory), FPS efectivo, estabilidad ante cambios de calidad/anuncios y funcionamiento del fallback manual a modo `"live"`.
- Completar `docs/live-sync-feasibility.md` con las mediciones reales obtenidas y registrar todas las evidencias en `specs/2026-12-27-viabilidad-sincronizacion-directos/validation.md`.
