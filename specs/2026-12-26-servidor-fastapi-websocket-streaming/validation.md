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
- [ ] Rama `feature/servidor-fastapi-websocket-streaming` limpia de artefactos temporales, `.venv` y pesos de modelos (`git status`).
- [ ] `cd server && uv sync` finaliza sin errores.
- [ ] `cd server && uv run pytest -v` pasa al 100 % (0 fallos, Fase 13 + Fase 14).
- [ ] Prueba de streaming real de 60 s (`en → es`) validada y audio escuchado sin defectos graves.
- [ ] Prueba *soak* de 10 minutos continuos (`--duration 600`) completada sin fugas de memoria ni cortes de cola, con métricas registradas en la evidencia.
- [ ] `server/README.md` actualizado con endpoints REST, protocolo WebSocket `/ws/dub` y guía de uso del servidor/cliente.
- [ ] Cumplimiento verificado de `specs/constitution.md` (100 % local en `127.0.0.1`, CPU estándar) y `specs/tech-stack.md` (sin dependencias no aprobadas).

## Evidencia de implementación

*(Pendiente de completar durante la implementación de la Fase 14.)*
