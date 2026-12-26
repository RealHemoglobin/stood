# Stood Dub — Extensión Chromium (MV3)

Extensión **Manifest V3** para navegadores basados en Chromium (Chrome, Brave, Edge) que captura el audio de la pestaña activa, lo envía a tu servidor local `stood-dub-server` (`127.0.0.1` / `localhost`) y reproduce el doblaje en tiempo real manteniendo el timbre vocal del locutor.

- **100 % local:** solo se comunica con `http://127.0.0.1/*` o `http://localhost/*`.
- **Permisos mínimos:** `tabCapture`, `offscreen`, `storage`, `activeTab`, `scripting` (sin `<all_urls>`).
- **Sin frameworks pesados:** TypeScript puro + CSS + Vite + Vitest.

## Requisitos

- Node.js 20+ y `npm`.
- El servidor local de `../server/` en ejecución (`stood-dub-server`).

## Instalación, validación y build

```bash
cd extension
npm install
npm run typecheck
npm run test
npm run build
```

El resultado de producción se genera en `extension/dist/` listo para cargar como extensión descomprimida.

## Cargar en Chrome, Brave o Edge

1. Abre la página de extensiones:
   - Chrome: `chrome://extensions`
   - Brave: `brave://extensions`
   - Edge: `edge://extensions`
2. Activa **Modo desarrollador**.
3. Pulsa **Cargar descomprimida** y selecciona la carpeta `extension/dist/`.
4. Fija **Stood Dub** en la barra de herramientas para acceder rápido al popup.

## Uso junto con `stood-dub-server`

1. Inicia el servidor local en una terminal:
   ```bash
   cd server
   HF_HUB_OFFLINE=1 uv run stood-dub-server --host 127.0.0.1 --port 8765 --whisper-model base
   ```
2. Abre un vídeo web estándar (p. ej. YouTube).
3. Abre el popup de **Stood Dub**:
   - Verifica que la píldora superior muestra **Conectado**.
   - Elige **Idioma origen** (`Detección automática` o cualquiera de los 9 idiomas soportados) e **Idioma destino**.
   - Ajusta **Volumen original** (`0 %` silencia el audio original por defecto).
   - Pulsa **Activar doblaje**.
4. Los primeros ~5 s de habla se usan para capturar el timbre vocal del locutor; después comienza el doblaje continuo.
5. Usa **Re-capturar voz** si cambia el locutor o **Desactivar doblaje** para detener y liberar la pestaña.

## Sincronización de vídeo y modo directos

Para compensar la latencia natural del doblaje en CPU (~2–4 s) sin pausar el audio que alimenta `chrome.tabCapture`, la extensión inyecta bajo demanda (`chrome.scripting.executeScript`) un Content Script en la pestaña doblada que gestiona un `<canvas>` superpuesto (`pointer-events: none`) sobre el `<video>` principal:

- **Auto** *(por defecto)*: usa el buffer circular de frames en vídeos VOD compatibles y cambia automáticamente a modo sin buffer si detecta un directo o un reproductor incompatible.
- **Sincronizado**: intenta mantener el buffer visual activo (conservando siempre el fallback automático si hay DRM/CORS o falta el `<video>`).
- **Directo**: desactiva el buffer visual y reproduce el vídeo en tiempo real junto con el audio doblado (~2–4 s de retardo natural).
- **Offset manual (`-2000 ms` a `+2000 ms`)**: ajuste fino en caliente que se suma al retardo base adaptativo estimado a partir de los segmentos recibidos del servidor (tope de seguridad: `5 s`, máx. `720p`, máx. `30 fps`, con cierre explícito de cada `ImageBitmap`).
- **Compatibilidad y DRM**: en directos (YouTube Live, Twitch) o contenido protegido (`mediaKeys` / `SecurityError`), la extensión desactiva automáticamente el `<canvas>` sin bloquear el vídeo ni cortar el doblaje.

## Arquitectura

- `src/background/background.ts`: Service Worker MV3 (gestión de única pestaña activa, `tabCapture`, ciclo de vida del Offscreen Document, inyección bajo demanda de sincronización de vídeo, *badge* y limpieza al cerrar pestaña).
- `src/content/video-sync.content.ts`: Content Script autocontenido (`video-sync.content.js`, IIFE) que detecta el `<video>` principal, gestiona el overlay `<canvas>` y aplica el buffer de retardo con fallback automático.
- `src/sync/`: módulos puros de sincronización (`delay-estimator.ts`, `video-classifier.ts`, `frame-buffer.ts`).
- `src/offscreen/offscreen.ts`: grafo Web Audio API (`GainNode` de audio original, `AudioWorkletNode` de captura PCM16 `16 kHz`, reproducción continua PCM16 `24 kHz`).
- `src/audio/pcm.ts`, `pcm-capture.worklet.ts`, `playback-queue.ts`: remuestreo con fase continua, empaquetado en chunks de 100 ms y planificador temporal anti-deriva.
- `src/ws/dub-client.ts`: cliente WebSocket tipado para `/ws/dub`.
- `src/popup/`: interfaz compacta con estética Teal claro/oscuro automático, controles de modo de sincronización y ajuste de offset.
- `src/shared/`: idiomas, validación de URL local, almacenamiento `chrome.storage.local`, tipos de mensajes y cliente HTTP `/health`.
