# Stood Dub — Extensión Chromium (MV3)

Extensión **Manifest V3** para navegadores basados en Chromium (Chrome, Brave, Edge) que captura el audio de la pestaña activa, lo envía a tu servidor local `stood-dub-server` (`127.0.0.1` / `localhost`) y reproduce el doblaje en tiempo real manteniendo el timbre vocal del locutor.

- **100 % local:** solo se comunica con `http://127.0.0.1/*` o `http://localhost/*`.
- **Permisos mínimos:** `tabCapture`, `offscreen`, `storage`, `activeTab`, `scripting`, `nativeMessaging` (sin `<all_urls>`).
- **Sin frameworks pesados:** TypeScript puro + CSS + Vite + Vitest.

## Requisitos

- Node.js 20+ y `npm`.
- El servidor local de `../server/` en ejecución (`stood-dub-server`).

## Instalación, validación y empaquetado (Chrome Web Store)

```bash
cd extension
npm install
npm run typecheck
npm run test
npm run build
npm run audit:manifest   # Audita Manifest V3, permisos y ausencia de archivos de desarrollo
npm run package          # typecheck + test + build + auditoría + zip de producción
```

El resultado de producción se genera en:
- `extension/dist/` — listo para cargar como extensión descomprimida.
- `extension/release/stood-dub-extension-v1.0.0.zip` — paquete limpio con `manifest.json` en la raíz, listo para subir al **Chrome Web Store Developer Dashboard**.

Para generar de una vez el `.zip` de la extensión, los paquetes Linux (`.tar.gz`) y Windows (`.zip`) del servidor y `SHA256SUMS.txt`:
```bash
./scripts/build-release.sh
```

### Publicación en Chrome Web Store y fijado del ID
1. Sube `extension/release/stood-dub-extension-v1.0.0.zip` como borrador en el panel de desarrolladores de Chrome Web Store.
2. Usa los textos y gráficos preparados en `specs/chrome-web-store-assets/`:
   - `chrome-web-store-listing.md` (ficha ES/EN y notas para revisores).
   - `permission-justifications.md` (propósito único y justificaciones por permiso).
   - `PRIVACY_POLICY.md` / [`docs/privacy-stood-dub.md`](../docs/privacy-stood-dub.md).
   - `icon-128x128.png`, `promo-small-440x280-{es,en}.png` y `screenshots/` (`1280x800`).
3. Copia el ID de 32 caracteres (`a-p`) que Google asigne al borrador y pégalo en `DEFAULT_CWS_EXTENSION_ID` (en `server/src/stood_dub/native_host_register.py`, `server/scripts/install.sh` y `server/scripts/install.ps1`) o en la variable de repositorio de GitHub `STOOD_DUB_CWS_EXTENSION_ID` antes de crear el tag `v1.0.0`.

## Cargar en Chrome, Brave o Edge

1. Abre la página de extensiones:
   - Chrome: `chrome://extensions`
   - Brave: `brave://extensions`
   - Edge: `edge://extensions`
2. Activa **Modo desarrollador**.
3. Pulsa **Cargar descomprimida** y selecciona la carpeta `extension/dist/`.
4. Fija **Stood Dub** en la barra de herramientas para acceder rápido al popup.

## Uso junto con `stood-dub-server` y control automático (Native Messaging)

1. *(Opcional, recomendado)* Registra el Native Messaging Host una sola vez para arrancar y detener el servidor directamente desde el popup (sin abrir terminal):
   - Copia el **ID de la extensión** desde `chrome://extensions` o desde la sección **Servidor local** del popup.
   - En **Linux:** `./server/scripts/register-native-host.sh <EXTENSION_ID>`
   - En **Windows:** `server\scripts\register-native-host.bat <EXTENSION_ID>`
   - También puedes indicarlo durante la instalación con `--extension-id <ID>` / `-ExtensionId <ID>`.
2. Si el helper nativo no está registrado, la extensión sigue funcionando al 100 % arrancando el servidor manualmente:
   ```bash
   cd server
   HF_HUB_OFFLINE=1 uv run stood-dub-server --host 127.0.0.1 --port 8765 --whisper-model base
   ```
3. Con el servidor detenido y el helper registrado:
   - Usa **Iniciar servidor** en el banner del popup, o pulsa directamente **Activar doblaje** (con el ajuste *Iniciar servidor automáticamente al activar doblaje* activado por defecto).
   - Para liberar el 100 % de la RAM al terminar, abre **Servidor local** en el popup y pulsa **Detener servidor** (si hay una sesión activa, la detiene limpiamente primero).
4. Abre un vídeo web estándar (p. ej. YouTube), elige **Idioma origen** e **Idioma destino**, ajusta **Volumen original** (`0 %` silencia el audio original por defecto) y pulsa **Activar doblaje**.
5. Los primeros ~5 s de habla se usan para capturar el timbre vocal del locutor; después comienza el doblaje continuo. Usa **Re-capturar voz** si cambia el locutor o **Desactivar doblaje** para detener y liberar la pestaña.

### Solución de problemas (Native Messaging)
- Si ves **"Control automático no registrado"**: copia el ID en **Servidor local** y ejecuta `register-native-host.sh <ID>` / `register-native-host.bat <ID>`.
- Si ves **"ID no autorizado"**: el ID de la extensión cambió (por ejemplo al recargarla desde otra carpeta). Vuelve a ejecutar `register-native-host` con el ID nuevo.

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
- `src/shared/`: idiomas, validación de URL local, almacenamiento `chrome.storage.local`, tipos de mensajes, cliente HTTP `/health` y cliente Native Messaging (`native-host.ts`).
