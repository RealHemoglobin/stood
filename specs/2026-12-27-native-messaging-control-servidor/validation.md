# Validación — Fase 18: Arranque y parada del servidor desde la extensión (Native Messaging Host)

## Criterios de finalización
- `stood-dub-native-host` implementa el protocolo binario estándar de Chrome Native Messaging (4 bytes uint32 LE + JSON UTF-8) en modo one-shot, soportando `version`, `status`, `start` y `stop`, restringido exclusivamente a URLs locales (`127.0.0.1` / `localhost`) y delegando en el mecanismo instalado en Fase 17 (`systemd --user` / scripts en Linux; lanzador oculto / scripts en Windows).
- `stood-dub-register-host` y los scripts `server/scripts/register-native-host.{sh,ps1,bat}` registran y desregistran `com.stood.dub_host` sin privilegios de administrador para Chrome, Brave y Edge (y Chromium en Linux), aceptando uno o varios `--extension-id` y limpiando todo rastro al ejecutar `uninstall.sh` / `uninstall.ps1`.
- `server/scripts/install.sh` e `install.ps1` soportan `--extension-id` / `-ExtensionId` y muestran un aviso claro y no bloqueante cuando se omite.
- `extension/public/manifest.json` declara el permiso mínimo `"nativeMessaging"` sin advertencias de Manifest V3.
- El popup permite **Iniciar servidor** y **Detener servidor** manualmente, arranca el servidor automáticamente al pulsar **Activar doblaje** cuando está parado (configurable con `autoStartServer`, activado por defecto), y degrada con elegancia mostrando instrucciones e ID copiable cuando el Native Messaging Host no está registrado.
- Todas las validaciones automatizadas en `server/` y `extension/` pasan al 100 % sin regresiones y la prueba manual en navegador Chromium en Linux queda verificada.

## Validaciones automatizadas requeridas

1. **Suite completa de tests en `server/` (`pytest`):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de tests en verde (los 47 tests previos + los nuevos tests `test_native_host.py` y `test_native_host_register.py`).

2. **Validación sintáctica y de permisos de todos los scripts Linux:**
   ```bash
   bash -n server/scripts/*.sh && ls -l server/scripts/*.sh
   ```
   - Resultado esperado: código de salida `0` en `bash -n` para `install.sh`, `start.sh`, `stop.sh`, `uninstall.sh` y `register-native-host.sh`, todos con permiso `+x`.

3. **Comprobación CLI de registro en modo diagnóstico:**
   ```bash
   cd server && uv run stood-dub-register-host --status --json
   ```
   - Resultado esperado: código de salida `0` y salida JSON válida describiendo el estado de registro por navegador.

4. **Revisión estática de scripts Windows (`.ps1` y `.bat`):**
   - Verificar en `register-native-host.ps1`, `register-native-host.bat`, `install.ps1` y `uninstall.ps1`:
     - Entrecomillado seguro de rutas con espacios.
     - Invocación `-NoProfile -ExecutionPolicy Bypass` en los `.bat`.
     - Uso exclusivo de `HKCU` y `%LOCALAPPDATA%` (sin privilegios de administrador).
     - Limpieza completa en `uninstall.ps1`.

5. **Validación completa de la extensión Chromium (`typecheck`, tests y build MV3):**
   ```bash
   cd extension && npm run typecheck && npm run test && npm run build
   ```
   - Resultado esperado: código de salida `0`, 0 errores TypeScript, 100 % de tests Vitest en verde y `extension/dist/manifest.json` conteniendo `"nativeMessaging"`.

6. **Verificación de higiene del repositorio:**
   ```bash
   git status --short
   ```
   - Resultado esperado: sin artefactos temporales, logs ni credenciales en el árbol de trabajo.

## Validaciones manuales requeridas

1. **Prueba manual real en navegador Chromium en Linux (Chrome / Brave / Edge):**
   - Cargar `extension/dist` en `chrome://extensions` (Modo desarrollador) y copiar el ID de la extensión (desde `chrome://extensions` o desde Ajustes del popup).
   - Registrar el host ejecutando:
     ```bash
     ./server/scripts/register-native-host.sh <EXTENSION_ID>
     ```
   - Detener el servidor (`./server/scripts/stop.sh`) y verificar que `curl -s http://127.0.0.1:8765/health` falla.
   - **Caso A — Arranque manual desde popup:** abrir el popup, verificar que muestra el servidor detenido y el botón **Iniciar servidor**; pulsarlo y comprobar que arranca el servidor sin abrir terminal y el estado pasa a conectado.
   - **Caso B — Parada manual desde popup:** pulsar **Detener servidor**, comprobar que el estado pasa a detenido y confirmar en terminal que el proceso `stood-dub-server` terminó y liberó la RAM.
   - **Caso C — Arranque automático al activar doblaje:** con el servidor detenido y `autoStartServer` activado, abrir una pestaña con vídeo (p. ej. YouTube), pulsar **Activar doblaje** y comprobar que arranca el servidor automáticamente y comienza el doblaje sin un segundo clic.
   - **Caso D — Parada con sesión activa:** con el doblaje en marcha, pulsar **Detener servidor** y verificar que primero detiene la captura/sesión limpiamente y luego apaga el servidor sin errores de consola en el service worker.
   - **Caso E — Degradación elegante sin host:** desregistrar con `./server/scripts/register-native-host.sh --unregister`, abrir el popup con el servidor parado y verificar que muestra el banner offline con instrucciones e ID copiable sin errores no capturados; volver a arrancar el servidor manualmente y comprobar que el doblaje sigue funcionando con normalidad.

2. **Checklist de validación manual en Windows (máquina o VM Windows 10/11):**
   - Ejecutar `server\scripts\install.bat` (o `server\scripts\register-native-host.bat <EXTENSION_ID>`).
   - Verificar que se crean `%LOCALAPPDATA%\StoodDub\native-host\com.stood.dub_host.json`, `stood-dub-native-host.bat` y las claves `HKCU\Software\...\NativeMessagingHosts\com.stood.dub_host` para Chrome/Brave/Edge.
   - Con el servidor detenido, abrir el popup en Chrome/Brave/Edge, probar **Iniciar servidor** (sin ventana de consola visible), **Activar doblaje** con autoarranque y **Detener servidor** verificando en el Administrador de tareas que el proceso finaliza limpiamente.
   - Ejecutar `server\scripts\uninstall.bat` y comprobar que se eliminan las claves `HKCU` y la carpeta `%LOCALAPPDATA%\StoodDub\native-host`.

3. **Revisión de documentación:**
   - Verificar que `server/README.md` y `extension/README.md` documentan con precisión los comandos de registro, navegadores compatibles y solución de problemas.

## Checklist de preparación para merge
- [x] Rama `feature/native-messaging-control-servidor` limpia de artefactos temporales (`git status`).
- [x] `cd server && uv run pytest -v` pasa al 100 % (62/62 passed).
- [x] `bash -n server/scripts/*.sh` finaliza con código `0` y todos los `.sh` tienen permiso `+x`.
- [x] `cd server && uv run stood-dub-register-host --status --json` finaliza con código `0`.
- [x] Scripts Windows (`register-native-host.ps1/.bat`, `install.ps1`, `uninstall.ps1`) revisados estáticamente.
- [x] `cd extension && npm run typecheck && npm run test && npm run build` pasa al 100 % sin advertencias (46/46 passed).
- [x] Prueba manual real en navegador Chromium en Linux completada (casos A–E — validada por el usuario).
- [ ] Prueba manual en Windows (pendiente para más adelante).
- [x] `server/README.md` y `extension/README.md` actualizados y verificados.
- [x] Cumplimiento verificado de `specs/constitution.md` (100 % local, solo `127.0.0.1`/`localhost`, sin privilegios de administrador) y `specs/tech-stack.md` (sin dependencias externas no aprobadas).

## Evidencia de implementación
- `cd server && uv run pytest -v`: **62 passed in 1.07s** (incluyendo 12 tests en `tests/test_native_host.py` y 3 tests en `tests/test_native_host_register.py`).
- `cd server && uv run stood-dub-register-host --status --json`: código `0`, salida JSON válida para Chrome, Chromium, Brave y Edge en Linux.
- `bash -n server/scripts/*.sh && ls -l server/scripts/*.sh`: código `0` en `install.sh`, `register-native-host.sh`, `start.sh`, `stop.sh` y `uninstall.sh` (todos con permiso ejecutable).
- `cd extension && npm run typecheck && npm run test && npm run build`: código `0`, 0 errores TypeScript, **8 test files / 46 passed**, `extension/dist/manifest.json` contiene `"nativeMessaging"`.
- Prueba manual en navegador Chromium en Linux validada correctamente por el usuario.
- Prueba manual en Windows (registro `HKCU` + arranque/parada sin consola) pospuesta para más adelante.
