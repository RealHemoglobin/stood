# Development Roadmap — Stood

> 🌐 **Language:** [Español](roadmap.md) | English

Development is divided into **two sequential products**, organized into small, complete, measurable, and reviewable phases. Product 2 will not start until Product 1 is finished, tested, and ready to install on a real Android phone.

---

## Block A — Product 1: Stood Keyboard (Android)

### ✅ Phase 1: Android Skeleton & Base Architecture *(Completed)*
**Goal:** Create a clean Android project structure ready for modular development and `arm64-v8a` testing.
- **Deliverables:**
  - [x] Android project (Kotlin + Jetpack Compose Material 3 + Gradle Kotlin DSL, `minSdk 26`, `targetSdk 35`, ABI `arm64-v8a`).
  - [x] Package structure (UI, domain, audio, DataStore persistence) and `.gitignore`.
  - [x] Base app navigation (home, voice profiles, languages, and settings).
- **Verification criteria:**
  - [x] Project builds without errors, passes base unit tests, and launches cleanly on an `arm64-v8a` device or emulator.

### ✅ Phase 2: Native NeuTTS Mini 1 Integration (NDK/JNI) *(Completed)*
**Goal:** Compile and integrate `libneutts.so` and achieve 100% offline CPU speech synthesis.
- **Deliverables:**
  - [x] Build and integrate `libneutts.so` via Android NDK/CMake and a JNI bridge to Kotlin.
  - [x] Local loading of quantized `neutts-mini-1` weights in memory.
  - [x] Minimal test screen ("Text → Synthesize and play") with latency measurement.
- **Verification criteria:**
  - [x] In airplane mode (no internet), pressing the test button generates and plays audible speech from text on CPU and reports synthesis time.

### ✅ Phase 3: Voice Recording, Profiles & Local Cloning *(Completed)*
**Goal:** Let the user record or import their own voice and use it as a local reference for synthesis.
- **Deliverables:**
  - [x] Audio recorder (`AudioRecord` PCM 16-bit) with level meter and a 5–15 s prompt script.
  - [x] Import an existing audio file as a vocal reference.
  - [x] Voice profile management (create, rename, set default, delete) in private app storage.
  - [x] Quick test of the cloned voice in supported languages.
- **Verification criteria:**
  - [x] A user records their voice in under 1 minute, saves it as a profile, and plays back synthesized phrases in Spanish and English using their timbre.

### ✅ Phase 4: Local On-Device Translation (ML Kit) *(Completed)*
**Goal:** Translate text between the 9 languages supported by `neutts-mini-1` 100% offline.
- **Deliverables:**
  - [x] Google ML Kit On-Device Translation integration.
  - [x] Language management screen: view status, download, and delete language packs with progress and storage usage indicators.
  - [x] Local translation service with source/target language detection and selection.
- **Verification criteria:**
  - [x] With packs downloaded and airplane mode on, translating phrases between Spanish, English, and a third language returns accurate results in under 1 second.

### ✅ Phase 5: Full In-App Pipeline & Audio Sharing *(Completed)*
**Goal:** Chain `Text → Translation → Cloned Voice → Shareable Lightweight File` inside the main app.
- **Deliverables:**
  - [x] End-to-end flow integration (source text → target translation → synthesis with active voice profile).
  - [x] Encode output audio to a lightweight messaging-friendly format (`.m4a` AAC or `.ogg` Opus via `MediaCodec`/`MediaMuxer`).
  - [x] Preview player and sharing via `FileProvider` + `Intent.ACTION_SEND`.
- **Verification criteria:**
  - [x] Type in Spanish inside the app, generate translated audio with the cloned voice, and send it to WhatsApp and Telegram as playable audio.

### ✅ Phase 6: Base Android Keyboard (`InputMethodService`) *(Completed)*
**Goal:** Implement the installable Android keyboard for everyday typing in any app.
- **Deliverables:**
  - [x] `InputMethodService` registered with Android.
  - [x] Lightweight QWERTY keyboard (letters, shift/caps, basic numbers/symbols, backspace, space, enter, and quick switch back to the previous keyboard).
  - [x] Text composition mode ready to connect to the voice action bar.
- **Verification criteria:**
  - [x] Enable Stood Keyboard in Android settings, type messages in WhatsApp and Telegram without lag or crashes, and switch back to the usual keyboard in one tap.

### ✅ Phase 7: Translated Voice & Direct Sending from the Keyboard *(Completed)*
**Goal:** Integrate translation, cloned synthesis, and audio sending directly in the keyboard's top action bar.
- **Deliverables:**
  - [x] Top bar with quick source → target language selector, active voice profile, and "Translate and generate audio" button.
  - [x] Asynchronous pipeline execution with visual progress indicator and cancel/preview controls.
  - [x] Audio sending via `InputConnection.commitContent` where supported, with direct `Intent.ACTION_SEND` fallback to the active app.
- **Verification criteria:**
  - [x] Inside a WhatsApp or Telegram chat, type a Spanish sentence with Stood Keyboard, tap the translated voice button, and send the cloned-voice audio smoothly. *(On WhatsApp for Android, `ACTION_SEND` opens its chat picker `ExternalShareAlias` because it does not declare audio support in `commitContent`.)*

### ✅ Phase 8: Onboarding, Model Management & Stability *(Completed)*
**Goal:** Ensure a clear first-run experience and rock-solid daily behavior.
- **Deliverables:**
  - [x] Guided onboarding flow: microphone permission, enabling the keyboard in settings, initial `neutts-mini-1` verification/extraction (`SHA256SUMS` + free space), and creating the first voice profile.
  - [x] Native engine memory management (background release after 2 min idle or `onTrimMemory`/`onLowMemory`, OOM prevention, clean cancellation of in-flight synthesis).
  - [x] Clear error messages and recovery when storage is low or a language pack is missing.
- **Verification criteria:**
  - [x] A new user can complete first-time setup step by step without external docs, and the app withstands rapid app/keyboard switching without crashes.

### ✅ Phase 9: Internationalization (i18n) & UI Localization *(Completed)*
**Goal:** Translate the entire Stood Keyboard interface (app, onboarding, and keyboard) into the 8 target languages, using **English** as the default fallback when the device language is unsupported.
- **Deliverables:**
  - [x] Base English resources (`res/values/strings.xml`) serving as the default fallback for any unsupported locale.
  - [x] Localized `strings.xml` resources for: Spanish (`es`), French (`fr`), European Portuguese (`pt-rPT`), German (`de`), Mandarin Chinese (`zh-rCN`), Korean (`ko`), and Japanese (`ja`).
  - [x] Per-app language configuration (`res/xml/locales_config.xml`) compatible with Android 13+ language preferences, and audit ensuring no user-facing strings are hardcoded.
  - [x] Layout review for longer strings (German, French, Portuguese) and CJK scripts (`zh-rCN`, `ko`, `ja`), including the bottom navigation bar and keyboard.
- **Verification criteria:**
  - [x] Switching the device language to any of the 8 supported locales displays the entire app and keyboard in that language; switching to an unsupported locale (e.g., Italian) falls back cleanly to English.

### ✅ Phase 10: Swipe / Gesture Typing & Local Word Suggestions *(Completed)*
**Goal:** Let users type by gliding their finger across letters with 100% local recognition and a word suggestion strip for the main languages.
- **Deliverables:**
  - [x] Compact local dictionary (frequency-ordered wordlist bundled in assets/storage, starting with Spanish and English and extensible to the remaining supported languages) with no network or external APIs.
  - [x] Touch-trail capture (`pointerInput`) over the QWERTY grid with a lightweight visual trail that does not interfere with normal tapping or long-press accents.
  - [x] Lightweight geometric gesture-typing matcher (comparing the normalized swipe path against ideal key-center paths in the dictionary) ranking candidates by score and frequency.
  - [x] Quick suggestion strip in the top bar to insert or swap the chosen candidate in one tap.
- **Verification criteria:**
  - [x] Swiping common Spanish and English words predicts and inserts the right word in under 100 ms in airplane mode without degrading normal tap latency. *(Verified on JVM: `avg=3.38 ms`, `max=6.90 ms` over 20,000 words, and on physical device `SM_S938B`.)*

### ✅ Phase 11: App Visual Redesign & Language Selectors *(Completed)*
**Goal:** Refresh the app's visual design (currently too plain) to give it a modern, polished, intuitive look—replacing horizontally scrolling language strips with ergonomic selectors—while keeping all existing functionality intact.
- **Deliverables:**
  - [x] Design exploration with multiple proposals (e.g., 2–3 visual directions / interactive mockups) so the user can choose their favorite before implementation. *(Approved Proposal A — Layered Teal.)*
  - [x] Replace horizontally scrolling language chip rows with a clearer, more intuitive selector (e.g., dropdown, bottom sheet, or grid showing language name, code, and download status). *(`LanguagePairBar` + `LanguagePickerSheet` `ModalBottomSheet`.)*
  - [x] Updated visual system (typography, palette, spacing, hierarchy, cards, and states) across the main screens (`Home`, `Profiles`, `Languages`, `Settings`, and `Onboarding`) preserving light/dark themes and all 8 languages.
  - [x] Full preservation of behavior, business logic, and all existing unit tests.
- **Verification criteria:**
  - [x] The chosen design is implemented across the entire app with no awkward horizontal language scrolling, polished aesthetics in both light and dark modes, proper layout across all 8 locales, and all functionality verified on a physical device. *(Verified on physical device `SM_S938B` in both light and dark modes; `testDebugUnitTest`, `assembleDebug`, and `lintDebug` green.)*

### ✅ Phase 12: Visual Polish, QA & Signed Release Build *(Completed)*
**Goal:** Leave Stood Keyboard finished, tested, and signed for real-device installation or Google Play release.
- **Deliverables:**
  - [x] Final app icon, Material 3 polish (light/dark themes), and accessibility review.
  - [x] Unit and instrumented test suite covering translation, profiles, localization, and audio pipeline.
  - [x] Signed Release configuration (APK and AAB) using the developer's existing keystore and physical-device QA checklist.
- **Verification criteria:**
  - [x] Release `1.0.0` build (R8/ProGuard) validated and **signed AAB** generated in Android Studio (`android/app/release/app-release.aab`, `mapping.txt`, `native-debug-symbols.zip`) ready for Google Play. *(Upgraded to Gradle 9.1.0 + AGP 9.0.1 + Kotlin 2.3.0 with JDK 25 support; `testDebugUnitTest`, `lintRelease`, `assembleRelease`, `bundleRelease`, and `connectedDebugAndroidTest` 7/7 on `SM-S938B - 17` green.)*

---

## Block B — Product 2: Stood Dub (Chromium Extension + Local PC Server)

### ✅ Phase 13: Local CPU Dubbing Pipeline (CLI/Offline) *(Completed)*
**Goal:** Validate quality and latency of the full CPU dubbing pipeline before building the networked server.
- **Deliverables:**
  - [x] Python project managed with `uv` (`server/`, Python 3.12, no PyTorch or CUDA).
  - [x] Modular CPU pipeline: `PyAV` → Silero VAD ONNX (`silero_vad_v6.onnx`) → automatic speaker voice reference extraction (5–10 s) → `faster-whisper` (`int8`) → local translation (`CTranslate2` + `ct2fast-opus-mt-*` + `sentencepiece`) → `neutts-mini-1` (cloned TTS).
  - [x] CLI script (`stood-dub`) processing audio/video files and reporting per-stage timings (console and `--report-json`).
- **Verification criteria:**
  - [x] Processing an English clip (`jo.wav`, 13.06 s) on a standard CPU in 100% offline mode (`HF_HUB_OFFLINE=1`) outputs Spanish dubbed audio preserving the original speaker's timbre with **2.301 s mean** per-segment latency (`seg 0 = 1.118 s`, `seg 1 = 3.484 s`). *(21/21 `pytest` tests green; manual checks confirmed by user.)*

### ✅ Phase 14: Local FastAPI Server + Streaming WebSocket *(Completed)*
**Goal:** Expose the local pipeline as a low-latency service ready to receive live browser audio.
- **Deliverables:**
  - [x] FastAPI + Uvicorn server listening on `127.0.0.1` with REST endpoints (status, available models, config) and bidirectional audio WebSocket.
  - [x] Chunked streaming processing with async queue, multi-session/cancellation handling, and memory cleanup on disconnect.
  - [x] Automated test client simulating a continuous audio stream and measuring latency and stability.
- **Verification criteria:**
  - [x] The server sustains at least 10 minutes of continuous streaming without memory leaks or audio queue stalls. *(600.53 s soak completed: 88 segments, `0.517 s` mean latency, `p95 = 0.600 s`, `0` errors, `0` queue drops, RSS `627.8 → 633.0 MiB` (`+5.3 MiB`); `36/36` `pytest` tests green.)*

### ✅ Phase 15: Chromium Extension MVP (Audio Capture & Replacement) *(Completed)*
**Goal:** Connect Chromium browsers (Chrome, Brave, Edge) to the local server to dub any tab playing video.
- **Deliverables:**
  - [x] Manifest V3 extension (TypeScript + Vite).
  - [x] Active-tab audio capture (`chrome.tabCapture` + Offscreen Document + Web Audio API), original audio muting (with optional ducking), and continuous playback of dubbed audio received over WebSocket.
  - [x] Control popup: server connection status, source (auto/manual) and target language selectors, original volume control, and Enable/Disable toggle.
- **Verification criteria:**
  - [x] Open a YouTube video (or another `<video>` page) in Chrome/Brave/Edge, enable the extension, and hear continuous dubbing in the original speaker's cloned voice. *(19/19 Vitest tests green, 36/36 `pytest` tests green, 9 languages verified on Hugging Face with `en` pivot, and manual validation completed by the user.)*

### ✅ Phase 16: Video Delay Buffer Sync & Livestream Mode *(Completed)*
**Goal:** Reduce audio/video drift via video buffering where supported, with reliable fallback for livestreams.
- **Deliverables:**
  - [x] Content Script detecting `<video>` elements and applying controlled playback buffering/delay to align video and dubbed audio on compatible VOD videos.
  - [x] Automatic detection of livestreams or unsupported players with seamless fallback to "no-buffer mode" (~2–4 s natural delay).
  - [x] Popup controls to toggle synced/live mode and manually tune offset (ms).
- **Verification criteria:**
  - [x] On compatible VOD videos, image and dubbed voice align acceptably; on livestreams or non-bufferable players, playback never stalls and audio flows with natural latency. *(39/39 Vitest tests green, 36/36 `pytest` tests green, MV3 + standalone `video-sync.content.js` IIFE build, and manual validation completed by the user.)*

### ✅ Phase 17: Windows/Linux Installers, Lightweight Service & GitHub Documentation (Local Server) *(Completed)*
**Goal:** Make it easy for anyone on Windows or Linux to install the local server without manually keeping a terminal open, with low idle RAM usage.
- **Deliverables:**
  - [x] One-step install and start scripts for **Windows** (`.bat`/PowerShell) and **Linux** (`bash`), including requirement checks (`stood-dub-models`) and automatic model download.
  - [x] Optional/automatic **windowless background user service** setup (`systemd --user` on Linux and scheduled task / hidden startup on Windows).
  - [x] **On-demand model loading and idle unloading** in the server (`STOOD_DUB_IDLE_UNLOAD_SECONDS=300`, `POST /models/unload`) to minimize RAM consumption when no dubbing session is active.
  - [x] Comprehensive GitHub `README.md`, `README.en.md`, and `server/README.md`: CPU/RAM requirements, step-by-step setup (Windows and Linux), service management, connecting the extension, and troubleshooting.
- **Verification criteria:**
  - [x] Clean setup from scratch on Linux and Windows scripts prepared following only the `README.md` instructions, leaving the server running in the background with no terminal window and low idle RAM usage. *(47/47 `pytest` tests green, 39/39 Vitest tests green, `bash -n` OK, `systemd --user` verified on Linux at `58.79 MiB` idle RSS and `POST /models/unload` `200`/`409`. Extension icons and popup logo unified with the Stood Android app icon. Manual Windows test deferred.)*

### ✅ Phase 18: Start/Stop Server Control from the Extension (Native Messaging Host) *(Completed)*
**Goal:** Let users start and stop `stood-dub-server` directly from the extension popup without opening a terminal or running system commands.
- **Deliverables:**
  - [x] Lightweight Python **Native Messaging Host** (registered automatically by the Windows and Linux installers for Chrome, Brave, and Edge) to check status, start, and stop the local server/service.
  - [x] Minimum `"nativeMessaging"` permission in `manifest.json` and typed messaging in the extension.
  - [x] **Start server** / **Stop server** controls in the popup (with optional auto-start when pressing *Enable dubbing* while stopped).
- **Verification criteria:**
  - [x] With the server stopped, opening the popup and starting (or enabling dubbing) launches the server automatically; stopping cleanly terminates the process and frees memory. *(62/62 `pytest` tests green, 46/46 Vitest tests green, `bash -n` OK, `npm run build` OK, and manually verified in Chromium on Linux. Manual Windows test deferred.)*

### ✅ Phase 19: One-Click Distribution (GitHub Releases), Chrome Web Store Packaging & Validation *(Completed)*
**Goal:** Prepare the extension for publication in the official Chromium extension store and offer a one-click server download/registration flow.
- **Deliverables:**
  - [x] Icons, promotional screenshots, clear store description, and privacy policy (100% local processing).
  - [x] Minimum-permissions audit of `manifest.json` and removal of Manifest V3 warnings.
  - [x] Production `.zip` package generated by a build script (`npm run package` / `scripts/build-release.sh`).
  - [x] GitHub Releases distribution (`.github/workflows/release.yml`, `SHA256SUMS.txt`, and installers with configurable `DEFAULT_CWS_EXTENSION_ID` / `STOOD_DUB_CWS_EXTENSION_ID`) and direct **"Download local server"** link in the extension popup.
- **Verification criteria:**
  - [x] The final `.zip` builds cleanly (`manifest.json` at root, no `.map` or test files) and passes the automated suite. *(65/65 `pytest` tests green, 50/50 Vitest tests green, `tsc --noEmit` OK, MV3 audit OK, `bash -n` OK, `SHA256SUMS.txt` OK, PNG assets verified, and `release.yml` YAML valid. Manual Chromium/Brave/Edge/Windows tests and CWS submission deferred to the user.)*

### ✅ Phase 20: Cross-Platform GUI Installer in Go + Fyne (Detection, Install & Update) *(Completed)*
**Goal:** Build a lightweight, self-contained native GUI installer in **Go + Fyne** (no JRE or WebView dependency) that unifies local server installation/updates, Native Messaging registration, and guided extension installation for Chrome, Brave, Edge, and Chromium.
- **Deliverables:**
  - [x] New `installer/` module in Go + Fyne with a simplified single-window GUI (no initial vertical scrollbar): server status, editable install folder (`Change…`), transcription model selector (`Fast` / `Balanced` / `High quality`), progress bar, and debug logs hidden unless launched with `--debug`.
  - [x] Automatic detection of installed browsers (**Chrome, Brave, Edge**, and **Chromium** on Linux) and read-only detection of whether the extension is already installed (scanning profile `Extensions/<CWS_ID>/` folders).
  - [x] Per detected browser: **Web Store** button to open the Chrome Web Store listing directly when not installed, or **Register** button to register Native Messaging once the server is installed (no `.zip`/developer mode UI or manual Extension ID input).
  - [x] Local server state detection (`Not installed` / `Installed vX.Y.Z` / `Update available`) using GitHub Releases (`releases/latest`) or `--local-release-dir` with `SHA256SUMS.txt` integrity verification.
  - [x] Automated installation and in-place updates of `stood-dub-server` reusing `install.sh` / `install.ps1` (preserving `.venv`, downloaded models, and user configuration) plus per-browser `register-native-host` execution.
  - [x] Go unit tests (`go test -v -race`) covering config, ES/EN i18n, browser/extension detection, semver comparison, SHA-256 verification, safe archive extraction, and command orchestration.
- **Verification criteria:**
  - [x] When the extension is already installed from the Chrome Web Store, the installer detects it and offers only to install/update the server and register the native host in one click.
  - [x] When not installed, it reports status per browser and opens the store listing in Chrome, Brave, or Edge in one click.
  - [x] When a newer version is available on GitHub Releases, it updates the server while preserving models and settings. *(Go `1.24.11`, `go vet ./...` OK, `go test -v -race` 100% PASS, Linux binary `installer/bin/stood-dub-installer` built (`31M`), `GOOS=windows GOARCH=amd64` compile check OK for headless packages, and simplified UI visually validated on Linux by the user. Manual Windows test deferred to Phase 21.)*

### ✅ Phase 21: Automated Installer CI/CD Builds, Public Distribution & E2E Validation *(Completed)*
**Goal:** Automate building and publishing the Go + Fyne installer for Windows and Linux on GitHub Releases, finalize the public distribution setup, and validate end-to-end install and update flows.
- **Deliverables:**
  - [x] Updates to `.github/workflows/release.yml` (and local build script) to compile native `installer/` binaries for **Linux (`x86_64`)** and **Windows (`x86_64` `.exe`)**, attached to every GitHub Release with `SHA256SUMS.txt`.
  - [x] Documented public distribution strategy (public repository or dedicated public releases mirror repo + public Privacy Policy URL).
  - [x] Updated extension popup guidance/link to the GUI installer release and user docs (`README.md`, `README.en.md`, `installer/README.md`).
- **Verification criteria:**
  - [x] GitHub Actions builds and attaches Windows and Linux installer binaries with verified SHA-256 checksums.
  - [x] Documented E2E validation on Linux and Windows checklist covering clean install, CWS-first flow (extension already detected → server only), in-place update preserving models, and Chrome/Brave/Edge detection and launch.

---

### Exploration & Evolution — High-Quality GPU Profiles (Adaptive Server)

> The following phases extend **Stood Dub** while keeping the extension workflow unchanged and the lightweight CPU profile as the baseline option, adding hardware detection on the server side to offer higher-quality open-source GPU models (downloadable with no tokens or gated approvals), trading slightly higher latency (10–20 s) for substantially better audio fidelity compensated via video synchronization.

### ✅ Phase 22: Research, Benchmark & Selection of High-Quality Open-Source GPU Models (No Tokens) *(Completed)*
**Goal:** Evaluate anonymously downloadable open-source models (no `HF_TOKEN`, no gated access forms, permissive licenses) for GPU transcription (STT), AI translation, and zero-shot voice-cloning TTS, validating quality gains and defining hardware tiers before server integration.
- **Deliverables:**
  - [x] Comparative matrix and reproducible CLI proofs of concept (`server/benchmarks/`) measuring audio quality, voice-cloning fidelity, translation naturalness, VRAM/RAM usage, disk footprint, permissive licensing (MIT / Apache 2.0), and 100% anonymous downloads for:
    - **GPU STT:** `mobiuslabsgmbh/faster-whisper-large-v3-turbo` (`int8_float16`) and `Systran/faster-whisper-large-v3` (`int8_float16`).
    - **Local AI Translation:** `Qwen/Qwen3-4B-GGUF`, `Qwen/Qwen3-8B-GGUF`, and `Qwen/Qwen2.5-7B-Instruct-GGUF` (`Q4_K_M`, `llama-cpp-python` CUDA), evaluating rolling context from previous sentences.
    - **Zero-Shot Voice-Cloning GPU TTS:** `Qwen/Qwen3-TTS-12Hz-0.6B-Base`, `Qwen/Qwen3-TTS-12Hz-1.7B-Base`, and `ResembleAI/chatterbox` (Multilingual V3).
  - [x] Formal server hardware tiers (`cpu-fast`, `gpu-balanced` `6–8 GB VRAM`, and `gpu-quality` `≥ 12 GB VRAM`) and acceleration strategy (validated NVIDIA CUDA plus Vulkan/ROCm feasibility analysis) documented in `docs/gpu-models-benchmark.md`.
  - [x] Approved updates to `specs/tech-stack.md` and `specs/tech-stack.en.md` with the selected runtimes and models (`Qwen3` / `Qwen3-TTS` approved after A/B listening; `cpu-fast` unchanged).
- **Verification criteria:**
  - [x] Benchmark report with A/B audio comparisons (current CPU profile vs. GPU candidates), per-stage timings within the target budget (≤ 10–20 s total latency), measured VRAM footprint, and verified clean downloads without Hugging Face credentials or tokens. *(8/8 repos `HTTP 200` / `gated=False` without `HF_TOKEN`; `cd server && uv run pytest -v`: `67 passed in 1.92s`; A/B listening approved by user.)*

### ✅ Phase 23: Automatic Hardware Detection & Multi-Profile Server Architecture (`server/`) *(Completed)*
**Goal:** Add automatic hardware detection to the local server and decouple STT, translation, and TTS engines into pluggable backends, keeping the lightweight CPU profile intact before introducing GPU engines.
- **Deliverables:**
  - [x] Hardware detection module (`CPU`, `RAM`, `GPU`, and available `VRAM`) that classifies the host machine and proposes a recommended profile (`cpu-fast`, `gpu-balanced`, `gpu-quality`) with requirements and estimated latency (`server/src/stood_dub/hardware.py` + `stood-dub-hardware --json` CLI).
  - [x] Modular refactoring of `server/` with engine interfaces (`STTBackend`, `TranslatorBackend`, `TTSBackend`) and a profile registry (`backends.py`, `profiles.py`), migrating the existing **Lightweight CPU** profile with 100% backwards compatibility by default.
  - [x] Backwards-compatible extensions to existing REST endpoints (`/health`, `/models`, new `GET /capabilities`) to advertise detected hardware, active profile, and expected latency without breaking the current extension contract.
- **Verification criteria:**
  - [x] The server accurately detects host hardware, classifies the recommended profile, and runs the **Lightweight CPU** profile through the new modular architecture with zero regressions in `pytest` and no heavy extra dependencies. *(`cd server && uv run pytest -v`: `77 passed in 1.05s`; `stood-dub-hardware --json` detects RTX 4090 `24564 MiB` → `gpu-quality`; live `GET /health`, `/models`, and `/capabilities` verified; real Windows testing deferred to the end of development.)*

### ✅ Phase 24: High-Quality GPU Backends, VRAM Management & Anonymous Downloads (`server/`) *(Completed)*
**Goal:** Implement the GPU STT, context-aware AI translation, and zero-shot voice-cloning TTS engines selected in Phase 22 on top of the multi-profile architecture, with strict VRAM control and token-free downloads.
- **Deliverables:**
  - [x] Implementation of the **High-Quality GPU** backends selected in Phase 22 (GPU STT `gpu_stt.py`, context-aware AI translation `gpu_translator.py`, and zero-shot voice-cloning TTS `gpu_tts.py`) wired into the profile registry (`gpu-balanced` / `gpu-quality`) with VRAM helpers (`vram.py`), *low-VRAM* mode (`auto`/`on`/`off`), and `max_new_tokens` cap to prevent runaway generation.
  - [x] 100% anonymous model downloads and verification in `stood-dub-models --profile` (`token=False`, no `HF_TOKEN`), strict GPU memory management, and automatic VRAM release on idle (*idle unload* and `POST /models/unload`).
  - [x] Automated tests (`test_gpu_backends.py`, `test_vram_and_low_vram.py`, and expanded mocked tests for GPU-less CI) plus live RTX 4090 validation for `gpu-balanced` and `gpu-quality`.
- **Verification criteria:**
  - [x] The server starts and streams in **GPU Balanced** and **GPU Quality** modes with good performance on RTX 4090, without impacting the **Lightweight CPU** profile. *(`cd server && uv run pytest -v`: `88 passed`; `stood-dub-models --profile gpu-balanced|gpu-quality --check --json` with `HF_TOKEN` unset OK; live E2E validated by the user on RTX 4090 across both profiles.)*

### ✅ Phase 25: Hardware-Aware Installation in the GUI Installer & Scripts (`installer/` & `server/scripts/`) *(Completed)*
**Goal:** Let users choose between the simple/fast (CPU) server installation and the high-quality (GPU) server installation guided by automatic hardware detection, without modifying the extension.
- **Deliverables:**
  - [x] Integration of hardware detection into the Go + Fyne GUI installer (`installer/`) and `install.sh` / `install.ps1`, displaying detected hardware (CPU, RAM, GPU/VRAM) and automatically recommending the best profile while allowing manual override.
  - [x] Conditional Python dependency installation inside `.venv` (separate lightweight CPU extras without PyTorch vs. GPU extras with acceleration runtimes) so modest machines keep a small, fast install.
  - [x] Clear disk-space estimates in the installer UI, token-free model downloads for the chosen profile, and safe profile switching or in-place updates preserving existing user configuration.
- **Verification criteria:**
  - [x] On a machine without a dedicated GPU, the installer recommends and installs the **Lightweight CPU** profile without downloading heavy GPU runtimes; on a compatible GPU machine, it proposes the **High-Quality GPU** profile, installs its dependencies and models (anonymous GPU STT/translation + `NeuTTS Mini 1` on CPU), and leaves the server ready for the existing extension. *(Validated by the user on Linux and Windows; `go vet`, `go test -v -race ./...`, `bash -n`, and `uv run pytest -v` (`87 passed`) passing. Includes light/dark theme toggle, readable logs in both themes, and removal of `gpu_tts.py`/`qwen-tts`.)*

### ✅ Phase 26: Long-Delay VOD Video Synchronization (10–20 s) in the Extension (`extension/src/sync/`) *(Completed)*
**Goal:** Transparently adapt the extension's VOD video synchronization to tolerate 10–20 s delays when paired with a High-Quality GPU server, keeping current CPU-profile behavior untouched.
- **Deliverables:**
  - [x] Minimal, backwards-compatible updates in `extension/src/sync/` (preserving the existing UI and CPU-server compatibility) to read the server-advertised profile/latency and automatically scale `AdaptiveDelayEstimator` and VOD delay control to 10–20 s windows.
  - [x] Safe handling of seek, pause/resume, and tab memory limits during long delays on VOD players (YouTube, Vimeo, and standard `<video>` elements).
  - [x] Vitest unit tests covering 10–20 s delay estimation/synchronization and 2–4 s backwards compatibility.
- **Verification criteria:**
  - [x] With the server in **High-Quality GPU** mode (10–20 s delay), VOD playback keeps video and dubbed audio synchronized without excessive tab memory consumption; with the **Lightweight CPU** server, existing 2–4 s behavior remains unchanged. *(Validated by the user on YouTube with `gpu-quality`; `npm run typecheck`, `npm run test` (`63 passed`), `npm run build`, and `npm run audit:manifest` passing. Includes `dubVolume` output volume control in popup and `offscreen.ts`.)*

### ✅ Phase 27: Live Stream Synchronization Feasibility Study & Implementation (Twitch / YouTube Live) *(Completed)*
**Goal:** Investigate the real technical feasibility of synchronizing video and dubbed audio on live streams (especially Twitch and YouTube Live) under 10–20 s delays, and implement the viable approach or a clear documented fallback.
- **Deliverables:**
  - [x] **Live-stream synchronization feasibility study & PoCs (Twitch, YouTube Live, HLS/LL-HLS):** technical analysis comparing compressed in-browser video buffering (`WebCodecs` / `MediaRecorder` vs. Phase 16's 5 s uncompressed `ImageBitmap` cap), player DVR/delay control where available, and DRM/CORS or non-DVR live limits (e.g. Twitch), measuring RAM usage and stability.
  - [x] Implementation of live-stream synchronization if the study confirms a stable, memory-bounded approach, or a clean fallback with documented per-platform limits.
- **Verification criteria:**
  - [x] Feasibility report with RAM/stability measurements and hands-on testing on Twitch and YouTube Live verifying either the implemented solution or the confirmed technical constraints. *(Validated by the user on live streams; report in `docs/live-sync-feasibility.md`, `npm run typecheck`, `npm run test` (`71 passed`), `npm run build`, and `npm run audit:manifest` (`v1.0.1`) passing. Includes version bump to `1.0.1` and `huggingface_hub >= 1.x` shared-blob purge fix in `server/scripts/uninstall.{sh,ps1}`.)*

---

### Post-Launch Evolution — Stood Keyboard (Android)

### ✅ Phase 28: Production UX Improvements — Shared Audio Filename & Fixed Suggestion Strip Height (Android) *(Completed)*
**Goal:** Fix two UX friction points identified during real-world production testing of Stood Keyboard: replace the technical filename shown on shared audio clips with a clean, readable name, and lock the vertical height of the keyboard's word suggestion strip to eliminate screen jumps while typing.
- **Deliverables:**
  - [x] **Human-friendly shared audio filename (`SharedAudioStorage` & app/keyboard sharing flow):** replace the current technical pattern (`stood_<lang>_<timestamp>.m4a`) with a clean, readable name derived from the start of the text (sanitized for filesystem safety, bounded length, clean fallback when no valid text is available, and collision handling without exposing raw timestamps to recipients; also evaluate cleaner `DISPLAY_NAME` handling in messaging apps).
  - [x] **Fixed-height suggestion strip (`KeyboardSuggestionStrip` & IME layout):** permanently reserve the vertical space of the word suggestion bar while the keyboard is open (rendering a clean empty state when there are no candidates or in sensitive fields) so the keyboard height never changes dynamically and the host app screen never jumps while typing.
  - [x] **Unit tests & release bump:** unit tests covering filename generation/sanitization and fixed suggestion-strip behavior, plus `versionCode` / `versionName` bump ready for a Google Play update.
- **Verification criteria:**
  - [x] Sharing an audio clip from the app or keyboard to WhatsApp/Telegram shows a natural filename based on the start of the text (without `stood` or a raw timestamp).
  - [x] Typing and deleting text with Stood Keyboard across apps keeps the suggestion area at a constant height with zero layout jumps on screen.
  - [x] `testDebugUnitTest`, `lintRelease`, and manual verification on a physical Android device pass with no regressions. *(Validated by the user; includes expanded recording guide prompts across all 9 languages with auto-expanding text field, network/Wi-Fi preflight check, auto-restart when mobile data is enabled, and cancel action for language downloads. `versionCode = 3`, `versionName = "1.0.1"`.)*
