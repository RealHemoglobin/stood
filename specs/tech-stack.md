# Stack Tecnológico — Stood

> 🌐 **Idioma:** Español | [English](tech-stack.en.md)

> **Regla de Gobernanza del Stack:** Todo componente, librería, modelo de IA, runtime o herramienta usada en el proyecto debe figurar en este documento. **Antes de introducir cualquier nueva tecnología o dependencia que no esté aquí listada, se debe proponer, justificar y validar explícitamente**, actualizando este archivo tras su aprobación.

---

## 1. Núcleo de IA Compartido (Local / CPU)
| Componente | Tecnología / Modelo | Motivo |
| :--- | :--- | :--- |
| **TTS y Clonación de Voz** | `neuphonic/neutts-mini-1` (pesos cuantizados GGUF `Q8_0` + decoder ligero, ~80–90 MB) | Corre en CPU (PC y Android ARM64) sin GPU ni PyTorch, soporta 9 idiomas (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`), latencia muy baja (~48 ms en Android) y clonación con pocos segundos de audio. |

*Nota de licencia:* `neutts-mini-1` se distribuye bajo *NeuTTS Open License 1.1* (con componentes Apache 2.0 / BSD 3-Clause); requiere aceptar los términos en Hugging Face antes de descargar los pesos.

---

## 2. Producto 1 — Stood Keyboard (Android)

### Lenguaje, UI y Framework
- **Lenguaje:** Kotlin.
- **Interfaz de App (configuración, perfiles de voz, onboarding):** Jetpack Compose (Material 3).
- **Teclado del sistema:** Android `InputMethodService` (integrado con Compose o vistas ligeras para mínimo consumo de memoria en el proceso del teclado).
- **Build System:** Gradle con Kotlin DSL.
- **SDK objetivo:** `minSdk 26` (Android 8.0), `targetSdk 35`, ABI principal `arm64-v8a`.

### Inferencia Nativa e IA On-Device
- **Runtime TTS (`neutts-mini-1`):** Compilación nativa C/C++ mediante **Android NDK + CMake** (`libneutts.so` a partir del repositorio oficial `neuphonic/neutts`) expuesta a Kotlin mediante **JNI**.
- **Traducción local:** **Google ML Kit On-Device Translation** (`com.google.mlkit:translate`, modelos descargables por idioma, ejecución 100 % offline, bajo peso y gratuito).
- **Detección automática de idioma:** **Google ML Kit Language Identification** (`com.google.mlkit:language-id`, ejecución 100 % offline, ~1 MB empaquetado).

### Audio, Compartición y Almacenamiento
- **Grabación de muestra de voz:** Android `AudioRecord` (PCM 16-bit mono para máxima compatibilidad con la referencia de clonación).
- **Codificación de audio de salida:** Android `MediaCodec` / `MediaMuxer` a formato ligero universal (`.m4a` AAC o `.ogg` Opus) compatible con WhatsApp y Telegram.
- **Envío/Compartición:** `FileProvider` + `Intent.ACTION_SEND` (compartición universal) y soporte de `InputConnection.commitContent` donde la app receptora lo permita.
- **Persistencia local:** **Jetpack DataStore (Preferences)** para ajustes y almacenamiento interno privado de la app para muestras/perfiles de voz.

### Calidad, Testing y Firma
- **Tests:** JUnit 5, MockK (unitarios) y AndroidX Test / Instrumented Tests (verificación de pipeline en dispositivo).
- **Distribución:** Build `release` firmado (APK y AAB) utilizando el keystore existente del desarrollador.

---

## 3. Producto 2 — Stood Dub (Extensión Chromium + Servidor Local PC)

### Extensión de Navegador (Chrome, Brave, Edge, etc.)
- **Estándar:** Chrome Extension **Manifest V3**.
- **Lenguaje y empaquetado:** **TypeScript** + **Vite** (con plugin de build para extensiones MV3).
- **Captura y reproducción de audio:** `chrome.tabCapture` + **Offscreen Document** + **Web Audio API** (captura del audio de la pestaña, silenciado del original y reproducción del stream doblado).
- **Comunicación con servidor local:** **WebSocket** (`ws://127.0.0.1:<puerto>`) con audio en streaming de baja latencia y mensajes JSON de control.
- **Sincronización de vídeo:** Content Script sobre elementos `<video>` del DOM (gestión de buffer/retardo cuando el reproductor lo permita, con fallback automático sin retardo visual).

### Servidor Local PC (Windows y Linux)
- **Lenguaje y gestión de entorno:** **Python 3.11+** gestionado con **`uv`** (instalación rápida y reproducible en Windows y Linux).
- **Servidor y transporte:** **FastAPI** + **Uvicorn** (endpoints REST de estado/configuración + WebSocket bidireccional).
- **Detección de voz (VAD):** **Silero VAD** (`silero_vad.onnx` ejecutado directamente con **ONNX Runtime** en CPU + `numpy`, reutilizando el asset ONNX empaquetado con `faster-whisper` para evitar PyTorch/CUDA) para segmentar frases de forma natural sin cortar palabras.
- **Transcripción (STT) en CPU:** **`faster-whisper`** (motor CTranslate2 en CPU con modelos cuantizados `int8`, ej. `tiny` / `base` / `small` según equipo).
- **Traducción local en CPU:** **CTranslate2 + modelos MarianMT / Opus-MT** (modelos preconvertidos `ct2fast-opus-mt-*` en `int8` con **`sentencepiece`** ligero para tokenización/destokenización, sin PyTorch ni `transformers`).
- **Síntesis y Clonación (TTS) en CPU:** librería oficial **`neutts`** (`NeuTTSMini` sobre `neutts-mini-1`).
- **Utilidades de audio:** `numpy` y `soundfile` / `av` (PyAV) para remuestreo y codificación de chunks.

### Perfiles Adaptativos en GPU (Alta Calidad, 100 % sin tokens — Aprobados en Fase 22)
*(Opcionales e independientes del perfil base ligero `cpu-fast`, que se mantiene intacto para equipos sin GPU o con `< 6 GB VRAM`. Todos los modelos GPU se descargan de forma 100 % anónima con licencia MIT / Apache 2.0. Target principal: **NVIDIA CUDA**; Vulkan vía `llama.cpp` y AMD ROCm como hoja de ruta futura.)*

| Perfil | Hardware objetivo | STT (`faster-whisper` GPU) | Traducción contextual (`llama-cpp-python` GGUF) | TTS clonado *zero-shot* (`PyTorch` CUDA) |
| :--- | :--- | :--- | :--- | :--- |
| **`cpu-fast`** *(base por defecto)* | Sin GPU o `< 6 GB VRAM` | `faster-whisper` `small` (`int8`, CPU) | `ct2fast-opus-mt-*` (`int8`, CPU) | `neuphonic/neutts-mini-1` (`Q8_0`, CPU) |
| **`gpu-balanced`** | `6–8 GB VRAM` | `mobiuslabsgmbh/faster-whisper-large-v3-turbo` (`int8_float16`) | `Qwen/Qwen3-4B-GGUF` (`Q4_K_M`) | `Qwen/Qwen3-TTS-12Hz-0.6B-Base` *(alt. rápida: `ResembleAI/chatterbox`)* |
| **`gpu-quality`** | `≥ 12 GB VRAM` | `Systran/faster-whisper-large-v3` (`int8_float16`) | `Qwen/Qwen2.5-7B-Instruct-GGUF` (`Q4_K_M`) o `Qwen/Qwen3-8B-GGUF` (`Q4_K_M`) | `Qwen/Qwen3-TTS-12Hz-1.7B-Base` |

*Runtimes GPU aprobados (aislados del entorno CPU base):* **PyTorch** (CUDA), **`llama-cpp-python`** (CUDA / GGUF) y **`qwen-tts`** (Apache 2.0; alternativa opcional **`chatterbox-tts`** MIT en entorno separado por incompatibilidad de versión de `transformers`). Ver métricas y guía de benchmark en [`docs/gpu-models-benchmark.md`](../docs/gpu-models-benchmark.md).

### Empaquetado y Distribución
- **Repositorio público:** GitHub con scripts de instalación y arranque para **Windows** (PowerShell / `.bat`) y **Linux** (`bash`).
- **Instalador gráfico multiplataforma (`installer/`):** **Go 1.23+** + **Fyne v2** (`fyne.io/fyne/v2`), binario nativo autocontenido sin JRE ni WebView para detectar navegadores/extensión, descargar Releases verificadas con SHA-256, instalar y actualizar `stood-dub-server` en sitio y registrar Native Messaging en Windows y Linux.
- **Extensión:** Paquete `.zip` limpio y conforme a las políticas de **Chrome Web Store** (compatible con Chrome, Brave, Edge y otros Chromium).

---

## 4. Herramientas de Desarrollo y Flujo de Trabajo
- **Control de versiones:** Git (trabajo por ramas de feature siguiendo las fases de `specs/roadmap.md`).
- **Especificaciones:** Carpeta `specs/` en el repositorio.
