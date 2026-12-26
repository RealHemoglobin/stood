# Requisitos — Fase 18: Arranque y parada del servidor desde la extensión (Native Messaging Host)

## Contexto
Esta especificación corresponde a la **Fase 18** del **Bloque B — Producto 2: Stood Dub (Extensión Chromium + Servidor Local PC)** definida en `specs/roadmap.md`.

Tras completar los instaladores en 1 paso y el servicio ligero en segundo plano (Fase 17), el servidor local (`stood-dub-server`) ya puede instalarse y ejecutarse en Windows y Linux sin ventana de terminal y con descarga automática de modelos en reposo. Sin embargo, si el usuario detiene el servidor para liberar el 100 % de la RAM o decide instalarlo sin servicio automático (`--no-service`), todavía necesita lanzar scripts o comandos manuales (`start.sh`/`stop.sh`, `start.bat`/`stop.bat` o `systemctl --user`) para arrancarlo o pararlo. La Fase 18 añade un **Native Messaging Host** ligero en Python y los controles correspondientes en la extensión Chromium para iniciar, detener y consultar el estado de `stood-dub-server` directamente desde el popup.

## Alcance
- **Native Messaging Host en Python (`server/src/stood_dub/native_host.py` + `native_host_register.py`):**
  - Nombre de host único y estable: `com.stood.dub_host`.
  - Protocolo estándar de Chrome Native Messaging sobre `stdin`/`stdout` binarios (prefijo de longitud uint32 little-endian de 4 bytes + payload JSON UTF-8, con límite de seguridad de tamaño de mensaje).
  - Modo de operación **one-shot** (procesa un mensaje JSON por invocación desde `chrome.runtime.sendNativeMessage`, responde y finaliza sin dejar procesos residentes adicionales).
  - Acciones soportadas:
    - `version`: devuelve versión del host, sistema operativo y modo de gestión detectado (`systemd`, `process`, `windows-task`, `windows-process`).
    - `status`: comprueba si `stood-dub-server` está activo (vía `/health` en el host/puerto configurado y estado del servicio/PID) y devuelve estado estructurado (`running`, `managed_by`, `server_url`, `health`, `pid`).
    - `start`: arranca el servidor si no está corriendo delegando en el mecanismo instalado en Fase 17:
      - **Linux:** usa `systemctl --user start stood-dub.service` si existe la unidad de usuario; en caso contrario, ejecuta `server/scripts/start.sh` (o lanza `stood-dub-server` detached con PID/log en `~/.local/state/stood-dub/`).
      - **Windows:** ejecuta el lanzador oculto / `server/scripts/start.ps1` (sin ventana de consola visible) con el puerto configurado.
      - Espera activamente (polling acotado con timeout configurable, p. ej. `15 s`) a que `GET /health` responda `status: "ok"` antes de responder éxito, o devuelve un error claro con detalle si falla o agota el tiempo.
    - `stop`: detiene el servidor de forma limpia delegando en el mecanismo instalado:
      - **Linux:** `systemctl --user stop stood-dub.service` si la unidad está activa, y/o parada limpia del proceso registrado por PID (`server/scripts/stop.sh` / `SIGTERM`), esperando hasta confirmar que el puerto deja de responder.
      - **Windows:** ejecuta `server/scripts/stop.ps1` (o detención limpia del proceso `stood-dub-server` filtrado por `.venv`/PID sin afectar a otros procesos Python) y confirma la parada.
  - Entrada CLI en `server/pyproject.toml`:
    - `stood-dub-native-host = "stood_dub.native_host:main"` (ejecutado por el navegador a través de un pequeño wrapper `.sh` en Linux / `.bat` en Windows generado al registrar).
    - `stood-dub-register-host = "stood_dub.native_host_register:main"` para registrar, actualizar y desregistrar los manifiestos de Native Messaging en **Chrome, Brave y Edge** (y Chromium en Linux) sin privilegios de administrador.
- **Registro del Native Messaging Host y gestión de `allowed_origins`:**
  - Los manifiestos JSON del Native Messaging Host exigen `allowed_origins` exactos (`chrome-extension://<EXTENSION_ID>/`).
  - `stood-dub-register-host` y los instaladores (`server/scripts/install.sh`, `server/scripts/install.ps1`) aceptan uno o varios IDs mediante `--extension-id <ID>` (repetible o separado por comas) / `-ExtensionId <ID>` y admiten preservar/combinar IDs existentes (p. ej. ID de desarrollo *unpacked* + futuro ID de Chrome Web Store en Fase 19).
  - Si no se pasa `--extension-id` durante la instalación, el instalador no falla: muestra un aviso claro con el comando exacto (`register-native-host.sh <EXTENSION_ID>` / `register-native-host.bat <EXTENSION_ID>`) e indica cómo copiar el ID desde `chrome://extensions` (o la propia sección de ajustes del popup de la extensión).
  - Rutas de registro a nivel de usuario (sin `sudo` ni UAC):
    - **Linux:** manifiesto JSON `com.stood.dub_host.json` en los directorios de usuario de Google Chrome (`~/.config/google-chrome/NativeMessagingHosts/`), Chromium (`~/.config/chromium/NativeMessagingHosts/`), Brave (`~/.config/BraveSoftware/Brave-Browser/NativeMessagingHosts/`) y Microsoft Edge (`~/.config/microsoft-edge/NativeMessagingHosts/`), registrando en los navegadores presentes (o todos con `--all-browsers`, por defecto los detectados + Chrome). Wrapper ejecutable en `~/.local/share/stood-dub/stood-dub-native-host.sh`.
    - **Windows:** manifiesto JSON `com.stood.dub_host.json` y wrapper `.bat` en `%LOCALAPPDATA%\StoodDub\native-host\`, registrados en `HKCU\Software\Google\Chrome\NativeMessagingHosts\com.stood.dub_host`, `HKCU\Software\BraveSoftware\Brave-Browser\NativeMessagingHosts\com.stood.dub_host` y `HKCU\Software\Microsoft\Edge\NativeMessagingHosts\com.stood.dub_host` (Chromium en Windows comparte la clave de Chrome/Edge según distribución).
  - Scripts wrapper cómodos en `server/scripts/`:
    - `server/scripts/register-native-host.sh` (Linux) y `server/scripts/register-native-host.ps1` + `server/scripts/register-native-host.bat` (Windows).
  - Integración en `server/scripts/uninstall.sh` y `server/scripts/uninstall.ps1` para limpiar también los manifiestos, wrappers y claves `HKCU` de Native Messaging al desinstalar.
- **Permiso, cliente tipado y UI en la extensión Chromium (`extension/`):**
  - Añadir el permiso mínimo `"nativeMessaging"` en `extension/public/manifest.json`.
  - Nuevo módulo tipado `extension/src/shared/native-host.ts` (invocado desde `background.ts`) con wrappers sobre `chrome.runtime.sendNativeMessage("com.stood.dub_host", ...)`, timeouts, normalización de errores (`not_installed`, `forbidden_origin`, `timeout`, `host_error`) y tipado estricto de peticiones/respuestas.
  - Nuevos mensajes entre popup y background en `extension/src/shared/messages.ts` (`NATIVE_HOST_STATUS`, `START_LOCAL_SERVER`, `STOP_LOCAL_SERVER`) y nuevo ajuste persistido `autoStartServer: boolean` (por defecto `true`) en `extension/src/shared/config.ts`.
  - Controles en el popup (`extension/popup.html`, `extension/src/popup/popup.ts`, `extension/src/popup/popup.css`):
    - Botón **Iniciar servidor** visible cuando el servidor está parado y el host nativo está disponible (con estado de carga "Iniciando servidor...").
    - Botón **Detener servidor** visible cuando el servidor está conectado y el host nativo está disponible (si hay una sesión de doblaje activa, primero detiene la sesión limpiamente antes de parar el servidor).
    - **Arranque automático al pulsar "Activar doblaje":** si `autoStartServer` está activado (`true` por defecto), el servidor está parado y el host nativo está disponible, pulsar *Activar doblaje* arranca primero el servidor vía Native Messaging, espera a que `/health` esté listo y continúa automáticamente con la captura y el doblaje sin requerir un segundo clic.
    - Toggle en la sección **Ajustes** del popup para activar/desactivar el arranque automático del servidor (`autoStartServer`), más visualización del **ID de la extensión** (`chrome.runtime.id`) con botón de copiar y comando listo para pegar si el Native Messaging Host aún no está registrado.
    - **Degradación elegante:** si el Native Messaging Host no está instalado o el ID no coincide en `allowed_origins`, la extensión no se rompe ni bloquea el uso manual del servidor; mantiene el banner offline existente enriquecido con una pista clara de registro y sigue funcionando al 100 % cuando el usuario arranca el servidor manualmente.
- **Documentación actualizada:**
  - Actualizar `server/README.md` y `extension/README.md` documentando el registro del Native Messaging Host (`--extension-id` / `register-native-host`), los navegadores soportados (Chrome, Brave, Edge) y la solución de problemas frecuentes (error de `allowed_origins` / host no encontrado).

## Fuera de alcance
- Empaquetado `.zip` de producción, política de privacidad, capturas promocionales y publicación en Chrome Web Store (corresponde a la **Fase 19**).
- Fijar una clave pública RSA `"key"` en `manifest.json` para forzar ID estático en desarrollo.
- Conexiones persistentes `connectNative` o procesos daemon adicionales fuera del propio `stood-dub-server`.
- Soporte de macOS o navegadores no Chromium (Firefox).
- Control remoto de servidores en máquinas externas (el Native Messaging Host solo gestiona el servidor local en `127.0.0.1` / `localhost`).

## Decisiones
1. **Gestión del ID de la extensión (`allowed_origins`):** Se soporta `--extension-id` (múltiples IDs permitidos para coexistencia entre desarrollo unpacked y futuro ID de Chrome Web Store) tanto en los instaladores (`install.sh` / `install.ps1`) como mediante un script dedicado (`register-native-host.sh` / `register-native-host.bat`), mostrando aviso claro si no se proporciona en lugar de fallar la instalación. Además, el popup muestra el ID actual de la extensión con copia en un clic para facilitar el registro.
2. **Controles en el popup y autoarranque:** El popup ofrece botones explícitos **Iniciar servidor** y **Detener servidor**, y habilita por defecto el **arranque automático al pulsar "Activar doblaje"** cuando el servidor está detenido (configurable mediante toggle `autoStartServer` en Ajustes).
3. **Estrategia de control del servidor desde el Native Host:** Delega en el mecanismo ya instalado en Fase 17 (`systemctl --user` en Linux con fallback a `start.sh`/proceso+PID; `start.ps1`/`stop.ps1` y lanzador oculto en Windows), validando la disponibilidad real mediante polling a `GET /health` antes de confirmar `start` y verificando la caída del servicio/proceso en `stop`.
4. **Protocolo y degradación elegante:** Comunicación **one-shot** mediante `chrome.runtime.sendNativeMessage` desde `background.ts` con acciones `status`, `start`, `stop` y `version` bajo el identificador `com.stood.dub_host`. Si el host no está registrado o el origen no está autorizado, la extensión degrada de forma limpia mostrando instrucciones y preservando el funcionamiento manual con el servidor local.
5. **Estrategia de validación:** Tests automatizados (`pytest` para protocolo binario Native Messaging, registro/desregistro de manifiestos Linux/Windows y `start`/`stop`/`status` con mocks; `vitest`, `typecheck` y `npm run build` para la extensión) + prueba manual real en navegador Chromium en Linux + revisión estática y checklist manual para Windows.

## Restricciones
- **Privacidad y seguridad (Local-First — `specs/constitution.md`):** El Native Messaging Host solo acepta peticiones de los orígenes declarados explícitamente en `allowed_origins`, solo opera sobre `127.0.0.1` / `localhost`, valida estrictamente las acciones permitidas (`version`, `status`, `start`, `stop`) sin ejecutar comandos arbitrarios pasados desde el navegador, y nunca envía datos al exterior.
- **Sin privilegios de administrador:** El registro y desregistro de Native Messaging Hosts en Linux (`~/.config/...`) y Windows (`HKCU\Software\...` + `%LOCALAPPDATA%`) debe ejecutarse íntegramente con permisos de usuario estándar.
- **Gobernanza del stack (`specs/tech-stack.md`):** No se añaden dependencias externas nuevas en `server/pyproject.toml` ni en `extension/package.json` (solo biblioteca estándar de Python `struct`, `json`, `subprocess`, `urllib.request`, `winreg` en Windows, y la API nativa `chrome.runtime.sendNativeMessage` en MV3).
- **Retrocompatibilidad:** La extensión debe seguir funcionando sin errores cuando el servidor se gestiona manualmente sin Native Messaging Host instalado.

## Entregables
- En `server/`:
  - `server/src/stood_dub/native_host.py`: protocolo binario 4-byte length + JSON, validación de acciones (`version`, `status`, `start`, `stop`), delegación en Linux (`systemd --user` / `start.sh` / `stop.sh`) y Windows (`start.ps1` / `stop.ps1`) y verificación de `/health`.
  - `server/src/stood_dub/native_host_register.py`: generación de wrappers y registro/desregistro de `com.stood.dub_host` para Chrome, Brave, Edge (y Chromium en Linux) en Linux y Windows (`HKCU`), con soporte de múltiples `extension_id` y detección de formato válido (32 letras `a-p`).
  - Actualización de `server/pyproject.toml` con `stood-dub-native-host` y `stood-dub-register-host`.
  - Scripts en `server/scripts/`:
    - Nuevos: `register-native-host.sh`, `register-native-host.ps1`, `register-native-host.bat`.
    - Actualizados: `install.sh`, `install.ps1` (soporte `--extension-id` / `-ExtensionId` y aviso claro si se omite), `uninstall.sh`, `uninstall.ps1` (limpieza del host registrado).
  - Tests en `server/tests/test_native_host.py` y `server/tests/test_native_host_register.py`.
- En `extension/`:
  - `extension/public/manifest.json`: permiso `"nativeMessaging"`.
  - `extension/src/shared/native-host.ts`: cliente tipado de Native Messaging y clasificación de errores.
  - Actualizaciones en `extension/src/shared/config.ts`, `extension/src/shared/messages.ts`, `extension/src/background/background.ts`, `extension/popup.html`, `extension/src/popup/popup.ts` y `extension/src/popup/popup.css`.
  - Tests en `extension/tests/native-host.test.ts` y ampliación de tests de configuración/estado existentes.
- Documentación actualizada: `server/README.md` y `extension/README.md`.
- Evidencia de validación automatizada y manual registrada en `specs/2026-12-27-native-messaging-control-servidor/validation.md`.

## Supuestos abiertos
- La prueba de registro en el registro de Windows (`HKCU\Software\...\NativeMessagingHosts`) y arranque/parada real desde Chrome/Brave/Edge en Windows se validará manualmente en una máquina o VM Windows siguiendo el checklist de `validation.md`, ya que el entorno actual de desarrollo es Linux (cubriendo la lógica de Windows con tests unitarios mockeando `winreg` y revisión estática de los `.ps1`/`.bat`).
