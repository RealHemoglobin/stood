# Ficha de Chrome Web Store — Stood Dub (ES / EN)

> Textos listos para copiar y pegar en el **Chrome Web Store Developer Dashboard**.

## Metadatos comunes
- **Nombre:** `Stood Dub`
- **Versión:** `1.0.0`
- **Categoría recomendada:** `Accessibility` (alternativa: `Productivity`)
- **Sitio web:** `https://github.com/RealHemoglobin/stood`
- **URL de soporte:** `https://github.com/RealHemoglobin/stood/issues`
- **URL de Política de Privacidad:** `https://github.com/RealHemoglobin/stood/blob/main/docs/privacy-stood-dub.md`
- **Idiomas:** Español (ES) e Inglés (EN)

---

## Español (ES)

### Resumen corto (máx. 132 caracteres)
> Longitud: **71 caracteres**
```text
Doblaje de vídeo local en tiempo real con clonación de voz en tu CPU.
```

### Descripción detallada
```text
Stood Dub dobla vídeos y directos en tu navegador en tiempo real, clonando la voz del hablante y manteniendo el procesamiento 100 % local en tu propio ordenador.

Sin suscripciones, sin claves de API y sin enviar tu audio a la nube.

CARACTERÍSTICAS PRINCIPALES
• Doblaje en vivo de la pestaña activa: activa o desactiva el doblaje con un clic desde el popup.
• Clonación de voz local: captura una muestra breve (~5 s) de la voz original y sintetiza la traducción manteniendo su timbre.
• Procesamiento 100 % privado en CPU: todo pasa únicamente por tu servidor local (127.0.0.1 / localhost).
• Sincronización de vídeo con buffer inteligente: modos Auto, Sincronizado y Directo, más ajuste manual de offset (-2 s a +2 s).
• Mezcla de audio: regula el volumen original (silenciado por defecto o más bajo para oír ambos audios).
• Control del servidor en 1 clic: arranca o detiene el servidor local desde el propio popup mediante Native Messaging.
• Re-captura de voz en caliente: cambia de interlocutor sin detener la sesión.

REQUISITOS
Esta extensión requiere Stood Dub Server ejecutándose localmente en tu equipo (Windows o Linux). Puedes descargar el instalador ligero en 1 clic desde:
https://github.com/RealHemoglobin/stood/releases/latest

PRIVACIDAD
Stood Dub no recopila telemetría, no usa cookies ni analítica y no transmite audio ni datos personales a servidores externos. Código abierto: https://github.com/RealHemoglobin/stood
```

---

## English (EN)

### Short description (max 132 chars)
> Length: **71 characters**
```text
Local real-time video dubbing with voice cloning via Stood Dub Server.
```

### Detailed description
```text
Stood Dub translates and dubs videos and livestreams in your browser in real time, cloning the speaker's voice while keeping all processing 100% local on your computer.

No subscriptions, no cloud API keys, and no audio ever leaves your machine.

KEY FEATURES
• Live tab dubbing: start or stop dubbing on the active tab with a single click from the popup.
• Local voice cloning: captures a short voice reference (~5 s) and synthesizes the translated audio preserving the speaker's timbre.
• 100% private CPU processing: audio streams strictly to your local server (127.0.0.1 / localhost).
• Smart video sync buffer: Auto, Synced, and Live modes plus a manual offset slider (-2 s to +2 s).
• Audio ducking: adjust the original audio volume (muted by default or lowered underneath the dubbed track).
• One-click server control: start or stop the local server directly from the popup via Native Messaging.
• On-the-fly voice recapture: adapt to a new speaker without restarting the session.

REQUIREMENTS
This extension requires Stood Dub Server running locally on your computer (Windows or Linux). Download the lightweight one-click installer from:
https://github.com/RealHemoglobin/stood/releases/latest

PRIVACY
Stood Dub collects no telemetry, uses no cookies or analytics, and never transmits audio or personal data to external servers. Open source: https://github.com/RealHemoglobin/stood
```

---

## Notas para el revisor de Chrome Web Store (Reviewer Notes)
```text
Stood Dub is a local-first client extension for the open-source Stood Dub Server (https://github.com/RealHemoglobin/stood).
1. All audio processing happens strictly on localhost (http://127.0.0.1:8765 or http://localhost:8765). No remote server, API key, or account is required.
2. Without the local server running, the popup clearly displays "Servidor local no disponible" (Server offline) and a link to download the local server from GitHub Releases.
3. To test full end-to-end dubbing:
   - Install and start Stood Dub Server from https://github.com/RealHemoglobin/stood/releases/latest (Windows: scripts\install.bat; Linux: ./scripts/install.sh).
   - Open any tab playing speech audio/video, open the Stood Dub popup, select source/target languages, and click "Activar doblaje".
   - The extension uses tabCapture + offscreen to stream tab audio to ws://127.0.0.1:8765/ws/dub and plays back the dubbed audio locally.
   - Optionally register the Native Messaging host (com.stood.dub.server) using the extension ID shown in Settings to test starting/stopping the local server from the popup.
```
