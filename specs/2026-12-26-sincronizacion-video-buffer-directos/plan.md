# Plan de Implementación — Fase 16: Sincronización de vídeo mediante buffer de retardo y modo directos

## Resumen técnico
Añadir sincronización visual por buffer de frames al pipeline existente de `extension/` sin alterar `server/` ni añadir permisos amplios (`<all_urls>`). La arquitectura se apoya en tres módulos puros y testables (`delay-estimator`, `video-classifier` y `frame-buffer`) más un Content Script autocontenido (`video-sync.content.js`) inyectado bajo demanda mediante `chrome.scripting.executeScript` únicamente en la pestaña doblada. Mientras el `<video>` real sigue reproduciéndose en tiempo real para alimentar `chrome.tabCapture`, el Content Script captura frames acotados (≤ 720p, ≤ 30 fps, ≤ 5 s) y los dibuja con el retardo efectivo `effectiveDelayMs` en un `<canvas>` superpuesto (`pointer-events: none`), cayendo automáticamente a modo sin buffer ante directos, DRM/CORS o ausencia de `<video>`.

---

## Tareas ordenadas

### 1. Configurar permiso `scripting` y build autocontenido para el Content Script
- Actualizar `extension/public/manifest.json` añadiendo `"scripting"` en `permissions` (manteniendo `host_permissions` estrictamente en `http://127.0.0.1/*` y `http://localhost/*`).
- Crear `extension/vite.content.config.ts` para compilar `src/content/video-sync.content.ts` en formato `iife` hacia `extension/dist/video-sync.content.js` (`emptyOutDir: false`, sin chunks externos) para compatibilidad directa con `chrome.scripting.executeScript`.
- Actualizar el script `build` en `extension/package.json` para ejecutar el build principal de Vite seguido del build del Content Script (`vite build && vite build --config vite.content.config.ts`).

### 2. Extender configuración persistida y contratos de mensajes (`src/shared/`)
- En `extension/src/shared/config.ts`:
  - Añadir `SyncMode = "auto" | "sync" | "live"`.
  - Extender `ExtensionSettings` con `syncMode` (defecto `"auto"`) y `syncOffsetMs` (defecto `0`, acotado a `[-2000, 2000]`).
  - Añadir helpers `isValidSyncMode` y `clampSyncOffsetMs`, actualizando `DEFAULT_SETTINGS` y `sanitizeSettings`.
- En `extension/src/shared/messages.ts`:
  - Definir `VideoSyncState` (`active`, `effectiveMode: "sync" | "live"`, `reason: "ok" | "live_stream" | "drm_protected" | "cors_blocked" | "no_video" | "user_live_mode" | "unsupported" | "idle"`, `targetDelayMs`, `bufferedMs`, `fps`, `isLiveDetected`).
  - Integrar `videoSync: VideoSyncState` dentro de `SessionState` y `INITIAL_SESSION_STATE`.
  - Añadir mensajes discriminados:
    - Popup → Background: `SET_SYNC_SETTINGS` (`syncMode?`, `syncOffsetMs?`).
    - Background → Content Script: `CONTENT_SYNC_START`, `CONTENT_SYNC_UPDATE`, `CONTENT_SYNC_STOP`.
    - Content Script → Background: `CONTENT_SYNC_STATUS` (reportando estado real, modo efectivo, retardo/buffer y motivo de fallback).

### 3. Implementar estimador de retardo adaptativo y clasificador VOD/directo (`src/sync/`)
- Crear `extension/src/sync/delay-estimator.ts` (lógica pura):
  - `AdaptiveDelayEstimator`: mantiene una media móvil exponencial (EMA) del retardo estimado a partir de `totalS` de cada segmento recibido del servidor más un margen fijo de reproducción (`PLAYBACK_LEAD_MS`), arrancando en `INITIAL_DELAY_MS = 2500`, acotado en `[MIN_BASE_DELAY_MS = 1200, MAX_BASE_DELAY_MS = 4500]`, y evitando saltos bruscos entre segmentos.
  - Función `computeEffectiveDelayMs(baseDelayMs, offsetMs, maxBufferMs = 5000)` que devuelve el retardo final acotado en `[0, 5000]`.
- Crear `extension/src/sync/video-classifier.ts` (lógica pura):
  - Evaluar metadatos de un `<video>` (`duration`, `readyState`, `mediaKeysPresent`, `seekableRangeS`, indicadores de reproductor como `hasLiveBadge`, `url`) y devolver `{ kind: "vod" | "live" | "incompatible", reason }`.
  - Función `resolveEffectiveSyncMode(requestedMode, classification, captureError?)` que garantiza fallback automático a `"live"` en `auto` ante directos y en cualquier modo ante DRM/CORS/sin vídeo.
  - Función `computeScaledDimensions(videoWidth, videoHeight, maxWidth = 1280, maxHeight = 720)` manteniendo la relación de aspecto y dimensiones pares.

### 4. Implementar buffer circular de frames con gestión estricta de memoria (`src/sync/frame-buffer.ts`)
- Crear `FrameDelayBuffer<TFrame extends { close?: () => void }>` (genérico sobre `ImageBitmap` o mocks en tests):
  - Control de cadencia (`shouldCapture(nowMs)` para respetar el límite de `30 fps`, ~`33,3 ms` entre capturas).
  - `push(timestampMs, frame)`: inserta el frame y descarta (llamando `close()`) cualquier frame antiguo que supere `maxBufferMs` (`5000 ms`) o `maxFrames` (`160`).
  - `consumeForRender(nowMs, delayMs)`: devuelve el frame más cercano a `nowMs - delayMs`, descartando y cerrando (`close()`) frames anteriores que ya no se volverán a pintar, sin cerrar el frame actualmente retenido hasta que llegue uno más reciente o se llame a `clear()`.
  - `clear()`: libera y cierra todos los frames almacenados (usado en `seeking`, cambio de vídeo, cambio a modo directo o `stop`).
  - `getBufferedMs(nowMs)`: devuelve la profundidad actual del buffer en ms para diagnóstico y estado en el popup.

### 5. Implementar Content Script de sincronización visual (`src/content/video-sync.content.ts`)
- Hacer el script idempotente ante reinyecciones en la misma pestaña (guardar controlador en una referencia de módulo/símbolo único y reutilizar el listener de `chrome.runtime.onMessage`).
- Selección y seguimiento del `<video>` principal:
  - Escoger el `<video>` visible más grande (priorizando el que está en reproducción) y detectar cambios de vídeo en SPAs (YouTube) mediante `MutationObserver` con debounce.
- Overlay `<canvas>` no intrusivo:
  - Crear un `<canvas>` posicionado exactamente sobre el `<video>` (`position: absolute`, `pointer-events: none`, ajustado al `offsetLeft`/`offsetTop`/`clientWidth`/`clientHeight` del `<video>` dentro de su contenedor posicionado, y actualizado con `ResizeObserver` y `fullscreenchange`).
  - Ocultar el `<canvas>` limpiamente (sin bloquear ni alterar el `<video>`) cuando el modo efectivo es `"live"`, cuando el buffer todavía no tiene frames o durante un `seeking`.
- Bucle de captura y pintado:
  - Usar `video.requestVideoFrameCallback` (o `requestAnimationFrame` si no está disponible) para capturar frames con `createImageBitmap(video, { resizeWidth, resizeHeight, resizeQuality: "medium" })` (o `<canvas>` auxiliar si `createImageBitmap` con resize falla).
  - Capturar excepciones `SecurityError` / `InvalidStateError` durante la captura: ante `SecurityError` (CORS/DRM), cerrar el buffer, ocultar el overlay y notificar inmediatamente `reason: "cors_blocked"` o `"drm_protected"` cambiando a modo sin buffer.
  - En cada `requestAnimationFrame`, pintar el frame correspondiente a `now - effectiveDelayMs` en el `<canvas>` visible.
  - Limpiar el buffer en eventos `seeking`, `emptied` y `ended`, y restaurar/eliminar por completo el `<canvas>`, observers y listeners al recibir `CONTENT_SYNC_STOP`.
- Reportar periódicamente (o ante cambios relevantes) `CONTENT_SYNC_STATUS` al Service Worker sin saturar el canal de mensajería.

### 6. Integrar orquestación de sincronización en el Service Worker (`src/background/background.ts`)
- Mantener una instancia de `AdaptiveDelayEstimator` por sesión activa.
- Al iniciar doblaje (`START_DUBBING`):
  - Tras arrancar el Offscreen Document, inyectar `video-sync.content.js` en `tabId` mediante `chrome.scripting.executeScript` (protegido con `try/catch` para degradar a `reason: "unsupported"` sin interrumpir el doblaje de audio si la pestaña no admite inyección).
  - Enviar `CONTENT_SYNC_START` con `{ syncMode, syncOffsetMs, baseDelayMs }`.
- Al recibir actualizaciones de `segment` desde el Offscreen Document (`OFFSCREEN_STATE`):
  - Alimentar `AdaptiveDelayEstimator.recordSegment(lastSegment.totalS)` y, si el retardo efectivo varía de forma significativa (p. ej. ≥ `80 ms`), enviar `CONTENT_SYNC_UPDATE` al Content Script.
- Gestionar `SET_SYNC_SETTINGS` desde el Popup:
  - Persistir en `chrome.storage.local` y enviar inmediatamente `CONTENT_SYNC_UPDATE` a la pestaña activa.
- Recibir `CONTENT_SYNC_STATUS` del Content Script para actualizar `sessionState.videoSync` y emitir `STATE_UPDATED` al Popup.
- Al detener doblaje (`STOP_DUBBING`), cerrar pestaña o recibir error fatal: enviar `CONTENT_SYNC_STOP` al Content Script (ignorando si la pestaña ya se cerró) y resetear `sessionState.videoSync`.

### 7. Actualizar Popup con controles de sincronización y offset (`src/popup/`)
- En `extension/src/popup/popup.html` y `extension/src/popup/popup.css`:
  - Añadir sección compacta **Sincronización de vídeo** siguiendo la estética Teal (claro/oscuro):
    - Control segmentado de 3 opciones: **Auto**, **Sincronizado** y **Directo**.
    - Control de **Offset manual** (`<input type="range" min="-2000" max="2000" step="100">`) con lectura en vivo (`+0,0 s` / `-300 ms`) y botón pequeño **0 ms** para restablecer.
    - Línea de estado contextual durante la sesión activa (p. ej. *Buffer activo: 2,5 s*, *Modo directo detectado (sin buffer)*, *Fallback sin buffer (DRM/protegido)*).
- En `extension/src/popup/popup.ts`:
  - Cargar y sincronizar `syncMode` y `syncOffsetMs` desde `chrome.storage.local`.
  - Enviar `SET_SYNC_SETTINGS` en caliente al cambiar de modo o mover el deslizador de offset (deshabilitando el deslizador de offset solo visualmente o mostrando nota cuando el modo efectivo es `Directo`, permitiendo preajustarlo igualmente).
  - Renderizar `state.videoSync` en tiempo real cuando lleguen mensajes `STATE_UPDATED`.

### 8. Tests unitarios offline (`Vitest`) y documentación (`extension/README.md`)
- Añadir tests en `extension/tests/`:
  - `delay-estimator.test.ts`: valor inicial, convergencia EMA ante segmentos con latencias variables, límites `[1200, 4500]` y combinación con `syncOffsetMs` en `[0, 5000]`.
  - `video-classifier.test.ts`: clasificación de VOD finito, directo (`duration === Infinity`, badge live), DRM (`mediaKeysPresent`), sin vídeo, `SecurityError` y resolución de modo efectivo para `auto` / `sync` / `live`, además de `computeScaledDimensions`.
  - `frame-buffer.test.ts`: control de cadencia `30 fps`, selección del frame más cercano a `now - delayMs`, cierre explícito (`close()`) de frames caducados/consumidos, respeto de `maxBufferMs`/`maxFrames` y `clear()` completo sin fugas.
  - Ampliar `config.test.ts` para validar `syncMode` y `syncOffsetMs` (valores fuera de rango y saneamiento).
- Actualizar `extension/README.md` explicando el modo Auto/Sincronizado/Directo, el ajuste de offset en ms y el comportamiento automático ante directos y contenido DRM.

### 9. Validación automatizada y prueba manual end-to-end (VOD + Directo)
- Ejecutar `cd extension && npm run typecheck && npm run test && npm run build`.
- Ejecutar regresión en el servidor local: `cd server && uv run pytest -v`.
- Cargar `extension/dist/` en Chromium y verificar manualmente:
  - Un vídeo VOD en YouTube (sincronización visual con `<canvas>`, ajuste de offset en caliente, controles nativos y pantalla completa, desactivación limpia).
  - Un directo (YouTube Live o Twitch) verificando detección automática y cambio transparente a modo sin buffer sin bloqueos.
- Registrar todas las evidencias en `validation.md`.
