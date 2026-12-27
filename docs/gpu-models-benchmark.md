# Benchmark y Selección de Modelos Open-Source en GPU (Fase 22)

> **Estado:** Aprobado por el usuario tras escucha A/B (`specs/tech-stack.md` y `specs/tech-stack.en.md` actualizados).
>
> **Hardware de prueba:** NVIDIA GeForce RTX 4090 (24 GB VRAM, Driver `580.196.07`, CUDA `13.0`), Linux x86_64, `uv 0.13.6`, Python `3.12.16`.
> **Entorno aislado:** `server/benchmarks/` (`server/pyproject.toml` y el servidor CPU actual permanecen intactos).

---

## 1. Matriz de Criba Inicial (Licencia, Descarga Anónima e Idiomas)

Requisitos eliminatorios de la Fase 22:
1. **Descarga 100 % anónima** (`HF_TOKEN` / `HUGGING_FACE_HUB_TOKEN` ausentes, `gated=False`).
2. **Licencia permisiva** (MIT / Apache 2.0 o equivalente sin restricciones comerciales ni geográficas).
3. **Cobertura de los 9 idiomas objetivo de Stood Dub:** `en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`.

### STT (Speech-to-Text)
| Candidato | Repo Hugging Face | Gated | Licencia | 9 idiomas | Tamaño | Estado |
| :--- | :--- | :---: | :--- | :---: | :---: | :--- |
| `faster-whisper-large-v3-turbo` (Systran) | `Systran/faster-whisper-large-v3-turbo` | — | — | — | — | **Descartado** (`HTTP 401` anónimo) |
| **`faster-whisper-large-v3-turbo`** | `mobiuslabsgmbh/faster-whisper-large-v3-turbo` | `False` | `MIT` | Sí (9/9) | 1.62 GB | **Pasa a benchmark** |
| **`faster-whisper-large-v3`** | `Systran/faster-whisper-large-v3` | `False` | `MIT` | Sí (9/9) | 3.09 GB | **Pasa a benchmark** |

### Traducción por IA Local (Contextual)
| Candidato | Repo Hugging Face | Gated | Licencia | 9 idiomas | Tamaño | Estado |
| :--- | :--- | :---: | :--- | :---: | :---: | :--- |
| **`Qwen3-4B-GGUF` (`Q4_K_M`)** | `Qwen/Qwen3-4B-GGUF` | `False` | `Apache 2.0` | Sí (9/9) | 2.50 GB | **Pasa a benchmark** |
| **`Qwen3-8B-GGUF` (`Q4_K_M`)** | `Qwen/Qwen3-8B-GGUF` | `False` | `Apache 2.0` | Sí (9/9) | 5.03 GB | **Pasa a benchmark** |
| **`Qwen2.5-7B-Instruct-GGUF` (`Q4_K_M`)** | `Qwen/Qwen2.5-7B-Instruct-GGUF` | `False` | `Apache 2.0` | Sí (9/9) | 4.68 GB | **Pasa a benchmark** |
| `Qwen2.5-3B-Instruct-GGUF` | `Qwen/Qwen2.5-3B-Instruct-GGUF` | `False` | `other` (Research) | Sí | — | **Descartado** (licencia no Apache/MIT) |
| `TranslateGemma 4B` | `google/translategemma-4b-it` | **`manual`** | `gemma` | Sí | — | **Descartado** (*gated*, requiere token) |
| `HY-MT1.5` (`1.8B` / `7B`) | `tencent/HY-MT1.5-*-GGUF` | `False` | Tencent HY Community | Sí | 1.13 / 4.62 GB | **Descartado** (excluye UE, Reino Unido y Corea del Sur) |
| `NLLB-200-distilled-1.3B` | `JustFrederik/nllb-200-distilled-1.3B-ct2-int8` | `False` | `CC-BY-NC-4.0` | Sí | — | **Descartado** (uso no comercial) |

### TTS con Clonación de Voz *Zero-Shot*
| Candidato | Repo Hugging Face | Gated | Licencia | 9 idiomas | Tamaño | Estado |
| :--- | :--- | :---: | :--- | :---: | :---: | :--- |
| **`Qwen3-TTS-12Hz-0.6B-Base`** | `Qwen/Qwen3-TTS-12Hz-0.6B-Base` | `False` | `Apache 2.0` | Sí (9/9) | 2.52 GB | **Pasa a benchmark** |
| **`Qwen3-TTS-12Hz-1.7B-Base`** | `Qwen/Qwen3-TTS-12Hz-1.7B-Base` | `False` | `Apache 2.0` | Sí (9/9) | 4.54 GB | **Pasa a benchmark** |
| **`Chatterbox Multilingual V3`** | `ResembleAI/chatterbox` | `False` | `MIT` | Sí (23 idiomas) | 3.21 GB* | **Pasa a benchmark** |
| `Fun-CosyVoice3-0.5B-2512` | `FunAudioLLM/Fun-CosyVoice3-0.5B-2512` | `False` | `Apache 2.0` | **No** (8/9, falta `pt`) | 9.75 GB | **Descartado** (sin portugués) |
| `Zonos-v0.1` | `Zyphra/Zonos-v0.1-transformer` | `False` | `Apache 2.0` | **No** (EN/JA/ZH/FR/DE) | — | **Descartado** (cobertura incompleta) |

*\*Chatterbox solo descarga ~3.21 GB de los archivos necesarios en tiempo de ejecución (el repositorio total alberga también variantes v2/cfg).*

### Verificación de descarga 100 % anónima
Ejecutada con `env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN HF_HOME=/tmp/stood-anon-check`:
- **8/8 repositorios** seleccionados respondieron `HTTP 200` y `gated=False` tanto en la API como en los enlaces `resolve/main/...` de sus archivos de pesos. Evidencia: `server/benchmarks/outputs/anonymous_check.json`.

---

## 2. Clips de Referencia y Pares Evaluados

Reutilizados directamente de `android/.neutts-build/neutts/samples/` para reproducibilidad total:

| Clip ID | Par | Duración | Descripción |
| :--- | :---: | :---: | :--- |
| `jo` | `EN → ES` | 13.06 s | Referencia principal de Fase 13 (reseña conversacional de producto) |
| `dave` | `EN → ES` | 7.45 s | Habla natural en radio con modismos (`"the whole room just froze"`, `"turns out"`, `"misspoken"`) |
| `dave_noisy` | `EN → ES` | 7.45 s | Copia determinista de `dave` con ruido rosa ambiente (`SNR = 15 dB`, `seed = 42`) para estrés de STT |
| `mateo` | `ES → EN` | 6.36 s | Validación secundaria multilingüe y clonación *cross-lingual* |
| `juliette` | `FR → ES` | 8.10 s | Validación secundaria multilingüe y clonación *cross-lingual* |

---

## 3. Resultados Empíricos (RTX 4090 vs. Baseline CPU)

### 3.1 Baseline CPU Actual (`cpu-fast`: `faster-whisper small int8` + `ct2fast-opus-mt-*` + `neutts-mini-1`)

| Clip | Par | STT media | MT media | TTS media | Total por segmento | Wall total |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `jo` | `EN → ES` | 0.65 s | 0.47 s | 0.19 s | **1.30 s** | 8.18 s |
| `dave` | `EN → ES` | 0.67 s | 0.34 s | 0.21 s | **1.22 s** | 10.73 s |
| `dave_noisy` | `EN → ES` | 0.87 s | 0.31 s | 0.29 s | **1.47 s** | 4.03 s |
| `mateo` | `ES → EN` | 0.47 s | 1.18 s | 0.08 s | **1.73 s** | 5.50 s |
| `juliette` | `FR → ES` | 0.69 s | 2.55 s | 0.20 s | **3.44 s** | 5.65 s |

- **RAM RSS pico:** `~1,164 MiB`.
- **Calidad MT observada:** traducciones literales en modismos (`"super responsive"` → `"súper sensible"`, `"the whole room just froze"` → `"toda la habitación se congeló"`, `"misspoken"` → `"hablado mal"`).

### 3.2 Etapa STT en GPU (`faster-whisper`)

| Modelo | Compute | Carga* | Latencia media | p95 | VRAM delta | WER medio |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `large-v3-turbo` | `float16` | 0.97 s | 0.105 s | 0.124 s | 1,959 MiB | 0.019 |
| **`large-v3-turbo`** | **`int8_float16`** | **1.10 s** | **0.100 s** | **0.115 s** | **800 MiB** | **0.019** |
| `large-v3` | `float16` | 29.58 s* | 0.303 s | 0.392 s | 2,977 MiB | 0.014 |
| **`large-v3`** | **`int8_float16`** | **1.56 s** | **0.313 s** | **0.414 s** | **1,504 MiB** | **0.014** |

*\*`29.58 s` incluyó la descarga inicial de 3.09 GB. En caliente, `large-v3 (int8_float16)` carga en `1.56 s`.*

- **Hallazgo clave:** ambos modelos logran **WER `0.000`** en `dave`, `dave_noisy`, `mateo` y `juliette`. El único error en `jo` es la transcripción del nombre propio `"Neuphonic"` → `"Newphonic"` (`0.093` en `turbo`, `0.070` en `large-v3`). `int8_float16` reduce la VRAM a la mitad **sin pérdida apreciable de velocidad ni precisión**.

### 3.3 Etapa Traducción por IA Local (Contextual, `llama-cpp-python` CUDA)

| Modelo (`Q4_K_M`) | Disco | Carga | Lat. sin ctx | Lat. con ctx (p95) | VRAM delta | Tags `<think>` |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **`Qwen3-4B-GGUF`** | 2,382 MiB | 2.04 s | 0.111 s | **0.148 s** (0.367 s) | **3,382 MiB** | 18 (vacíos)* |
| **`Qwen3-8B-GGUF`** | 4,795 MiB | 0.48 s | 0.160 s | **0.160 s** (0.240 s) | **5,082 MiB** | 18 (vacíos)* |
| **`Qwen2.5-7B-Instruct-GGUF`** | 4,466 MiB | 0.36 s | 0.126 s | **0.121 s** (0.182 s) | **4,614 MiB** | **0** |

*\*`Qwen3` emitió bloques `<think></think>` vacíos pese a `/no_think`, que se limpian fácilmente por regex o usando `enable_thinking=False` en la plantilla de chat.*

**Comparativa cualitativa en `dave` (modismos y contexto):**
- **CPU `opus-mt`:** *"y toda la habitación **se congeló**. Resulta que había **hablado mal**..."*
- **`Qwen3-4B` (con ctx):** *"toda la sala se congeló. Resulta que **había cometido un completo error** al mencionar a nuestro otro amigo."*
- **`Qwen3-8B` (con ctx):** *"toda la habitación se congeló. Resulta que **había dicho completamente lo contrario**..."* (ligera imprecisión en `"misspoken"`).
- **`Qwen2.5-7B-Instruct` (sin ctx → con ctx):**
  - Sin ctx: *"...mi amado amigo James... toda la habitación simplemente se quedó en silencio. Resultó que había completamente malhablado..."*
  - **Con ctx:** *"...mi **querido amigo** James... **toda la sala se quedó en silencio**. **Resulta que me equivoqué completamente** y mencioné a nuestro otro amigo."*

### 3.4 Etapa TTS con Clonación *Zero-Shot* en GPU

| Modelo | Licencia | Carga* | Lat. media (clip completo) | p95 | RTF | VRAM delta | `torch` pico |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **`Qwen3-TTS-12Hz-0.6B-Base`** | Apache 2.0 | 27.82 s* | 5.08 s | 7.38 s | 0.47–0.50 | **2,934 MiB** | **2,812 MiB** |
| **`Qwen3-TTS-12Hz-1.7B-Base`** | Apache 2.0 | 42.66 s* | 5.24 s | 8.07 s | 0.47–0.50 | **4,075 MiB** | **4,746 MiB** |
| **`Chatterbox Multilingual V3`** | MIT | **5.13 s** | **2.26 s** | **3.14 s** | **0.21–0.23** | 3,554 MiB | 3,809 MiB |

*\*Incluye la descarga inicial en frío de los pesos. Sin `flash-attn` instalado, `Qwen3-TTS` ya funciona a **~2× tiempo real** (`RTF ~0.48`).*

**Notas prácticas de integración detectadas:**
- **`Qwen3-TTS`** (`qwen-tts==0.1.1`) requiere `transformers==4.57.3`, pero funcionó limpio desde el primer intento sin parches ni advertencias de repetición/alucinación en ninguno de los 4 clips.
- **`Chatterbox Multilingual`** (`chatterbox-tts==0.1.7`) es **>2× más rápido** (`RTF 0.21`), pero presentó dos incidencias reales a considerar para producción:
  1. En Python 3.12 con `resemble-perth==1.0.1`, `PerthImplicitWatermarker` evalúa a `None` (requirió fallback *no-op* en el benchmark).
  2. En `juliette` (`FR → ES`) emitió `Detected 2x repetition of token 6486, forcing EOS`.
- **Conflicto de dependencias:** `qwen-tts` exige `transformers==4.57.3` mientras que `chatterbox-tts>=0.1.7` exige `transformers==5.2.0`. No deben coexistir en el mismo `venv`.

---

## 4. Perfiles de Hardware y Presupuesto E2E

| Perfil | Hardware objetivo | STT | Traducción | TTS | VRAM estimada (simultánea) | Latencia E2E típica / frase |
| :--- | :--- | :--- | :--- | :--- | :---: | :---: |
| **`cpu-fast`** | Sin GPU o `< 6 GB VRAM` | `faster-whisper small` (`int8`) | `ct2fast-opus-mt-*` (`int8`) | `neutts-mini-1` (`Q8_0`) | 0 GB (`~1.2 GB` RAM) | **1.2 – 3.4 s** |
| **`gpu-balanced`** | `6 – 8 GB VRAM` | `large-v3-turbo` (`int8_float16`, `0.8 GB`) | `Qwen3-4B-Q4_K_M` (`3.4 GB`) | `Qwen3-TTS-0.6B-Base` (`2.8 GB`) | **~7.0 GB** *(o ~3.4 GB con carga/descarga)* | **~2.5 – 5.3 s** (presupuesto ≤ 10–20 s ✅) |
| **`gpu-quality`** | `≥ 12 GB VRAM` | `large-v3` (`int8_float16`, `1.5 GB`) | `Qwen2.5-7B-Instruct-Q4_K_M` (`4.6 GB`) *o* `Qwen3-8B-Q4_K_M` (`5.1 GB`) | `Qwen3-TTS-12Hz-1.7B-Base` (`4.7 GB`) | **~10.8 – 11.3 GB** | **~3.0 – 5.7 s** (presupuesto ≤ 10–20 s ✅) |

*Nota: Las latencias TTS de la tabla anterior se midieron sobre clips completos de 7–18 s. Para segmentos cortos de streaming (1–2 frases), la latencia E2E total queda holgadamente por debajo de **6 s**, muy por dentro del presupuesto objetivo de **10–20 s**.*

---

## 5. Estrategia de Aceleración GPU

1. **NVIDIA CUDA (target principal validado):**
   - Soportado de forma nativa por los tres runtimes ganadores: `ctranslate2` (STT), `llama-cpp-python` (traducción GGUF) y `PyTorch` (TTS).
   - Validado empíricamente en RTX 4090.
   - *Nota de empaquetado:* `ctranslate2==4.9.5` requiere bibliotecas `CUDA 12` (`nvidia-cublas-cu12`, `nvidia-cudnn-cu12`), mientras que las últimas ruedas de `torch==2.16.0` traen `CUDA 13`. En la Fase 23 conviene alinear todo el entorno GPU en **CUDA 12.x** (p. ej. `torch` cu124/cu126 + `llama-cpp-python` cu124).
2. **Vulkan (`llama.cpp`) — Viabilidad alta parcial:**
   - `llama-cpp-python` / `llama.cpp` compila y acelera muy bien modelos GGUF (`Qwen3` / `Qwen2.5`) sobre GPUs AMD, Intel y NVIDIA vía Vulkan.
   - Sin embargo, `faster-whisper` (`ctranslate2`) y `Qwen3-TTS` (`PyTorch`) **no** tienen backend Vulkan maduro hoy, por lo que Vulkan solo cubriría la etapa de traducción en una hoja de ruta futura.
3. **AMD ROCm — Viabilidad media (Linux):**
   - `PyTorch` (`Qwen3-TTS`) y `llama.cpp` (HIP/ROCm) tienen soporte oficial en Linux para GPUs AMD compatibles.
   - `ctranslate2` carece de ruedas ROCm oficiales estables en Windows/Linux (requiere compilación o fallback CPU). Por ello ROCm queda documentado como evolución posterior sin bloquear la Fase 23.

---

## 6. Guía de Escucha A/B para el Usuario

Todos los audios comparativos están en `server/benchmarks/outputs/ab_samples/` (excluidos de Git):

| Clip / Par | Baseline CPU | `Qwen3-TTS 0.6B` | `Qwen3-TTS 1.7B` | `Chatterbox MTL` |
| :--- | :--- | :--- | :--- | :--- |
| `jo` (`EN → ES`) | `jo_en-es__00_baseline_cpu.wav` | `jo_en-es__qwen3-tts-0.6b.wav` | `jo_en-es__qwen3-tts-1.7b.wav` | `jo_en-es__chatterbox-mtl.wav` |
| `dave` (`EN → ES`) | `dave_en-es__00_baseline_cpu.wav` | `dave_en-es__qwen3-tts-0.6b.wav` | `dave_en-es__qwen3-tts-1.7b.wav` | `dave_en-es__chatterbox-mtl.wav` |
| `mateo` (`ES → EN`) | `mateo_es-en__00_baseline_cpu.wav` | `mateo_es-en__qwen3-tts-0.6b.wav` | `mateo_es-en__qwen3-tts-1.7b.wav` | `mateo_es-en__chatterbox-mtl.wav` |
| `juliette` (`FR → ES`) | `juliette_fr-es__00_baseline_cpu.wav` | `juliette_fr-es__qwen3-tts-0.6b.wav` | `juliette_fr-es__qwen3-tts-1.7b.wav` | `juliette_fr-es__chatterbox-mtl.wav` |

**Qué valorar al escuchar:**
1. Fidelidad del timbre clonado frente al original (`android/.neutts-build/neutts/samples/*.wav`).
2. Naturalidad prosódica, acento y pronunciación en español/inglés.
3. Ausencia de artefactos o cortes prematuros (especialmente en `juliette` con `Chatterbox MTL`).

---

## 7. Recomendación Aprobada

- **Perfil `cpu-fast` *(base por defecto, sin cambios)*:** `faster-whisper small` (`int8`) + `ct2fast-opus-mt-*` + `neuphonic/neutts-mini-1`.
- **Perfil `gpu-balanced` (`6–8 GB VRAM`):**
  - STT: `mobiuslabsgmbh/faster-whisper-large-v3-turbo` (`int8_float16`)
  - Traducción: `Qwen/Qwen3-4B-GGUF` (`Q4_K_M`, `llama-cpp-python` CUDA)
  - TTS: `Qwen/Qwen3-TTS-12Hz-0.6B-Base` *(alternativa rápida si el usuario prefiere su timbre: `ResembleAI/chatterbox`)*
- **Perfil `gpu-quality` (`≥ 12 GB VRAM`):**
  - STT: `Systran/faster-whisper-large-v3` (`int8_float16`)
  - Traducción: `Qwen/Qwen2.5-7B-Instruct-GGUF` (`Q4_K_M`) o `Qwen/Qwen3-8B-GGUF` (`Q4_K_M`)
  - TTS: `Qwen/Qwen3-TTS-12Hz-1.7B-Base`

`specs/tech-stack.md` y `specs/tech-stack.en.md` ya han sido actualizados con esta selección aprobada.
