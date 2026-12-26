# Validación — Fase 14: Servidor local FastAPI + WebSocket en streaming

## Criterios de finalización
- El servidor **FastAPI + Uvicorn** arranca limpiamente en `127.0.0.1:8765` mediante `uv run stood-dub-server` usando solo dependencias alineadas con `specs/tech-stack.md` (CPU puro, sin PyTorch ni CUDA).
- Los endpoints REST (`GET /health`, `GET /models`, `GET/PATCH /config`, `GET/DELETE /sessions`) responden con contratos consistentes y permiten inspeccionar estado, modelos en caché y sesiones activas.
- El WebSocket `/ws/dub` procesa audio en streaming en frames binarios PCM `int16` mono (`16 kHz` entrada, `24 kHz` salida) y mensajes JSON de control (`start`, `config`, `recapture_reference`, `flush`, `cancel`), acumulando ~5 s iniciales de voz limpia vía Silero VAD para clonar la voz del locutor una sola vez por sesión.
- Múltiples sesiones simultáneas comparten los modelos en memoria con inferencia CPU serializada y estado completamente aislado; al desconectar o cancelar una sesión, sus tareas, colas y buffers se liberan limpiamente.
- La mejora de división por oraciones en `translator.py` está implementada y probada, evitando omisión de oraciones secundarias en segmentos multi-frase.
- La suite `pytest` (tests de Fase 13 + Fase 14) pasa al 100 % en modo offline.
- El cliente automatizado `stood-dub-client` completa una sesión de streaming continuo de **al menos 10 minutos (`--duration 600`)** contra el servidor local sin fugas de memoria sostenidas ni cortes en la cola de audio.

## Validaciones automatizadas requeridas

1. **Instalación limpia del entorno con `uv`:**
   ```bash
   cd server && uv sync
   ```
   - Resultado esperado: resolución e instalación sin errores en CPU (sin PyTorch ni CUDA).

2. **Suite completa de tests unitarios e integración (100 % offline):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de tests en verde (0 fallos, 0 errores), cubriendo Fase 13 (`audio`, `vad`, `translator`, `pipeline`, `cli`) y Fase 14 (`streaming_vad`, `session`, `api` REST + WebSocket + multi-sesión + desconexión).

3. **Verificación de contrato CLI de servidor y cliente:**
   ```bash
   cd server && uv run stood-dub-server --help && uv run stood-dub-client --help
   ```
   - Resultado esperado: ambos comandos muestran sus opciones documentadas y finalizan con código `0`.

4. **Prueba de streaming real en modo corto (60 s, `en → es`):**
   - Terminal 1 (servidor local):
     ```bash
     cd server && HF_HUB_OFFLINE=1 uv run stood-dub-server --host 127.0.0.1 --port 8765 --whisper-model base
     ```
   - Terminal 2 (cliente automatizado 60 s con grabación de salida):
     ```bash
     cd server && uv run stood-dub-client ../android/.neutts-build/neutts/samples/jo.wav \
       --url ws://127.0.0.1:8765/ws/dub \
       --source-lang en --target-lang es \
       --duration 60 --realtime \
       --output out/stream_60s_es.wav \
       --report-json out/stream_60s_report.json
     ```
   - Resultado esperado:
     - Genera `out/stream_60s_es.wav` reproducible y no vacío.
     - Recibe `reference_ready` tras ~5 s de voz y múltiples eventos `segment` con latencia media dentro del objetivo (~2–4 s por segmento).
     - `GET /sessions` vuelve a `0` sesiones activas tras desconectar el cliente.

5. **Prueba *soak* de estabilidad de 10 minutos continuos (`--duration 600`):**
   ```bash
   cd server && uv run stood-dub-client ../android/.neutts-build/neutts/samples/jo.wav \
     --url ws://127.0.0.1:8765/ws/dub \
     --source-lang en --target-lang es \
     --duration 600 --realtime \
     --report-json out/stream_600s_report.json
   ```
   - Resultado esperado:
     - Completa los 600 s continuos con `0` errores fatales y sin bloqueos ni cortes en la cola de audio.
     - Memoria RSS del servidor estabilizada tras el calentamiento inicial (sin tendencia creciente lineal que indique fuga de memoria).
     - Latencias p50/p95/max y muestras RSS registradas en `out/stream_600s_report.json`.

6. **Verificación de higiene del repositorio:**
   ```bash
   git status --short
   ```
   - Resultado esperado: sin archivos temporales (`server/out/*`), sin `.venv` ni pesos de modelos rastreados por Git.

## Validaciones manuales requeridas

1. **Inspección auditiva del audio doblado en streaming (`out/stream_60s_es.wav`):**
   - Escuchar el archivo grabado por el cliente de 60 s y comprobar:
     - Clonación vocal coherente con el locutor original tras la captura inicial de ~5 s.
     - Traducción completa de frases multi-oración (verificando la mejora de `translator.py`).
     - Ausencia de clics, distorsión o *clipping* entre segmentos.
2. **Prueba manual de endpoints REST y cancelación:**
   - Consultar `GET http://127.0.0.1:8765/health`, `GET /models`, `GET /config` y `GET /sessions` mientras hay una sesión activa.
   - Comprobar que `DELETE /sessions/{session_id}` o la interrupción brusca (`Ctrl+C`) del cliente cierra la sesión y deja `active_sessions == 0` en `/health`.

## Checklist de preparación para merge
- [x] Rama `feature/servidor-fastapi-websocket-streaming` limpia de artefactos temporales, `.venv` y pesos de modelos (`git status`).
- [x] `cd server && uv sync` finaliza sin errores.
- [x] `cd server && uv run pytest -v` pasa al 100 % (0 fallos, Fase 13 + Fase 14: `36 passed in 0.50s`).
- [x] Prueba de streaming real de 60 s (`en → es`) ejecutada y validada a nivel técnico/transcripción *(pendiente escucha manual por el usuario en `server/out/stream_60s_es.wav`)*.
- [x] Prueba *soak* de 10 minutos continuos (`--duration 600`) completada sin fugas de memoria ni cortes de cola, con métricas registradas en la evidencia.
- [x] `server/README.md` actualizado con endpoints REST, protocolo WebSocket `/ws/dub` y guía de uso del servidor/cliente.
- [x] Cumplimiento verificado de `specs/constitution.md` (100 % local en `127.0.0.1`, CPU estándar) y `specs/tech-stack.md` (sin dependencias no aprobadas; sin PyTorch ni CUDA).

## Evidencia de implementación

- **Instalación y dependencias (`cd server && uv sync`):**
  - Añadidas `fastapi==0.168.5`, `uvicorn==0.58.0`, `websockets==17.4` y `httpx==0.29.0` (grupo `dev`).
  - Verificado `uv pip list`: **0** paquetes de PyTorch/CUDA/NVIDIA.
- **Suite de tests offline (`cd server && uv run pytest -v`):**
  - **36/36 tests en verde** en `0.50s` (`test_api.py`, `test_audio.py`, `test_cli.py`, `test_pipeline.py`, `test_session.py`, `test_streaming_vad.py`, `test_translator.py`, `test_vad.py`).
  - CLI verificadas con código `0`: `uv run stood-dub-server --help` y `uv run stood-dub-client --help`.
- **REST endpoints en vivo (`http://127.0.0.1:8765`):**
  - `GET /health` → `{"status":"ok","version":"0.1.0","active_sessions":0,"rss_mb":60.82,"input_sample_rate":16000,"output_sample_rate":24000,"sample_format":"pcm_s16le"}`.
  - `GET /models`, `GET /config`, `GET /sessions` verificados correctamente.
  - `GET /sessions` volvió a `{"active_sessions":0,"sessions":[]}` tras finalizar tanto la prueba de 60 s como la prueba *soak* de 600 s.
- **Prueba real en streaming de 60 s (`en → es`, `HF_HUB_OFFLINE=1`):**
  - Archivo generado: `server/out/stream_60s_es.wav` (3,6 MB) y `server/out/stream_60s_report.json`.
  - `Chunks sent`: `600` (`1,920,000` bytes) | `Elapsed`: `60.59 s`
  - `Ref ready at`: `9.056 s` (`events=1`)
  - `Segments recv`: `9` (`3,716,160` bytes)
  - `Latency`: `mean=0.624 s`, `p50=0.602 s`, `p95=0.798 s`, `max=0.798 s`
  - `Queue drops`: `0` | `Errors`: `0`
  - `Server RSS`: `initial=60.9 MiB`, `peak=630.7 MiB`, `final=627.8 MiB` (carga inicial de modelos en memoria).
  - La división por oraciones en `translator.py` tradujo completas ambas frases en todos los segmentos multi-oración.
- **Prueba *soak* de 10 minutos (`--duration 600 --realtime`, `en → es`, `HF_HUB_OFFLINE=1`):**
  - Reporte: `server/out/stream_600s_report.json`.
  - `Chunks sent`: `6,000` (`19,200,000` bytes) | `Elapsed`: `600.53 s`
  - `Ref ready at`: `8.51 s` (`events=1`)
  - `Segments recv`: `88` (`36,555,840` bytes)
  - `Latency`: `mean=0.517 s`, `p50=0.511 s`, `p95=0.600 s`, `max=0.641 s`
  - `Queue drops`: `0` | `Errors`: `0`
  - `Server RSS`: `initial=627.76 MiB`, `peak=635.12 MiB`, `final=633.03 MiB` (`delta=+5.27 MiB` estable en 10 min, sin fuga de memoria).
