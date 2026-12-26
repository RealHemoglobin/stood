# Plan de Implementación — Fase 13: Pipeline local de doblaje en CPU (CLI/Offline)

## Resumen técnico
Crear el proyecto Python `server/` gestionado con `uv` e implementar un pipeline modular de doblaje 100 % en CPU (`PyAV → Silero VAD ONNX → extracción automática de referencia vocal → faster-whisper int8 → CTranslate2 Opus-MT → NeuTTS Mini 1`) expuesto a través de una CLI con medición detallada de tiempos por etapa y por segmento. Cada etapa definirá interfaces claras y desacopladas para que la Fase 14 (FastAPI + WebSocket) pueda reutilizarlas directamente en streaming.

---

## Tareas ordenadas

### 1. Inicializar proyecto Python con `uv` en `server/` y verificar compatibilidad de dependencias
- Crear `server/pyproject.toml` (Python 3.11+, fijando en `server/.python-version` la versión 3.11 o 3.12 si alguna dependencia nativa aún no ofrece wheel para 3.14), estructura `server/src/stood_dub/` y `server/tests/`.
- Declarar las dependencias aprobadas en `specs/tech-stack.md`: `numpy`, `soundfile`, `av`, `onnxruntime`, `silero-vad`, `faster-whisper`, `ctranslate2`, `neutts` (y `pytest` en grupo `dev`), comprobando la resolución limpia con `uv sync` en CPU (sin arrastrar paquetes CUDA pesados innecesarios).
- Verificar cómo se obtienen los modelos Opus-MT en formato CTranslate2 (modelos preconvertidos en Hugging Face o conversión local ligera) y confirmar que no se introduce ninguna dependencia fuera de `specs/tech-stack.md` sin validación previa.
- Actualizar `.gitignore` en la raíz del repo para ignorar `.venv/`, `__pycache__/`, `.pytest_cache/`, cachés locales de modelos y archivos de salida temporales (`server/out/`, `*.wav` generados en pruebas).

### 2. Implementar ingesta y normalización de audio/vídeo (`audio.py`)
- Implementar decodificación de archivos de audio (`.wav`, `.mp3`, `.m4a`, `.ogg`) y vídeo (`.mp4`, `.mkv`, `.webm`) mediante `av` (PyAV), extrayendo la primera pista de audio disponible y remuestreando a `float32` mono (`16 kHz` para VAD/STT y frecuencia nativa requerida por NeuTTS para la referencia vocal).
- Implementar utilidades de concatenación temporal de segmentos doblados (colocación por timestamp con control de solapamiento, *fade-in/fade-out* corto de ~10–15 ms para evitar clics y limitador/normalización anti-*clipping*) y escritura a `.wav` vía `soundfile`.
- Manejar errores claros ante archivos inexistentes, sin pista de audio o formatos no soportados.

### 3. Implementar segmentación VAD y extractor de referencia vocal (`vad.py`)
- Integrar `silero-vad` sobre **ONNX Runtime en CPU** encapsulado en una clase `VoiceActivityDetector` con parámetros configurables (`threshold`, `min_speech_ms`, `min_silence_ms`, `max_segment_s`).
- Devolver segmentos estructurados (`SpeechSegment(start_s, end_s, audio_16k)`) agrupando pausas breves y dividiendo monólogos largos para mantener segmentos manejables (~2–8 s) adecuados para STT y latencia objetivo.
- Implementar `extract_speaker_reference(...)` para seleccionar automáticamente **5–10 s limpios de voz** a partir de los segmentos VAD (priorizando segmentos continuos con buena energía vocal y concatenando con silencios breves si el primer segmento es corto), devolviendo el audio de referencia y su rango temporal.

### 4. Implementar transcripción local STT (`stt.py`)
- Encapsular `faster-whisper` en `LocalTranscriber` configurado en CPU (`device="cpu"`, `compute_type="int8"`), modelo por defecto `base` y configurable (`tiny`, `base`, `small`), con número de hilos CPU configurable (`cpu_threads`).
- Soportar idioma origen explícito (`source_lang`) o autodetección (`auto`), devolviendo texto limpio, idioma detectado y duración de inferencia.
- Añadir método auxiliar para transcribir la muestra de referencia vocal extraída automáticamente (requerida como `ref_text` por `NeuTTSMini`).

### 5. Implementar traducción local extensible (`translator.py`)
- Diseñar `LocalTranslator` sobre `ctranslate2` + modelos MarianMT / Opus-MT con un registro de idiomas que cubra los **9 idiomas soportados por `neutts-mini-1`** (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`).
- Implementar descarga/caché local bajo demanda del par solicitado (`src → tgt`), con soporte de pivote automático vía `en` cuando no exista modelo directo para un par concreto, y *passthrough* sin coste si `src == tgt`.
- Validar especialmente el tokenizado/destokenizado y la ejecución en CPU `int8` para `en → es` y `es → en`.

### 6. Implementar motor TTS con clonación local (`tts.py`)
- Integrar `neutts` (`NeuTTSMini` sobre `neutts-mini-1`) en `LocalVoiceCloner` ejecutando en CPU.
- Exponer `prepare_reference(ref_audio, ref_text)` para codificar una única vez los códigos vocales del locutor y mantenerlos cacheados en memoria durante toda la sesión, evitando recalcular el *encoding* en cada segmento.
- Exponer `synthesize(text, target_lang)` devolviendo el array PCM `float32`, la frecuencia de muestreo y el tiempo de síntesis.

### 7. Implementar orquestador del pipeline y CLI (`pipeline.py` y `cli.py`)
- Implementar `DubbingPipeline` en `pipeline.py` encadenando `decode → vad → ref_extract → stt → translate → tts → assemble`, aceptando implementaciones inyectables de cada etapa (facilitando tests unitarios con mocks y futura reutilización en Fase 14).
- Registrar métricas precisas con `time.perf_counter()` por etapa global y por cada segmento (`vad_s`, `stt_s`, `translate_s`, `tts_s`, `segment_total_s`), calculando totales, medias y p95/máximo.
- Implementar la CLI en `cli.py` registrada en `[project.scripts]` (`stood-dub`):
  - Flags principales: `input_path`, `-o/--output`, `--source-lang` (por defecto `auto` o `en`), `--target-lang` (por defecto `es`), `--whisper-model` (`tiny|base|small`, defecto `base`), `--ref-audio` (opcional), `--ref-text` (opcional), `--report-json` (opcional), `--cpu-threads` (opcional), `--models-dir` (opcional).
  - Imprimir tabla legible con los tiempos por etapa, latencia media/máxima por segmento y resumen de segmentos procesados.

### 8. Tests unitarios (`pytest`) y documentación (`server/README.md`)
- Crear tests unitarios rápidos y deterministas (100 % offline, con mocks y ondas sintéticas) en `server/tests/`:
  - `test_audio.py`: decodificación/escritura WAV, remuestreo y ensamblado sin clipping.
  - `test_vad.py`: segmentación y lógica de extracción automática de 5–10 s de referencia.
  - `test_translator.py`: resolución de pares de los 9 idiomas, pivote vía `en` y *passthrough* `src == tgt`.
  - `test_pipeline.py`: orquestación completa con componentes simulados, verificación de métricas de latencia y soporte de `--ref-audio` manual vs automático.
  - `test_cli.py`: parseo de argumentos, código de salida y generación de `--report-json`.
- Redactar `server/README.md` con instrucciones de instalación (`uv sync`), uso de la CLI, opciones disponibles, requisitos de caché/modelos y ejecución de tests.

### 9. Validación automatizada y prueba E2E real en CPU
- Ejecutar la suite unitaria `cd server && uv run pytest`.
- Ejecutar una prueba E2E real en CPU con un clip de voz en inglés doblándolo a español (`en → es`), verificando:
  - Descarga correcta en caché local y ejecución posterior offline.
  - Calidad audible del archivo `.wav` generado (voz clonada reconocible y traducción coherente).
  - Latencia por etapa y total por segmento dentro del objetivo (~2–4 s/segmento en CPU estándar).
- Registrar comandos ejecutados, métricas medidas y observaciones en `validation.md`.
