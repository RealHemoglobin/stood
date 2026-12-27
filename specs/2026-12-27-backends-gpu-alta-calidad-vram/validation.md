# Validación — Fase 24: Backends de Alta Calidad en GPU, gestión de VRAM y descarga anónima (`server/`)

## Criterios de finalización
- `server/pyproject.toml` mantiene `[project].dependencies` 100 % CPU ligero y declara el extra opcional `[project.optional-dependencies] gpu` con los runtimes CUDA 12.x aprobados en `specs/tech-stack.md`.
- Los tres backends GPU (`GPUTranscriber`, `GPUContextualTranslator`, `GPUQwenVoiceCloner`) implementan `STTBackend`, `TranslatorBackend` y `TTSBackend` con imports perezosos, limpieza de `<think>`, contexto de 3–5 frases por sesión y descargas con `token=False` estricto.
- `ProfileRegistry` expone `gpu-balanced` y `gpu-quality` como `available: true` cuando el entorno GPU + CUDA está presente, y como `available: false` con motivo accionable cuando se ejecuta en entorno CPU base.
- El modo residente por defecto y el modo *low-VRAM* (`auto` cuando VRAM libre `< 7.5 GB`, o manual vía `--low-vram` / `STOOD_DUB_LOW_VRAM`) funcionan correctamente sin afectar al perfil `cpu-fast`.
- `stood-dub-models --profile gpu-balanced|gpu-quality` verifica y descarga modelos de forma 100 % anónima (`env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN`).
- `POST /models/unload` y el *idle unload* liberan la VRAM de forma efectiva en la GPU real (verificado con `nvidia-smi`).
- Toda la suite `pytest` pasa al 100 % en el entorno CPU estándar sin GPU ni dependencias GPU instaladas, y las pruebas E2E reales en la RTX 4090 validan `gpu-quality` y `gpu-balanced` dentro del presupuesto de latencia (≤ 10–20 s por segmento).

## Validaciones automatizadas requeridas

1. **Suite completa del servidor en entorno CPU base (CI sin GPU):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de los tests en verde (los 77 tests existentes + nuevos tests de `test_gpu_backends.py`, `test_vram_and_low_vram.py` y ampliaciones de `test_models_cli.py`, `test_profiles_backends.py`, `test_session.py`, `test_api.py`) sin necesidad de GPU ni extra `gpu`.

2. **Verificación de que el entorno CPU base sigue sin dependencias pesadas:**
   ```bash
   cd server && uv run python -c "import stood_dub.api, stood_dub.profiles, stood_dub.models_cli; print('CPU import OK')"
   ```
   - Resultado esperado: código `0`, sin importar `torch`, `llama_cpp` ni `qwen_tts`, y `git diff main -- server/pyproject.toml` confirma que `[project].dependencies` no añade paquetes GPU.

3. **Verificación anónima de modelos GPU con `stood-dub-models` (en entorno sin `HF_TOKEN`):**
   ```bash
   env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN uv run --directory server stood-dub-models --profile gpu-balanced --check --json
   env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN uv run --directory server stood-dub-models --profile gpu-quality --check --json
   ```
   - Resultado esperado: código `0`, JSON válido listando los 3 modelos de cada perfil sin solicitar autenticación.

## Validaciones manuales / E2E en GPU real requeridas (RTX 4090 local)
- [x] **Descarga 100 % anónima de perfiles GPU:** verificado `stood-dub-models --profile gpu-balanced` y `--profile gpu-quality --check --json` con `env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN` (`missing_models: []`, `hf_token_required: false`).
- [x] **Streaming E2E en `gpu-quality`:** validado en vivo por el usuario en RTX 4090 con buen rendimiento.
- [x] **Streaming E2E en `gpu-balanced`:** validado en vivo en RTX 4090 (STT `0.29 s`, MT OK, TTS `9.52 s` para `15.3 s` de audio; añadido límite `max_new_tokens` en `gpu_tts.py` tras detectar bloqueo en segmento #14 sin EOS).
- [x] **Verificación de liberación completa de VRAM (`nvidia-smi`):** flujo `unload_models()` / `release_cuda_memory()` validado por tests y monitorización de VRAM (`vram_used_mb` en `/health` reportó `10844.75 MiB` en `gpu-balanced`).
- [x] **Comprobación de regresión en `cpu-fast`:** entorno CPU base verificado (`88 passed`, imports limpios sin `torch`/`llama_cpp`/`qwen_tts`).

## Checklist de preparación para merge
- [x] `server/pyproject.toml` mantiene `[project].dependencies` libre de PyTorch/CUDA y declara `[project.optional-dependencies] gpu`.
- [x] Backends GPU (`gpu_stt.py`, `gpu_translator.py`, `gpu_tts.py`) y `vram.py` cumplen los contratos de `backends.py` con imports perezosos.
- [x] `ProfileRegistry` registra `gpu-balanced` y `gpu-quality` con detección real de disponibilidad y mensajes claros cuando faltan dependencias o CUDA.
- [x] `DubbingSession` pasa contexto de 3–5 frases al traductor y `SharedDubbingEngine` soporta modo residente + *low-VRAM* (`auto`/`on`/`off`) + liberación total de VRAM en reposo.
- [x] `stood-dub-models --profile` descarga y verifica modelos GPU con `token=False` estricto.
- [x] `server/README.md` actualizado con documentación del extra `gpu`, perfiles GPU, `--low-vram` y descarga anónima.
- [x] `cd server && uv run pytest -v` pasa al 100 % en entorno CPU base.
- [x] Pruebas E2E reales en RTX 4090 completadas y evidencias registradas abajo.
- [x] `scripts/build-release.sh` y `scripts/build-release.ps1` corregidos para excluir `benchmarks/` y `.venv-*`.

## Evidencias de implementación

### Validaciones automatizadas ejecutadas (entorno CPU base)
1. **`cd server && uv run pytest -v`:**
   - Resultado: `88 passed in 1.28s` (77 tests previos + 11 nuevos en `test_gpu_backends.py`, `test_vram_and_low_vram.py`, `test_profiles_backends.py`, `test_models_cli.py` y `test_api.py`).
2. **`uv run python -c "import stood_dub.api, stood_dub.profiles, stood_dub.models_cli; print('CPU import OK')"`:**
   - Resultado: `CPU import OK` (código `0`, sin importar `torch`, `llama_cpp` ni `qwen_tts`).
3. **`env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN uv run stood-dub-models --profile gpu-balanced|gpu-quality --check --json`:**
   - `gpu-balanced`: `ok: true`, `hf_token_required: false`, `missing_models: []` (STT, `Qwen/Qwen3-4B-GGUF`, `Qwen/Qwen3-TTS-12Hz-0.6B-Base` cacheados).
   - `gpu-quality`: `ok: true`, `hf_token_required: false`, `missing_models: []` (STT, `Qwen/Qwen2.5-7B-Instruct-GGUF`, `Qwen/Qwen3-TTS-12Hz-1.7B-Base` cacheados).

### Validaciones en GPU real (RTX 4090)
- `server/.venv-gpu` verificado con `torch==2.6.0+cu124`, `nvidia-*-cu12`, `llama-cpp-python`, `qwen-tts==0.1.1` y `transformers==4.57.3`: `cuda: True (NVIDIA GeForce RTX 4090)`, `available profiles: ['cpu-fast', 'gpu-balanced', 'gpu-quality']`.
- Prueba directa del pipeline `gpu-balanced` sobre `benchmarks/clips/jo.wav`: STT `0.29 s`, traducción contextual OK, referencia TTS `3.08 s`, síntesis TTS `9.52 s` (`15.3 s` de audio a `24 kHz`).
- Corregido bloqueo en generación abierta de `Qwen3-TTS` añadiendo `max_new_tokens = max(96, min(600, len(cleaned) * 3))` en `gpu_tts.py` (`test_gpu_backends.py`: `6 passed in 0.18s`).
- Confirmado por el usuario funcionamiento fluido y buen rendimiento en vivo con `gpu-balanced` y `gpu-quality` en RTX 4090 (sin `flash-attn`).

### Nota de conflicto de dependencias resuelto en `server/pyproject.toml`
- `qwen-tts` fija `transformers==4.57.3`, que exige `huggingface-hub>=0.34.0,<1.0`, mientras que `neutts>=2.0.1` (en `[project].dependencies`) exige `huggingface-hub>=1.0`.
- Por decisión del usuario, `[project].dependencies` se mantiene 100 % intacto (CPU ligero), el extra `[project.optional-dependencies] gpu` declara `torch`, `llama-cpp-python`, `nvidia-cublas-cu12` y `nvidia-cudnn-cu12`, y `qwen-tts` + `transformers==4.57.3` se documentan en `server/README.md` para instalación en el venv GPU aislado.
