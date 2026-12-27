# Plan de Implementación — Fase 24: Backends de Alta Calidad en GPU, gestión de VRAM y descarga anónima (`server/`)

## Orden de ejecución y tareas

### 1. Declarar extra opcional `gpu` en `server/pyproject.toml` y módulo `vram.py`
- Añadir `[project.optional-dependencies]` en `server/pyproject.toml` con el extra `gpu` (`torch`, `llama-cpp-python`, `qwen-tts`, `transformers==4.57.3`, `nvidia-cublas-cu12`, `nvidia-cudnn-cu12`), sin modificar `[project].dependencies` para que `uv sync` siga siendo 100 % CPU ligero.
- Crear `server/src/stood_dub/vram.py` con utilidades libres de dependencias duras (imports perezosos):
  - `check_gpu_runtime_availability() -> tuple[bool, str | None]`: verifica si `torch` (con `torch.cuda.is_available()`), `llama_cpp` y `qwen_tts` están disponibles, devolviendo un motivo claro y accionable si falta alguno o si no hay CUDA.
  - `get_vram_usage_mb() -> dict[str, float] | None`: consulta VRAM asignada/reservada (`torch.cuda`) o vía `nvidia-smi` de forma segura (sin fallar en CPU).
  - `get_free_vram_mb() -> float | None`: devuelve VRAM libre en MiB para la decisión automática de *low-VRAM* (`< 7680 MiB` = `7.5 GB`).
  - `release_cuda_memory() -> None`: ejecuta `gc.collect()` y, si `torch` y CUDA están disponibles, `torch.cuda.empty_cache()` y `torch.cuda.ipc_collect()` (best-effort sin lanzar excepciones).

### 2. Implementar backend STT en GPU (`server/src/stood_dub/gpu_stt.py`)
- Implementar `GPUTranscriber` cumpliendo el protocolo `STTBackend` (`device="cuda"`, `is_loaded`, `transcribe`, `transcribe_reference`, `unload`).
- Aceptar `model_repo` (`mobiuslabsgmbh/faster-whisper-large-v3-turbo` para `gpu-balanced`, `Systran/faster-whisper-large-v3` para `gpu-quality`), `compute_type="int8_float16"`, `models_dir` y descarga/resolución explícita con `token=False` vía `huggingface_hub.snapshot_download`.
- Implementar `unload() -> bool` liberando la instancia de `WhisperModel` y llamando a `release_cuda_memory()`.

### 3. Implementar backend de traducción contextual LLM en GPU (`server/src/stood_dub/gpu_translator.py`)
- Implementar `GPUContextualTranslator` cumpliendo el protocolo `TranslatorBackend` (`device="cuda"`, `is_loaded`, `translate(text, source_lang, target_lang, *, context=None)`, `unload`).
- Definir catálogo de modelos GGUF aprobados (`Qwen/Qwen3-4B-GGUF` `Q4_K_M` para `gpu-balanced` y `Qwen/Qwen2.5-7B-Instruct-GGUF` `Q4_K_M` para `gpu-quality`), resolviendo el/los archivos GGUF locales con descarga anónima (`token=False`) vía `huggingface_hub` (incluyendo soporte para modelos split como `qwen2.5-7b-instruct-q4_k_m-00001-of-00002.gguf` si aplica).
- Construir prompt de sistema conciso y determinista orientado a doblaje hablado en los 9 idiomas soportados, inyectando opcionalmente hasta 3–5 frases previas de `context` para coherencia de género, registro y modismos.
- Implementar postprocesado de salida que elimine bloques `<think>...</think>` (vacíos o con contenido), saltos de línea sobrantes y comillas envolventes, garantizando que nunca devuelva etiquetas internas al TTS.
- Implementar `unload() -> bool` invocando `close()` en la instancia `Llama` cuando exista, liberando la referencia y llamando a `release_cuda_memory()`.

### 4. Implementar backend TTS con clonación *zero-shot* en GPU (`server/src/stood_dub/gpu_tts.py`)
- Implementar `GPUQwenVoiceCloner` cumpliendo el protocolo `TTSBackend` (`device="cuda"`, `sample_rate`, `is_loaded`, `clone_speaker`, `synthesize`, `unload`).
- Aceptar `model_repo` (`Qwen/Qwen3-TTS-12Hz-0.6B-Base` para `gpu-balanced`, `Qwen/Qwen3-TTS-12Hz-1.7B-Base` para `gpu-quality`), cargando el modelo con `qwen_tts.Qwen3TTSModel.from_pretrained(...)` en CUDA (`bfloat16` / `float16`) desde snapshot descargado con `token=False`.
- Implementar `clone_speaker(ref_audio_path, ref_text) -> str` creando y cacheando el `voice_clone_prompt` por `speaker_id` para evitar recalcular el embedding vocal en cada segmento.
- Implementar `synthesize(text, *, target_lang=None, speaker=None) -> SynthesisResult` mapeando los 9 códigos ISO (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`) a los nombres de idioma de `Qwen3-TTS`, devolviendo audio `float32` mono y `sample_rate` coherente (24 kHz o remuestreo seguro si difiere).
- Implementar `unload() -> bool` limpiando caché de prompts y modelo GPU y llamando a `release_cuda_memory()`.

### 5. Integrar perfiles GPU, *low-VRAM* y contexto por sesión (`profiles.py`, `engine.py`, `session.py`, `api.py`, `server_cli.py`)
- En `profiles.py`:
  - Registrar fábricas dinámicas para `gpu-balanced` y `gpu-quality` condicionadas a una sonda de disponibilidad GPU inyectable (`gpu_probe` por defecto `check_gpu_runtime_availability`).
  - Mantener mensajes claros de `unavailable_reason` cuando falte el extra `gpu` o no haya CUDA.
- En `engine.py` y `server_cli.py`:
  - Añadir a `ServerConfig`:
    - `low_vram: str = "auto"` (`"auto"`, `"on"`, `"off"`, configurable vía `STOOD_DUB_LOW_VRAM` y `--low-vram` en `stood-dub-server`).
    - `translation_context_size: int = 4` (configurable vía `STOOD_DUB_CONTEXT_SEGMENTS`, acotado a `0..8`).
  - Actualizar `SharedDubbingEngine.process_segment(...)` para aceptar `context: Sequence[str] | None = None` y pasarlo a `self.translator.translate(..., context=context)`.
  - Implementar la lógica de *low-VRAM* en `SharedDubbingEngine`: cuando el perfil activo es GPU y el modo *low-VRAM* está activo (`"on"`, o `"auto"` con VRAM libre `< 7680 MiB`), descargar secuencialmente los backends entre etapas (`STT` → unload → `Translate` → unload → `TTS`) preservando el `speaker_id` / referencia de voz sin perder la clonación.
  - Asegurar que `unload_models()` descarga los 3 backends GPU y llama a `release_cuda_memory()`, liberando la VRAM en reposo y ante `POST /models/unload`.
  - Evitar fallos en `update_config()` cuando el `transcriber` activo es `GPUTranscriber` (sin atributo mutable `model_size` de `cpu-fast`).
- En `session.py`:
  - Mantener un deque acotado por sesión (`maxlen = engine.config.translation_context_size`) con los últimos pares/frases traducidas y pasarlo a `engine.process_segment(..., context=...)`; limpiar el buffer al resetear la sesión o al desconectar.
- En `api.py`:
  - Añadir `vram_used_mb` (float o `None`) en `GET /health` de forma 100 % retrocompatible.

### 6. Extender `stood-dub-models` para descarga anónima por perfil (`server/src/stood_dub/models_cli.py`)
- Añadir `--profile {cpu-fast,gpu-balanced,gpu-quality}` a `stood-dub-models` (por defecto `cpu-fast`).
- Implementar resolución, comprobación de caché (`--check`), estimación de disco y descarga 100 % anónima (`token=False` estricto) de los 3 repositorios de cada perfil GPU:
  - `gpu-balanced`: `mobiuslabsgmbh/faster-whisper-large-v3-turbo`, `Qwen/Qwen3-4B-GGUF` (`*Q4_K_M*.gguf`), `Qwen/Qwen3-TTS-12Hz-0.6B-Base`.
  - `gpu-quality`: `Systran/faster-whisper-large-v3`, `Qwen/Qwen2.5-7B-Instruct-GGUF` (`*q4_k_m*.gguf`), `Qwen/Qwen3-TTS-12Hz-1.7B-Base`.
- Asegurar que en modo `--json` el resumen incluya `profile`, estado de cada modelo GPU y si falta alguno, sin requerir nunca `HF_TOKEN`.

### 7. Escribir tests automatizados con mocks para CI sin GPU (`server/tests/`)
- `server/tests/test_gpu_backends.py`:
  - Verificar cumplimiento de protocolos `STTBackend`, `TranslatorBackend` y `TTSBackend` para los 3 backends GPU usando módulos/objetos simulados (sin requerir `torch`, `llama_cpp` ni `qwen_tts` instalados).
  - Verificar limpieza de `<think>...</think>`, formateo de prompt con contexto de 3–5 frases, mapeo de los 9 idiomas en `GPUQwenVoiceCloner`, llamadas con `token=False` y `unload()` llamando a `release_cuda_memory()`.
- `server/tests/test_vram_and_low_vram.py`:
  - Verificar decisión automática de *low-VRAM* (`free < 7680 MiB` → activo; `free >= 7680 MiB` → residente; override `on`/`off`).
  - Verificar secuencia de descarga por etapa en modo *low-VRAM* y liberación completa en `SharedDubbingEngine.unload_models()`.
  - Verificar que `DubbingSession` acumula y acota el contexto de frases previas y lo entrega a `translator.translate(..., context=...)`.
- Ampliar `server/tests/test_profiles_backends.py`, `test_models_cli.py` y `test_api.py`:
  - Registro dinámico de perfiles GPU con sonda `gpu_probe` simulada (`available=True` vs `available=False` con razón clara).
  - `stood-dub-models --profile gpu-balanced|gpu-quality --check --json` y descarga mockeada comprobando `token=False`.
  - Campo aditivo `vram_used_mb` en `GET /health` sin romper claves previas.

### 8. Documentación y validación E2E en GPU real (RTX 4090)
- Actualizar `server/README.md` con instrucciones de instalación GPU (`--extra gpu`), descarga anónima (`stood-dub-models --profile gpu-quality`), arranque (`stood-dub-server --profile gpu-quality`), modo `--low-vram` / `STOOD_DUB_LOW_VRAM` y gestión de VRAM.
- Ejecutar la suite completa `pytest` en el entorno CPU estándar (`cd server && uv run pytest -v`) verificando 0 regresiones.
- Crear/usar entorno aislado con el extra `gpu` en la RTX 4090 local y ejecutar validación E2E real:
  - Descarga/verificación anónima (`env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN`) con `stood-dub-models --profile gpu-balanced` y `gpu-quality`.
  - Streaming real con `stood-dub-server --profile gpu-quality` y `--profile gpu-balanced` + `stood-dub-client` midiendo latencia por etapa (`stt_s`, `translate_s`, `tts_s`, `total_s`).
  - Medición de VRAM con `nvidia-smi` antes, durante y después de `POST /models/unload` confirmando liberación de VRAM.
- Registrar todas las evidencias medidas en `validation.md`.
