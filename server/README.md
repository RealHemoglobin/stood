# Stood Dub — Servidor Local de Doblaje en CPU (Windows y Linux)

Pipeline y servidor de streaming 100 % local y privado para **Stood Dub**:

`PyAV / WebSocket PCM16 (16 kHz) → Silero VAD en streaming (ONNX Runtime) → Referencia automática de hablante (~5 s) → faster-whisper (int8) → CTranslate2 Opus-MT (SentencePiece) → NeuTTS Mini 1 → PCM16 (24 kHz)`

No requiere PyTorch, CUDA, GPU dedicada ni APIs en la nube. Escucha exclusivamente en `127.0.0.1:8765` por defecto.

---

## Requisitos del sistema

| Recurso | Mínimo | Recomendado |
| :--- | :--- | :--- |
| **Sistema operativo** | Windows 10/11 (x64) o Linux (x86_64) | Windows 11 o Linux reciente |
| **CPU** | 4 hilos (AVX2 recomendado) | 6–8+ hilos modernos |
| **RAM en reposo** *(sin sesión activa)* | ~100–200 MiB | — |
| **RAM durante doblaje activo** | ~2.5 GiB (`tiny`/`base`) | ~3.5–4.5 GiB (`small`) |
| **Espacio en disco** *(venv + modelos)* | ~3 GiB | ~5 GiB libres |
| **Red** | Solo una vez para instalar dependencias y descargar modelos | 100 % offline después |

- **Sin permisos de administrador:** ni en Linux (`systemd --user`) ni en Windows (Tarea Programada de usuario o acceso directo en `Startup`) hace falta `sudo` ni UAC.
- **Python 3.12:** se gestiona automáticamente con [`uv`](https://docs.astral.sh/uv/) (el instalador instala `uv` si aún no lo tienes).
- **Licencia de voz (`neuphonic/neutts-mini-1`):** usa *NeuTTS Open License 1.1*. Si Hugging Face solicita aceptar términos o token (`401`/`403`), visita la página del modelo, acepta la licencia y ejecuta `hf auth login` (o define `HF_TOKEN`).

---

## Instalación en 1 paso

### Desde GitHub Releases (recomendado para usuarios)
Descarga el paquete correspondiente desde **[GitHub Releases](https://github.com/RealHemoglobin/stood/releases/latest)**:
- **Linux:** descomprime `stood-dub-server-v1.0.0-linux.tar.gz` y ejecuta `./scripts/install.sh`.
- **Windows:** descomprime `stood-dub-server-v1.0.0-windows.zip` y haz doble clic en `scripts\install.bat`.
- Verifica la integridad con `sha256sum -c SHA256SUMS.txt`.

> **ID fijo de Chrome Web Store:** `native_host_register.py`, `install.sh` e `install.ps1` incluyen la constante configurable `DEFAULT_CWS_EXTENSION_ID` / variable de entorno `STOOD_DUB_CWS_EXTENSION_ID`. Cuando se publique el borrador en Chrome Web Store y se asigne el ID de 32 caracteres (`a-p`), los instaladores registrarán automáticamente el Native Messaging Host en 1 clic sin pasar `--extension-id` (manteniendo compatibilidad con `--extension-id` para desarrollo unpacked).

### Linux (`bash` + `systemd --user`)

```bash
./server/scripts/install.sh
```

Opciones útiles:

```bash
# Modo no interactivo con detección automática de hardware (auto | cpu-fast | gpu-balanced | gpu-quality):
./server/scripts/install.sh --profile auto --yes

# Forzar perfil ligero en CPU sin PyTorch ni CUDA:
./server/scripts/install.sh --profile cpu-fast --whisper-model base --lang-pair en:fr

# Perfil de alta calidad en GPU (ruedas CUDA 12.4, STT/traducción GPU anónimos + NeuTTS Mini 1):
./server/scripts/install.sh --profile gpu-quality --low-vram auto --yes

# Modo no interactivo, sin predescargar modelos aún:
./server/scripts/install.sh --skip-models --yes

# No registrar el servicio systemd --user:
./server/scripts/install.sh --no-service

# Ajustar puerto y tiempo de liberación de RAM (segundos; 0 desactiva):
./server/scripts/install.sh --port 8765 --idle-unload-seconds 300
```

Qué hace `install.sh`:
1. Comprueba e instala `uv` si no está en `PATH`.
2. Sincroniza el entorno virtual en `server/.venv` (`uv sync --frozen`).
3. Ejecuta `uv run stood-dub-models` para comprobar el entorno y descargar `neuphonic/neutts-mini-1`, `faster-whisper` (`small` por defecto) y el par `en->es` (salvo `--skip-models`).
4. Registra y arranca el servicio de usuario `~/.config/systemd/user/stood-dub.service` (o cae a `start.sh` si no hay sesión `systemd --user` activa).
5. Verifica `http://127.0.0.1:8765/health`.

### Windows (PowerShell / doble clic `.bat`)

**Opción A (doble clic):** abre la carpeta `server\scripts\` y haz doble clic en **`install.bat`**.

**Opción B (PowerShell):**

```powershell
powershell -ExecutionPolicy Bypass -File .\server\scripts\install.ps1
```

Parámetros útiles:

```powershell
# Detección automática de hardware (auto | cpu-fast | gpu-balanced | gpu-quality):
powershell -ExecutionPolicy Bypass -File .\server\scripts\install.ps1 -Profile auto -Yes

# Forzar perfil ligero en CPU sin PyTorch ni CUDA:
powershell -ExecutionPolicy Bypass -File .\server\scripts\install.ps1 -Profile cpu-fast -WhisperModel base -NoService

# Perfil de alta calidad en GPU (ruedas CUDA 12.4, STT/traducción GPU anónimos + NeuTTS Mini 1):
powershell -ExecutionPolicy Bypass -File .\server\scripts\install.ps1 -Profile gpu-quality -LowVram auto -Yes

# Sin predescargar modelos y sin preguntas:
powershell -ExecutionPolicy Bypass -File .\server\scripts\install.ps1 -SkipModels -Yes

# Par de traducción distinto:
powershell -ExecutionPolicy Bypass -File .\server\scripts\install.ps1 -LangPair en:fr
```

Qué hace `install.ps1`:
1. Instala `uv` si no está presente en el `PATH`.
2. Crea y sincroniza `server\.venv` (`uv sync`).
3. Ejecuta `uv run stood-dub-models` (salvo `-SkipModels`).
4. Genera un lanzador silencioso en `%LOCALAPPDATA%\StoodDub\launch-hidden.vbs` y registra la Tarea Programada de usuario `StoodDubServer` al iniciar sesión **sin ventana de consola** (si las tareas programadas están restringidas, crea un acceso directo oculto en la carpeta `Startup`).
5. Arranca el servidor y comprueba `http://127.0.0.1:8765/health`.

---

## Gestión del servicio en segundo plano

| Acción | Linux | Windows |
| :--- | :--- | :--- |
| **Arrancar** | `./server/scripts/start.sh` | `server\scripts\start.bat` |
| **Detener** | `./server/scripts/stop.sh` | `server\scripts\stop.bat` |
| **Desinstalar** | `./server/scripts/uninstall.sh` | `server\scripts\uninstall.bat` |
| **Ver logs** | `journalctl --user -u stood-dub.service -f` *(o `~/.local/state/stood-dub/server.log`)* | `%LOCALAPPDATA%\StoodDub\server.log` |
| **Estado** | `systemctl --user status stood-dub.service` | `Get-ScheduledTask StoodDubServer` |

Para comprobar y descargar modelos por separado en cualquier momento:

```bash
cd server
uv run stood-dub-models --check-only            # Solo diagnóstico
uv run stood-dub-models --check-only --json     # Salida JSON
uv run stood-dub-models --whisper-model base --lang-pair en:es
```

---

## Carga bajo demanda y ahorro de RAM en reposo

- Al iniciar `stood-dub-server`, **no se carga ningún modelo pesado en memoria** (salvo que se pase explícitamente `--preload`).
- Los modelos (VAD, Whisper, CTranslate2 Opus-MT y NeuTTS) se cargan **bajo demanda** cuando empieza la primera sesión de doblaje.
- Cuando no quedan sesiones activas, se inicia un temporizador configurable (`STOOD_DUB_IDLE_UNLOAD_SECONDS`, por defecto **`300` s = 5 minutos**; `0` desactiva la descarga automática).
- Al expirar el temporizador:
  - Se liberan VAD, Whisper, traductores y NeuTTS.
  - Se ejecuta `gc.collect()` y, en Linux, `malloc_trim(0)` para devolver la RAM libre al sistema operativo.
  - Si entra una nueva sesión después, los modelos se recargan automáticamente sin reiniciar el servidor.
- También puedes liberar la RAM al instante cuando no hay sesiones activas con:
  ```bash
  curl -X POST http://127.0.0.1:8765/models/unload
  ```

---

## Conectar la extensión Chromium y control desde el popup (Native Messaging Host)

1. Carga la extensión siguiendo [`extension/README.md`](../extension/README.md) y copia su **ID** desde `chrome://extensions` o desde la sección **Servidor local** del popup de Stood Dub.
2. Registra el Native Messaging Host (`com.stood.dub_host`) sin privilegios de administrador para que el popup pueda arrancar y detener el servidor automáticamente en **Chrome, Brave, Edge** (y Chromium en Linux):
   - **Linux:**
     ```bash
     ./server/scripts/register-native-host.sh <EXTENSION_ID>
     ```
   - **Windows:**
     ```bat
     server\scripts\register-native-host.bat <EXTENSION_ID>
     ```
   - También puedes pasarlo directamente al instalar con `./server/scripts/install.sh --extension-id <EXTENSION_ID>` o `server\scripts\install.ps1 -ExtensionId <EXTENSION_ID>` (repetible si usas más de un ID, p. ej. desarrollo + tienda).
3. Comprobar estado o desregistrar:
   ```bash
   cd server
   uv run stood-dub-register-host --status
   uv run stood-dub-register-host --unregister
   ```
   *(Al ejecutar `uninstall.sh` / `uninstall.bat`, el host y sus claves `HKCU` o manifiestos también se eliminan automáticamente.)*
4. En el popup de Stood Dub, verifica que la URL del servidor es `http://127.0.0.1:8765` (o el puerto que elegiste con `--port` / `-Port`).

### Solución de problemas de Native Messaging
- **`Specified native messaging host not found`:** el host aún no está registrado para ese navegador. Vuelve a ejecutar `register-native-host.sh <EXTENSION_ID>` / `register-native-host.bat <EXTENSION_ID>`.
- **`Access to the specified native messaging host is forbidden`:** el ID actual de la extensión no está en `allowed_origins` (p. ej. si moviste la carpeta `extension/dist`). Copia el ID actual desde el popup y vuelve a ejecutar `register-native-host` (el modo por defecto conserva los IDs previos y añade el nuevo).

---

## Solución de problemas frecuentes

### Error `401` / `403` o repositorio restringido (`neuphonic/neutts-mini-1`)
- Visita https://huggingface.co/neuphonic/neutts-mini-1, inicia sesión en Hugging Face y acepta la licencia del modelo.
- En tu terminal ejecuta `hf auth login` (o exporta la variable de entorno `HF_TOKEN`).
- Completa la descarga con:
  ```bash
  cd server && uv run stood-dub-models --skip-whisper --no-translation-pair
  ```

### El puerto `8765` ya está en uso
- Comprueba si ya hay una instancia de Stood Dub corriendo (`curl http://127.0.0.1:8765/health`) o detén el servicio con `stop.sh` / `stop.bat`.
- Si otro programa usa `8765`, reinstala o arranca usando otro puerto (`--port 8766` / `-Port 8766`) y actualiza la URL en la extensión.

### `uv` no se reconoce en el `PATH`
- En **Linux**, añade `~/.local/bin` a tu `PATH` o abre una nueva terminal tras ejecutar `install.sh`.
- En **Windows**, cierra y vuelve a abrir PowerShell/CMD tras ejecutar `install.bat` para que se recargue `%USERPROFILE%\.local\bin`.

### Bloqueo de scripts por `ExecutionPolicy` en Windows
- Usa siempre `server\scripts\install.bat` (doble clic) o invoca PowerShell con `-ExecutionPolicy Bypass`, ya que no modifica la política global del sistema.

### Rendimiento lento o consumo elevado de CPU/RAM
- Prueba con un modelo Whisper más ligero (`--whisper-model base` o `--whisper-model tiny`) en lugar de `small`.
- Puedes ajustar `idle_unload_seconds` (por ejemplo `60` s) vía `STOOD_DUB_IDLE_UNLOAD_SECONDS` o `PATCH /config` para liberar memoria antes tras cada sesión.

---

## Uso manual, API y CLI

### Arrancar manualmente sin scripts

```bash
cd server
HF_HUB_OFFLINE=1 uv run stood-dub-server --host 127.0.0.1 --port 8765 --profile cpu-fast --whisper-model small --idle-unload-seconds 300
```

Variables de entorno soportadas: `STOOD_DUB_HOST`, `STOOD_DUB_PORT`, `STOOD_DUB_PROFILE`, `STOOD_DUB_WHISPER_MODEL`, `STOOD_DUB_CPU_THREADS`, `STOOD_DUB_MODELS_DIR`, `STOOD_DUB_SOURCE_LANG`, `STOOD_DUB_TARGET_LANG`, `STOOD_DUB_VAD_THRESHOLD`, `STOOD_DUB_REF_MIN_SECONDS`, `STOOD_DUB_MAX_QUEUE_SEGMENTS`, `STOOD_DUB_IDLE_UNLOAD_SECONDS`, `STOOD_DUB_LOW_VRAM`, `STOOD_DUB_CONTEXT_SEGMENTS`.

### Perfiles de Alta Calidad en GPU (opcional, NVIDIA CUDA)

El entorno por defecto (`uv sync`) sigue siendo 100 % CPU ligero sin PyTorch ni CUDA (`--profile cpu-fast`). Para equipos con GPU NVIDIA compatible (CUDA 12.x), los runtimes pesados se instalan mediante el extra opcional `gpu`:

```bash
cd server
uv sync --extra gpu
```

*(Los modelos de STT y traducción GPU son 100 % anónimos con licencia MIT/Apache 2.0 y no requieren `HF_TOKEN`. La clonación de voz en los tres perfiles usa `neuphonic/neutts-mini-1` en CPU.)*

```bash
# Verificar y descargar modelos GPU sin HF_TOKEN
env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN uv run stood-dub-models --profile gpu-balanced --check --json
env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN uv run stood-dub-models --profile gpu-balanced
env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN uv run stood-dub-models --profile gpu-quality

# Arrancar servidor en GPU (residente por defecto; --low-vram auto activa descarga por etapa si VRAM libre < 7.5 GiB)
uv run stood-dub-server --profile gpu-quality --low-vram auto
uv run stood-dub-server --profile gpu-balanced --low-vram on
```

- **Gestión de VRAM:** por defecto los 3 modelos permanecen residentes en VRAM durante la sesión para máxima velocidad. Con `--low-vram on` (o `auto` cuando VRAM libre `< 7.5 GiB`), el servidor descarga cada backend al terminar su etapa (`STT → unload → Translate → unload → TTS`) conservando la referencia vocal en CPU para no perder la clonación.
- **Liberación total en reposo:** `POST /models/unload` y el temporizador `idle_unload_seconds` descargan los 3 modelos GPU y llaman a `torch.cuda.empty_cache()` / `ipc_collect()`.
- **Contexto conversacional:** `STOOD_DUB_CONTEXT_SEGMENTS` (por defecto `4`, rango `0..8`) pasa las últimas frases de la sesión al traductor LLM local (`Qwen3-4B-GGUF` en `gpu-balanced`, `Qwen2.5-7B-Instruct-GGUF` en `gpu-quality`) y limpia automáticamente bloques `<think>...</think>`.

### Diagnóstico de hardware y perfiles

```bash
cd server
uv run stood-dub-hardware          # Resumen legible (CPU, RAM, GPU/VRAM y perfil recomendado)
uv run stood-dub-hardware --json   # Salida JSON estable para scripts e instaladores
```

### API REST

| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/health` | Estado, versión, perfil activo/recomendado, latencia esperada, resumen de hardware, sesiones activas, RSS (MiB), modelos cargados, formato de audio e info de reposo (`idle_unload_seconds`, `idle_seconds`, `last_unload_at`). |
| `GET` | `/capabilities` | Informe completo de hardware detectado (CPU, RAM, GPUs), perfil activo, perfil recomendado y catálogo de perfiles (`cpu-fast`, `gpu-balanced`, `gpu-quality`) con requisitos y disponibilidad. |
| `GET` | `/models` | Perfil activo, perfiles disponibles, idiomas soportados (9), tamaños Whisper disponibles, estado en RAM y repos cacheados. |
| `POST` | `/models/unload` | Libera modelos de RAM si no hay sesiones activas (`200`); devuelve `409` si hay sesiones en curso. |
| `GET` | `/config` | Configuración actual del servidor. |
| `PATCH` | `/config` | Actualiza idiomas por defecto, Whisper, parámetros VAD, cola o `idle_unload_seconds`. |
| `GET` | `/sessions` | Inspección de sesiones activas en streaming. |
| `DELETE` | `/sessions/{session_id}` | Cancela y cierra limpiamente una sesión activa. |

### Protocolo WebSocket (`/ws/dub`)

- **Cliente → Servidor (binario):** PCM `int16` little-endian (`pcm_s16le`), mono, `16000 Hz`.
- **Servidor → Cliente (binario):** PCM doblado `int16` little-endian (`pcm_s16le`), mono, `24000 Hz` (enviado tras su frame JSON `segment`).
- **Mensajes de control JSON:** `start`, `config`, `recapture_reference`, `flush`, `ping`, `cancel`/`stop` (cliente → servidor); `ready`, `reference_ready`, `segment`, `status`, `pong`, `error` (servidor → cliente).

CORS permite `http://127.0.0.1:*`, `http://localhost:*` y `chrome-extension://*`.

### Cliente de streaming y CLI offline

```bash
# Cliente de prueba de streaming (60 s en tiempo real)
cd server
uv run stood-dub-client ../android/.neutts-build/neutts/samples/jo.wav \
  --url ws://127.0.0.1:8765/ws/dub \
  --source-lang en --target-lang es \
  --duration 60 --realtime \
  --output out/stream_60s_es.wav \
  --report-json out/stream_60s_report.json

# Pipeline offline (Fase 13)
HF_HUB_OFFLINE=1 uv run stood-dub <entrada.wav_o_mp4> \
  --source-lang en --target-lang es \
  --whisper-model base \
  --output out/dub_es.wav
```

---

## Arquitectura

- `src/stood_dub/audio.py` — Decodificación PyAV, remuestreo, mezcla con fades/limitación y escritura WAV.
- `src/stood_dub/vad.py` — Silero VAD ONNX Runtime y extracción automática de referencia de voz (5–10 s).
- `src/stood_dub/streaming_vad.py` — VAD incremental por bloques con estado LSTM aislado por sesión.
- `src/stood_dub/stt.py` — Wrapper `faster-whisper` CPU `int8`.
- `src/stood_dub/translator.py` — Traductor CTranslate2 + `ct2fast-opus-mt-*` + `sentencepiece` con pivote en inglés.
- `src/stood_dub/tts.py` — Wrapper `NeuTTSMini` CPU con caché de voz clonada por sesión.
- `src/stood_dub/vram.py` — Utilidades perezosas de detección CUDA, consulta de VRAM usada/libre, modo *low-VRAM* y liberación `release_cuda_memory()`.
- `src/stood_dub/gpu_stt.py` — Backend `GPUTranscriber` (`faster-whisper` CUDA `int8_float16`, descarga anónima).
- `src/stood_dub/gpu_translator.py` — Backend `GPUContextualTranslator` (`llama-cpp-python` GGUF `Q4_K_M` con ventana de contexto y limpieza de `<think>`).
- `src/stood_dub/engine.py` — Registro de modelos, executor serializado, modo *low-VRAM*, descarga en reposo (`unload_models`) y lectura de RSS.
- `src/stood_dub/session.py` — Ciclo de vida por sesión, captura inicial de referencia, backpressure y cancelación.
- `src/stood_dub/api.py` — Endpoints REST, monitor `IdleUnloadMonitor` y handler WebSocket `/ws/dub`.
- `src/stood_dub/models_cli.py` — Utilidad `stood-dub-models` de diagnóstico y predescarga controlada.
- `src/stood_dub/native_host.py` — Native Messaging Host one-shot (`stood-dub-native-host`) para `version`, `status`, `start` y `stop`.
- `src/stood_dub/native_host_register.py` — Registro/desregistro multi-navegador (`stood-dub-register-host`) sin privilegios de administrador.
- `src/stood_dub/server_cli.py` — Punto de entrada `stood-dub-server`.
- `src/stood_dub/cli.py` — CLI offline `stood-dub`.
- `src/stood_dub/stream_client.py` — Cliente de prueba `stood-dub-client`.
- `scripts/` — Instaladores y gestión de servicio ligero para Linux (`.sh`) y Windows (`.ps1`/`.bat`).

## Tests

```bash
cd server
uv run pytest -v
```
