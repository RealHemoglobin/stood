# Requisitos — Fase 15: Extensión Chromium MVP (captura y sustitución de audio)

## Contexto
Esta especificación corresponde a la **Fase 15** del **Bloque B — Producto 2: Stood Dub (Extensión Chromium + Servidor Local PC)** definida en `specs/roadmap.md`.

Tras completar en la Fase 14 el servidor local **FastAPI + WebSocket (`/ws/dub`)** en `server/` (validado en *soak* de 10 minutos con `0` errores, `0` descartes de cola y latencia media de `0,517 s`), la Fase 15 construye la **extensión Chromium Manifest V3** en `extension/` para conectar navegadores basados en Chromium (Chrome, Brave, Edge) con dicho servidor local, capturar el audio de la pestaña activa, silenciar o atenuar el audio original y reproducir de forma continua el audio doblado con la voz clonada del locutor.

## Alcance
- **Proyecto de extensión Manifest V3 en `extension/`:**
  - Escrito en **TypeScript puro + CSS** (sin frameworks pesados ni plugins MV3 opacos), gestionado con **`npm`**, empaquetado con **Vite** en modo *multi-entry* hacia `extension/dist/` (cargable directamente como extensión descomprimida en `chrome://extensions`, `brave://extensions` y `edge://extensions`).
  - `manifest.json` limpio con permisos mínimos estrictos: `tabCapture`, `offscreen`, `storage`, `activeTab` y `host_permissions` limitados únicamente a `http://127.0.0.1/*` y `http://localhost/*`.
  - Iconos base de la extensión (16, 32, 48 y 128 px) coherentes con la estética Teal de Stood y *badge* de estado en el icono de la barra (`ON`, `...`, `ERR`).
- **Captura de audio, ducking/silenciado y reproducción en Offscreen Document:**
  - El Service Worker (`background.ts`) obtiene el `streamId` de la pestaña activa mediante `chrome.tabCapture.getMediaStreamId({ targetTabId })` cuando el usuario pulsa **Activar** en el popup y gestiona el ciclo de vida del **Offscreen Document** (`reasons: ['USER_MEDIA', 'AUDIO_PLAYBACK']`).
  - El Offscreen Document captura el `MediaStream` de la pestaña con `navigator.mediaDevices.getUserMedia` (`chromeMediaSource: 'tab'`) y construye el grafo de **Web Audio API**:
    - **Rama de audio original (ducking / silenciado):** `MediaStreamAudioSourceNode → GainNode (originalVolume: 0.0–1.0) → AudioContext.destination`, arrancando por defecto en `0 %` (silenciado) y ajustable en caliente desde el popup para escuchar el audio original de fondo si se desea.
    - **Rama de captura hacia el servidor:** `AudioWorkletNode` dedicado que convierte el audio a mono, lo remuestrea a **`16000 Hz` PCM `int16` little-endian (`pcm_s16le`)** y emite chunks periódicos (~100 ms / 1600 muestras) hacia el WebSocket sin bloquear el hilo principal.
    - **Rama de reproducción de audio doblado:** recepción de frames binarios **`24000 Hz` PCM `int16` mono** precedidos por su mensaje JSON `segment`, conversión a `AudioBuffer` (`Float32Array` @ `24 kHz`) y reproducción continua programada sin cortes ni solapamientos mediante cola temporal (*jitter-safe scheduler* sobre `AudioBufferSourceNode`).
- **Cliente WebSocket y protocolo con el servidor local (Fase 14):**
  - Verificación de salud y disponibilidad vía `GET <serverUrl>/health` (y consulta opcional de `GET <serverUrl>/models` para estado del servidor).
  - Conexión a `ws://<host>:<port>/ws/dub` siguiendo exactamente el contrato de la Fase 14:
    - Envío inicial de `{"type": "start", "source_lang", "target_lang"}` al recibir `ready` o al abrir conexión.
    - Envío en caliente de `{"type": "config", "source_lang", "target_lang"}` al cambiar idiomas durante una sesión activa.
    - Envío de `{"type": "recapture_reference"}` al pulsar **Re-capturar voz** en el popup.
    - Envío de `{"type": "stop"}` / `{"type": "cancel"}` al desactivar el doblaje o cerrar la pestaña capturada.
    - Consumo de eventos del servidor (`ready`, `reference_ready`, `segment`, `status`, `error`) para reflejar en tiempo real si la sesión está capturando los ~5 s iniciales de timbre vocal o doblando activamente.
- **Gestión de una única pestaña doblada activa y ciclo de vida limpio:**
  - Solo se permite **1 pestaña doblada activa a la vez**. Si el usuario cambia a otra pestaña, el doblaje de la pestaña capturada continúa en segundo plano; al abrir el popup desde otra pestaña se indica qué pestaña está siendo doblada y se permite detenerla (o cambiar el doblaje a la pestaña actual deteniendo limpiamente la anterior).
  - Si se cierra la pestaña capturada (`chrome.tabs.onRemoved`) o se corta la conexión con el servidor local, el sistema detiene las pistas de `MediaStream`, cierra el `AudioContext`, cierra el WebSocket, destruye el Offscreen Document si no está en uso y actualiza el estado y el *badge* sin dejar recursos colgados.
- **Popup de control (estética Teal de Stood, claro/oscuro):**
  - Diseño compacto (~340 px de ancho) en CSS moderno con paleta Teal estratificada y soporte automático claro/oscuro (`prefers-color-scheme`).
  - Indicador de estado del servidor local (`Conectado` / `Desconectado` / `Conectando`) con aviso claro de cómo arrancar `stood-dub-server` y botón **Reintentar** cuando no responde.
  - Configuración persistida en `chrome.storage.local`:
    - URL del servidor local (por defecto `http://127.0.0.1:8765`, restringida a `127.0.0.1` o `localhost` para preservar la garantía Local-First).
    - Idioma origen (`auto` + los 9 idiomas soportados por `neutts-mini-1`: `en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`).
    - Idioma destino (los 9 idiomas soportados, por defecto `es`).
    - Volumen del audio original (`0 %` a `100 %`, por defecto `0 %` silenciado).
  - Controles de sesión activa:
    - Botón principal **Activar doblaje** / **Desactivar doblaje**.
    - Botón **Re-capturar voz** (habilitado durante sesión activa para forzar una nueva captura de timbre ante cambio de locutor).
    - Estado de sesión en vivo (capturando muestra de voz ~5 s, doblando, pestaña activa y último texto/latencia opcional o estado de error recuperable).

## Fuera de alcance
- Sincronización de vídeo mediante Content Script, manipulación de `<video>` (buffer/retardo visual) y detección automática de directos (corresponde a la **Fase 16**).
- Scripts instaladores de 1 paso para Windows/Linux y `README.md` de distribución global del servidor (corresponde a la **Fase 17**).
- Empaquetado final `.zip` promocional, capturas de tienda y política de privacidad para Chrome Web Store (corresponde a la **Fase 18**).
- Doblaje simultáneo de múltiples pestañas a la vez.
- Conexión a servidores remotos o no locales fuera de `127.0.0.1` / `localhost`.

## Decisiones
1. **UI del popup:** TypeScript puro + CSS con estética Teal de Stood (modo claro/oscuro automático), incluyendo estado del servidor, selector de idioma origen (`auto` + 9 idiomas) y destino (9 idiomas), control de volumen original (`0–100 %`), botón **Re-capturar voz** y botón **Activar/Desactivar**.
2. **Conexión y alcance de pestañas:** URL del servidor local configurable (por defecto `http://127.0.0.1:8765`, persistida en `chrome.storage.local` y validada como origen local), **1 pestaña doblada activa a la vez**, y aviso claro con botón de reintento si el servidor no responde.
3. **Tooling y estructura:** `npm` + **Vite** en configuración *multi-entry* en TypeScript puro (sin frameworks UI ni plugins MV3 pesados) para mantener un `manifest.json` auditable y limpio, más **Vitest** para tests unitarios offline.
4. **Procesamiento de audio en el navegador:** `AudioWorkletNode` para la captura y remuestreo a PCM16 `16 kHz` (evitando el obsoleto `ScriptProcessorNode` y eliminando bloqueos en el hilo principal) y programación temporal con `AudioBufferSourceNode` para reproducir chunks PCM16 `24 kHz` de forma continua.
5. **Estrategia de validación:** `tsc --noEmit`, build de producción (`npm run build`), suite unitaria offline con `Vitest` (audio PCM16 16k/24k, protocolo WebSocket, cola de reproducción y máquina de estados) y prueba manual real en navegador Chromium sobre YouTube conectado al servidor local real.

## Restricciones
- **Privacidad (Local-First — `specs/constitution.md`):** La extensión solo se comunica con `127.0.0.1` / `localhost`. No realiza llamadas externas, telemetría ni carga de scripts/fuentes remotas (cumpliendo la CSP estricta de Manifest V3).
- **Gobernanza del stack (`specs/tech-stack.md`):** Se emplean TypeScript, Vite, Manifest V3, `chrome.tabCapture`, Offscreen Document, Web Audio API y WebSocket, todos aprobados en `specs/tech-stack.md`. Como herramienta de test de desarrollo (sin impacto en runtime) se añadirá `vitest` en `devDependencies`, junto con `@types/chrome`.
- **Compatibilidad Chromium:** Debe funcionar en Chrome, Brave y Edge sin APIs experimentales ni permisos innecesarios que compliquen la auditoría de la Fase 18.
- **Compatibilidad con Fase 14:** No modificar el contrato existente de `server/` salvo correcciones menores estrictamente necesarias (en principio la Fase 15 no debería necesitar cambios en `server/`, ya que CORS ya permite `chrome-extension://*`).

## Entregables
- Carpeta `extension/` completa con:
  - `package.json`, `package-lock.json`, `tsconfig.json`, `vite.config.ts`, `vitest.config.ts`.
  - `public/manifest.json` e iconos PNG base (`public/icons/icon-16.png`, `icon-32.png`, `icon-48.png`, `icon-128.png`).
  - `src/shared/` (tipos de mensajes, catálogo de 9 idiomas, validación de URL local, almacenamiento `chrome.storage.local`, cliente HTTP `/health`).
  - `src/audio/` (remuestreo `Float32 ↔ PCM16`, `AudioWorkletProcessor` de captura 16 kHz, planificador/cola de reproducción continua 24 kHz).
  - `src/ws/` (cliente WebSocket tipado para `/ws/dub` con soporte de frames JSON y binarios ordenados).
  - `src/background/background.ts` (Service Worker MV3: estado de sesión, `tabCapture`, gestión de Offscreen Document, *badge* y limpieza en `tabs.onRemoved`).
  - `src/offscreen/offscreen.html` y `src/offscreen/offscreen.ts` (grafo Web Audio API, `AudioWorkletNode`, `GainNode` original, puente WebSocket y reproducción doblada).
  - `src/popup/popup.html`, `src/popup/popup.css` y `src/popup/popup.ts` (interfaz Teal claro/oscuro con todos los controles MVP).
  - `tests/` (suite unitaria `Vitest` 100 % offline).
  - `extension/README.md` con instrucciones de build, carga en Chrome/Brave/Edge y uso con `stood-dub-server`.
- Evidencia de compilación, tests unitarios y prueba manual en YouTube registrada en `validation.md`.

## Supuestos abiertos
- En Manifest V3, `chrome.tabCapture.getMediaStreamId` exige invocación desde una acción de usuario (como pulsar el botón **Activar** en el popup); el flujo diseñado solicita el `streamId` en el momento de pulsar **Activar**, garantizando compatibilidad con Chrome, Brave y Edge.
- Algunos navegadores o sitios con DRM estricto (p. ej. Widevine L1) pueden restringir la captura de audio a nivel de sistema; el MVP apunta a vídeos web estándar con `<video>` (YouTube, Vimeo, cursos web, etc.), mostrando un error claro si `tabCapture` devuelve fallo en una pestaña protegida o interna (`chrome://`).
