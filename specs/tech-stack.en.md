# Tech Stack — Stood

> 🌐 **Language:** [Español](tech-stack.md) | English

> **Stack Governance Rule:** Every component, library, AI model, runtime, or tool used in the project must be listed in this document. **Before introducing any new technology or dependency not listed here, it must be explicitly proposed, justified, and validated**, and this file updated upon approval.

---

## 1. Shared AI Core (Local / CPU)
| Component | Technology / Model | Rationale |
| :--- | :--- | :--- |
| **TTS & Voice Cloning** | `neuphonic/neutts-mini-1` (quantized GGUF `Q8_0` weights + lightweight decoder, ~80–90 MB) | Runs on CPU (PC and Android ARM64) without GPU or PyTorch, supports 9 languages (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`), very low latency (~48 ms on Android), and voice cloning from a few seconds of reference audio. |

*License note:* `neutts-mini-1` is distributed under the *NeuTTS Open License 1.1* (with Apache 2.0 / BSD 3-Clause components); accepting the terms on Hugging Face is required before downloading the weights.

---

## 2. Product 1 — Stood Keyboard (Android)

### Language, UI & Framework
- **Language:** Kotlin.
- **App UI (settings, voice profiles, onboarding):** Jetpack Compose (Material 3).
- **System keyboard:** Android `InputMethodService` (integrated with Compose or lightweight views for low memory overhead inside the IME process).
- **Build System:** Gradle with Kotlin DSL.
- **Target SDK:** `minSdk 26` (Android 8.0), `targetSdk 35`, primary ABI `arm64-v8a`.

### Native Inference & On-Device AI
- **TTS Runtime (`neutts-mini-1`):** Native C/C++ build via **Android NDK + CMake** (`libneutts.so` from the official `neuphonic/neutts` repository) exposed to Kotlin via **JNI**.
- **Local translation:** **Google ML Kit On-Device Translation** (`com.google.mlkit:translate`, downloadable per-language models, 100% offline execution, lightweight, and free).
- **Automatic language detection:** **Google ML Kit Language Identification** (`com.google.mlkit:language-id`, 100% offline execution, ~1 MB bundled).

### Audio, Sharing & Storage
- **Voice sample recording:** Android `AudioRecord` (PCM 16-bit mono for best compatibility with the cloning reference).
- **Output audio encoding:** Android `MediaCodec` / `MediaMuxer` to a universal lightweight format (`.m4a` AAC or `.ogg` Opus) compatible with WhatsApp and Telegram.
- **Sending / Sharing:** `FileProvider` + `Intent.ACTION_SEND` (universal sharing) and `InputConnection.commitContent` support where supported by the target app.
- **Local persistence:** **Jetpack DataStore (Preferences)** for settings and private internal app storage for voice samples/profiles.

### Quality, Testing & Signing
- **Tests:** JUnit 5, MockK (unit tests) and AndroidX Test / Instrumented Tests (on-device pipeline verification).
- **Distribution:** Signed `release` build (APK and AAB) using the developer's existing keystore.

---

## 3. Product 2 — Stood Dub (Chromium Extension + Local PC Server)

### Browser Extension (Chrome, Brave, Edge, etc.)
- **Standard:** Chrome Extension **Manifest V3**.
- **Language & bundling:** **TypeScript** + **Vite** (with an MV3 build plugin).
- **Audio capture & playback:** `chrome.tabCapture` + **Offscreen Document** + **Web Audio API** (capture tab audio, mute original, play dubbed stream).
- **Local server communication:** **WebSocket** (`ws://127.0.0.1:<port>`) with low-latency streaming audio and JSON control messages.
- **Video synchronization:** Content Script over `<video>` DOM elements (buffer/delay management when supported by the player, with automatic no-delay fallback).

### Local PC Server (Windows & Linux)
- **Language & environment management:** **Python 3.11+** managed with **`uv`** (fast, reproducible installs on Windows and Linux).
- **Server & transport:** **FastAPI** + **Uvicorn** (REST status/config endpoints + bidirectional WebSocket).
- **Voice Activity Detection (VAD):** **Silero VAD** (ONNX Runtime on CPU) for natural sentence segmentation without clipping words.
- **Speech-to-Text (STT) on CPU:** **`faster-whisper`** (CTranslate2 engine on CPU with `int8` quantized models such as `tiny` / `base` / `small`).
- **Local translation on CPU:** **CTranslate2 + MarianMT / Opus-MT models** (or equivalent lightweight CPU wrapper).
- **TTS & Voice Cloning on CPU:** official **`neutts`** library (`NeuTTSMini` over `neutts-mini-1`).
- **Audio utilities:** `numpy` and `soundfile` / `av` (PyAV) for resampling and chunk encoding.

### Adaptive GPU Profiles (High Quality, 100% Zero-Token — Approved in Phase 22)
*(Optional and isolated from the default lightweight `cpu-fast` profile, which remains intact for machines without a GPU or with `< 6 GB VRAM`. All GPU models download 100% anonymously under MIT / Apache 2.0 licenses. Primary target: **NVIDIA CUDA**; Vulkan via `llama.cpp` and AMD ROCm remain future roadmap options.)*

| Profile | Target hardware | STT (`faster-whisper` GPU) | Contextual translation (`llama-cpp-python` GGUF) | Zero-shot cloning TTS (`PyTorch` CUDA) |
| :--- | :--- | :--- | :--- | :--- |
| **`cpu-fast`** *(default base)* | No GPU or `< 6 GB VRAM` | `faster-whisper` `small` (`int8`, CPU) | `ct2fast-opus-mt-*` (`int8`, CPU) | `neuphonic/neutts-mini-1` (`Q8_0`, CPU) |
| **`gpu-balanced`** | `6–8 GB VRAM` | `mobiuslabsgmbh/faster-whisper-large-v3-turbo` (`int8_float16`) | `Qwen/Qwen3-4B-GGUF` (`Q4_K_M`) | `Qwen/Qwen3-TTS-12Hz-0.6B-Base` *(fast alt.: `ResembleAI/chatterbox`)* |
| **`gpu-quality`** | `≥ 12 GB VRAM` | `Systran/faster-whisper-large-v3` (`int8_float16`) | `Qwen/Qwen2.5-7B-Instruct-GGUF` (`Q4_K_M`) or `Qwen/Qwen3-8B-GGUF` (`Q4_K_M`) | `Qwen/Qwen3-TTS-12Hz-1.7B-Base` |

*Approved GPU runtimes (isolated from the base CPU environment):* **PyTorch** (CUDA), **`llama-cpp-python`** (CUDA / GGUF), and **`qwen-tts`** (Apache 2.0; optional **`chatterbox-tts`** MIT alternative in a separate environment due to a `transformers` version conflict). See empirical metrics and benchmark notes in [`docs/gpu-models-benchmark.md`](../docs/gpu-models-benchmark.md).

### Packaging & Distribution
- **Public repository:** GitHub with install and launch scripts for **Windows** (PowerShell / `.bat`) and **Linux** (`bash`).
- **Cross-platform graphical installer (`installer/`):** **Go 1.23+** + **Fyne v2** (`fyne.io/fyne/v2`), self-contained native binary with no JRE or WebView required, handling browser/extension detection, SHA-256-verified GitHub Release downloads, in-place install/updates of `stood-dub-server`, and Native Messaging registration on Windows and Linux.
- **Extension:** Clean `.zip` package compliant with **Chrome Web Store** policies (compatible with Chrome, Brave, Edge, and other Chromium browsers).

---

## 4. Development Tools & Workflow
- **Version control:** Git (feature branches following the phases in [`roadmap.en.md`](roadmap.en.md)).
- **Specifications:** `specs/` directory in the repository.
