# Requisitos — Fase 14: Servidor local FastAPI + WebSocket en streaming

## Contexto
Esta especificación corresponde a la **Fase 14** del **Bloque B — Producto 2: Stood Dub (Extensión Chromium + Servidor Local PC)** definida en `specs/roadmap.md`.

Tras validar en la Fase 13 el pipeline modular de doblaje 100 % local en CPU (`server/src/stood_dub/`, 2,301 s de latencia media por segmento offline), la Fase 14 expone dicho pipeline como un servicio local de baja latencia mediante **FastAPI + Uvicorn** escuchando en `127.0.0.1`, preparado para recibir y devolver audio en vivo por WebSocket desde la extensión Chromium (Fase 15) y validado con un cliente de streaming automatizado.

## Alcance
- **Servidor HTTP/WebSocket local (`FastAPI` + `Uvicorn`) en `server/`:**
  - Enlace exclusivo por defecto a `127.0.0.1:8765` (configurable mediante CLI `stood-dub-server` y/o variables de entorno `STOOD_DUB_HOST`, `STOOD_DUB_PORT`, `STOOD_DUB_CPU_THREADS`, `STOOD_DUB_MODELS_DIR`, `STOOD_DUB_WHISPER_MODEL`).
  - Configuración CORS restringida a orígenes locales y de extensiones Chromium (`chrome-extension://*`, `http://127.0.0.1:*`, `http://localhost:*`) para habilitar la conexión directa desde la futura Fase 15.
  - Endpoints REST:
    - `GET /health`: estado del servidor, versión, sesiones activas, memoria RSS actual (si está disponible) y estado de carga de modelos.
    - `GET /models`: lista de idiomas soportados (los 9 idiomas de `neutts-mini-1`), modelos Whisper disponibles (`tiny`, `base`, `small`), estado de caché local de modelos y modelo actualmente cargado.
    - `GET /config` y `PATCH /config`: consulta y actualización segura de la configuración por defecto del servidor (idioma origen/destino por defecto, modelo Whisper, parámetros VAD de streaming, duración mínima de muestra vocal y número de hilos CPU).
    - `GET /sessions` y `DELETE /sessions/{session_id}`: inspección de sesiones de streaming activas y cancelación administrativa limpia de una sesión.
- **Protocolo WebSocket bidireccional (`/ws/dub`):**
  - **Frames binarios de entrada (cliente → servidor):** audio PCM `int16` mono a `16 kHz` en chunks periódicos (p. ej. 20–200 ms por frame).
  - **Frames binarios de salida (servidor → cliente):** audio doblado PCM `int16` mono a `24 kHz` (frecuencia nativa de `neutts-mini-1`) enviado por segmento completado o en sub-chunks ordenados.
  - **Mensajes JSON de texto (control, estado y métricas):**
    - Cliente → servidor: `start` (configuración de sesión: `source_lang`, `target_lang`, `whisper_model`, `ref_min_seconds`, opcional `ref_audio_b64`/`ref_text`), `config` (cambio en caliente de idiomas sin reconectar), `recapture_reference` (forzar nueva captura de timbre vocal ante cambio de locutor), `flush` (procesar audio pendiente inmediatamente), `cancel` / `stop` (cancelar trabajo en cola y cerrar limpiamente).
    - Servidor → cliente: `ready` (confirmación de `session_id` y parámetros de audio `input_sample_rate=16000`, `output_sample_rate=24000`, `sample_format="pcm_s16le"`), `reference_ready` (duración y estado de la referencia vocal clonada), `segment` (metadatos antes/junto al audio binario: `segment_index`, `source_text`, `translated_text`, `detected_lang`, `stt_s`, `translate_s`, `tts_s`, `total_s`, `audio_bytes`, `duration_s`), `status` / `metrics` (estado de cola y latencias) y `error` (errores estructurados recuperables o fatales).
- **Motor de streaming en CPU con VAD incremental y captura de referencia vocal:**
  - Detector VAD en streaming sobre `silero_vad_v6.onnx` que procesa chunks entrantes de forma incremental (manteniendo estado LSTM `h/c` y ventana de contexto por sesión) y emite segmentos de habla completos sin cortar palabras y respetando `max_segment_s`.
  - **Captura de referencia vocal al inicio de la sesión:** acumular aproximadamente **5 s** de voz limpia detectada por VAD (configurable, p. ej. 4–8 s), transcribir y codificar la referencia vocal **una sola vez** por sesión (`encode_reference`) y reutilizar esos códigos vocales durante todo el stream. Soportar también referencia manual en `start` y re-captura bajo demanda mediante `recapture_reference`.
  - **Mejora de traducción heredada de la Fase 13:** añadir división por oraciones en `translator.py` antes de invocar `ct2fast-opus-mt-*` para evitar que segmentos con varias frases pierdan oraciones secundarias.
- **Concurrencia, sesiones múltiples, backpressure y limpieza de memoria:**
  - **Modelos compartidos en memoria** (`ModelRegistry` / gestor compartido de STT, MT y TTS) con serialización controlada de la inferencia en CPU mediante cola acotada y `asyncio.Lock` / executor dedicado para evitar saturación de hilos y OOM.
  - **Estado aislado por sesión** (`DubbingSession`): instancia propia de estado VAD incremental, buffers de audio acotados, códigos de referencia vocal, cola asíncrona con política de *backpressure* (descarte controlado o aviso de saturación si la cola excede el límite configurado) y evento de cancelación cooperativa (`asyncio.Event`).
  - **Limpieza garantizada al desconectar o cancelar:** cancelación inmediata de tareas pendientes de la sesión, vaciado explícito de buffers/colas/referencias vocales, eliminación de la sesión del registro y recolección segura de memoria para evitar fugas en ejecuciones prolongadas.
- **Cliente de prueba automatizado de streaming y estabilidad:**
  - Herramienta CLI (`stood-dub-client` o módulo `stood_dub.stream_client`) que lee un archivo de audio/vídeo en bucle (o señal continua), lo envía en tiempo real (pacing 1x) por WebSocket en chunks PCM `int16` @ `16 kHz`, recibe el audio doblado y las métricas JSON, y genera un resumen de estabilidad: latencia p50/p95/max, segmentos procesados, errores/cortes de cola y evolución de memoria RSS del servidor.
  - Debe soportar modo corto (p. ej. `--duration 60` para verificación rápida con modelos reales) y modo *soak* (`--duration 600`, 10 minutos continuos) con exportación opcional a JSON (`--report-json`).

## Fuera de alcance
- Extensión de navegador Chromium (`extension/`), captura de pestaña (`chrome.tabCapture`) y reproducción en Offscreen Document (corresponde a la **Fase 15**).
- Sincronización de vídeo mediante buffer en Content Script y modo directos (corresponde a la **Fase 16**).
- Scripts instaladores de 1 paso para Windows/Linux y documentación final de distribución en GitHub (corresponde a la **Fase 17**).
- Autenticación remota, TLS/HTTPS público o exposición del servidor fuera de `127.0.0.1` (el servicio es estrictamente local).
- Diarización automática multi-locutor en tiempo real (en Fase 14 se soporta un locutor activo por sesión con re-captura manual vía comando JSON `recapture_reference`).

## Decisiones
1. **Formato de audio WebSocket:** Frames binarios sin compresión PCM `int16` mono (`16 kHz` cliente → servidor, `24 kHz` servidor → cliente) combinados con frames de texto JSON para control, estado y métricas. Minimiza la latencia, evita sobrecarga de códecs en `127.0.0.1` y encaja directamente con Web Audio API en la Fase 15.
2. **Referencia vocal en arranque en frío:** Acumulación progresiva de ~5 s de voz limpia vía VAD al inicio de la sesión para clonar el timbre vocal una sola vez (`encode_reference`) y reutilizarlo en toda la sesión, con soporte de comando JSON `recapture_reference` y referencia inicial opcional.
3. **Concurrencia y calidad de traducción:** Modelos STT/MT/TTS compartidos en memoria con inferencia CPU serializada mediante cola acotada + estado completamente aislado por sesión (VAD, buffers, referencia vocal y cancelación). Se incluye en esta fase la división por oraciones en `translator.py` detectada como mejora pendiente al cerrar la Fase 13.
4. **Estrategia de validación de estabilidad:** Suite `pytest` rápida 100 % offline (REST, WebSocket, multi-sesión, cancelación y limpieza de memoria con mocks) complementada por un cliente CLI automatizado con modo corto (60 s con modelos reales) y modo *soak* de 10 minutos que mide latencia, integridad de cola y memoria RSS.
5. **Host y puerto por defecto:** `127.0.0.1:8765`, configurable por flags CLI y variables de entorno.

## Restricciones
- **Privacidad (Local-First — `specs/constitution.md`):** El servidor escucha solo en `127.0.0.1` y ejecuta toda la inferencia en local sin enviar audio ni texto a servicios externos.
- **Hardware (CPU estándar — `specs/constitution.md`):** Ejecución 100 % en CPU (sin PyTorch ni CUDA), evitando que múltiples sesiones disparen el uso de memoria o saturen los núcleos CPU.
- **Gobernanza del stack (`specs/tech-stack.md`):** Se utilizan `fastapi` y `uvicorn` (con soporte WebSocket estándar vía `websockets`), ambos ya contemplados en `specs/tech-stack.md`. Para tests HTTP/WebSocket en desarrollo se empleará `httpx` (requerido por `fastapi.testclient.TestClient`) junto a `pytest`. Cualquier librería adicional fuera del stack (p. ej. si se considerara `psutil` frente a `resource`/`/proc`) debe evitarse o validarse explícitamente; se priorizará biblioteca estándar de Python para lectura de RSS en Linux/Windows sin añadir dependencias innecesarias.
- **Compatibilidad con Fase 13:** No romper el contrato de la CLI `stood-dub` ni los 21 tests unitarios existentes en `server/tests/`.

## Entregables
- Actualización de `server/pyproject.toml` y `server/uv.lock` añadiendo `fastapi`, `uvicorn`, `websockets` (y `httpx` en grupo `dev`), además de los puntos de entrada `stood-dub-server` y `stood-dub-client`.
- Mejora de `server/src/stood_dub/translator.py` con segmentación por oraciones antes de traducir.
- Nuevos módulos en `server/src/stood_dub/`:
  - `streaming_vad.py` (o extensión incremental en `vad.py`): VAD en streaming por chunks con estado aislado por sesión.
  - `engine.py` (gestor compartido de modelos STT/MT/TTS en CPU con carga perezosa, serialización de inferencia y métricas).
  - `session.py` (ciclo de vida de sesión de streaming: buffers acotados, acumulación de referencia vocal de ~5 s, cola asíncrona, cancelación y limpieza de memoria).
  - `api.py` (aplicación FastAPI: endpoints REST `/health`, `/models`, `/config`, `/sessions`, WebSocket `/ws/dub` y lifespan).
  - `server_cli.py` (arranque de Uvicorn en `127.0.0.1:8765` con configuración por CLI/entorno).
  - `stream_client.py` (cliente CLI automatizado de streaming continuo y benchmark/soak con reporte de latencia y RSS).
- Suite de tests unitarios e integración offline en `server/tests/` (`test_api.py`, `test_streaming_vad.py`, `test_session.py`, `test_translator.py` ampliado) ejecutables con `uv run pytest`.
- Actualización de `server/README.md` documentando endpoints REST, protocolo WebSocket, arranque del servidor y uso del cliente de pruebas.
- Evidencia de tests, prueba corta real y prueba *soak* de 10 minutos registrada en `validation.md`.

## Supuestos abiertos
- En Linux la lectura de memoria RSS del servidor en `/health` se puede obtener con la biblioteca estándar (`/proc/self/status` o `resource.getrusage`); en Windows se puede usar `ctypes` (`GetProcessMemoryInfo`) o devolver `null` si no está disponible, evitando introducir nuevas dependencias externas fuera de `specs/tech-stack.md`.
- La prueba *soak* de 10 minutos con modelos reales depende del tiempo de ejecución en la máquina local; se documentará su ejecución y resultado con el mismo cliente automatizado (`--duration 600`) en `validation.md`.
