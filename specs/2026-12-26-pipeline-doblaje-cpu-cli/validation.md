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
- [ ] Rama `feature/pipeline-doblaje-cpu-cli` limpia de archivos temporales, `.venv` y pesos de modelos (`git status`).
- [ ] `cd server && uv sync` finaliza sin errores.
- [ ] `cd server && uv run pytest -v` pasa al 100 % (0 fallos).
- [ ] Prueba E2E real en CPU (`en → es`) ejecutada con audio doblado audible y métricas por etapa/segmento registradas en la evidencia.
- [ ] `server/README.md` actualizado con instrucciones claras de instalación, uso CLI y tests.
- [ ] Cumplimiento verificado de `specs/constitution.md` (100 % local, CPU estándar) y `specs/tech-stack.md` (sin dependencias no aprobadas).

## Evidencia de implementación
*(Pendiente de completar tras la implementación de la Fase 13.)*
