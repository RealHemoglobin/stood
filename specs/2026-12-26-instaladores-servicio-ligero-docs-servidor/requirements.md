# Requisitos — Fase 17: Instaladores Windows/Linux, servicio ligero y documentación GitHub (Servidor Local)

## Contexto
Esta especificación corresponde a la **Fase 17** del **Bloque B — Producto 2: Stood Dub (Extensión Chromium + Servidor Local PC)** definida en `specs/roadmap.md`.

Tras completar el pipeline de doblaje en CPU (`server/`, Fase 13), el servidor FastAPI + WebSocket en streaming (Fase 14), la extensión Chromium MVP (`extension/`, Fase 15) y la sincronización de vídeo con modo directos (Fase 16), el servidor local todavía requiere instalación y arranque manual por terminal (`uv sync`, `uv run stood-dub-server`) y mantiene los modelos de IA cargados en RAM indefinidamente tras finalizar una sesión. La Fase 17 entrega una experiencia de instalación en 1 paso para **Windows y Linux**, registro opcional como **servicio ligero en segundo plano sin ventana de consola**, **carga bajo demanda y liberación automática de modelos en reposo** para minimizar la RAM ociosa, y una **documentación completa en GitHub** (`README.md`, `README.en.md` y `server/README.md`) que permita a cualquier usuario poner en marcha Stood Dub desde cero sin conocimientos avanzados de terminal.

## Alcance
- **Carga bajo demanda y liberación automática de modelos en reposo (`server/`):**
  - Mantener la carga perezosa (*lazy loading*) al arrancar `stood-dub-server`: el servidor inicia escuchando en `127.0.0.1:8765` sin cargar Whisper, traductores ni NeuTTS en memoria (salvo que se pase explícitamente `--preload`).
  - Añadir un temporizador de inactividad configurable (`idle_unload_seconds`, valor por defecto **`300` s = 5 minutos**, configurable vía variable de entorno `STOOD_DUB_IDLE_UNLOAD_SECONDS`, flag CLI `--idle-unload-seconds` y `PATCH /config`; valor `0` desactiva la liberación automática).
  - Cuando el número de sesiones activas pasa a `0` (o tras finalizar la última inferencia sin sesiones activas), iniciar una cuenta atrás de `idle_unload_seconds`. Si no se abre ninguna sesión antes de expirar el temporizador:
    - Liberar de memoria de forma segura (bajo `_cpu_lock` y en el executor CPU) los modelos pesados: `voice_cloner` (`neutts-mini-1`), `transcriber` (`faster-whisper`), `translator` (todos los pares CTranslate2 cargados) y `vad` (sesión ONNX), ejecutando `gc.collect()` (y `malloc_trim(0)` en Linux cuando esté disponible vía `ctypes`) para devolver páginas al sistema operativo.
    - Si entra una nueva sesión mientras está pendiente la cuenta atrás, cancelar el temporizador; si entra después de descargar, los modelos se vuelven a cargar automáticamente bajo demanda sin reiniciar el servidor.
  - Exponer información de estado de reposo en `GET /health` y `GET /config` (`idle_unload_seconds`, `idle_since_s` / `models_unloaded_at` o equivalente, manteniendo compatibilidad total con la extensión existente) y añadir un endpoint opcional `POST /models/unload` (bloqueado si hay sesiones activas, devolviendo `409 Conflict`, o descargando al instante si `active_sessions == 0`) útil para pruebas, diagnóstico y futura integración.
- **Utilidad CLI de comprobación y predescarga de modelos (`stood-dub-models`):**
  - Añadir un nuevo punto de entrada ligero en `server/pyproject.toml` (`stood-dub-models = "stood_dub.models_cli:main"`) que puedan invocar los instaladores de Linux y Windows (y el propio usuario):
    - Comprobar requisitos del entorno (versión de Python, arquitectura CPU, espacio libre recomendado, estado de caché local).
    - Descargar los modelos por defecto:
      - `neuphonic/neutts-mini-1` (con comprobación previa de acceso/licencia en Hugging Face y mensaje claro indicando cómo aceptar términos o configurar `HF_TOKEN` / `hf auth login` si devuelve `401`/`403`, sin romper la instalación si el usuario decide omitir).
      - Modelo Whisper por defecto (`small`, personalizable con `--whisper-model tiny|base|small`).
      - Par de traducción inicial opcional (por defecto `en->es`, personalizable con `--lang-pair SRC:TGT` o desactivable con `--no-translation-pair`).
    - Soportar `--check-only` (solo diagnóstico sin descargar) y `--skip-models` / selección granular desde los instaladores.
- **Instaladores y scripts de control en 1 paso (`server/scripts/`):**
  - **Linux (`bash`):**
    - `server/scripts/install.sh`:
      - Comprueba sistema, arquitectura y conectividad básica; instala `uv` automáticamente si no está en `PATH` (vía instalador oficial de Astral o instrucción clara si falta `curl`/`wget`).
      - Ejecuta `uv sync --frozen` (o `uv sync`) dentro de `server/` para crear `.venv` con Python 3.12.
      - Ejecuta la predescarga de modelos (`uv run stood-dub-models ...`), con soporte para `--skip-models`, `--whisper-model <tiny|base|small>`, `--lang-pair <src:tgt>` y `--no-service`.
      - Ofrece/registra por defecto (activado salvo `--no-service`, o pregunta interactiva con `S` por defecto y `--yes` para modo no interactivo) un servicio de usuario **`systemd --user`** (`stood-dub.service`) que arranca en segundo plano sin ventana de terminal, escucha solo en `127.0.0.1:8765`, aplica `STOOD_DUB_IDLE_UNLOAD_SECONDS=300` y se habilita para la sesión del usuario.
      - Verifica que `http://127.0.0.1:8765/health` responde `status: "ok"` tras el arranque.
    - `server/scripts/start.sh`: arranca el servicio `systemd --user` si está instalado, o lanza `stood-dub-server` en segundo plano (`nohup` + PID/log en `~/.local/state/stood-dub/`) si no hay `systemd --user`, verificando `/health`.
    - `server/scripts/stop.sh`: detiene el servicio `systemd --user` o el proceso en segundo plano de forma limpia.
    - `server/scripts/uninstall.sh`: detiene y deshabilita `stood-dub.service`, elimina la unidad de `~/.config/systemd/user/` y ofrece borrar opcionalmente `.venv` (sin borrar los modelos descargados en `~/.cache/huggingface` salvo flag explícito).
  - **Windows (PowerShell + lanzadores `.bat` doble clic):**
    - `server/scripts/install.ps1` y wrapper `server/scripts/install.bat` (ejecutable con doble clic sin tener que cambiar la política de ejecución manualmente, invocando `powershell -ExecutionPolicy Bypass -File ...`):
      - Comprueba requisitos e instala `uv` automáticamente si falta (instalador oficial de PowerShell para Windows).
      - Ejecuta `uv sync` en `server/` y la predescarga de modelos con `stood-dub-models` (soportando `-SkipModels`, `-WhisperModel`, `-LangPair`, `-NoService`).
      - Registra por defecto (salvo `-NoService`) un **arranque en segundo plano sin ventana de consola**:
        - Genera un lanzador oculto ligero (script VBScript/PowerShell `WindowStyle Hidden` o equivalente con `pythonw.exe` / `wscript.exe`) y lo registra como **Tarea Programada de usuario** (`Scheduled Task` al iniciar sesión, sin requerir permisos de administrador) con fallback a acceso directo en `%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup` si la tarea programada estuviera restringida.
      - Arranca el servicio en segundo plano y verifica `http://127.0.0.1:8765/health`.
    - `server/scripts/start.bat` (y helper PowerShell si procede): arranca el servidor en segundo plano sin consola visible y comprueba `/health`.
    - `server/scripts/stop.bat`: detiene limpiamente la instancia en ejecución (`stood-dub-server` / tarea programada).
    - `server/scripts/uninstall.ps1` y `server/scripts/uninstall.bat`: detiene el proceso, elimina la tarea programada / entrada de Startup y el lanzador oculto.
- **Documentación completa en GitHub:**
  - Actualizar `README.md` y `README.en.md` en la raíz del repositorio:
    - Reflejar el estado real de ambos productos (**Stood Keyboard** completado y **Stood Dub** operativo en Windows/Linux + extensión Chromium).
    - Enlazar directamente a la guía de instalación rápida de Stood Dub (Windows y Linux).
  - Actualizar y completar `server/README.md`:
    - Requisitos mínimos y recomendados de CPU, RAM (en reposo vs activo) y espacio en disco.
    - Guía paso a paso de instalación en 1 paso para **Windows** y **Linux** (incluyendo opciones `--skip-models`, `--no-service`, selección de modelo Whisper y aceptación de licencia de `neutts-mini-1` en Hugging Face).
    - Gestión del servicio en segundo plano (arrancar, parar, consultar logs, desinstalar en Linux `systemd --user` y Windows).
    - Explicación de la liberación automática de RAM en reposo (`STOOD_DUB_IDLE_UNLOAD_SECONDS`) y cómo conectar la extensión Chromium.
    - Sección de solución de problemas frecuentes (puerto `8765` ocupado, error `401/403` de Hugging Face, `uv` no encontrado en `PATH`, políticas de ejecución en Windows, alto uso de CPU/RAM).

## Fuera de alcance
- Native Messaging Host y botones de iniciar/detener servidor desde el popup de la extensión (corresponde a la **Fase 18**).
- Empaquetado `.zip`, capturas promocionales y publicación en Chrome Web Store de la extensión (corresponde a la **Fase 19**).
- Instaladores nativos binarios (`.msi`, `.exe` con Inno Setup/NSIS, `.deb`, `.rpm`, AppImage o Docker) o soporte para macOS.
- Cambios en la lógica de doblaje (VAD/STT/traducción/TTS) o en la extensión Chromium (`extension/`).

## Decisiones
1. **Descarga inicial de modelos:** El instalador descarga `neuphonic/neutts-mini-1`, el modelo Whisper por defecto (`small`, configurable) y un par de traducción inicial opcional (`en->es` por defecto), comprobando el acceso a Hugging Face con instrucciones claras si requiere aceptar licencia o token, y ofreciendo `--skip-models` / `-SkipModels` para diferir la descarga al primer uso.
2. **Servicio en segundo plano y liberación en reposo:** El registro como servicio sin ventana de consola está activado por defecto en el instalador pero es opcional (`--no-service` / `-NoService`), usando `systemd --user` en Linux y Tarea Programada de usuario + lanzador oculto en Windows (sin requerir privilegios de administrador). Los modelos se cargan bajo demanda y se liberan automáticamente de RAM tras **5 minutos (`300 s`)** sin sesiones activas, configurable mediante `STOOD_DUB_IDLE_UNLOAD_SECONDS` y `--idle-unload-seconds`.
3. **Organización de scripts y documentación:** Todos los scripts de instalación/control viven en `server/scripts/` (`install.sh`, `uninstall.sh`, `start.sh`, `stop.sh` para Linux; `install.ps1`, `install.bat`, `uninstall.ps1`, `uninstall.bat`, `start.bat`, `stop.bat` para Windows), apoyados en el subcomando Python `stood-dub-models`. La documentación se actualiza en `README.md`, `README.en.md` y `server/README.md`.
4. **Estrategia de validación:** Tests automatizados en Linux con `pytest` (liberación por inactividad, recarga tras descarga, `/health`, `POST /models/unload`, `stood-dub-models` con mocks offline), validación sintáctica `bash -n` de todos los `.sh`, prueba real del servicio `systemd --user` y medición de RSS en reposo en este entorno Linux, más revisión estática de los scripts `.ps1`/`.bat` y checklist manual detallado para Windows.

## Restricciones
- **Privacidad (Local-First — `specs/constitution.md`):** El servidor solo escucha en `127.0.0.1` por defecto; la única conexión saliente ocurre durante la descarga inicial de paquetes/modelos desde PyPI/Hugging Face, y una vez descargados todo funciona 100 % offline.
- **Sin privilegios de administrador obligatorios:** Tanto `systemd --user` en Linux como la Tarea Programada de usuario / Startup en Windows deben funcionar con un usuario estándar sin `sudo` ni UAC.
- **Gobernanza del stack (`specs/tech-stack.md`):** No se añaden nuevas dependencias externas de Python ni runtimes no listados en `specs/tech-stack.md` (solo biblioteca estándar de Python, `uv`, `bash`/`systemd --user` en Linux y PowerShell/`.bat`/WScript estándar en Windows).
- **Retrocompatibilidad con `extension/`:** Todos los campos existentes de `/health`, `/models`, `/config`, `/sessions` y `/ws/dub` mantienen su contrato actual sin cambios disruptivos.

## Entregables
- Actualizaciones en `server/src/stood_dub/`:
  - `engine.py`: configuración `idle_unload_seconds`, método `unload_models()` (liberando VAD, Whisper, traductores y NeuTTS + `gc.collect()` / `malloc_trim` opcional) y métricas de estado de reposo.
  - `api.py`: gestor asíncrono de inactividad ligado al ciclo de vida (`lifespan`) y a la actividad de `SessionManager`, exposición de estado en `GET /health`, parcheo de `idle_unload_seconds` en `PATCH /config` y endpoint `POST /models/unload`.
  - `server_cli.py`: flag `--idle-unload-seconds` y soporte de `STOOD_DUB_IDLE_UNLOAD_SECONDS`.
  - `models_cli.py`: nueva CLI `stood-dub-models` para diagnóstico de entorno y predescarga controlada de `neutts-mini-1`, Whisper y par de traducción inicial.
- Actualización de `server/pyproject.toml` registrando el script `stood-dub-models`.
- Scripts de instalación y gestión en `server/scripts/`:
  - Linux: `install.sh`, `start.sh`, `stop.sh`, `uninstall.sh` (con permisos de ejecución `+x`).
  - Windows: `install.ps1`, `install.bat`, `start.bat`, `stop.bat`, `uninstall.ps1`, `uninstall.bat` (y helper PowerShell compartido si mejora la legibilidad).
- Tests unitarios y de integración offline en `server/tests/` cubriendo liberación por inactividad, recarga bajo demanda, `POST /models/unload` y `stood-dub-models`.
- Documentación actualizada: `README.md`, `README.en.md` y `server/README.md`.
- Evidencia de validación automatizada y manual registrada en `validation.md`.

## Supuestos abiertos
- En entornos Windows corporativos donde las Tareas Programadas de usuario estén bloqueadas por políticas de grupo, el instalador caerá automáticamente al acceso directo oculto en la carpeta `Startup` del usuario y dejará constancia en la salida de instalación.
- La prueba de instalación limpia en Windows se validará manualmente en una máquina o VM Windows siguiendo el checklist de `validation.md`, ya que el entorno actual de desarrollo es Linux.
