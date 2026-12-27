# Plan de Implementación — Fase 22: Investigación, benchmark y selección de modelos Open-Source de Alta Calidad (GPU, sin tokens)

## Resumen técnico
La Fase 22 se ejecuta en seis bloques secuenciales diseñados para no contaminar el servidor CPU actual (`server/pyproject.toml`), maximizar la reproducibilidad de las mediciones en la RTX 4090 local y garantizar que la elección final pase tanto por métricas objetivas (VRAM, latencia, descarga anónima, licencia) como por escucha subjetiva A/B del usuario antes de modificar `specs/tech-stack.md`.

---

## Tareas ordenadas

### 1. Criba inicial y verificación de candidatos (licencia, descarga anónima e idiomas)
- Investigar y verificar directamente en Hugging Face / repositorios oficiales los candidatos actuales para las tres etapas:
  - **STT GPU:** `faster-whisper` (`Systran/faster-whisper-large-v3-turbo`, `Systran/faster-whisper-large-v3` en `float16` e `int8_float16`).
  - **Traducción por IA local (contextual):** candidatos GGUF / CTranslate2 sin token (`Qwen3` / `Qwen2.5-Instruct` 3B–7B/8B GGUF vía `llama-cpp-python`, `HY-MT` si es abierto/sin token, `TranslateGemma` verificando si es *gated*, `NLLB-200-distilled-1.3B` en CTranslate2).
  - **TTS clonado *zero-shot* GPU:** candidatos multilingües sin token (`Qwen3-TTS`, `Chatterbox Multilingual`, `Fun-CosyVoice 3` / `CosyVoice 2`, `ZONOS3-Mini` u otras alternativas abiertas equivalentes si alguno falla la criba).
- Comprobar de forma verificable (petición HTTP anónima / `huggingface_hub` sin token) que cada candidato preseleccionado **no es *gated***, posee **licencia permisiva** (MIT / Apache 2.0 o equivalente compatible) y cubre los **9 idiomas objetivo** (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`).
- Seleccionar los **top 2–3 candidatos por etapa** que pasan a benchmark real en GPU y registrar la matriz de criba completa (incluyendo los motivos de descarte de los excluidos).

### 2. Preparar el entorno aislado de benchmark y los clips de referencia (`server/benchmarks/`)
- Crear la estructura aislada `server/benchmarks/` con su propio `pyproject.toml` / scripts de entorno `uv` (o sub-entornos por runtime si algún TTS requiere versiones incompatibles de PyTorch/dependencias), sin tocar `server/pyproject.toml`.
- Actualizar `.gitignore` para ignorar artefactos pesados de `server/benchmarks/` (`server/benchmarks/outputs/`, `server/benchmarks/cache/`, `server/benchmarks/.venv*/`).
- Preparar el conjunto de clips de referencia reproducible:
  - **Par principal (`EN → ES`):** localizar `jo.wav` (referencia existente de Fase 13) + 1–2 clips de referencia realistas en inglés (con modismos, habla natural y/o leve ruido ambiente, documentando fuente/licencia o script de obtención reproducible) junto con sus transcripciones de referencia.
  - **Pares secundarios:** 1 clip en español (`ES → EN`) y 1 clip adicional (`FR → ES` o `JA → ES`) para probar robustez multilingüe y clonación *cross-lingual*.
- Implementar un helper común de instrumentación (`server/benchmarks/metrics.py`) que mida de forma uniforme: tiempo de carga en frío, latencia por segmento (media y p95), pico de VRAM (vía `pynvml`/`nvidia-smi` y/o `torch.cuda.max_memory_allocated`), pico de RAM y tamaño en disco descargado, exportando resultados a JSON.

### 3. Capturar baseline CPU actual (`cpu-fast`)
- Ejecutar el pipeline actual de `server/` (CPU ligero: `faster-whisper` `int8` + `ct2fast-opus-mt-*` + `neutts-mini-1`) sobre los mismos clips de referencia y pares de idiomas.
- Guardar tiempos por etapa, consumo de RAM/disco y los audios de salida en `server/benchmarks/outputs/baseline_cpu/` para usarlos como referencia directa en la comparativa A/B.

### 4. Ejecutar benchmarks empíricos en GPU por etapa y E2E (RTX 4090)
- **4a. Benchmark STT GPU:** medir `faster-whisper` (`large-v3-turbo` y `large-v3`, en `float16` e `int8_float16`) frente al baseline CPU; evaluar precisión (WER/observación cualitativa sobre modismos y ruido), latencia y VRAM pico.
- **4b. Benchmark Traducción IA local:** medir los top 2–3 candidatos seleccionados probando tanto traducción frase a frase como **traducción contextual** (pasando 2–3 frases previas como contexto) sobre los segmentos transcritos; evaluar naturalidad, tratamiento de modismos, latencia, VRAM pico y estabilidad de formato de salida (sin texto extra ni alucinaciones).
- **4c. Benchmark TTS *zero-shot* GPU:** medir los top 2–3 candidatos seleccionados usando la muestra de voz extraída del locutor; evaluar fidelidad de clonación vocal, naturalidad prosódica, artefactos en los pares `EN → ES`, `ES → EN` y par extra, latencia por segmento y VRAM pico.
- **4d. Prueba combinada E2E y descarga anónima limpia:**
  - Componer la ejecución E2E de las combinaciones ganadoras para **`gpu-balanced` (≤ 6–8 GB VRAM)** y **`gpu-quality` (≤ 12–16 GB VRAM)** comprobando que la VRAM simultánea (o secuencial con carga/descarga controlada) cabe en cada perfil y que la latencia total por segmento se mantiene dentro del presupuesto de **≤ 10–20 s**.
  - Verificar en entorno limpio sin credenciales (`HF_TOKEN="" HUGGING_FACE_HUB_TOKEN=""` y `HF_HOME` temporal vacío) que todos los modelos seleccionados se descargan sin errores ni tokens.
  - Guardar los audios A/B finales en `server/benchmarks/outputs/ab_samples/` con nombres claros para escucha directa del usuario.

### 5. Redactar informe de benchmark, perfiles de hardware y estrategia de aceleración
- Crear `docs/gpu-models-benchmark.md` (y `server/benchmarks/README.md` con instrucciones de reproducción) recogiendo:
  - Matriz completa de criba (licencias, descarga anónima, soporte de 9 idiomas, motivos de descarte).
  - Tablas de métricas objetivas (CPU baseline vs. candidatos GPU por etapa y E2E: latencia, VRAM pico, RAM, disco).
  - Análisis cualitativo (errores de transcripción, mejora de traducción con contexto, fidelidad de clonación vocal).
  - Especificación de perfiles de hardware recomendados: `cpu-fast`, `gpu-balanced` (`6–8 GB VRAM`) y `gpu-quality` (`≥ 12 GB VRAM`), incluyendo requisitos de VRAM/RAM/disco y latencia esperada.
  - Análisis de aceleración GPU: estrategia principal **NVIDIA CUDA** y evaluación técnica de viabilidad para **Vulkan (`llama.cpp`)** y **AMD ROCm** (qué componentes son portables hoy y cuáles requieren CUDA/ROCm).
  - Guía de escucha A/B apuntando a los archivos locales en `server/benchmarks/outputs/ab_samples/`.

### 6. Revisión A/B con el usuario y actualización aprobada de `specs/tech-stack.md`
- Presentar al usuario el resumen del informe, la recomendación de ganadores por perfil y las rutas de las muestras de audio A/B para su escucha y validación manual.
- **Tras recibir la aprobación explícita del usuario**, actualizar `specs/tech-stack.md` y `specs/tech-stack.en.md` incorporando los modelos y runtimes aprobados para los perfiles GPU (manteniendo intacta la sección del núcleo ligero CPU).
- Ejecutar las validaciones finales de higiene (`git status --short`, `cd server && uv run pytest -v`) y registrar todas las evidencias en `specs/2026-12-27-investigacion-benchmark-modelos-gpu/validation.md`.
