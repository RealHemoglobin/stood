# Requisitos — Fase 22: Investigación, benchmark y selección de modelos Open-Source de Alta Calidad (GPU, sin tokens)

## Contexto
Esta especificación corresponde a la **Fase 22** (primera fase del bloque *Exploración y evolución — Perfiles de Alta Calidad en GPU (Servidor Adaptativo)*) definida en `specs/roadmap.md`.

Tras completar el Producto 2 (**Stood Dub**) con su perfil ligero en CPU y su distribución multiplataforma (Fases 13–21), el objetivo de esta fase es investigar, probar empíricamente en GPU y seleccionar los modelos *open-source* de **alta calidad** para las tres etapas del pipeline de doblaje —transcripción (STT), traducción por IA contextual y síntesis/clonación de voz *zero-shot* (TTS)— que darán soporte a los futuros perfiles adaptativos del servidor (Fases 23–26).

Todo modelo seleccionado debe cumplir dos condiciones irrenunciables antes de integrarse en el producto:
1. **Descarga 100 % anónima:** sin `HF_TOKEN`, sin formularios *gated* ni credenciales de terceros.
2. **Licencia permisiva y ejecución 100 % local:** preferiblemente MIT / Apache 2.0 (o equivalente compatible con distribución open-source y uso local sin restricciones comerciales ocultas).

## Alcance
- **Entorno aislado de benchmark (`server/benchmarks/`):**
  - Crear un espacio de pruebas de concepto reproducible e independiente con su propio entorno `uv` (`server/benchmarks/`), sin añadir dependencias pesadas de GPU ni modificar `server/pyproject.toml` ni el servidor CPU actual.
  - Añadir a `.gitignore` las carpetas de artefactos generados (`server/benchmarks/outputs/`, `server/benchmarks/cache/` o equivalentes) para impedir que pesos de modelos o audios temporales entren en Git.
- **Filtro previo (criba) y matriz comparativa:**
  - Realizar un filtrado documentado de los candidatos por etapa verificando: licencia, descarga anónima verificada sin `HF_TOKEN`, cobertura de los 9 idiomas objetivo de Stood Dub (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`), tamaño en disco y requisitos estimados de VRAM.
  - Seleccionar los **top 2–3 candidatos por etapa** para evaluación empírica real en la GPU local (**NVIDIA GeForce RTX 4090, 24 GB VRAM**):
    - **STT en GPU:** `faster-whisper` (`large-v3-turbo` y `large-v3` en `float16` / `int8_float16`) frente al baseline CPU actual (`small`/`base` `int8`).
    - **Traducción por IA local (con contexto de frases previas):** top 2–3 candidatos abiertos sin token en GGUF / CTranslate2 (evaluando entre `Qwen3` / `Qwen2.5-Instruct`, `HY-MT`, `TranslateGemma` si tiene pesos no-gated o `NLLB-200-distilled-1.3B`), midiendo mejora de naturalidad, modismos y coherencia con ventana de contexto frente a `ct2fast-opus-mt-*`.
    - **TTS con clonación de voz *zero-shot* en GPU:** top 2–3 candidatos multilingües abiertos sin token (evaluando entre `Qwen3-TTS`, `Chatterbox Multilingual`, `Fun-CosyVoice 3` / `CosyVoice 2`, `ZONOS3-Mini` u otros candidatos equivalentes que superen la criba) frente a `neutts-mini-1` en CPU.
- **Batería de clips y pares de idiomas para comparativa A/B:**
  - **Par principal (`EN → ES`):** clip base `jo.wav` más 1–2 clips de referencia más realistas (p. ej. habla rápida, modismos y/o ligero ruido de fondo) con texto de referencia para evaluar precisión de STT, calidad de traducción y fidelidad vocal.
  - **Pares secundarios de validación rápida:** `ES → EN` y al menos un par adicional (`FR → ES` o `JA → ES`) para comprobar robustez multilingüe y clonación *cross-lingual*.
  - Generación de muestras de audio A/B comparables (baseline CPU actual vs. candidatos GPU) listas para escucha manual por parte del usuario.
- **Mediciones cuantitativas y definición de perfiles de hardware:**
  - Medir en cada candidato: tiempo de carga en frío, latencia por segmento (media y p95), latencia total del pipeline E2E (presupuesto objetivo: **≤ 10–20 s**), pico de VRAM (`nvidia-smi` / `torch.cuda.max_memory_allocated` o equivalente), consumo de RAM y tamaño en disco descargado.
  - Verificar explícitamente la **descarga anónima limpia** (con `HF_TOKEN=""` y `HUGGING_FACE_HUB_TOKEN=""` y sin `~/.cache/huggingface/token` activo) para cada modelo ganador.
  - Definir la tabla de **perfiles de servidor por hardware**:
    - `cpu-fast` (Ligero CPU: sin GPU o `< 6 GB VRAM`, stack actual intacto),
    - `gpu-balanced` (Equilibrado GPU: `6–8 GB VRAM`),
    - `gpu-quality` (Alta Calidad GPU: `≥ 12 GB VRAM`).
  - **Estrategia de aceleración GPU:** priorizar **NVIDIA CUDA** como objetivo principal validado en benchmark, y documentar la viabilidad y hoja de ruta realista para **Vulkan** (p. ej. `llama.cpp`) y **AMD ROCm** sin bloquear la selección de modelos.
- **Propuesta de actualización del stack tecnológico:**
  - Elaborar un informe de benchmark consolidado con recomendación fundamentada de ganadores por perfil (`gpu-balanced` y `gpu-quality`).
  - **Gobernanza de `specs/tech-stack.md`:** presentar los resultados y muestras A/B al usuario para escucha y aprobación explícita antes de actualizar `specs/tech-stack.md` y `specs/tech-stack.en.md`.

## Fuera de alcance
- Integración de los modelos GPU en el código de producción de `server/src/stood_dub/` (corresponde a las Fases 23 y 24).
- Cambios en `server/pyproject.toml`, en los endpoints REST/WebSocket o en el comportamiento del perfil CPU actual.
- Cambios en la extensión Chromium (`extension/`), en el instalador gráfico (`installer/`) o en el Producto 1 (`android/`).
- Implementación o pruebas reales sobre GPUs AMD ROCm / Intel / Vulkan en esta fase (solo análisis de viabilidad documentado).
- Entrenamiento o *fine-tuning* de modelos propios.

## Decisiones
1. **Aislamiento del entorno de benchmark:** Todo el código, dependencias GPU y resultados de la Fase 22 vivirán en un entorno aislado (`server/benchmarks/` con su propio `venv` gestionado por `uv`), dejando `server/pyproject.toml` y el servidor CPU completamente intactos.
2. **Pares de idiomas y clips de prueba:** Se evaluará `EN → ES` como par principal (usando `jo.wav` + 1–2 clips de referencia realistas con modismos/habla natural) y se ejecutará una prueba rápida en 1–2 pares adicionales (`ES → EN` y `FR/JA → ES`).
3. **Amplitud de candidatos:** Se aplicará un filtro previo rápido (licencia permisiva + descarga anónima sin `HF_TOKEN` + soporte de los 9 idiomas) y se ejecutará benchmark real en la RTX 4090 sobre los **top 2–3 candidatos por etapa** (STT, Traducción y TTS), comparados en A/B contra el baseline CPU actual.
4. **Estrategia de aceleración GPU:** Se prioriza **NVIDIA CUDA** como target principal validado empíricamente y se documenta la viabilidad de **Vulkan (`llama.cpp`)** y **ROCm** como hoja de ruta futura sin bloquear la elección de los modelos ganadores.
5. **Cierre y gobernanza de `specs/tech-stack.md`:** Primero se entregará el informe de benchmark junto con las muestras de audio A/B para escucha manual del usuario; `specs/tech-stack.md` y `specs/tech-stack.en.md` se actualizarán únicamente tras recibir el visto bueno explícito del usuario sobre los modelos y runtimes elegidos.

## Restricciones
- **Privacidad y cero tokens (`specs/constitution.md`):** Ningún candidato que requiera `HF_TOKEN`, registro previo, aceptación manual de formularios *gated* o APIs en la nube puede ser seleccionado como ganador.
- **Gobernanza del stack (`specs/tech-stack.md`):** Las dependencias de benchmark quedan confinadas a `server/benchmarks/` y no pasan al stack oficial del proyecto hasta la aprobación explícita del usuario y la actualización de `specs/tech-stack.md` / `specs/tech-stack.en.md`.
- **Presupuesto de latencia y memoria:** La suma de etapas de los perfiles GPU debe situarse dentro del presupuesto de **≤ 10–20 s** de latencia total por segmento y respetar estrictamente los techos de VRAM de cada perfil (`≤ 6–8 GB` para `gpu-balanced` y `≤ 12–16 GB` para `gpu-quality`, dejando margen para descarga en reposo y ejecución simultánea con navegador/vídeo).
- **Higiene del repositorio:** No se deben commitear pesos de modelos, cachés ni archivos `.wav` generados por los benchmarks; solo scripts reproducibles, metadatos JSON ligeros y documentación/informes Markdown.
- **No regresión:** La suite actual del servidor (`cd server && uv run pytest -v`) debe seguir pasando al 100 % sin cambios.

## Entregables
- Entorno y scripts reproducibles de benchmark en `server/benchmarks/` (`README.md`, `pyproject.toml` aislado, scripts CLI por etapa y pipeline A/B, y script de verificación de descarga anónima).
- Informe técnico de investigación y benchmark (`docs/gpu-models-benchmark.md` o en la carpeta de spec/docs acordada) con:
  - Matriz de criba inicial (licencias, tokens, idiomas, tamaño y VRAM).
  - Resultados empíricos en RTX 4090 (latencia por etapa, latencia E2E, VRAM pico, RAM, disco) comparados frente al baseline CPU actual.
  - Definición final de perfiles de hardware (`cpu-fast`, `gpu-balanced`, `gpu-quality`) y análisis de aceleración (CUDA + viabilidad Vulkan/ROCm).
  - Recomendación clara de modelos ganadores para revisión del usuario.
- Paquete local de muestras de audio A/B (en `server/benchmarks/outputs/`, fuera de Git) con una guía breve para que el usuario escuche y compare calidad y clonación de voz.
- Actualización aprobada de `specs/tech-stack.md` y `specs/tech-stack.en.md` tras la confirmación del usuario.

## Supuestos abiertos
- La disponibilidad exacta de pesos no-*gated* y soporte real de los 9 idiomas en algunos modelos recientes (como `TranslateGemma`, `Qwen3-TTS`, `Chatterbox Multilingual`, `Fun-CosyVoice 3` o `ZONOS3-Mini`) se verificará empíricamente en la Tarea 1; cualquier candidato que resulte *gated*, carezca de licencia permisiva o no soporte los idiomas requeridos será descartado en la criba con evidencia documentada.
- La prueba en la RTX 4090 (24 GB VRAM) permitirá validar tanto el perfil `gpu-quality` como simular/verificar el techo de memoria de `gpu-balanced` (comprobando el pico real de VRAM ≤ 6–8 GB con cada configuración candidata).
