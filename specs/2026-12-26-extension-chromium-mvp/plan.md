# Plan de Implementación — Fase 15: Extensión Chromium MVP (captura y sustitución de audio)

## Resumen técnico
Construir la extensión Chromium **Manifest V3** en `extension/` usando **TypeScript puro + Vite (multi-entry) + Vitest**, sin frameworks UI ni plugins MV3 pesados. La arquitectura separa claramente tres contextos de ejecución:
1. **Service Worker (`background.ts`):** coordina la única pestaña doblada activa, solicita `chrome.tabCapture.getMediaStreamId`, crea/destruye el Offscreen Document, actualiza el *badge* de la extensión y limpia recursos si se cierra la pestaña.
2. **Offscreen Document (`offscreen.ts` + `pcm-capture.worklet.ts`):** captura el audio de la pestaña, aplica el `GainNode` de volumen original (por defecto `0 %`), remuestrea a PCM `int16` mono `16 kHz` en un `AudioWorkletNode`, lo envía por WebSocket a `ws://<host>:<port>/ws/dub` y reproduce los frames binarios PCM `int16` `24 kHz` entrantes mediante una cola temporal sin cortes.
3. **Popup (`popup.html` / `popup.css` / `popup.ts`):** interfaz compacta con estética Teal de Stood (claro/oscuro), estado del servidor (`GET /health`), configuración persistida en `chrome.storage.local` y controles en tiempo real (`Activar/Desactivar`, idiomas, volumen original y `Re-capturar voz`).

---

## Tareas ordenadas

### 1. Inicializar proyecto `extension/` con TypeScript, Vite multi-entry y Vitest
- Crear `extension/package.json` con dependencias de desarrollo estrictas: `typescript`, `vite`, `vitest`, `@types/chrome` y scripts `dev`, `build`, `typecheck`, `test`.
- Configurar `extension/tsconfig.json` (modo estricto, `DOM`, `WebWorker`, tipos de Chrome) y `extension/vitest.config.ts`.
- Configurar `extension/vite.config.ts` para compilar de forma limpia y determinista en `extension/dist/`:
  - `popup.html` (y sus scripts/estilos).
  - `offscreen.html` (y su script).
  - `background.js` (Service Worker ES module en la raíz de `dist/`).
  - `pcm-capture.worklet.js` (script independiente para `audioWorklet.addModule(...)`).
- Crear `extension/public/manifest.json` (Manifest V3, permisos `tabCapture`, `offscreen`, `storage`, `activeTab`, `host_permissions` solo para `http://127.0.0.1/*` y `http://localhost/*`) e iconos PNG base (`16`, `32`, `48`, `128` px) con la estética Teal de Stood.
- Actualizar `.gitignore` raíz si es necesario para ignorar `extension/node_modules/` y `extension/dist/`.

### 2. Implementar capa compartida de tipos, idiomas, configuración y cliente de salud (`src/shared/`)
- `src/shared/languages.ts`: catálogo de los 9 idiomas soportados por `neutts-mini-1` (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`) más `auto` para idioma origen, con nombres claros.
- `src/shared/config.ts`:
  - Esquema `ExtensionSettings` (`serverUrl`, `sourceLang`, `targetLang`, `originalVolume`).
  - Validación estricta de `serverUrl` (solo `http://127.0.0.1:<puerto>` o `http://localhost:<puerto>`, derivación automática de URL WebSocket `ws://.../ws/dub`).
  - Lectura/escritura en `chrome.storage.local` con valores por defecto seguros (`http://127.0.0.1:8765`, `sourceLang: "auto"`, `targetLang: "es"`, `originalVolume: 0`).
- `src/shared/messages.ts`: tipos discriminados de mensajes internos entre Popup ↔ Service Worker ↔ Offscreen Document y tipos de estado de sesión (`idle`, `starting`, `capturing_reference`, `dubbing`, `error`).
- `src/shared/health.ts`: consulta `GET /health` con *timeout* corto (p. ej. 2,5 s) que devuelve estado estructurado (`online`, `version`, `activeSessions`, `rssMb`, error legible).

### 3. Implementar núcleo de procesamiento de audio PCM16 y cola de reproducción (`src/audio/`)
- `src/audio/pcm.ts` (funciones puras, 100 % testables en Vitest):
  - Downmix a mono y remuestreo lineal de cualquier `sampleRate` del `AudioContext` (p. ej. `44100` o `48000 Hz`) a **`16000 Hz`** manteniendo fase fraccional entre bloques para evitar clics.
  - Conversión `Float32Array [-1, 1]` → `Int16Array` (`pcm_s16le`) con *clamping* seguro.
  - Conversión inversa `ArrayBuffer` (`pcm_s16le` @ `24000 Hz`) → `Float32Array` normalizado para `AudioBuffer`.
  - Acumulador de chunks de captura (`PcmChunker`) que emite paquetes exactos de ~100 ms (`1600` muestras = `3200` bytes).
- `src/audio/pcm-capture.worklet.ts`: `AudioWorkletProcessor` ligero que recibe bloques de 128 muestras del `AudioContext`, remuestrea a `16 kHz`, empaqueta chunks PCM16 de ~100 ms y los transfiere al hilo del Offscreen Document vía `port.postMessage(buffer, [buffer])` (zero-copy transfer).
- `src/audio/playback-queue.ts`: planificador temporal (`DubPlaybackScheduler`) para reproducción continua de segmentos `24 kHz`:
  - Programa cada `AudioBufferSourceNode` en `nextStartTime = Math.max(now + leadTime, nextStartTime)` para eliminar huecos y solapamientos.
  - Aplica un *fade* corto de seguridad si es necesario y soporta `clear()` / `stop()` inmediato al desactivar o re-capturar voz, además de descartar cola excesiva si se acumula demasiado retraso.

### 4. Implementar cliente WebSocket tipado para `/ws/dub` (`src/ws/dub-client.ts`)
- Construir `DubWebSocketClient` encapsulando la conexión a `ws://<host>:<port>/ws/dub` (`binaryType = "arraybuffer"`):
  - Ciclo de vida explícito (`connect`, `sendAudioChunk`, `updateConfig`, `recaptureReference`, `stop`, `close`).
  - Emparejamiento ordenado de mensajes JSON (`ready`, `reference_ready`, `segment`, `status`, `pong`, `error`) y frames binarios PCM16 `24 kHz` recibidos justo después de cada `segment`.
  - Gestión limpia de desconexiones inesperadas, códigos de error y envío de `stop` antes de cerrar.

### 5. Implementar Offscreen Document de captura y sustitución de audio (`src/offscreen/`)
- Crear `src/offscreen/offscreen.html` y `src/offscreen/offscreen.ts`:
  - Al recibir `OFFSCREEN_START` con `{ tabId, streamId, settings }`:
    - Abre el `MediaStream` de la pestaña vía `navigator.mediaDevices.getUserMedia({ audio: { mandatory: { chromeMediaSource: 'tab', chromeMediaSourceId: streamId } }, video: false })`.
    - Inicializa `AudioContext` (y registra `pcm-capture.worklet.js`).
    - Conecta la rama de audio original: `source → originalGainNode (gain = originalVolume) → destination`.
    - Conecta la rama de captura: `source → workletNode` (enviando cada chunk PCM16 `16 kHz` al `DubWebSocketClient`).
    - Conecta la rama de salida doblada: cada frame binario `24 kHz` del WebSocket se agenda en `DubPlaybackScheduler → destination`.
  - Al recibir `OFFSCREEN_SET_VOLUME`: ajusta `originalGainNode.gain` suavemente (`setTargetAtTime`) sin cortes.
  - Al recibir `OFFSCREEN_UPDATE_CONFIG`: envía `{"type": "config", ...}` por WebSocket.
  - Al recibir `OFFSCREEN_RECAPTURE`: envía `{"type": "recapture_reference"}` y limpia la cola de reproducción pendiente.
  - Al recibir `OFFSCREEN_STOP` o ante cierre del WebSocket / fin del `MediaStream`: detiene todas las pistas, desconecta nodos, cierra `AudioContext` y WebSocket, y notifica el estado actualizado al Service Worker.

### 6. Implementar Service Worker MV3 (`src/background/background.ts`)
- Mantener el estado centralizado de la sesión activa (`activeTabId`, `activeTabTitle`, `status`, `referenceReady`, `lastSegment`, `errorMessage`).
- Gestionar mensajes desde el Popup y desde el Offscreen Document:
  - `GET_STATE`: devuelve el estado actual de sesión y pestaña activa.
  - `START_DUBBING`: valida que la pestaña actual es capturable (no `chrome://`, `edge://`, `brave://` ni `chrome-extension://`), detiene cualquier sesión previa en otra pestaña si existía, obtiene `streamId` con `chrome.tabCapture.getMediaStreamId`, asegura la creación del Offscreen Document (`chrome.offscreen.hasDocument` / `createDocument`) y envía `OFFSCREEN_START`.
  - `STOP_DUBBING`: envía `OFFSCREEN_STOP`, cierra el Offscreen Document y limpia el estado.
  - `UPDATE_SETTINGS` / `SET_VOLUME` / `RECAPTURE_VOICE`: persiste ajustes en `chrome.storage.local` y reenvía los cambios en caliente al Offscreen Document si hay una sesión activa.
- Escuchar `chrome.tabs.onRemoved` para detener automáticamente el doblaje si el usuario cierra la pestaña capturada.
- Actualizar el *badge* del icono (`chrome.action.setBadgeText` / `setBadgeBackgroundColor`): vacío en `idle`, `...` en captura de referencia/arranque, `ON` (Teal) en doblaje activo, `!` (rojo) en error.

### 7. Implementar Popup de control (`src/popup/`)
- Diseñar `popup.html` y `popup.css` con la estética Teal estratificada de Stood y soporte claro/oscuro automático (`prefers-color-scheme`):
  - Cabecera con logotipo/nombre **Stood Dub** y píldora de estado del servidor (`Conectado` / `Desconectado` / `Comprobando...`).
  - Banner de error accionable si el servidor local no responde (mostrando comando `uv run stood-dub-server` y botón **Reintentar**).
  - Selectores limpios de **Idioma origen** (`Detección automática` + 9 idiomas) e **Idioma destino** (9 idiomas) con botón rápido de intercambio cuando origen ≠ `auto`.
  - Deslizador de **Volumen original** (`0 %` – `100 %`, con etiqueta `Silenciado` en `0 %`).
  - Sección plegable (o discreta) de **Servidor local** para editar y guardar la URL (`http://127.0.0.1:8765` por defecto) con validación inline.
  - Tarjeta de estado de sesión activa (pestaña doblada, fase: *Capturando voz (~5 s)...* o *Doblando en vivo*, y último segmento/latencia si existe).
  - Botonera inferior: botón principal **Activar doblaje** / **Desactivar doblaje** y botón secundario **Re-capturar voz** (activo solo durante una sesión).
- Implementar `popup.ts` sincronizando estado inicial (`GET_STATE` + `GET /health`), actualizaciones en tiempo real (`chrome.runtime.onMessage`) y guardado inmediato de preferencias.

### 8. Suite de tests unitarios offline (`Vitest`) y documentación (`extension/README.md`)
- Crear tests unitarios en `extension/tests/`:
  - `pcm.test.ts`: pruebas de downmix estéreo→mono, remuestreo `48 kHz → 16 kHz` y `44,1 kHz → 16 kHz`, continuidad de fase entre bloques, conversión `Float32 ↔ PCM16` (incluyendo saturación/clipping) y empaquetado en chunks de 100 ms.
  - `playback-queue.test.ts`: pruebas de programación secuencial sin solapamiento ni huecos, recuperación tras pausa, `clear()` inmediato y límite anti-deriva de cola.
  - `config.test.ts`: validación de URL local (`127.0.0.1` / `localhost` permitidos, dominios remotos rechazados) y derivación `http → ws`.
  - `dub-client.test.ts`: pruebas con WebSocket simulado verificando handshake `ready → start`, cambio de `config`, `recapture_reference`, recepción ordenada de `segment` + frame binario PCM16 `24 kHz` y manejo de `error`/`close`.
- Escribir `extension/README.md` con comandos de instalación, build, tests y carga de `extension/dist/` en Chrome, Brave y Edge junto con `stood-dub-server`.

### 9. Validación automatizada y prueba manual end-to-end en navegador Chromium
- Ejecutar `cd extension && npm ci` (o `npm install`), `npm run typecheck`, `npm run test` y `npm run build`.
- Verificar que `extension/dist/manifest.json` y todos los bundles generados cargan sin errores ni advertencias de Manifest V3 en Chrome/Brave/Edge.
- Realizar prueba manual end-to-end con `stood-dub-server` corriendo en `127.0.0.1:8765` sobre un vídeo de YouTube, validando captura, silenciado/volumen original, doblaje continuo con voz clonada, cambio de idioma, re-captura de voz y cierre limpio.
- Registrar evidencias y resultados en `validation.md`.
