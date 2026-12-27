# Requisitos — Fase 24: Backends de Alta Calidad en GPU, gestión de VRAM y descarga anónima (`server/`)

## Contexto
Esta especificación corresponde a la **Fase 24** (bloque *Exploración y evolución — Perfiles de Alta Calidad en GPU (Servidor Adaptativo)*) definida en `specs/roadmap.md`.

Tras validar y aprobar los modelos open-source GPU sin tokens en la Fase 22 (`docs/gpu-models-benchmark.md`, `specs/tech-stack.md`) y construir la arquitectura modular multi-perfil con detección de hardware en la Fase 23 (`hardware.py`, `backends.py`, `profiles.py`), el servidor local (`server/`) está listo para incorporar los motores reales de **Alta Calidad en GPU** para los perfiles `gpu-balanced` (`6–8 GB VRAM`) y `gpu-quality` (`≥ 12 GB VRAM`).

El objetivo de esta fase es implementar los tres backends GPU (STT, traducción contextual con LLM local y TTS clonado *zero-shot* con `Qwen3-TTS`), dotar a `stood-dub-models` de descarga 100 % anónima por perfil (`token=False`), gestionar estrictamente la memoria VRAM (incluyendo modo *low-VRAM* opcional/automático y liberación total en reposo) y validar el flujo completo tanto con tests automatizados con mocks (CI sin GPU) como con pruebas E2E reales en la RTX 4090 local, manteniendo el perfil `cpu-fast` intacto.

## Alcance
- **Declaración de dependencias GPU opcionales (`server/pyproject.toml`):**
  - Mantener `[project].dependencies` 100 % CPU ligero (sin PyTorch, sin CUDA, sin `llama-cpp-python`, sin `qwen-tts`), de modo que `uv sync` por defecto siga instalando el servidor CPU mínimo.
  - Añadir un extra opcional `[project.optional-dependencies] gpu = [...]` con los runtimes CUDA aprobados en `specs/tech-stack.md`: `torch` (CUDA 12.x), `llama-cpp-python`, `qwen-tts`, `transformers==4.57.3`, `nvidia-cublas-cu12` y `nvidia-cudnn-cu12` (alineado a CUDA 12.x para compatibilidad conjunta con `ctranslate2`).
  - Todas las importaciones de dependencias GPU en los módulos de backend serán perezosas (*lazy imports*) para que el paquete `stood_dub` arranque y pase todos sus tests sin el extra `gpu` instalado.
- **Backends de Alta Calidad en GPU (`server/src/stood_dub/gpu_stt.py`, `gpu_translator.py`, `gpu_tts.py`, `vram.py`):**
  - **`GPUTranscriber` (`STTBackend`):**
    - Usa `faster-whisper` con `device="cuda"` y `compute_type="int8_float16"`.
    - `gpu-balanced`: `mobiuslabsgmbh/faster-whisper-large-v3-turbo`.
    - `gpu-quality`: `Systran/faster-whisper-large-v3`.
    - Descarga y resolución local de snapshots con `token=False` explícito.
    - `unload()` libera el modelo, ejecuta `gc.collect()` y vacía caché CUDA.
  - **`GPUContextualTranslator` (`TranslatorBackend`):**
    - Usa `llama-cpp-python` (`Llama` con `n_gpu_layers=-1` por defecto, configurable) sobre modelos GGUF `Q4_K_M` descargados anónimamente (`token=False`).
    - `gpu-balanced`: `Qwen/Qwen3-4B-GGUF` (`Qwen3-4B-Q4_K_M.gguf`).
    - `gpu-quality`: `Qwen/Qwen2.5-7B-Instruct-GGUF` (`qwen2.5-7b-instruct-q4_k_m*.gguf` / archivo split o único resuelto dinámicamente desde el repo).
    - Soporta los 9 idiomas objetivo (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`) mediante traducción directa sin pivote obligatorio por inglés.
    - Aprovecha el parámetro `context: Sequence[str] | None` con una ventana deslizante de las **últimas 3–5 frases traducidas/originales por sesión** para mantener coherencia de género, trato y modismos.
    - Limpia de forma determinista posibles bloques `<think>...</think>` (especialmente en `Qwen3-4B`) y prefijos/comillas redundantes para entregar únicamente la traducción limpia.
    - `unload()` cierra explícitamente la instancia `Llama` (`close()`), libera referencias, llama a `gc.collect()` y vacía caché CUDA.
  - **`GPUQwenVoiceCloner` (`TTSBackend`):**
    - Usa `qwen-tts` (`Qwen3TTSModel`) sobre PyTorch CUDA (`bfloat16` / `float16`).
    - `gpu-balanced`: `Qwen/Qwen3-TTS-12Hz-0.6B-Base`.
    - `gpu-quality`: `Qwen/Qwen3-TTS-12Hz-1.7B-Base`.
    - Implementa `clone_speaker(ref_audio_path, ref_text)` generando/almacenando en caché el prompt de clonación de voz reutilizable por locutor, y `synthesize(text, target_lang=..., speaker=...)` devolviendo `SynthesisResult` remuestreado o declarado a la frecuencia nativa de salida (`sample_rate`, 24 kHz compatible con el pipeline actual).
    - Mapeo explícito de los 9 códigos de idioma de Stood Dub (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`) a los nombres de idioma esperados por `Qwen3-TTS`.
    - `unload()` libera el modelo, limpia la caché de prompts/locutores en GPU, ejecuta `gc.collect()` y `torch.cuda.empty_cache()` / `torch.cuda.ipc_collect()`.
- **Registro dinámico de perfiles GPU y disponibilidad real (`profiles.py`):**
  - Registrar las fábricas de `gpu-balanced` y `gpu-quality` en `ProfileRegistry` comprobando la disponibilidad real del entorno (dependencias GPU instalables/importables + CUDA disponible o sonda inyectable para tests).
  - Cuando falten dependencias GPU (entorno CPU estándar) o no haya GPU CUDA, `is_available("gpu-balanced")` / `is_available("gpu-quality")` devolverá `False` con un `unavailable_reason` claro y accionable (indicando qué dependencia falta o que no se detectó CUDA y sugiriendo `--extra gpu` o `--profile cpu-fast`).
  - Cuando el entorno GPU esté listo, `GET /capabilities` y `stood-dub-hardware --json` anunciarán `available: true` para los perfiles GPU soportados.
- **Gestión de VRAM, modo *low-VRAM* y contexto por sesión (`vram.py`, `engine.py`, `session.py`):**
  - Utilidad centralizada `vram.py` para liberar memoria CUDA de forma segura (`release_cuda_memory()`, consulta de VRAM libre/usada con fallback limpio cuando no hay `torch`/CUDA).
  - **Modo residente por defecto:** los 3 modelos permanecen cargados en VRAM durante la sesión activa para máxima velocidad (`8+ GB` en `gpu-balanced` y `≥ 12 GB` en `gpu-quality`).
  - **Modo *low-VRAM* opcional/automático:** configurable vía `ServerConfig.low_vram: bool | None` (`STOOD_DUB_LOW_VRAM=auto|1|0`, `--low-vram` en `stood-dub-server`). En modo `auto`, si el perfil activo es GPU y la VRAM libre detectada al arrancar/procesar es `< 7.5 GB` (`7680 MiB`), descarga automáticamente los backends pesados entre etapas (`STT → unload → Translate → unload → TTS`) para evitar OOM en tarjetas de `6 GB`.
  - **Contexto conversacional por sesión:** `DubbingSession` mantiene un buffer acotado (por defecto últimas `4` frases, rango 3–5 configurable) y lo pasa a `engine.process_segment(..., context=...)` → `translator.translate(..., context=...)`. El historial se limpia al cerrar la sesión o al reiniciar referencia.
  - **Liberación total de VRAM en reposo:** `SharedDubbingEngine.unload_models()` (disparado por `IdleUnloadMonitor` o `POST /models/unload`) descarga los 3 backends GPU, limpia buffers CUDA y libera VRAM por completo, verificable mediante `nvidia-smi`.
  - **Telemetría aditiva de VRAM en `/health`:** añadir `vram_used_mb` (o `None` en CPU) de forma retrocompatible.
- **Descarga 100 % anónima y verificación en `stood-dub-models` (`models_cli.py`):**
  - Añadir flag `--profile {cpu-fast,gpu-balanced,gpu-quality}` a `stood-dub-models` (manteniendo `cpu-fast` por defecto para 100 % retrocompatibilidad).
  - Descargar los modelos GPU del perfil seleccionado pasando `token=False` explícitamente a `huggingface_hub` (`snapshot_download` / `hf_hub_download`) para garantizar que nunca depende de `HF_TOKEN` ni de sesión autenticada.
  - Validar caché local, tamaño estimado en disco y estado por modelo en `stood-dub-models --check --profile <id>` y `--json`.

## Fuera de alcance
- Soporte de `Chatterbox Multilingual` (`chatterbox-tts`) como backend de producción en esta fase (excluido por incompatibilidad de versión de `transformers` con `qwen-tts` documentada en la Fase 22).
- Soporte de aceleración AMD ROCm o Vulkan (solo NVIDIA CUDA; Vulkan/ROCm siguen como hoja de ruta futura).
- Cambios en el instalador gráfico Go + Fyne (`installer/`) o en los scripts `install.sh` / `install.ps1` (corresponde a la **Fase 25**).
- Cambios en la extensión Chromium (`extension/`) o sincronización de largo retardo 10–20 s (corresponde a la **Fase 26**).
- Cambios en Android (`android/`).
- Cambio de perfil en caliente vía `PATCH /config` (el perfil sigue fijándose al arrancar el servidor).

## Decisiones
1. **Empaquetado de dependencias GPU:** Se declaran como extra opcional `[project.optional-dependencies] gpu` en `server/pyproject.toml`, manteniendo `[project].dependencies` y `uv sync` por defecto 100 % CPU ligero sin PyTorch ni CUDA.
2. **Gestión de VRAM y traductor por defecto en `gpu-quality`:** Los 3 modelos GPU se mantienen residentes en VRAM por defecto para minimizar latencia, con un modo *low-VRAM* (`auto` cuando VRAM libre `< 7.5 GB` o forzado vía `STOOD_DUB_LOW_VRAM=1` / `--low-vram`) que descarga/carga secuencialmente por etapa para tarjetas de 6 GB. `gpu-quality` utiliza `Qwen/Qwen2.5-7B-Instruct-GGUF` (`Q4_K_M`) como traductor por defecto (0 tags `<think>` y mejor naturalidad con contexto en la Fase 22) con ventana de contexto de 3–5 frases por sesión.
3. **Alcance de `stood-dub-models` y TTS GPU:** Se añade `--profile` a `stood-dub-models` con `token=False` estricto y verificación de caché/espacio, centrando el TTS GPU exclusivamente en `Qwen3-TTS` (`0.6B-Base` en `gpu-balanced`, `1.7B-Base` en `gpu-quality`) sin incluir `Chatterbox`.
4. **Nivel de validación:** Se exigirá suite `pytest` completa con mocks (ejecutable en CI sin GPU dentro del `.venv` CPU estándar) más validación E2E real en la RTX 4090 local probando `gpu-quality` y `gpu-balanced` en streaming real, descarga anónima (`env -u HF_TOKEN`) y verificación de liberación completa de VRAM vía `nvidia-smi` tras `POST /models/unload`.

## Restricciones
- **Gobernanza de stack (`specs/tech-stack.md`):** Solo se utilizan los modelos y runtimes aprobados en la Fase 22 (`faster-whisper` CUDA, `llama-cpp-python` GGUF, `qwen-tts` / `PyTorch` CUDA 12.x).
- **Entorno CPU intacto:** Un usuario que ejecute `uv sync` y `uv run pytest` sin `--extra gpu` no debe descargar ni requerir PyTorch, CUDA, `llama-cpp-python` ni `qwen-tts`, y el perfil `cpu-fast` debe comportarse de forma idéntica a la Fase 23.
- **Descarga 100 % anónima:** Todas las descargas de modelos GPU deben funcionar sin `HF_TOKEN` ni `HUGGING_FACE_HUB_TOKEN` (forzando `token=False` en `huggingface_hub`).
- **Privacidad y ejecución local (`specs/constitution.md`):** Cero llamadas externas salvo la descarga anónima inicial de pesos desde Hugging Face cuando no están en caché local; en modo `HF_HUB_OFFLINE=1` con modelos cacheados, el servidor funciona 100 % offline.
- **Serialización de inferencia GPU:** Mantener la serialización segura de acceso a los modelos en el hilo dedicado de `SharedDubbingEngine` para evitar condiciones de carrera y picos concurrentes de VRAM.

## Entregables
- `server/pyproject.toml`: extra opcional `gpu` con las dependencias CUDA 12.x aprobadas, manteniendo `dependencies` base intactas.
- `server/src/stood_dub/vram.py`: helpers de gestión/liberación de VRAM (`release_cuda_memory`, detección de disponibilidad de dependencias GPU y consulta de VRAM usada/libre).
- `server/src/stood_dub/gpu_stt.py`: backend `GPUTranscriber` (`STTBackend`) sobre `faster-whisper` CUDA (`int8_float16`).
- `server/src/stood_dub/gpu_translator.py`: backend `GPUContextualTranslator` (`TranslatorBackend`) sobre `llama-cpp-python` GGUF con contexto de frases previas y limpieza de `<think>`.
- `server/src/stood_dub/gpu_tts.py`: backend `GPUQwenVoiceCloner` (`TTSBackend`) sobre `qwen-tts` (`0.6B-Base` / `1.7B-Base`) con caché de locutor clonado.
- Actualización de `server/src/stood_dub/profiles.py`, `engine.py`, `session.py`, `api.py`, `server_cli.py` y `models_cli.py` para registrar los perfiles GPU, gestionar *low-VRAM* y contexto por sesión, exponer `vram_used_mb` y descargar/verificar modelos GPU anónimamente con `--profile`.
- Tests unitarios en `server/tests/` (`test_gpu_backends.py`, `test_vram_and_low_vram.py`, ampliación de `test_models_cli.py`, `test_profiles_backends.py`, `test_session.py` y `test_api.py`), todos ejecutables sin GPU ni dependencias GPU instaladas.
- Actualización de `server/README.md` documentando la instalación con `--extra gpu`, `stood-dub-models --profile`, `--profile gpu-balanced|gpu-quality`, `--low-vram` / `STOOD_DUB_LOW_VRAM` y gestión de VRAM.

## Supuestos abiertos
- La compatibilidad exacta de ruedas precompiladas de `llama-cpp-python` con CUDA 12.x en Windows (`win_amd64`) se resolverá y empaquetará en el instalador de la Fase 25; en esta fase se documenta el índice/rueda CUDA 12.x usado para Linux x86_64 y se mantiene `pyproject.toml` limpio y portable.
