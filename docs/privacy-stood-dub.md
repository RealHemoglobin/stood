# Política de Privacidad — Stood Dub / Privacy Policy — Stood Dub

**Última actualización / Last updated:** 27 de diciembre de 2026  
**Extensión:** Stood Dub (`v1.0.0`, Manifest V3)  
**Repositorio público:** <https://github.com/RealHemoglobin/stood>

---

## Español

### 1. Principio fundamental: 100 % local
Stood Dub ha sido diseñado bajo una arquitectura **local-first**. Todo el procesamiento de audio (captura de pestaña, transcripción con `faster-whisper`, traducción con `CTranslate2` y síntesis/clonación de voz con `neutts-mini-1`) se ejecuta exclusivamente en el ordenador del usuario a través del servidor local (`http://127.0.0.1:8765` o `http://localhost:8765`).

### 2. Datos que recopilamos o transmitimos
- **Audio de la pestaña:** se captura únicamente cuando el usuario pulsa *Activar doblaje* en la pestaña activa y se envía exclusivamente al servidor local en `127.0.0.1` / `localhost`. No se guarda en la nube ni se transmite a ningún servidor externo.
- **Preferencias de usuario:** la extensión guarda localmente (mediante `chrome.storage.local`) el idioma de origen y destino, el volumen original, el modo de sincronización, el offset manual, la URL del servidor local y la preferencia de arranque automático. Estos datos nunca salen del navegador.
- **Control del servidor local (`nativeMessaging`):** cuando el usuario registra el helper nativo local, la extensión únicamente intercambia comandos locales de estado, inicio y parada con el proceso local `com.stood.dub.server`.
- **Telemetría, analítica o publicidad:** **ninguna.** Stood Dub no contiene rastreadores, cookies, anuncios, SDK de analítica ni envía informes automáticos a terceros.

### 3. Enlaces externos iniciados por el usuario
El popup incluye un enlace manual (*"Descargar servidor local"*) que abre la página de lanzamientos en GitHub (`https://github.com/RealHemoglobin/stood/releases/latest`) únicamente si el usuario hace clic en él.

### 4. Retención y eliminación de datos
Puedes eliminar todas las preferencias almacenadas en cualquier momento desinstalando la extensión o borrando sus datos desde el navegador. El audio procesado por el servidor local se maneja en memoria para streaming y no se envía fuera del equipo.

### 5. Contacto
Para preguntas sobre privacidad o para auditar el código fuente, abre un issue en <https://github.com/RealHemoglobin/stood/issues>.

---

## English

### 1. Core principle: 100% local
Stood Dub follows a **local-first** architecture. All audio processing (tab capture, transcription with `faster-whisper`, translation with `CTranslate2`, and voice cloning/synthesis with `neutts-mini-1`) runs exclusively on the user's computer via the local server (`http://127.0.0.1:8765` or `http://localhost:8765`).

### 2. Data we collect or transmit
- **Tab audio:** captured only when the user explicitly clicks *Activate dubbing* on the active tab, and streamed solely to the local server at `127.0.0.1` / `localhost`. It is never uploaded to the cloud or sent to third-party servers.
- **User preferences:** stored locally in `chrome.storage.local` (source/target language, original volume, sync mode, manual offset, local server URL, and auto-start preference). These settings never leave the browser.
- **Local server control (`nativeMessaging`):** when the user registers the local native host, the extension exchanges only local status, start, and stop messages with `com.stood.dub.server`.
- **Telemetry, analytics, or ads:** **none.** Stood Dub includes no trackers, cookies, advertising, analytics SDKs, or automated crash reporting.

### 3. User-initiated external links
The popup contains a manual link (*"Descargar servidor local"*) that opens GitHub Releases (`https://github.com/RealHemoglobin/stood/releases/latest`) only when clicked by the user.

### 4. Data retention and deletion
You can delete all stored preferences at any time by uninstalling the extension or clearing extension storage in your browser. Processed audio is streamed locally in memory and never leaves your machine.

### 5. Contact
For privacy questions or to audit the source code, open an issue at <https://github.com/RealHemoglobin/stood/issues>.
