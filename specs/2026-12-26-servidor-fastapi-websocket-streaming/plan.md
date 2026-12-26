# Plan de Implementación — Fase 14: Servidor local FastAPI + WebSocket en streaming

## Resumen técnico
Evolucionar el paquete `server/src/stood_dub/` de la Fase 13 para exponer un servidor local **FastAPI + Uvicorn** en `127.0.0.1:8765` con endpoints REST y un canal **WebSocket bidireccional (`/ws/dub`)** que recibe audio PCM `int16` mono a `16 kHz` y devuelve audio doblado PCM `int16` mono a `24 kHz` junto con metadatos JSON de control y métricas. El diseño separa un registro compartido de modelos en CPU (con inferencia serializada y cola acotada) del estado aislado de cada sesión (VAD incremental, acumulación automática de referencia vocal de ~5 s, cancelación cooperativa y liberación determinista de memoria al desconectar).

---

## Tareas ordenadas

### 1. Actualizar dependencias del proyecto `server/` y puntos de entrada CLI
- Añadir en `server/pyproject.toml` las dependencias aprobadas en `specs/tech-stack.md`: `fastapi`, `uvicorn` y `websockets`, más `httpx` en `[dependency-groups] dev` (necesaria para `fastapi.testclient.TestClient`).
- Registrar los scripts `[project.scripts]`:
  - `stood-dub-server = "stood_dub.server_cli:main"`
  - `stood-dub-client = "stood_dub.stream_client:main"`
- Ejecutar `cd server && uv sync` y comprobar que no se introducen dependencias de PyTorch/CUDA y que los tests existentes de la Fase 13 siguen pasando.

### 2. Añadir división por oraciones en `translator.py` (mejora de Fase 13)
- Implementar una utilidad ligera de división de texto por oraciones (`split_sentences`) que respete signos de puntuación habituales (`.`, `?`, `!`, `。`, `？`, `！`) sin romper abreviaturas simples ni decimales.
- Aplicar la traducción oración por oración dentro de `LocalTranslator.translate(...)` y volver a unir el resultado manteniendo el formato limpio, asegurando que `ct2fast-opus-mt-*` no omita oraciones secundarias en segmentos multi-frase.
- Añadir pruebas unitarias en `server/tests/test_translator.py` verificando el caso multi-oración detectado en la Fase 13.

### 3. Implementar VAD incremental en streaming (`streaming_vad.py`)
- Construir `StreamingVoiceActivityDetector` sobre `silero_vad_v6.onnx` reutilizando la sesión ONNX Runtime en CPU pero manteniendo el estado recurrente (`state` + `context` de 64 muestras) y el acumulador de muestras **aislados por sesión**.
- Exponer `push_pcm16(chunk_bytes)` / `push_audio(samples_16k)` que:
  - Trocea el audio entrante en ventanas exactas de 512 muestras (32 ms @ 16 kHz).
  - Detecta inicio/fin de habla con histéresis (`threshold`, `min_speech_ms`, `min_silence_ms`, `speech_pad_ms`).
  - Fuerza corte seguro si un segmento continuo supera `max_segment_s` (p. ej. 6–8 s) para mantener baja latencia en streaming.
  - Emite objetos `SpeechSegment` listos para STT y expone `flush()` y `reset()` para vaciar o reiniciar buffers limpiamente.

### 4. Implementar registro compartido de modelos y control de inferencia CPU (`engine.py`)
- Crear `ServerConfig` (dataclass/Pydantic con valores por defecto y carga desde variables de entorno/CLI: host `127.0.0.1`, puerto `8765`, `whisper_model="base"`, `cpu_threads`, `models_dir`, `source_lang="auto"`, `target_lang="es"`, parámetros VAD, `ref_min_seconds=5.0`, `max_queue_segments`).
- Crear `SharedDubbingEngine` que gestiona instancias perezosas y compartidas de `LocalTranscriber`, `LocalTranslator`, `LocalVoiceCloner` y la sesión ONNX compartida de Silero VAD.
- Serializar la ejecución de inferencia pesada en CPU mediante un `ThreadPoolExecutor(max_workers=1)` o `asyncio.Lock` + `asyncio.to_thread` para evitar contención de hilos entre sesiones simultáneas, aceptando comprobación de cancelación entre sub-etapas (`stt → translate → tts`).
- Implementar utilidades de introspección de modelos locales en caché (`list_models_status()`) y lectura ligera de memoria RSS del proceso usando solo biblioteca estándar (`/proc/self/status` en Linux, `resource` / `ctypes` como fallback).

### 5. Implementar gestor de sesiones de streaming (`session.py`)
- Diseñar `DubbingSession` y `SessionManager` con soporte de sesiones múltiples y ciclo de vida controlado:
  - Estado aislado por sesión: `session_id`, configuración activa (`source_lang`, `target_lang`, `ref_min_seconds`), instancia de `StreamingVoiceActivityDetector`, buffer acotado de acumulación vocal para clonación, referencia codificada (`ref_codes`, `ref_text`), cola asíncrona acotada (`asyncio.Queue(maxsize=...)`) y evento `cancel_event`.
  - **Arranque en frío de clonación vocal:** mientras la sesión no tenga referencia vocal lista, acumular segmentos limpios de VAD hasta alcanzar `ref_min_seconds` (~5 s); en cuanto se alcance, transcribir y ejecutar `encode_reference` una sola vez, emitir evento `reference_ready` y procesar los segmentos acumulados (o nuevos) con esa voz clonada.
  - **Soporte de comandos de control:** `config` (actualizar idiomas), `recapture_reference` (descartar referencia actual y volver a acumular ~5 s), `flush` (procesar habla pendiente) y `cancel`/`stop`.
  - **Conversión de salida:** convertir el `float32` @ `24 kHz` de `NeuTTSMini` a PCM `int16` mono (`pcm_s16le`) con limitación segura anti-*clipping* y *fade-in/fade-out* corto (~10 ms).
  - **Política de backpressure y limpieza:** si la cola de segmentos de una sesión alcanza su límite, descartar el segmento más antiguo o emitir aviso `status` sin bloquear el bucle de recepción ni crecer indefinidamente en RAM. Al cerrar o cancelar la sesión, cancelar workers, vaciar colas/buffers, eliminar la sesión de `SessionManager` y liberar referencias explícitamente.

### 6. Implementar aplicación FastAPI, endpoints REST y WebSocket (`api.py` y `server_cli.py`)
- Crear `create_app(config=..., engine=...)` en `api.py` (patrón *app factory* para inyectar mocks limpiamente en tests) con `lifespan` para inicialización y apagado ordenado de sesiones activas.
- Configurar CORS para orígenes locales y `chrome-extension://*`.
- Implementar endpoints REST:
  - `GET /health`
  - `GET /models`
  - `GET /config` y `PATCH /config`
  - `GET /sessions` y `DELETE /sessions/{session_id}`
- Implementar WebSocket `/ws/dub`:
  - Aceptar conexión, crear sesión en `SessionManager` y enviar mensaje inicial `ready` (o esperar `start` si el cliente quiere configurar antes de enviar audio, soportando ambos flujos de forma clara y documentada).
  - Corrutinas concurrentes de recepción (frames binarios PCM16 y mensajes JSON) y envío (mensajes JSON `segment`/`reference_ready`/`status`/`error` + frames binarios PCM16 @ 24 kHz).
  - Manejo robusto de `WebSocketDisconnect`, cancelación y errores con bloque `finally` que garantiza el `close()` y la limpieza de memoria de la sesión.
- Implementar `server_cli.py` (`stood-dub-server`) con argumentos `--host` (defecto `127.0.0.1`), `--port` (defecto `8765`), `--whisper-model`, `--cpu-threads`, `--models-dir`, `--preload` (opcional) y `--log-level`.

### 7. Implementar cliente automatizado de streaming y prueba soak (`stream_client.py`)
- Implementar `stood-dub-client` sobre `websockets` + `PyAV` (reutilizando `decode_media` de `audio.py`):
  - Lee un archivo de audio/vídeo (p. ej. `jo.wav` o cualquier clip), lo normaliza a PCM `int16` @ `16 kHz` y lo transmite en bucle en chunks de tamaño configurable (defecto 100 ms) con ritmo en tiempo real (`--realtime`, o acelerado para pruebas sintéticas) durante `--duration` segundos (p. ej. `60` o `600`).
  - Recibe las respuestas JSON y frames binarios doblados, valida formato/continuidad, opcionalmente guarda el audio recibido en `.wav` (`--output`) y consulta periódicamente `GET /health` para muestrear la memoria RSS del servidor.
  - Calcula e imprime resumen final (segmentos recibidos, latencia p50/p95/max por segmento, errores/descartes de cola, RSS inicial/pico/final y delta de memoria) y exporta `--report-json`.

### 8. Tests unitarios e integración offline (`pytest`) y documentación (`server/README.md`)
- Crear y ampliar tests en `server/tests/` (100 % offline, rápidos, deterministas):
  - `test_translator.py`: añadir cobertura de división por oraciones en textos multi-frase.
  - `test_streaming_vad.py`: pruebas de emisión incremental de segmentos, corte por `max_segment_s`, `flush()` y aislamiento de estado entre dos instancias simultáneas.
  - `test_session.py`: pruebas de acumulación de referencia vocal de ~5 s, `recapture_reference`, backpressure en cola acotada, cancelación cooperativa y verificación de limpieza de buffers/estado.
  - `test_api.py`: pruebas con `TestClient` de FastAPI cubriendo `GET /health`, `GET /models`, `GET/PATCH /config`, `GET/DELETE /sessions`, flujo completo WebSocket `/ws/dub` (envío de `start`, chunks PCM16, recepción de `reference_ready`, `segment` + audio binario, `cancel`), dos sesiones concurrentes y desconexión abrupta sin fugas en `SessionManager`.
- Actualizar `server/README.md` con:
  - Comandos para lanzar `stood-dub-server` y `stood-dub-client`.
  - Documentación concisa de endpoints REST y esquema de mensajes JSON/binarios del WebSocket `/ws/dub` (contrato directo para la Fase 15).

### 9. Validación automatizada, prueba real de streaming y prueba soak de 10 minutos
- Ejecutar `cd server && uv run pytest -v` verificando que pasan tanto los tests nuevos como los 21 de la Fase 13.
- Levantar `stood-dub-server` en `127.0.0.1:8765` y ejecutar `stood-dub-client` en modo corto (`--duration 60`) con modelos reales (`en → es`) verificando audio doblado audible y métricas de latencia.
- Ejecutar la prueba *soak* de **10 minutos continuos (`--duration 600`)** monitorizando memoria RSS, estabilidad de la cola y ausencia de errores/cortes.
- Registrar comandos, métricas y resultados en `validation.md`.
