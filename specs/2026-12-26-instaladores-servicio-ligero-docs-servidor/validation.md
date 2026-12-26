# Validación — Fase 17: Instaladores Windows/Linux, servicio ligero y documentación GitHub (Servidor Local)

## Criterios de finalización
- `stood-dub-server` arranca en modo ligero (carga bajo demanda, sin modelos pesados cargados salvo `--preload`) y libera automáticamente VAD, Whisper, traductores y NeuTTS tras `idle_unload_seconds` (por defecto `300 s`) sin sesiones activas, reduciendo el consumo de RAM en reposo y recargando los modelos sin reiniciar cuando llega una nueva sesión.
- `GET /health`, `PATCH /config` y `POST /models/unload` exponen y controlan el estado de reposo manteniendo 100 % de retrocompatibilidad con la extensión Chromium (`extension/`).
- La utilidad `stood-dub-models` comprueba el entorno y descarga de forma controlada `neutts-mini-1`, Whisper (`small` por defecto) y el par de traducción inicial opcional (`en->es`), dando instrucciones claras ante errores de licencia/autenticación en Hugging Face.
- Existen scripts de instalación, arranque, parada y desinstalación en 1 paso en `server/scripts/` para **Linux** (`.sh` con soporte `systemd --user` sin consola y flag `--no-service`) y **Windows** (`.ps1`/`.bat` con Tarea Programada de usuario / Startup oculto sin consola y flag `-NoService`).
- `README.md`, `README.en.md` y `server/README.md` documentan de forma clara y autocontenida los requisitos de CPU/RAM, instalación paso a paso en Windows y Linux, gestión del servicio, conexión con la extensión y solución de problemas frecuentes.
- Todas las validaciones automatizadas en `server/` y `extension/` pasan al 100 % sin regresiones.

## Validaciones automatizadas requeridas

1. **Suite completa de tests en `server/` (`pytest`):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de tests en verde (los 36 tests existentes de Fases 13–14 + los nuevos tests `test_idle_unload.py` y `test_models_cli.py`).

2. **Comprobación de la CLI `stood-dub-models` en modo diagnóstico (`--check-only`):**
   ```bash
   cd server && uv run stood-dub-models --check-only --json
   ```
   - Resultado esperado: código de salida `0` y salida JSON válida con información de entorno, espacio en disco y estado de modelos cacheados.

3. **Validación sintáctica y de permisos de los scripts Linux:**
   ```bash
   bash -n server/scripts/install.sh server/scripts/start.sh server/scripts/stop.sh server/scripts/uninstall.sh && ls -l server/scripts/
   ```
   - Resultado esperado: código de salida `0` en `bash -n` para los cuatro scripts y permisos ejecutables (`+x`) presentes.

4. **Revisión estática de scripts Windows (`.ps1` y `.bat`):**
   - Verificar que `install.ps1`, `install.bat`, `start.ps1`, `start.bat`, `stop.ps1`, `stop.bat`, `uninstall.ps1`, `uninstall.bat`:
     - Entrecomillan todas las rutas con posibles espacios.
     - Invocan PowerShell con `-NoProfile -ExecutionPolicy Bypass` desde los `.bat`.
     - No requieren permisos de administrador (`sudo`/UAC) y usan rutas de usuario (`%LOCALAPPDATA%`, `%APPDATA%`).
     - No matan procesos Python ajenos en `stop.ps1`.

5. **Verificación de regresión de la extensión Chromium (contrato con el servidor):**
   ```bash
   cd extension && npm run typecheck && npm run test
   ```
   - Resultado esperado: código de salida `0` y 100 % de tests en verde (`39 passed`).

6. **Verificación de higiene del repositorio:**
   ```bash
   git status --short
   ```
   - Resultado esperado: sin ficheros temporales, sin logs locales ni `.venv` rastreados por Git.

## Validaciones manuales requeridas

1. **Prueba real en Linux (servicio `systemd --user` y bajo consumo en reposo):**
   - Ejecutar `./server/scripts/install.sh --skip-models --yes` en el equipo Linux.
   - Comprobar que `stood-dub.service` está activo (`systemctl --user status stood-dub.service`) sin terminal abierta y que `curl -s http://127.0.0.1:8765/health` devuelve `"status": "ok"`, con `models_loaded` todo en `false` y RSS bajo en reposo.
   - Probar `POST http://127.0.0.1:8765/models/unload`, `./server/scripts/stop.sh`, `./server/scripts/start.sh` y finalmente `./server/scripts/uninstall.sh` (dejando el servicio desinstalado o en el estado deseado por el usuario).

2. **Prueba manual de instalación limpia en Windows (en máquina o VM Windows):**
   - Clonar el repositorio en Windows siguiendo únicamente `server/README.md`.
   - Ejecutar `server\scripts\install.bat` (doble clic o PowerShell).
   - Comprobar que:
     - Instala `uv` (si no estaba presente), crea `.venv` y descarga los modelos seleccionados (o respeta `-SkipModels`).
     - Registra la tarea programada de usuario `StoodDubServer` (o fallback en Startup) y arranca el servidor **sin ventana de consola visible**.
     - `http://127.0.0.1:8765/health` responde `status: "ok"` desde el navegador o la extensión Chromium.
     - `stop.bat` detiene el proceso limpiamente, `start.bat` lo vuelve a arrancar en segundo plano sin consola y `uninstall.bat` elimina tarea/acceso directo y ficheros auxiliares.

3. **Prueba manual de liberación de RAM tras doblaje real:**
   - Iniciar una sesión de doblaje con la extensión Chromium (o `stood-dub-client`), comprobar en `GET /health` que los modelos pasan a `true` y sube el RSS.
   - Detener la sesión y esperar el tiempo configurado (`STOOD_DUB_IDLE_UNLOAD_SECONDS`, p. ej. probado con `15 s` o `300 s`).
   - Confirmar en `GET /health` que todos los indicadores de `models_loaded` vuelven a `false` y el RSS desciende significativamente, y que iniciar una segunda sesión recarga y dobla sin errores.

4. **Revisión de documentación GitHub:**
   - Revisar `README.md`, `README.en.md` y `server/README.md` comprobando enlaces internos válidos, comandos copiables exactos y claridad de la sección de solución de problemas.

## Checklist de preparación para merge
- [x] Rama `feature/instaladores-servicio-ligero-docs-servidor` limpia de artefactos temporales (`git status`).
- [x] `cd server && uv run pytest -v` pasa al 100 % (0 fallos).
- [x] `cd server && uv run stood-dub-models --check-only --json` finaliza con código `0`.
- [x] `bash -n server/scripts/*.sh` finaliza con código `0` y todos los `.sh` tienen permiso `+x`.
- [x] Scripts Windows (`server/scripts/*.ps1`, `*.bat`) revisados estáticamente (validación en máquina/VM Windows pendiente según checklist manual).
- [x] Prueba real de `install.sh`, `systemd --user`, `stop.sh`, `start.sh` y `uninstall.sh` completada en Linux.
- [x] `cd extension && npm run typecheck && npm run test` pasa al 100 % sin regresiones.
- [x] `README.md`, `README.en.md` y `server/README.md` actualizados y verificados.
- [x] Cumplimiento verificado de `specs/constitution.md` (100 % local, solo `127.0.0.1`, sin privilegios de administrador) y `specs/tech-stack.md`.

## Evidencia de implementación
- **Tests servidor (`cd server && uv run pytest -v`):** `47 passed in 1.03s` (incluye 5 tests en `test_idle_unload.py` y 6 tests en `test_models_cli.py`).
- **Diagnóstico CLI (`cd server && uv run stood-dub-models --check-only --json`):** exit `0`, Python `3.12.16` (linux/x86_64, 32 hilos), `62.27 GiB` libres, `neuphonic/neutts-mini-1`, `Systran/faster-whisper-small` y `michaelfeil/ct2fast-opus-mt-en-es` cacheados.
- **Scripts Linux (`bash -n server/scripts/*.sh`):** exit `0` y permisos `+x` confirmados en `install.sh`, `start.sh`, `stop.sh` y `uninstall.sh`.
- **Prueba real `systemd --user` en Linux (puerto aislado `18765`, sin interferir con otra sesión ya activa en `8765`):**
  - `install.sh --skip-models --yes --port 18765`: creó y arrancó `~/.config/systemd/user/stood-dub.service`; `GET /health` devolvió `status: "ok"`, `active_sessions: 0`, `rss_mb: 58.79`, `models_loaded` todo `false`, `idle_unload_seconds: 300`.
  - `POST /models/unload`: devolvió `200` en reposo (`last_unload_at` actualizado) y `409` verificado contra una sesión activa en `8765`.
  - `stop.sh`, `start.sh --port 18765` y `uninstall.sh --yes`: todos con exit `0`, unidad eliminada y caché de modelos conservada.
- **Regresión extensión (`cd extension && npm run typecheck && npm run test`):** `tsc --noEmit` sin errores y `7 passed (39 tests)`.
- **Revisión estática scripts Windows (`install.ps1/.bat`, `start.ps1/.bat`, `stop.ps1/.bat`, `uninstall.ps1/.bat`):** rutas entrecomilladas, `-NoProfile -ExecutionPolicy Bypass` en los `.bat`, sin permisos de administrador (`%LOCALAPPDATA%\StoodDub` / `%APPDATA%\...\Startup`), y `stop.ps1` filtra por ruta `.venv` + `stood-dub-server` para no matar procesos Python ajenos.
- **Pendiente de verificación manual externa:** instalación limpia de extremo a extremo en una máquina o VM Windows 10/11 y prueba de liberación de RAM tras doblaje real con `STOOD_DUB_IDLE_UNLOAD_SECONDS`.
