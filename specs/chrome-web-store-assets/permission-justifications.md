# Justificaciones de permisos — Chrome Web Store (`Privacy practices`)

Textos concisos en inglés listos para pegar en el formulario **Privacy practices** del panel de desarrolladores de Chrome Web Store.

## Propósito único (`Single purpose description`)
```text
Dubs audio from the currently active browser tab in real time by streaming it strictly to the user's local Stood Dub Server (127.0.0.1/localhost), optionally synchronizing the video frame with the dubbed audio buffer.
```

## Justificación por permiso

### `tabCapture`
```text
Required to capture audio (and, when video sync mode is enabled, tab video frames) exclusively from the active tab when the user clicks "Activar doblaje" in the popup. Audio is streamed only to the local server at 127.0.0.1/localhost.
```

### `offscreen`
```text
Required in Manifest V3 to run Web Audio API (AudioContext, AudioWorklet/ScriptProcessor, volume control, and playback) and WebSocket streaming to the local server without keeping a visible popup open.
```

### `storage`
```text
Used exclusively via chrome.storage.local to persist user preferences locally (source/target language, original audio volume, video sync mode, manual sync offset, local server URL, and auto-start toggle).
```

### `activeTab`
```text
Grants temporary access to the currently active tab only after the user explicitly invokes the extension from its toolbar icon, allowing Stood Dub to display the tab title and initiate dubbing or video sync on that tab.
```

### `scripting`
```text
Used strictly on demand when the user activates dubbing in sync/auto mode to inject the local video-sync content script (video-sync.content.js) into the active tab so the video frame can be delayed to match the dubbed audio buffer.
```

### `nativeMessaging`
```text
Optional local IPC bridge to the user-installed helper (com.stood.dub.server) so the user can check, start, and stop their local Stood Dub Server directly from the extension popup without opening a terminal.
```

### `host_permissions` (`http://127.0.0.1/*`, `http://localhost/*`)
```text
Restricted exclusively to the loopback interface so the extension can check /health and connect via WebSocket (ws://127.0.0.1:8765/ws/dub or localhost) to the user's local Stood Dub Server. No remote origins are requested.
```

## Código remoto (`Are you using remote code?`)
- **Respuesta:** `No, I am not using remote code.`
- Todo el JavaScript y CSS se incluye dentro del paquete `.zip` generado por `npm run package`.

## Uso de datos (`Data usage`)
- No se recopilan ni venden datos personales.
- No se utilizan datos para publicidad, perfiles ni analítica.
- El único procesamiento de audio se realiza en tiempo real y de forma 100 % local en el equipo del usuario.
