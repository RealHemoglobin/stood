# Requisitos — Fase 16: Sincronización de vídeo mediante buffer de retardo y modo directos

## Contexto
Esta especificación corresponde a la **Fase 16** del **Bloque B — Producto 2: Stood Dub (Extensión Chromium + Servidor Local PC)** definida en `specs/roadmap.md`.

Tras completar en la Fase 15 la extensión Chromium MVP (`extension/`) con captura de audio de pestaña (`chrome.tabCapture` + Offscreen Document), silenciado/atenuación del audio original y reproducción continua del doblaje desde `stood-dub-server`, el audio doblado llega con el retardo natural del pipeline en CPU (~2–4 s respecto al vídeo). La Fase 16 añade una capa de **sincronización visual mediante buffer circular de frames en `<canvas>`** sobre el elemento `<video>` principal cuando el reproductor lo permite (VOD compatibles), con **detección automática de directos o reproductores incompatibles** (DRM/CORS/sin vídeo) que conmuta de forma transparente a **modo sin buffer (directos)** y controles en el popup para elegir modo y ajustar el *offset* fino en milisegundos.

## Alcance
- **Permisos mínimos e inyección bajo demanda (sin `<all_urls>`):**
  - Añadir únicamente el permiso `"scripting"` a `extension/public/manifest.json` (junto a los ya existentes `tabCapture`, `offscreen`, `storage` y `activeTab`).
  - No añadir `host_permissions` amplios ni `content_scripts` declarativos en todas las webs. El Content Script (`video-sync.content.js`) se inyecta bajo demanda con `chrome.scripting.executeScript` únicamente en la pestaña donde el usuario pulsa **Activar doblaje** (aprovechando el acceso temporal de `activeTab`), y se limpia por completo al desactivar el doblaje.
  - Compilar `video-sync.content.js` como bundle autocontenido (IIFE, sin `import` externos) para garantizar ejecución compatible con `chrome.scripting.executeScript` en Chrome, Brave y Edge.
- **Detección del `<video>` principal y clasificación VOD vs Directo / Incompatible:**
  - Localizar el elemento `<video>` principal activo en la pestaña (el mayor vídeo visible en reproducción o con mayor área en pantalla, soportando cambios de DOM/SPA como navegación entre vídeos en YouTube mediante `MutationObserver` ligero).
  - Clasificar el reproductor de forma automática:
    - **Directo (Live):** `video.duration === Infinity`, `Number.isNaN(video.duration)` durante reproducción activa, heurísticas de directo en reproductores conocidos (p. ej. badge/indicador `ytp-live` en YouTube, streams Twitch Live) o rango `seekable` deslizante sin duración finita.
    - **Incompatible / Protegido:** ausencia de `<video>` válido, `video.mediaKeys != null` (EME/DRM), `SecurityError` al capturar un frame (`createImageBitmap` / `drawImage` sobre canvas) o fallo de captura repetido.
    - **VOD compatible:** duración finita (`Number.isFinite(duration) && duration > 0`), sin DRM/error CORS y captura de frames verificada.
  - Ante cualquier detección de directo, DRM, CORS o fallo de captura, conmutar automáticamente y sin bloquear el vídeo ni el audio a **modo sin buffer (directo)**, informando del motivo al Service Worker y al Popup.
- **Buffer circular de frames en `<canvas>` superpuesto sobre `<video>`:**
  - El elemento `<video>` original continúa reproduciéndose en tiempo real sin pausarse ni rebobinarse, para seguir alimentando `chrome.tabCapture` hacia `stood-dub-server` de forma continua.
  - Un `<canvas>` superpuesto (posicionado exactamente sobre el rectángulo visible del `<video>`, con `pointer-events: none` para no bloquear los controles nativos del reproductor, adaptado a redimensionados con `ResizeObserver` y a modo pantalla completa con `fullscreenchange`) pinta los frames capturados con el retardo objetivo `effectiveDelayMs`.
  - Captura eficiente mediante `video.requestVideoFrameCallback` (con fallback a `requestAnimationFrame`) limitada a un máximo de **30 fps** y resolución escalada hasta **720p** (p. ej. máx. `1280×720` manteniendo relación de aspecto) usando `ImageBitmap` o `OffscreenCanvas`.
  - Gestión estricta de memoria:
    - Capacidad máxima acotada a **~5 segundos** de vídeo (`MAX_BUFFER_MS = 5000`, máximo ~150 frames).
    - Cierre explícito (`bitmap.close()`) de cada `ImageBitmap` en cuanto se pinta, se descarta por antigüedad o se limpia la cola, evitando fugas de memoria en sesiones largas.
    - Limpieza inmediata de la cola ante `seeking`, `emptied`, pausa prolongada, cambio de vídeo en SPA, cambio a modo directo o desactivación del doblaje.
    - Si el usuario pausa el `<video>`, el overlay mantiene el último frame coherente (o se oculta limpiamente al reanudar tras un salto/`seek`) sin quedarse congelado en negro ni bloquear controles.
- **Cálculo de retardo adaptativo y *offset* manual:**
  - **Modos de sincronización seleccionables (`syncMode`):**
    - `auto` *(por defecto)*: usa buffer de vídeo en VOD compatibles y cae automáticamente a modo sin buffer en directos o reproductores incompatibles.
    - `sync`: intenta forzar el buffer de vídeo incluso si la heurística sospecha directo (manteniendo siempre el fallback automático si hay DRM/CORS/`SecurityError` o no existe `<video>`).
    - `live`: desactiva el buffer visual y reproduce vídeo y audio doblado en modo sin buffer (retardo natural ~2–4 s).
  - **Retardo base adaptativo (`adaptiveBaseDelayMs`):**
    - En el Service Worker / sesión activa se estima el retardo real del pipeline a partir de la latencia media móvil (EMA) de los segmentos recibidos del servidor (`lastSegment.totalS` + margen de planificación de audio, acotado en rango seguro, p. ej. `1200 ms` – `4500 ms`, arrancando en un valor inicial conservador de `2500 ms` hasta recibir los primeros segmentos).
    - El retardo visual efectivo se calcula como `clamp(adaptiveBaseDelayMs + syncOffsetMs, 0, 5000)`.
    - **Ajuste manual fino (`syncOffsetMs`):** configurable entre **`-2000 ms` y `+2000 ms`** (pasos de `100 ms`, defecto `0 ms`), aplicado en caliente al buffer de vídeo sin reiniciar la sesión ni cortar el audio.
- **Controles e indicadores en el Popup:**
  - Nuevo bloque compacto de **Sincronización de vídeo** en el popup (coherente con la estética Teal claro/oscuro):
    - Selector de modo: **Auto** / **Sincronizado** / **Directo**.
    - Deslizador de ajuste fino (**Offset**: `-2000 ms` a `+2000 ms`, con botón rápido para restablecer a `0 ms` y visualización del retardo efectivo en segundos/ms).
    - Indicador de estado real de sincronización durante una sesión activa (p. ej. *Sincronizado (2,6 s)*, *Modo directo (sin buffer)*, *Sin buffer: vídeo protegido/DRM*, *Sin vídeo detectado*).
  - Persistencia de `syncMode` y `syncOffsetMs` en `chrome.storage.local` junto al resto de `ExtensionSettings`.

## Fuera de alcance
- Modificación del servidor local `server/` o del protocolo WebSocket `/ws/dub` (la Fase 16 opera íntegramente en `extension/` reutilizando las métricas `total_s` y `duration_s` que ya emite el servidor en cada mensaje `segment`).
- Sincronización en sitios con DRM de hardware/EME que bloquean la lectura de frames (`MediaKeys` / `SecurityError`): en esos casos se garantiza la caída limpia a modo sin buffer sin errores ni congelación.
- Scripts instaladores Windows/Linux y `README.md` global de distribución (corresponde a la **Fase 17**).
- Empaquetado final `.zip`, capturas promocionales y política de privacidad para Chrome Web Store (corresponde a la **Fase 18**).

## Decisiones
1. **Mecanismo de retardo visual:** Overlay `<canvas>` alimentado por un buffer circular de frames del `<video>` en tiempo real, porque `chrome.tabCapture` captura el audio vivo del reproductor y pausar/rebobinar el `<video>` también retrasaría o cortaría el audio de entrada al servidor.
2. **Inyección y permisos:** Permiso `"scripting"` + inyección bajo demanda con `activeTab` en la pestaña doblada (sin `<all_urls>` ni Content Scripts globales), manteniendo permisos mínimos para la auditoría de la Fase 18.
3. **Modo por defecto y retardo:** Modo `auto` por defecto con retardo base adaptativo (EMA sobre `totalS` de los segmentos del servidor, inicial `2500 ms`) más offset manual `-2000 ms` a `+2000 ms`, y conmutación manual entre `auto` / `sync` / `live`.
4. **Límites de rendimiento y memoria:** Buffer acotado a máx. `5000 ms`, máx. `30 fps` y resolución escalada hasta `720p`, cerrando explícitamente cada `ImageBitmap` al pintarlo o descartarlo, con fallback automático a modo sin buffer ante DRM/CORS/error.
5. **Estrategia de validación:** `npm run typecheck`, tests unitarios offline con `Vitest` (clasificador VOD/directo, buffer circular de frames y cálculo de retardo/offset), `npm run build`, regresión `pytest` en `server/` y prueba manual en YouTube VOD y un directo (YouTube Live o Twitch).

## Restricciones
- **Privacidad (Local-First — `specs/constitution.md`):** Ningún frame ni metadato de la página sale del navegador; todo el buffer visual vive exclusivamente en memoria volátil de la pestaña y se libera al detener el doblaje.
- **Gobernanza del stack (`specs/tech-stack.md`):** TypeScript, Vite, Manifest V3, Content Script sobre `<video>` del DOM y Vitest ya están contemplados en `specs/tech-stack.md`. No se añaden librerías externas de runtime.
- **No intrusividad en el reproductor:** El `<canvas>` superpuesto debe usar `pointer-events: none` y respetar los controles nativos del reproductor (barra de progreso, subtítulos, menú, botón de pantalla completa) y restaurar el DOM original sin residuos al desactivar el doblaje.
- **Compatibilidad Chromium:** Compatible con Chrome, Brave y Edge en Manifest V3 sin APIs experimentales ni advertencias en consola.

## Entregables
- Actualización de `extension/public/manifest.json` añadiendo `"scripting"`.
- Configuración de build en `extension/` (`vite.content.config.ts` y scripts en `package.json`) para generar `extension/dist/video-sync.content.js` autocontenido junto al resto de entradas MV3.
- Módulos nuevos y actualizados en `extension/src/`:
  - `src/shared/config.ts`: extensión de `ExtensionSettings` con `syncMode` (`"auto" | "sync" | "live"`) y `syncOffsetMs` (`-2000..2000`).
  - `src/shared/messages.ts`: tipos de estado de sincronización (`VideoSyncStatus`, `VideoSyncReason`), mensajes entre Service Worker ↔ Content Script (`CONTENT_SYNC_START`, `CONTENT_SYNC_UPDATE`, `CONTENT_SYNC_STOP`, `CONTENT_SYNC_STATUS`) y actualización de `SessionState`.
  - `src/sync/delay-estimator.ts`: estimador adaptativo EMA de retardo del pipeline y cálculo de `effectiveDelayMs` acotado a `[0, 5000]`.
  - `src/sync/video-classifier.ts`: funciones puras de detección VOD vs Directo vs Incompatible (duración, `seekable`, `mediaKeys`, heurísticas de reproductor, `SecurityError`).
  - `src/sync/frame-buffer.ts`: cola circular acotada (`FrameDelayBuffer`) con control de `maxBufferMs`, `maxFrames`, `targetFps`, selección del frame óptimo para `now - delayMs` y liberación explícita (`close()`) de bitmaps.
  - `src/content/video-sync.content.ts`: Content Script inyectable que detecta el `<video>` principal, gestiona el overlay `<canvas>` (`ResizeObserver`, `fullscreenchange`, `MutationObserver`, `seeking`), ejecuta el buffer de frames y maneja el fallback limpio a modo sin buffer.
  - `src/background/background.ts`: inyección bajo demanda del Content Script al iniciar doblaje, actualización adaptativa de retardo al llegar cada `segment`, reenvío de cambios de `syncMode` / `syncOffsetMs` y desmontaje limpio al detener o cambiar de pestaña.
  - `src/popup/popup.html`, `src/popup/popup.css`, `src/popup/popup.ts`: controles de modo (`Auto` / `Sincronizado` / `Directo`), deslizador de offset (`-2000 ms` a `+2000 ms`), botón reset `0 ms` e indicador en vivo del estado de sincronización.
- Suite de tests unitarios offline ampliada en `extension/tests/` (`delay-estimator.test.ts`, `video-classifier.test.ts`, `frame-buffer.test.ts`, más ampliación de `config.test.ts`).
- Actualización de `extension/README.md` documentando el modo sincronizado, modo directos, ajuste de offset y comportamiento ante DRM.
- Evidencia de validación automatizada y manual registrada en `validation.md`.

## Supuestos abiertos
- En reproductores donde los controles nativos se renderizan en un contenedor hermano del `<video>` (como YouTube o Vimeo), insertar el `<canvas>` justo después del `<video>` con `pointer-events: none` y `z-index` por debajo de los controles permite ver los controles por encima del vídeo retardado; si algún reproductor específico tiene una estructura de apilamiento distinta, el usuario siempre puede alternar a modo **Directo** con un clic.
- Cuando una pestaña cambia completamente de documento (navegación clásica fuera de SPA) durante una sesión activa, el Service Worker podrá reinyectar el Content Script si el usuario navega a otro vídeo dentro de la misma pestaña capturada o degradar limpiamente a modo sin buffer si `scripting.executeScript` no tiene permiso en la nueva URL.
