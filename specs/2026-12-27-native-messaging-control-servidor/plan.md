# Plan de Implementación — Fase 18: Arranque y parada del servidor desde la extensión (Native Messaging Host)

## Resumen técnico
La Fase 18 conecta el popup de la extensión Chromium con el ciclo de vida del servidor local (`stood-dub-server`) mediante un **Native Messaging Host** one-shot en Python sin dependencias externas nuevas ni privilegios de administrador:
1. **Protocolo y control de ciclo de vida en `server/`:** implementar `stood_dub.native_host` (framing binario uint32 LE + JSON con acciones `version`, `status`, `start`, `stop` delegando en `systemd --user` / scripts de Fase 17 y comprobando `/health`) y `stood_dub.native_host_register` (registro/desregistro en Chrome, Brave, Edge y Chromium para Linux y Windows `HKCU`).
2. **Integración con instaladores y scripts (`server/scripts/`):** añadir `register-native-host.{sh,ps1,bat}`, integrar `--extension-id` / `-ExtensionId` en `install.sh` / `install.ps1` y limpiar el registro en `uninstall.sh` / `uninstall.ps1`.
3. **Cliente Native Messaging y UX en `extension/`:** añadir permiso `"nativeMessaging"`, cliente tipado en `background.ts`, ajuste `autoStartServer` (activado por defecto), botones **Iniciar servidor** / **Detener servidor**, autoarranque transparente al pulsar **Activar doblaje** y degradación elegante con ID copiable cuando el host no está registrado.
4. **Tests, documentación y validación:** cubrir ambos lados con `pytest`, `vitest`, `typecheck`, build MV3, prueba manual real en navegador Chromium en Linux y checklist manual para Windows.

---

## Tareas ordenadas

### 1. Implementar el Native Messaging Host (`server/src/stood_dub/native_host.py`)
- Implementar lectura/escritura del protocolo Native Messaging sobre streams binarios (`sys.stdin.buffer` / `sys.stdout.buffer` o streams inyectables para testing):
  - Prefijo de 4 bytes `struct.pack("<I", len(payload))` + JSON UTF-8.
  - Límite máximo de tamaño de entrada (p. ej. `64 KiB`) y validación estricta de JSON objeto.
  - Cualquier log de diagnóstico va exclusivamente a `sys.stderr` (nunca a `stdout`, que está reservado al protocolo binario).
- Implementar el despachador de acciones permitidas (`ALLOWED_ACTIONS = {"version", "status", "start", "stop"}`):
  - Validar `server_url` opcional restringiéndola estrictamente a `http://127.0.0.1:<puerto>` o `http://localhost:<puerto>` (por defecto `http://127.0.0.1:8765`), rechazando cualquier otro host o esquema.
  - `version`: devuelve `ok: true`, `host_name: "com.stood.dub_host"`, `version`, `platform`, `managed_by`.
  - `status`: consulta `GET <server_url>/health` con timeout corto (~1,5 s) usando `urllib.request` sin proxies de entorno (`ProxyHandler({})`), e informa si el servicio/proceso está activo (`running`, `managed_by`, `server_url`, `health`).
  - `start`:
    - Si `/health` ya responde `status: "ok"`, devuelve `ok: true`, `running: true`, `already_running: true`.
    - En **Linux**: comprueba si existe `~/.config/systemd/user/stood-dub.service` y si `systemctl --user` está operativo; si es así ejecuta `systemctl --user start stood-dub.service`; en caso contrario ejecuta `server/scripts/start.sh --port <puerto>` (o lanza `stood-dub-server` detached con PID/log en `~/.local/state/stood-dub/`).
    - En **Windows**: ejecuta `powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File server\scripts\start.ps1 -Port <puerto>` con `CREATE_NO_WINDOW`.
    - Hace polling a `GET <server_url>/health` hasta `timeout_s` (por defecto `15 s`) y devuelve `ok: true`, `running: true`, `health` o `ok: false`, `error_code: "start_timeout" | "start_failed"`, `error`.
  - `stop`:
    - En **Linux**: si `stood-dub.service` está activo ejecuta `systemctl --user stop stood-dub.service`; en caso contrario (o si sigue respondiendo en el puerto) invoca `server/scripts/stop.sh` / detiene el proceso por PID de forma limpia.
    - En **Windows**: ejecuta `powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File server\scripts\stop.ps1` con `CREATE_NO_WINDOW`.
    - Verifica mediante polling corto (hasta `8 s`) que `GET <server_url>/health` deja de responder y devuelve `ok: true`, `running: false`.
- Registrar `stood-dub-native-host = "stood_dub.native_host:main"` en `server/pyproject.toml`.

### 2. Implementar la utilidad de registro y desregistro (`server/src/stood_dub/native_host_register.py`)
- Crear `server/src/stood_dub/native_host_register.py` y registrar `stood-dub-register-host = "stood_dub.native_host_register:main"` en `server/pyproject.toml`.
- Validar formato de IDs de extensión Chromium (`^[a-p]{32}$`, normalizado a minúsculas) permitiendo pasar múltiples `--extension-id` y fusionar/preservar IDs ya presentes si se usa `--merge` (activado por defecto al actualizar).
- Generar el script wrapper que el navegador invoca directamente:
  - **Linux:** `~/.local/share/stood-dub/stood-dub-native-host.sh` (ejecutable `0755`, invocando `exec "<server>/.venv/bin/python" -m stood_dub.native_host "$@"`).
  - **Windows:** `%LOCALAPPDATA%\StoodDub\native-host\stood-dub-native-host.bat` (`@echo off` + `"<server>\.venv\Scripts\python.exe" -m stood_dub.native_host %*`).
- Generar y escribir el manifiesto `com.stood.dub_host.json` con `name`, `description`, `path`, `type: "stdio"`, `allowed_origins: ["chrome-extension://<id>/", ...]`:
  - **Linux:** escribe el manifiesto en los directorios de usuario (`NativeMessagingHosts/`) de Chrome, Chromium, Brave y Edge (por defecto en los navegadores cuyo directorio de configuración exista + Chrome, o todos si `--all-browsers`).
  - **Windows:** escribe `com.stood.dub_host.json` en `%LOCALAPPDATA%\StoodDub\native-host\` y registra su ruta absoluta como valor `(Default)` en `HKCU\Software\Google\Chrome\NativeMessagingHosts\com.stood.dub_host`, `HKCU\Software\BraveSoftware\Brave-Browser\NativeMessagingHosts\com.stood.dub_host` y `HKCU\Software\Microsoft\Edge\NativeMessagingHosts\com.stood.dub_host` mediante `winreg`.
- Soportar subcomandos o flags claros: `register` (por defecto), `--unregister` (elimina manifiestos, wrapper y claves `HKCU`), `--status` / `--json` (muestra dónde está registrado y qué `allowed_origins` tiene).

### 3. Integrar scripts de registro e instaladores en `server/scripts/`
- Crear wrappers en `server/scripts/`:
  - `server/scripts/register-native-host.sh` (`chmod +x`): invoca `server/.venv/bin/stood-dub-register-host` aceptando uno o varios IDs de extensión (como argumentos posicionales o `--extension-id`) y `--unregister` / `--status`.
  - `server/scripts/register-native-host.ps1` y `server/scripts/register-native-host.bat`: equivalente Windows con `-ExtensionId`, `-Unregister`, `-Status` e invocación `-NoProfile -ExecutionPolicy Bypass`.
- Actualizar `server/scripts/install.sh` y `server/scripts/install.ps1`:
  - Añadir soporte de `--extension-id <ID>` (repetible) / `-ExtensionId <ID[]>`.
  - Si se proporciona al menos un ID, ejecutar automáticamente el registro del Native Messaging Host al final de la instalación.
  - Si no se proporciona ningún ID, mostrar un aviso claro y no bloqueante indicando cómo registrar el host en cuanto el usuario cargue la extensión (con el comando exacto `register-native-host.sh <ID>` o `register-native-host.bat <ID>`).
- Actualizar `server/scripts/uninstall.sh` y `server/scripts/uninstall.ps1`:
  - Invocar `stood-dub-register-host --unregister` (si existe `.venv`) y limpiar cualquier manifiesto/wrapper residual de `com.stood.dub_host` aunque `.venv` ya no esté disponible.

### 4. Añadir permiso `"nativeMessaging"` y cliente tipado en `extension/`
- En `extension/public/manifest.json`: añadir `"nativeMessaging"` al array `permissions`.
- Crear `extension/src/shared/native-host.ts`:
  - Constante `NATIVE_HOST_NAME = "com.stood.dub_host"`.
  - Tipos estrictos `NativeHostAction`, `NativeHostRequest`, `NativeHostResponse`, `NativeHostAvailability` (`"available" | "not_installed" | "forbidden_origin" | "error"`).
  - Función `sendNativeHostCommand(request, timeoutMs?)` que envuelve `chrome.runtime.sendNativeMessage` con timeout y clasifica los mensajes de error típicos de Chromium (`Specified native messaging host not found`, `Access to the specified native messaging host is forbidden`, `Native host has exited`).
  - Helpers `queryNativeHostStatus(serverUrl)`, `startLocalServerViaNativeHost(serverUrl)` y `stopLocalServerViaNativeHost(serverUrl)`.
- En `extension/src/shared/config.ts`:
  - Añadir `autoStartServer: boolean` a `ExtensionSettings` (por defecto `true`), validado en `loadSettings` / `saveSettings`.
- En `extension/src/shared/messages.ts`:
  - Añadir tipos de estado de control del servidor (`ServerControlState`: disponibilidad del host nativo, transición `idle | starting | stopping`, último error) y mensajes `GET_NATIVE_HOST_STATUS`, `START_LOCAL_SERVER`, `STOP_LOCAL_SERVER`.

### 5. Integrar arranque/parada y autoarranque en `extension/src/background/background.ts`
- Añadir handlers en `background.ts` para:
  - `GET_NATIVE_HOST_STATUS`: consulta `queryNativeHostStatus(settings.serverUrl)` y devuelve disponibilidad del host nativo y estado del servidor.
  - `START_LOCAL_SERVER`: evita arranques concurrentes (lock en memoria), invoca `startLocalServerViaNativeHost(settings.serverUrl)` y actualiza/emite estado al popup.
  - `STOP_LOCAL_SERVER`: si hay una sesión de doblaje activa, ejecuta primero `stopDubbing()` de forma limpia para liberar la captura y el WebSocket, y luego invoca `stopLocalServerViaNativeHost(settings.serverUrl)` para detener el servidor.
- Integrar **autoarranque** en `START_DUBBING`:
  - Cuando `checkServerHealth(settings.serverUrl)` indica que el servidor está offline:
    - Si `settings.autoStartServer` es `true`, intentar arrancar el servidor vía `startLocalServerViaNativeHost(settings.serverUrl)` (mostrando fase `starting` y mensaje claro en `sessionState.note`: "Iniciando servidor local...").
    - Si arranca con éxito, revalidar `/health` y continuar automáticamente el flujo normal de captura y doblaje.
    - Si el host no está instalado o falla el arranque, devolver un error claro y accionable sin dejar la sesión en estado inconsistente.

### 6. Actualizar el popup (`extension/popup.html`, `popup.ts`, `popup.css`)
- En la zona de estado del servidor / banner offline:
  - Cuando el servidor está **detenido** y el host nativo está disponible: mostrar botón prominente **Iniciar servidor** (deshabilitado con spinner/texto "Iniciando..." mientras arranca) y mantener habilitado **Activar doblaje** si `autoStartServer` está activado (indicando que arrancará el servidor automáticamente).
  - Cuando el servidor está **conectado** y el host nativo está disponible: mostrar acción discreta pero clara **Detener servidor** (confirmando visualmente "Deteniendo..." y actualizando el estado a offline al terminar).
  - Cuando el host nativo **no está registrado** o el ID no coincide (`not_installed` / `forbidden_origin`): degradar con elegancia manteniendo el banner offline manual + aviso breve de que el control automático no está configurado y acceso rápido al bloque de registro en Ajustes.
- En la sección **Ajustes** (`<details>`):
  - Toggle checkbox **"Iniciar servidor automáticamente al activar doblaje"** ligado a `autoStartServer`.
  - Mostrar el **ID de esta extensión** (`chrome.runtime.id`) con botón **Copiar ID** y comando listo de ejemplo (`register-native-host.sh <ID>` / `register-native-host.bat <ID>`) para eliminar fricción en desarrollo local.

### 7. Escribir tests automatizados en `server/tests/` y `extension/tests/`
- En `server/tests/test_native_host.py`:
  - Framing binario (lectura/escritura de mensajes válidos, EOF limpio, JSON inválido, payload por encima del límite).
  - Validación de acciones y rechazo de `server_url` no local (p. ej. `http://example.com`).
  - Flujos `version`, `status`, `start` (ya corriendo, arranque vía `systemctl --user`, fallback `start.sh`, timeout de `/health`, arranque Windows mockeado) y `stop` (parada limpia y verificación de caída).
- En `server/tests/test_native_host_register.py`:
  - Validación de IDs de extensión (`^[a-p]{32}$`), soporte de múltiples IDs y `--merge`.
  - Registro, consulta `--status` y `--unregister` en Linux usando `tmp_path` (Chrome, Chromium, Brave, Edge + wrapper ejecutable).
  - Registro y desregistro en Windows mockeando `winreg` y verificando creación de `.bat`, `.json` y claves `HKCU`.
- En `extension/tests/native-host.test.ts` (y actualización de `config.test.ts` si existe):
  - Clasificación de respuestas y errores de `chrome.runtime.sendNativeMessage` (`available`, `not_installed`, `forbidden_origin`, `timeout`, `host_error`).
  - Persistencia y valor por defecto `true` de `autoStartServer`.
  - Flujo de control de servidor y degradación elegante cuando el host no está disponible.

### 8. Actualizar documentación y ejecutar validación completa
- Actualizar `server/README.md` y `extension/README.md` con:
  - Cómo registrar el Native Messaging Host (durante `install.sh`/`install.ps1` con `--extension-id` o después con `register-native-host`).
  - Cómo obtener el ID de la extensión desde el popup o `chrome://extensions`.
  - Uso de los botones **Iniciar servidor** / **Detener servidor** y el ajuste de arranque automático.
  - Solución de problemas frecuentes (host no encontrado, `forbidden_origin`, actualización tras recargar extensión en otra ruta).
- Ejecutar todas las validaciones automatizadas (`pytest`, `bash -n`, `npm run typecheck`, `npm run test`, `npm run build`), realizar la prueba manual real en navegador Chromium en Linux y registrar las evidencias en `specs/2026-12-27-native-messaging-control-servidor/validation.md`.
