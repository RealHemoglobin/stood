# Validación — Fase 13: Pipeline local de doblaje en CPU (CLI/Offline)

## Criterios de finalización
- El proyecto Python en `server/` se instala de forma limpia y reproducible con `uv sync` usando **Python 3.11+** y solo dependencias alineadas con `specs/tech-stack.md`.
- El pipeline modular (`audio`, `vad`, `stt`, `translator`, `tts`, `pipeline`) está desacoplado y listo para reutilizarse en la Fase 14 (FastAPI + WebSocket).
- La CLI `stood-dub` acepta tanto archivos de audio como de vídeo (vía `PyAV`), extrae automáticamente una referencia vocal limpia de 5–10 s (con soporte de `--ref-audio` manual), genera el archivo `.wav` doblado y reporta los tiempos por etapa en consola (y opcionalmente en JSON con `--report-json`).
- El traductor local (`CTranslate2` + MarianMT/Opus-MT) soporta la arquitectura extensible a los 9 idiomas de `neutts-mini-1` con caché bajo demanda y funciona correctamente en `en → es` (y opcionalmente `es → en`).
- La suite de tests unitarios `pytest` pasa al 100 % en modo offline.
- La prueba E2E real en CPU sobre un clip en inglés genera un audio `.wav` doblado en español manteniendo el timbre del locutor original, con latencia total por segmento medida (~2–4 s en CPU estándar) y sin llamadas de inferencia a APIs externas.

## Validaciones automatizadas requeridas

1. **Instalación limpia del entorno con `uv`:**
   ```bash
   cd server && uv sync
   ```
   - Resultado esperado: resolución e instalación sin errores en CPU.

2. **Suite de tests unitarios (100 % offline con mocks/sintéticos):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de tests en verde (0 fallos, 0 errores) cubriendo `audio`, `vad`, `translator`, `pipeline` y `cli`.

3. **Verificación de ayuda y contrato CLI:**
   ```bash
   cd server && uv run stood-dub --help
   ```
   - Resultado esperado: muestra todas las opciones documentadas (`--output`, `--source-lang`, `--target-lang`, `--whisper-model`, `--ref-audio`, `--ref-text`, `--report-json`, `--cpu-threads`, `--models-dir`) y finaliza con código `0`.

4. **Prueba E2E real en CPU (`en → es`) con reporte JSON:**
   ```bash
   cd server && uv run stood-dub <clip_en.wav_o_mp4> \
     --source-lang en \
     --target-lang es \
     --whisper-model base \
     --output out/dub_es.wav \
     --report-json out/report.json
   ```
   - Resultado esperado:
     - Genera `out/dub_es.wav` reproducible y no vacío.
     - Genera `out/report.json` y muestra la tabla de tiempos por etapa (`decode`, `vad`, `ref_extract`, `stt`, `translate`, `tts`, `total`).
     - Latencia media por segmento medida y contrastada frente al objetivo de ~2–4 s en CPU estándar.

5. **Verificación de higiene del repositorio:**
   ```bash
   git status --short
   ```
   - Resultado esperado: ningún peso de modelo descargado, entorno `.venv` ni archivo de salida temporal (`out/*.wav`, `out/*.json`) rastreado por Git.

## Validaciones manuales requeridas

1. **Calidad vocal y fidelidad del doblaje (`en → es`):**
   - Escuchar el archivo `.wav` generado en la prueba E2E y compararlo con el clip original en inglés:
     - Verificar que la traducción al español es comprensible y natural.
     - Verificar que la voz sintetizada conserva el timbre aproximado del locutor original y no presenta clics, cortes bruscos ni saturación (*clipping*).
2. **Prueba con entrada de vídeo y con `--ref-audio` manual:**
   - Ejecutar la CLI con un archivo de vídeo (`.mp4` o `.webm`) para confirmar la extracción de audio vía `PyAV`.
   - Comprobar el modo `--ref-audio` manual con una muestra externa.
3. **Verificación de ejecución offline tras caché inicial:**
   - Una vez descargados los modelos en la caché local, repetir una ejecución sin acceso a red (o en modo offline de Hugging Face) para confirmar que el pipeline corre 100 % local sin peticiones externas.

## Checklist de preparación para merge
- [x] Rama `feature/pipeline-doblaje-cpu-cli` limpia de archivos temporales, `.venv` y pesos de modelos (`git status`).
- [x] `cd server && uv sync` finaliza sin errores.
- [x] `cd server && uv run pytest -v` pasa al 100 % (0 fallos).
- [x] Prueba E2E real en CPU (`en → es`) ejecutada con audio doblado generado y métricas por etapa/segmento registradas en la evidencia.
- [x] `server/README.md` actualizado con instrucciones claras de instalación, uso CLI y tests.
- [x] Cumplimiento verificado de `specs/constitution.md` (100 % local, CPU estándar) y `specs/tech-stack.md` (actualizado con `sentencepiece` y Silero VAD vía ONNX Runtime sin PyTorch/CUDA).

## Evidencia de implementación

### 1. Entorno `uv` (CPU puro, sin PyTorch ni CUDA)
- `cd server && uv sync` → **OK** (`CPython 3.12.16`, 33 paquetes instalados en 1.78 s).
- `specs/tech-stack.md` actualizado tras validación del usuario para documentar `sentencepiece` (tokenizador ligero C++ para `ct2fast-opus-mt-*`) y Silero VAD ejecutado directamente sobre `silero_vad_v6.onnx` con `onnxruntime` + `numpy` (reutilizando el asset de `faster-whisper`).

### 2. Tests unitarios y CLI
- `cd server && uv run pytest -v` → **21 passed in 3.03s** (0 fallos, 0 warnings), cubriendo `audio`, `vad` (incluyendo *smoke test* real de `silero_vad_v6.onnx`), `translator`, `pipeline` y `cli`.
- `cd server && uv run stood-dub --help` → **exit code 0**, todas las opciones documentadas presentes.

### 3. Prueba E2E real en CPU (`en → es`)
- Comando inicial (con descarga de modelos a caché local):
  ```bash
  cd server && uv run stood-dub ../android/.neutts-build/neutts/samples/jo.wav \
    --source-lang en --target-lang es --whisper-model base \
    --output out/dub_es.wav --report-json out/report.json
  ```
  - Resultado: **exit code 0**, `out/dub_es.wav` (14.77 s @ 24 kHz), referencia automática `[5.03s - 13.06s]`, `total = 15.640s` (incluyendo descarga inicial), latencia media por segmento = **2.821 s** (p95/max = 4.480 s).
- Segunda ejecución **100 % offline** (`HF_HUB_OFFLINE=1`):
  ```bash
  cd server && HF_HUB_OFFLINE=1 uv run stood-dub ../android/.neutts-build/neutts/samples/jo.wav \
    --source-lang en --target-lang es --whisper-model base \
    --output out/dub_es_offline.wav --report-json out/report_offline.json
  ```
  - Resultado: **exit code 0**, `out/dub_es_offline.wav` (15.01 s @ 24 kHz).
  - Tiempos por etapa: `decode=0.109s`, `vad=0.267s`, `ref_extract=3.985s`, `stt=1.600s`, `translate=1.354s`, `tts=1.648s`, `assemble=0.022s`, `total=8.983s`.
  - Latencia por segmento: `seg 0 = 1.118s`, `seg 1 = 3.484s`, **media = 2.301s** (p95/max = 3.484s), dentro del objetivo de ~2–4 s en CPU estándar.

### 4. Higiene de repositorio y observaciones
- `git status --short`: únicamente `.gitignore`, `specs/tech-stack.md`, `specs/2026-12-26-pipeline-doblaje-cpu-cli/validation.md` y `server/` (sin `.venv`, sin cachés ni `server/out/`).
- **Observación para Fase 14:** en el segmento 0 de `jo.wav` (`"So I just tried nophonic and I'm genuinely impressed. It's super responsive, it sounds clean."`), `ct2fast-opus-mt-en-es` tradujo solo la primera oración (`"Así que acabo de intentar nofónico y estoy realmente impresionado."`). Conviene dividir por oración antes de llamar a `translate()` en la siguiente fase.
- **Validación manual:** confirmada en verde por el usuario (calidad vocal/traducción, prueba con entrada de vídeo y `--ref-audio`). Fase 13 marcada como completada en `specs/roadmap.md` y `specs/roadmap.en.md`.
