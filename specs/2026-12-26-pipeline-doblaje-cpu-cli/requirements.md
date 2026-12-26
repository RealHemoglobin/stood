# Requisitos — Fase 13: Pipeline local de doblaje en CPU (CLI/Offline)

## Contexto
Esta especificación corresponde a la **Fase 13** del **Bloque B — Producto 2: Stood Dub (Extensión Chromium + Servidor Local PC)** definida en `specs/roadmap.md`.

Con el Producto 1 (**Stood Keyboard**) completado y listo para publicación, la Fase 13 inaugura el Producto 2 validando la calidad vocal, modularidad y latencia del pipeline completo de doblaje **100 % local en CPU** antes de exponerlo por red en la Fase 14 (FastAPI + WebSocket). El código Python se ubicará en `server/` en la raíz del repositorio (junto a `android/`, reservando `extension/` para la Fase 15) de modo que el núcleo modular sea reutilizable directamente por el servidor de streaming posterior.

## Alcance
- **Proyecto Python gestionado con `uv` en `server/`:**
  - Estructura de paquete limpia (`server/pyproject.toml`, `server/uv.lock`, `server/src/stood_dub/...`, `server/tests/...`, `server/README.md`) con **Python 3.11+**.
  - Configuración de caché local de modelos (configurable por variable de entorno/CLI) e higiene en `.gitignore` para no versionar pesos descargados, entornos virtuales ni archivos de audio temporales.
- **Ingesta y normalización de audio/vídeo (`PyAV` + `numpy` + `soundfile`):**
  - Aceptar como entrada archivos de **audio** (`.wav`, `.mp3`, `.m4a`, `.ogg`) y de **vídeo** (`.mp4`, `.mkv`, `.webm`) extrayendo la pista de audio en memoria mediante `av` (PyAV) sin depender de llamadas externas obligatorias a `ffmpeg`.
  - Normalizar la señal a PCM `float32` mono a `16 kHz` para VAD y STT, preservando o remuestreando a la frecuencia requerida por `neutts-mini-1` para la referencia vocal y el audio de salida.
- **Pipeline modular de doblaje en CPU (diseñado para reutilizarse en Fase 14):**
  1. **Detección de actividad vocal (VAD):** `silero-vad` sobre **ONNX Runtime en CPU** para segmentar el audio en frases naturales con marcas de tiempo (`start_s`, `end_s`), evitando cortes bruscos en mitad de palabras y respetando longitudes máximas/mínimas de segmento.
  2. **Extracción automática de muestra de voz del locutor:** selección automática de **5–10 s limpios de voz** a partir de los segmentos detectados por Silero VAD (concatenando segmentos si es necesario hasta alcanzar el rango objetivo) para construir la referencia vocal del locutor original, junto con su transcripción de referencia. Permitir sobreescribirla mediante flag CLI `--ref-audio` (y opcionalmente `--ref-text`).
  3. **Transcripción local (STT):** `faster-whisper` (CTranslate2 en CPU con cuantización `int8`), usando **`base`** como modelo por defecto y configurable por CLI (`tiny`, `base`, `small`), con soporte de idioma origen explícito o detección automática.
  4. **Traducción local (MT):** motor sobre **CTranslate2 + modelos MarianMT / Opus-MT** con arquitectura extensible a los **9 idiomas soportados por `neutts-mini-1`** (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`) y descarga/conversión o caché automática bajo demanda por par de idiomas (incluyendo pivote a inglés si un par directo no existe en Opus-MT). En la Fase 13 se valida de extremo a extremo el par **`en → es`** (y opcionalmente `es → en`).
  5. **Síntesis y clonación de voz local (TTS):** librería oficial `neutts` (`NeuTTSMini` sobre `neutts-mini-1`) en CPU, codificando una sola vez la referencia vocal del locutor (`encode_reference`) y reutilizándola en todos los segmentos para minimizar la latencia por segmento.
  6. **Ensamblado de audio doblado:** composición del audio final (`.wav`) respetando la línea temporal o secuencia de segmentos con transiciones limpias (*fade-in/fade-out* corto para evitar clics) y normalización segura sin *clipping*.
- **Script CLI de doblaje y medición de rendimiento:**
  - Punto de entrada CLI (p. ej. `uv run stood-dub ...`) que procesa un archivo de audio o vídeo de entrada, genera el audio doblado en `.wav` y muestra en consola una **tabla resumen de tiempos por etapa** (`decode`, `vad`, `ref_extract`, `stt`, `translate`, `tts`, `total` y latencia media/máxima por segmento).
  - Opción `--report-json <ruta>` para exportar las métricas detalladas por segmento (tiempos, texto original, texto traducido y marcas temporales) en JSON.
- **Pruebas automatizadas y prueba E2E real en CPU:**
  - Suite de tests unitarios rápidos con `pytest` (mocks y señales sintéticas, 100 % offline) que valida cada etapa y la orquestación del pipeline.
  - Prueba E2E real en CPU con un clip de prueba en inglés doblado a español usando modelos reales descargados en caché local y verificando el objetivo de latencia (~2–4 s por segmento).

## Fuera de alcance
- Servidor HTTP/WebSocket FastAPI + Uvicorn y streaming en tiempo real (corresponde a la **Fase 14**).
- Extensión de navegador Chromium (`extension/`) y sincronización de vídeo en navegador (corresponde a las **Fases 15 y 16**).
- Remuxeo automático del audio doblado dentro de un contenedor de vídeo `.mp4` de salida (en Fase 13 la salida es audio `.wav` + reporte de métricas).
- Separación de múltiples locutores (*speaker diarization*) o separación musical/ruido de fondo (*demucs*/Spleeter).
- Instaladores automatizados para Windows/Linux (corresponde a la **Fase 17**).
- Uso de GPU dedicada o llamadas a APIs externas de inferencia en la nube.

## Decisiones
1. **Ubicación en el repositorio:** El proyecto Python de Stood Dub vivirá en `server/` en la raíz del repositorio (junto a `android/`), dejando `extension/` para la Fase 15.
2. **Idiomas y traducción local:** Se implementa un catálogo extensible a los 9 idiomas de `neutts-mini-1` sobre `CTranslate2` + MarianMT/Opus-MT con descarga/caché bajo demanda, validando en Fase 13 los pares `en → es` (obligatorio) y `es → en` (opcional).
3. **Configuración por defecto de STT y clonación:** `faster-whisper` usa el modelo `base` en `int8` sobre CPU (configurable por CLI entre `tiny`, `base` y `small`). La muestra de referencia del locutor se extrae automáticamente tomando 5–10 s limpios de voz detectados por Silero VAD, con opción manual `--ref-audio` (y `--ref-text`).
4. **Entradas y salidas de la CLI:** La CLI acepta tanto audio como vídeo mediante `PyAV` y genera audio doblado en `.wav` más un reporte de tiempos por etapa en consola y opcionalmente en JSON (`--report-json`).
5. **Estrategia de validación:** Tests unitarios rápidos con `pytest` (mocks/sintéticos, 100 % offline) + prueba E2E real en CPU sobre un clip `en → es` con modelos reales en caché local midiendo latencia por segmento.

## Restricciones
- **Privacidad (Local-First — `specs/constitution.md`):** Ningún audio ni texto del usuario se envía a APIs externas. Tras la descarga inicial de modelos en la caché local, el pipeline debe poder ejecutarse completamente offline.
- **Hardware (CPU estándar — `specs/constitution.md`):** Toda la inferencia (Silero VAD ONNX, `faster-whisper` `int8`, CTranslate2 Opus-MT y `neutts-mini-1`) se ejecuta exclusivamente en CPU, sin requerir CUDA ni GPU dedicada.
- **Gobernanza del stack (`specs/tech-stack.md`):** Solo se emplean tecnologías ya aprobadas en `specs/tech-stack.md`: Python 3.11+, `uv`, `silero-vad` (ONNX Runtime), `faster-whisper`, `CTranslate2` + MarianMT/Opus-MT, `neutts` (`NeuTTSMini`), `numpy`, `soundfile` y `av` (PyAV), además de `pytest` para pruebas. Si durante la implementación se requiere un paquete auxiliar no listado para convertir modelos Opus-MT a CTranslate2 o tokenizar (`sentencepiece`/`transformers`), se deberá justificar y documentar explícitamente antes de añadirlo.
- **Compatibilidad de Python:** Aunque el entorno local actual cuenta con Python 3.14, las dependencias nativas (`onnxruntime`, `ctranslate2`, `av`, `neutts`) pueden requerir fijar Python 3.11 o 3.12 en `uv` (`.python-version` / `requires-python = ">=3.11,<3.13"` o similar según compatibilidad real de wheels).
- **Licencia de `neutts-mini-1`:** Los pesos de `neuphonic/neutts-mini-1` se rigen por *NeuTTS Open License 1.1* y pueden requerir aceptación en Hugging Face / token local para la primera descarga.

## Entregables
- Proyecto Python en `server/` con `pyproject.toml`, `uv.lock`, `.python-version` (si se fija versión compatible de Python) y `server/README.md`.
- Módulos desacoplados en `server/src/stood_dub/`:
  - `audio.py` (decodificación audio/vídeo con PyAV, remuestreo y escritura `.wav`).
  - `vad.py` (segmentación con Silero VAD ONNX y extracción automática de muestra vocal de 5–10 s).
  - `stt.py` (transcripción con `faster-whisper` en CPU `int8`).
  - `translator.py` (gestor de modelos y traducción local con CTranslate2 + Opus-MT extensible a los 9 idiomas).
  - `tts.py` (síntesis y clonación con `neutts` / `NeuTTSMini` con caché de referencia codificada).
  - `pipeline.py` (orquestador modular con métricas de latencia por etapa y segmento).
  - `cli.py` (interfaz CLI `stood-dub` con tabla de tiempos y exportación JSON opcional).
- Suite de tests unitarios en `server/tests/` ejecutable vía `uv run pytest`.
- Actualización de `.gitignore` para artefactos Python, cachés de modelos y salidas de prueba.
- Evidencia de tests unitarios y ejecución E2E real en CPU (`en → es`) registrada en `validation.md`.

## Supuestos abiertos
- La compatibilidad exacta de wheels precompilados para `onnxruntime`, `ctranslate2`, `faster-whisper`, `av` y `neutts` determinará si `uv` fija Python 3.11 o 3.12 en `server/.python-version` (siempre dentro del `Python 3.11+` definido en `specs/tech-stack.md`).
- Para la primera descarga de `neuphonic/neutts-mini-1` durante la prueba E2E real, se asume conectividad puntual para poblar la caché local (o uso de pesos locales ya disponibles si el repositorio de Hugging Face solicita autenticación).
