# Plan de Implementación — Fase 17: Instaladores Windows/Linux, servicio ligero y documentación GitHub (Servidor Local)

## Resumen técnico
Se implementa la infraestructura de distribución y operación ligera de `stood-dub-server` en tres bloques bien delimitados:
1. **Gestión de memoria en reposo en `server/src/stood_dub/`:** añadir descarga automática de modelos pesados tras un periodo configurable de inactividad (`300 s` por defecto) y recarga transparente bajo demanda al llegar una nueva sesión, sin romper el contrato HTTP/WebSocket existente.
2. **CLI de comprobación y predescarga (`stood-dub-models`) + scripts multiplataforma (`server/scripts/`):** automatizar la instalación de `uv`, sincronización del entorno Python, predescarga opcional de modelos y registro como servicio en segundo plano sin ventana de consola para Linux (`systemd --user`) y Windows (Tarea Programada de usuario / Startup con ejecución oculta).
3. **Documentación GitHub y validación:** actualizar `README.md`, `README.en.md` y `server/README.md` con requisitos, instalación en 1 paso, gestión del servicio y solución de problemas, y validar con tests `pytest`, `bash -n`, prueba real de `systemd --user` en Linux y revisión estática de scripts Windows.

---

## Tareas ordenadas

### 1. Implementar descarga de modelos y configuración de inactividad en `SharedDubbingEngine`
- En `server/src/stood_dub/engine.py`:
  - Añadir `idle_unload_seconds: int = 300` a `ServerConfig` (leído de `STOOD_DUB_IDLE_UNLOAD_SECONDS`, incluido en `_PATCHABLE_CONFIG_KEYS`, validando `>= 0`).
  - Añadir método `unload_models(self) -> dict[str, bool]` (y wrapper asíncrono `async def unload_models_async(self)` protegido por `self._cpu_lock` y ejecutado en `self._executor`):
    - Cierra/libera `voice_cloner` (`voice_cloner.close()`, limpiando `_model` y `_active_speaker`).
    - Libera `transcriber._model = None`.
    - Libera `translator._loaded.clear()`.
    - Libera `vad._session = None`.
    - Ejecuta `gc.collect()` y, en Linux, intenta invocar `libc.malloc_trim(0)` mediante `ctypes` (envuelto en `try/except`) para devolver memoria libre al SO.
    - Registra timestamps de última actividad/descarga (`last_unload_at`) y devuelve qué componentes se descargaron.
  - Verificar que `vad`, `transcriber`, `translator` y `voice_cloner` se recargan de forma completamente transparente en la siguiente llamada tras `unload_models()`.

### 2. Integrar monitor de inactividad en `api.py` y `server_cli.py`
- En `server/src/stood_dub/api.py`:
  - Añadir `idle_unload_seconds: int | None = Field(default=None, ge=0)` a `ConfigPatchRequest`.
  - Implementar un controlador ligero `IdleUnloadMonitor` (o tarea `asyncio` en el `lifespan` de FastAPI):
    - Se activa cuando `sessions.active_count == 0`, `idle_unload_seconds > 0` y al menos un modelo está cargado en `dub_engine.loaded_models()`.
    - Se cancela/reinicia automáticamente cada vez que se crea una sesión, se procesa actividad o se actualiza `idle_unload_seconds` vía `PATCH /config`.
    - Al cumplirse el tiempo de espera, verifica de nuevo `sessions.active_count == 0` y ejecuta `await dub_engine.unload_models_async()`, registrando en logs la reducción de RSS (`rss_mb` antes y después).
  - Ampliar `GET /health` con campos aditivos (`idle_unload_seconds`, `idle_seconds`, `last_unload_at`) manteniendo intactos todos los campos previos.
  - Añadir `POST /models/unload`: si `sessions.active_count > 0` devuelve HTTP `409`; si está en reposo, ejecuta `unload_models_async()` y devuelve el estado actualizado y `rss_mb`.
- En `server/src/stood_dub/server_cli.py`:
  - Añadir flag `--idle-unload-seconds` (por defecto `defaults.idle_unload_seconds`, `300`) y propagarlo a `ServerConfig`.

### 3. Crear la utilidad CLI `stood-dub-models` para requisitos y predescarga controlada
- Crear `server/src/stood_dub/models_cli.py` y registrar `stood-dub-models = "stood_dub.models_cli:main"` en `server/pyproject.toml`.
- Funcionalidades de `stood-dub-models`:
  - Flags: `--whisper-model {tiny,base,small}` (defecto `small`), `--lang-pair SRC:TGT` (repetible; defecto `en:es`), `--no-translation-pair`, `--skip-tts`, `--skip-whisper`, `--models-dir`, `--check-only`, `--json`.
  - Comprobación de requisitos básicos: versión de Python, arquitectura, hilos CPU, espacio libre en disco en el directorio de caché y estado de modelos ya cacheados.
  - Descarga controlada por etapas con salida clara en consola:
    1. `neuphonic/neutts-mini-1` (detectando errores de autenticación/licencia `401`/`403` o `GatedRepoError` de `huggingface_hub` para mostrar instrucciones exactas de cómo aceptar la licencia en Hugging Face y ejecutar `hf auth login` o definir `HF_TOKEN`, devolviendo código de salida específico diferenciable por los instaladores).
    2. `faster-whisper` (`small` por defecto) en `int8`.
    3. Par(es) de traducción `ct2fast-opus-mt-*` (p. ej. `en->es`) si no se pasó `--no-translation-pair`.

### 4. Crear scripts de instalación y servicio ligero para Linux (`server/scripts/*.sh`)
- Crear los scripts con `set -euo pipefail` y permisos de ejecución (`chmod +x`):
  - `server/scripts/install.sh`:
    - Opciones: `--skip-models`, `--no-service`, `--whisper-model <tiny|base|small>`, `--lang-pair <src:tgt>`, `--no-translation-pair`, `--port <puerto>`, `--idle-unload-seconds <seg>`, `--yes` (modo no interactivo), `--help`.
    - Comprueba Linux, `curl`/`wget` y si `uv` está instalado; si falta `uv`, lo instala con el instalador oficial de Astral (`~/.local/bin` / `~/.cargo/bin` añadido al `PATH` de la sesión).
    - Ejecuta `uv sync --frozen` (con fallback a `uv sync`) dentro de `server/`.
    - Salvo `--skip-models`, invoca `uv run stood-dub-models ...` gestionando de forma amigable un posible fallo de licencia/red en Hugging Face sin abortar la creación del entorno.
    - Salvo `--no-service`, pregunta (o aplica por defecto con `--yes`) la instalación de `~/.config/systemd/user/stood-dub.service` apuntando a `server/.venv/bin/stood-dub-server` (sin ventana de terminal, `Restart=on-failure`, `STOOD_DUB_IDLE_UNLOAD_SECONDS=300`), ejecuta `systemctl --user daemon-reload && systemctl --user enable --now stood-dub.service` (con fallback claro a `start.sh` si no hay sesión `systemd --user` activa).
    - Espera y verifica `http://127.0.0.1:<puerto>/health`.
  - `server/scripts/start.sh`: inicia `systemd --user start stood-dub.service` si existe la unidad; en caso contrario arranca `stood-dub-server` en segundo plano con `nohup`, guardando PID y log en `~/.local/state/stood-dub/`, y verifica `/health`.
  - `server/scripts/stop.sh`: detiene `stood-dub.service` (si está activo) o el proceso registrado en el fichero PID de forma limpia (`SIGTERM` y espera breve).
  - `server/scripts/uninstall.sh`: detiene y deshabilita `stood-dub.service`, elimina la unidad y recarga `systemd --user`, detiene cualquier proceso residual y ofrece borrar opcionalmente `server/.venv` (preservando la caché de modelos salvo `--purge-cache`).

### 5. Crear scripts de instalación y servicio ligero para Windows (`server/scripts/*.ps1` y `*.bat`)
- Crear scripts autocontenidos compatibles con PowerShell 5.1+ y PowerShell 7+ sin requerir privilegios de administrador:
  - `server/scripts/install.ps1` + wrapper doble clic `server/scripts/install.bat`:
    - Parámetros: `-SkipModels`, `-NoService`, `-WhisperModel`, `-LangPair`, `-NoTranslationPair`, `-Port`, `-IdleUnloadSeconds`, `-Yes`.
    - Comprueba Windows y si `uv` está en `PATH`; si falta, lo instala mediante el script oficial de Astral (`irm https://astral.sh/uv/install.ps1 | iex`) y refresca `PATH` en la sesión.
    - Ejecuta `uv sync` en `server/` y, salvo `-SkipModels`, `uv run stood-dub-models ...` con mensaje claro si falta aceptar la licencia de `neutts-mini-1`.
    - Salvo `-NoService`, crea un lanzador silencioso en `%LOCALAPPDATA%\StoodDub\launch-hidden.vbs` (o equivalente con `WScript.Shell.Run ..., 0, False` redirigiendo logs a `%LOCALAPPDATA%\StoodDub\server.log`) y registra la Tarea Programada de usuario `StoodDubServer` al iniciar sesión (`Register-ScheduledTask` / `schtasks`), con fallback automático a un acceso directo en `%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup` si la creación de tarea está restringida.
    - Arranca el servidor en segundo plano sin ventana de consola y comprueba `http://127.0.0.1:<puerto>/health`.
  - `server/scripts/start.ps1` + `server/scripts/start.bat`: arranca la tarea programada o el lanzador oculto sin consola visible y verifica `/health`.
  - `server/scripts/stop.ps1` + `server/scripts/stop.bat`: detiene limpiamente el proceso `stood-dub-server` (identificado por PID en `%LOCALAPPDATA%\StoodDub\server.pid` o por ruta de `server\.venv` vía CIM/WMI, sin matar otros procesos Python del usuario).
  - `server/scripts/uninstall.ps1` + `server/scripts/uninstall.bat`: detiene el servidor, elimina la Tarea Programada `StoodDubServer`, elimina cualquier acceso directo en `Startup` y limpia `%LOCALAPPDATA%\StoodDub\`.

### 6. Escribir tests automatizados offline en `server/tests/`
- Añadir `server/tests/test_idle_unload.py`:
  - Verifica que tras cerrarse la última sesión y transcurrir `idle_unload_seconds` (usando valores pequeños p. ej. `0.1 s` o control manual en tests con fakes), `unload_models()` descarga VAD, Whisper, traductores y TTS (`loaded_models()` todo `False`).
  - Verifica que si llega una nueva sesión antes del timeout, el temporizador se cancela y los modelos permanecen cargados.
  - Verifica que tras una descarga automática, una nueva sesión recarga los modelos bajo demanda y procesa segmentos correctamente.
  - Verifica `POST /models/unload` devuelve `409` con sesión activa y `200` descargando modelos cuando está en reposo, y que `PATCH /config` valida y aplica `idle_unload_seconds`.
- Añadir `server/tests/test_models_cli.py`:
  - Verifica `--check-only` y `--json`.
  - Verifica descarga con funciones mockeadas para Whisper, traductor y NeuTTS (incluyendo `--no-translation-pair`, `--skip-tts`, `--skip-whisper`).
  - Verifica manejo de error de repositorio restringido (`401`/`403`) devolviendo mensaje claro y código de salida no cero esperado.

### 7. Actualizar documentación de GitHub (`README.md`, `README.en.md` y `server/README.md`)
- Actualizar `README.md` y `README.en.md` en la raíz del repositorio:
  - Describir el estado real de **Stood Keyboard** y **Stood Dub** (servidor local Windows/Linux + extensión Chromium).
  - Incluir bloque de inicio rápido con enlaces directos a `server/README.md` y `extension/README.md`.
- Reescribir/ampliar `server/README.md` como guía completa de usuario final:
  - Requisitos de CPU, RAM (consumo en reposo vs doblaje activo) y espacio en disco.
  - Instalación en 1 paso para **Windows** (doble clic en `install.bat` o PowerShell) y **Linux** (`./server/scripts/install.sh`), detallando flags útiles (`--skip-models`, `--no-service`, `--whisper-model`).
  - Gestión del servicio en segundo plano (`start`/`stop`/`uninstall`, comandos `systemctl --user`, ubicación de logs).
  - Explicación de la carga bajo demanda y liberación de RAM tras 5 minutos (`STOOD_DUB_IDLE_UNLOAD_SECONDS`).
  - Cómo conectar la extensión Chromium a `http://127.0.0.1:8765`.
  - Sección de solución de problemas frecuentes (licencia Hugging Face `neutts-mini-1`, puerto `8765` en uso, `uv` en `PATH`, ExecutionPolicy en Windows, rendimiento en CPU).

### 8. Validación automatizada, prueba real en Linux y cierre de evidencias
- Ejecutar `cd server && uv run pytest -v` (todos los tests existentes + nuevos tests de Fase 17).
- Validar sintaxis de todos los scripts Linux con `bash -n server/scripts/*.sh`.
- Realizar revisión estática de los scripts Windows (`server/scripts/*.ps1` y `*.bat`: codificación, rutas con espacios, política de ejecución, ausencia de dependencias externas).
- Probar en este equipo Linux el flujo de `install.sh --skip-models`, `systemd --user` (o arranque en segundo plano), consulta a `/health`, medición de RSS en reposo, `stop.sh` y `uninstall.sh` dejando el sistema limpio.
- Registrar todas las evidencias y checklist de Windows en `specs/2026-12-26-instaladores-servicio-ligero-docs-servidor/validation.md`.
