# Validación — Fase 22: Investigación, benchmark y selección de modelos Open-Source de Alta Calidad (GPU, sin tokens)

## Criterios de finalización
- Existe un entorno de benchmark reproducible y aislado en `server/benchmarks/` que no altera `server/pyproject.toml` ni introduce regresiones en el perfil CPU actual.
- Se ha completado la criba documentada de candidatos (licencia permisiva, descarga anónima verificada sin `HF_TOKEN` y soporte de los 9 idiomas de Stood Dub) y se han ejecutado benchmarks reales en la GPU local (RTX 4090) sobre los top 2–3 candidatos por etapa (STT, Traducción IA contextual y TTS clonado *zero-shot*).
- El informe `docs/gpu-models-benchmark.md` documenta la comparativa A/B (CPU actual vs. candidatos GPU), tiempos por etapa y E2E dentro del presupuesto objetivo (**≤ 10–20 s**), pico de VRAM, consumo de RAM, tamaño en disco, definición de los perfiles (`cpu-fast`, `gpu-balanced`, `gpu-quality`) y estrategia de aceleración (NVIDIA CUDA + análisis de viabilidad Vulkan/ROCm).
- Se ha verificado empíricamente la descarga 100 % anónima (sin `HF_TOKEN` ni credenciales en caché) de todos los modelos ganadores propuestos.
- El usuario ha revisado las muestras de audio A/B y el informe, y ha aprobado explícitamente los modelos y runtimes antes de actualizar `specs/tech-stack.md` y `specs/tech-stack.en.md`.
- `specs/tech-stack.md` y `specs/tech-stack.en.md` reflejan de forma coherente y bilingüe los runtimes y modelos GPU aprobados tras el visto bueno del usuario.

## Validaciones automatizadas requeridas

1. **No regresión del servidor CPU actual (`pytest`):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de los tests existentes en verde (`65 passed` o superior) sin cambios en `server/pyproject.toml`.

2. **Verificación de descarga 100 % anónima de los modelos ganadores:**
   ```bash
   env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN HF_HOME=/tmp/stood-anon-check uv run --project server/benchmarks python server/benchmarks/check_anonymous_download.py
   ```
   - Resultado esperado: código de salida `0`; todos los repositorios/archivos ganadores responden y se descargan sin autenticación ni formularios *gated*.

3. **Ejecución reproducible del benchmark y exportación de métricas JSON:**
   ```bash
   uv run --project server/benchmarks python server/benchmarks/run_benchmarks.py --summary
   ```
   - Resultado esperado: código de salida `0`, métricas registradas con latencia total E2E dentro del presupuesto (≤ 10–20 s) y picos de VRAM compatibles con `gpu-balanced` (≤ 6–8 GB) y `gpu-quality` (≤ 12–16 GB). *(El comando exacto se ajustará al nombre final del entrypoint en `server/benchmarks/`.)*

4. **Higiene de Git y exclusión de artefactos pesados:**
   ```bash
   git status --short
   ```
   - Resultado esperado: ningún peso de modelo, caché, `.venv` ni archivo `.wav` generado aparece rastreado o sin ignorar por Git.

## Validaciones manuales requeridas
- [x] **Escucha A/B en `EN → ES`:** aprobada por el usuario; `Qwen3-TTS` seleccionado como ganador principal para `gpu-balanced` y `gpu-quality`.
- [x] **Revisión multilingüe rápida (`ES → EN` y par extra `FR/JA → ES`):** validada en los clips `mateo` (`ES → EN`) y `juliette` (`FR → ES`).
- [x] **Revisión y aprobación del stack tecnológico:** el usuario aprobó los perfiles `gpu-balanced` y `gpu-quality` manteniendo `cpu-fast` intacto, y se actualizaron `specs/tech-stack.md` y `specs/tech-stack.en.md`.

## Checklist de preparación para merge
- [x] `server/benchmarks/` contiene scripts reproducibles y `README.md` de uso, completamente aislado de `server/pyproject.toml`.
- [x] `.gitignore` excluye salidas, cachés y entornos virtuales de `server/benchmarks/`.
- [x] `docs/gpu-models-benchmark.md` incluye matriz de criba, métricas medidas en RTX 4090, perfiles de hardware (`cpu-fast`, `gpu-balanced`, `gpu-quality`) y estrategia de aceleración (CUDA + viabilidad Vulkan/ROCm).
- [x] Descarga anónima sin `HF_TOKEN` verificada para todos los ganadores.
- [x] Validación A/B manual completada y aprobada por el usuario.
- [x] `specs/tech-stack.md` y `specs/tech-stack.en.md` actualizados tras aprobación explícita del usuario.
- [x] `cd server && uv run pytest -v` en verde al 100 % y `git status --short` limpio de artefactos pesados.

## Evidencias de implementación
- **No regresión servidor CPU (`cd server && uv run pytest -v`):** `67 passed in 1.92s` (sin cambios en `server/pyproject.toml`).
- **Descarga 100 % anónima (`check_anonymous_download.py` con `HF_TOKEN`/`HUGGING_FACE_HUB_TOKEN` ausentes y `HF_HOME=/tmp/stood-anon-check`):** código `0`, **8/8 repositorios** preseleccionados respondieron `gated=False` y `HTTP 200` en sus pesos (`server/benchmarks/outputs/anonymous_check.json`).
- **Descartes documentados en criba:**
  - `Systran/faster-whisper-large-v3-turbo` → `HTTP 401` anónimo (sustituido por `mobiuslabsgmbh/faster-whisper-large-v3-turbo`, MIT, `gated=False`).
  - `google/translategemma-4b-it` → `gated=manual` (licencia Gemma).
  - `tencent/HY-MT1.5-*-GGUF` → Tencent HY Community License (excluye UE, Reino Unido y Corea del Sur).
  - `NLLB-200-distilled-1.3B` → `CC-BY-NC-4.0`.
  - `Qwen/Qwen2.5-3B-Instruct-GGUF` → licencia `other` (Research).
  - `FunAudioLLM/Fun-CosyVoice3-0.5B-2512` → falta portugués (`pt`).
  - `Zyphra/Zonos-v0.1-transformer` → cobertura incompleta de los 9 idiomas.
- **Benchmarks RTX 4090 ejecutados:**
  - Baseline CPU (`baseline_cpu.json`): `jo` `1.30 s`, `dave` `1.22 s`, `dave_noisy` `1.47 s`, `mateo` `1.73 s`, `juliette` `3.44 s` por segmento (`~1.16 GiB` RAM).
  - STT GPU (`stt_gpu.json`): `large-v3-turbo (int8_float16)` `0.100 s` / `800 MiB` VRAM / `0.019` WER; `large-v3 (int8_float16)` `0.313 s` / `1,504 MiB` VRAM / `0.014` WER.
  - Traducción GPU (`translate_gpu.json`): `Qwen3-4B-Q4_K_M` `0.148 s` / `3,382 MiB`; `Qwen3-8B-Q4_K_M` `0.160 s` / `5,082 MiB`; `Qwen2.5-7B-Instruct-Q4_K_M` `0.121 s` / `4,614 MiB` (`0` tags `<think>`).
  - TTS GPU (`tts_qwen3.json`, `tts_chatterbox.json`): `Qwen3-TTS-0.6B-Base` `5.08 s` (`RTF 0.47–0.50`, `2,812 MiB` torch pico); `Qwen3-TTS-1.7B-Base` `5.24 s` (`RTF 0.47–0.50`, `4,746 MiB` torch pico); `Chatterbox MTL` `2.26 s` (`RTF 0.21–0.23`, `3,809 MiB` torch pico, con incidencias de `resemble-perth` en Python 3.12 y repetición de token en `juliette`).
- **Higiene Git (`git status --short`):** solo `.gitignore`, `docs/gpu-models-benchmark.md` y scripts/README de `server/benchmarks/` (sin pesos, cachés, `.venv` ni `.wav`).
- **Cierre aprobado por el usuario:** tras la escucha A/B (`Qwen3-TTS` seleccionado como ganador principal), se actualizaron `specs/tech-stack.md` y `specs/tech-stack.en.md` incorporando los perfiles `gpu-balanced` y `gpu-quality` (manteniendo `cpu-fast` como perfil base intacto).
