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
- [ ] **Descarga 100 % anónima de perfiles GPU:** ejecutar `stood-dub-models --profile gpu-balanced` y `--profile gpu-quality` con `env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN` (sin credenciales de Hugging Face) verificando descarga limpia o reutilización de caché local.
- [ ] **Streaming E2E en `gpu-quality`:** arrancar `stood-dub-server --profile gpu-quality` en entorno GPU, verificar `GET /health` y `GET /capabilities` (`active_profile: "gpu-quality"`, `available: true`), ejecutar `stood-dub-client` con clip de prueba (`jo.wav` / `dave.wav`) y registrar tiempos por etapa (`stt_s`, `translate_s`, `tts_s`, `total_s` ≤ 10–20 s).
- [ ] **Streaming E2E en `gpu-balanced`:** repetir prueba de streaming en `stood-dub-server --profile gpu-balanced` y registrar tiempos por etapa y coherencia de traducción/voz.
- [ ] **Verificación de liberación completa de VRAM (`nvidia-smi`):** medir VRAM del proceso con `nvidia-smi` tras procesar audio, invocar `POST /models/unload` (y/o esperar `idle_unload_seconds`) y comprobar con `nvidia-smi` que la VRAM vuelve al nivel base (liberación completa de los modelos GPU).
- [ ] **Comprobación de regresión en `cpu-fast`:** verificar que `stood-dub-server --profile cpu-fast` sigue arrancando y respondiendo igual que en la Fase 23.

## Checklist de preparación para merge
- [ ] `server/pyproject.toml` mantiene `[project].dependencies` libre de PyTorch/CUDA y declara `[project.optional-dependencies] gpu`.
- [ ] Backends GPU (`gpu_stt.py`, `gpu_translator.py`, `gpu_tts.py`) y `vram.py` cumplen los contratos de `backends.py` con imports perezosos.
- [ ] `ProfileRegistry` registra `gpu-balanced` y `gpu-quality` con detección real de disponibilidad y mensajes claros cuando faltan dependencias o CUDA.
- [ ] `DubbingSession` pasa contexto de 3–5 frases al traductor y `SharedDubbingEngine` soporta modo residente + *low-VRAM* (`auto`/`on`/`off`) + liberación total de VRAM en reposo.
- [ ] `stood-dub-models --profile` descarga y verifica modelos GPU con `token=False` estricto.
- [ ] `server/README.md` actualizado con documentación del extra `gpu`, perfiles GPU, `--low-vram` y descarga anónima.
- [ ] `cd server && uv run pytest -v` pasa al 100 % en entorno CPU base.
- [ ] Pruebas E2E reales en RTX 4090 completadas y evidencias registradas abajo.
- [ ] `git status --short` limpio de archivos temporales o cachés.

## Evidencias de implementación
*(Pendiente de completar durante la implementación y validación de la Fase 24.)*
