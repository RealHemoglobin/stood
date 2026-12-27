# Stood

> 🌐 **Language:** [Español](README.md) | English

**Stood** is a **100% local, privacy-first** suite of tools combining on-device speech-to-text, AI translation, and voice cloning/synthesis on **CPU** (no dedicated GPU or paid cloud APIs), powered by `neuphonic/neutts-mini-1`.

---

## Repository Structure (4 Modules)

| Directory | Product / Component | Core Stack | Documentation |
| :--- | :--- | :--- | :--- |
| **`android/`** | **Stood Keyboard** — Android app and IME keyboard to type in one language, translate locally (ML Kit), and send voice notes in another language using the user's cloned voice. | Kotlin, Jetpack Compose, NDK/C++ (`neutts`), Gradle | [`android/README.en.md`](android/README.en.md) |
| **`extension/`** | **Stood Dub — Chromium Extension (MV3)** — Captures active tab audio, streams it over WebSocket to the local server, plays dubbed audio in real time, and syncs video via a `<canvas>` overlay. | TypeScript, Vite, Vitest, Web Audio API, Manifest V3 | [`extension/README.md`](extension/README.md) |
| **`server/`** | **Stood Dub — Local CPU Server** — Streaming pipeline (`Silero VAD ONNX` → `faster-whisper int8` → `CTranslate2 Opus-MT` → `NeuTTS Mini 1`), REST/WebSocket API on `127.0.0.1:8765`, and Native Messaging Host. | Python 3.12 (`uv`), FastAPI, ONNX Runtime, CTranslate2 | [`server/README.md`](server/README.md) |
| **`installer/`** | **Stood Dub — Graphical Installer** — Self-contained native binary to install/update the local server in 1 click, detect Chromium browsers, verify SHA-256, and register Native Messaging. | Go 1.23+, Fyne v2 (CGO) | [`installer/README.md`](installer/README.md) |

---

## End-User Installation (Stood Dub)

Download the latest release from **[GitHub Releases](https://github.com/RealHemoglobin/stood/releases/latest)**.

> **No Hugging Face account required:** official server release packages already bundle the `neuphonic/neutts-mini-1` GGUF files under `models/neutts/`, so end users never need to sign in or configure tokens.

### Recommended: 1-Click Graphical Installer
- **Windows (`amd64`):** download `stood-dub-installer-v<VERSION>-windows-amd64.exe` and double-click it.
  - Opens no console window and requires no administrator privileges.
  - Since it is not signed with a commercial Authenticode certificate, Windows SmartScreen may warn you: verify the hash against `SHA256SUMS.txt` and click *More info → Run anyway*.
- **Linux (`amd64`):** download `stood-dub-installer-v<VERSION>-linux-amd64`, make it executable, and run it:
  ```bash
  chmod +x stood-dub-installer-v<VERSION>-linux-amd64
  ./stood-dub-installer-v<VERSION>-linux-amd64
  ```

### Manual Alternative (Headless Scripts)
- **Windows:** extract `stood-dub-server-v<VERSION>-windows.zip` and double-click `scripts\install.bat` (or run `powershell -ExecutionPolicy Bypass -File .\scripts\install.ps1`).
- **Linux (`systemd --user`):** extract `stood-dub-server-v<VERSION>-linux.tar.gz` and run `./scripts/install.sh`.
- **Chromium Extension:** install from the Chrome Web Store or load the extracted `stood-dub-extension-v<VERSION>.zip` folder at `chrome://extensions` / `brave://extensions` / `edge://extensions` with **Developer mode** enabled.

### Integrity Verification (SHA-256)
- **Linux:** `sha256sum -c SHA256SUMS.txt --ignore-missing`
- **Windows (PowerShell):** `Get-FileHash .\stood-dub-installer-v<VERSION>-windows-amd64.exe -Algorithm SHA256`

> The server starts in lightweight mode (no heavy models loaded in RAM) and automatically unloads them after **5 minutes** of inactivity (`STOOD_DUB_IDLE_UNLOAD_SECONDS=300`).

---

## Contributor Guide: Local Development Setup

### Dependencies by Operating System

#### Linux (Ubuntu / Debian)
```bash
# Base tooling
sudo apt-get update
sudo apt-get install -y git curl python3 build-essential pkg-config

# Fyne graphical dependencies (for building installer/)
sudo apt-get install -y libgl1-mesa-dev xorg-dev libxkbcommon-dev

# Optional: cross-compile the Windows .exe installer from Linux
sudo apt-get install -y mingw-w64

# Go 1.23+ (release scripts auto-detect it in PATH or ~/.local/go/bin)
mkdir -p ~/.local
curl -fsSL https://go.dev/dl/go1.23.6.linux-amd64.tar.gz | tar -C ~/.local -xzf -
echo 'export PATH="$HOME/.local/go/bin:$PATH"' >> ~/.bashrc
```
Also install:
- **`uv`** (automatically manages Python 3.12 for `server/`): `curl -LsSf https://astral.sh/uv/install.sh | sh`
- **Node.js 20+ & `npm`** (for `extension/`): via `nvm` or NodeSource.
- **Android Studio + JDK 17 + NDK** *(only if working on `android/`)*: see [`android/README.en.md`](android/README.en.md).

#### Windows 10 / 11 (PowerShell)
```powershell
# Core tools via winget
winget install Git.Git
winget install Python.Python.3.12
winget install OpenJS.NodeJS.LTS
winget install astral-sh.uv

# For building installer/ (Go + CGO with MinGW-w64)
winget install GoLang.Go
winget install BrechtSanders.WinLibs.POSIX.UCRT

# Optional: for publishing releases locally
winget install GitHub.cli
```
> Restart PowerShell after installation so your `PATH` picks up the new tools.
> *(Optional)* To also build the Linux graphical installer from Windows via **WSL (Debian/Ubuntu)**, run inside WSL:
> ```bash
> sudo apt-get update && sudo apt-get install -y curl gcc pkg-config libgl1-mesa-dev xorg-dev libxkbcommon-dev
> mkdir -p ~/.local && curl -fsSL https://go.dev/dl/go1.23.6.linux-amd64.tar.gz | tar -C ~/.local -xzf -
> echo 'export PATH="$HOME/.local/go/bin:$PATH"' >> ~/.bashrc
> ```

---

## Building and Running Tests Locally

### 1. Server (`server/`)
```bash
# Linux / Windows PowerShell
cd server
uv sync --dev
uv run pytest -v
```
Start the server manually in development mode:
```bash
cd server
uv run stood-dub-server --host 127.0.0.1 --port 8765 --profile cpu-fast --whisper-model small --idle-unload-seconds 300
```

> **Hardware-adaptive profiles (`install.sh` / `install.ps1` & graphical installer):** NVIDIA GPUs are auto-detected via `nvidia-smi` and recommended as:
> - `cpu-fast` *(~0.8 GB, no GPU or < 6 GB VRAM)*: lightweight 100% CPU install without PyTorch or CUDA.
> - `gpu-balanced` *(~4.5 GB, 6–8 GB VRAM)*: `faster-whisper-large-v3-turbo` + `Qwen3-4B` (GPU, no `HF_TOKEN`) + `NeuTTS Mini 1` (CPU).
> - `gpu-quality` *(~7.5 GB, ≥ 12 GB VRAM)*: `faster-whisper-large-v3` + `Qwen2.5-7B-Instruct` (GPU, no `HF_TOKEN`) + `NeuTTS Mini 1` (CPU).
>
> Select or switch profiles in place from the graphical installer or with `--profile <auto|cpu-fast|gpu-balanced|gpu-quality>` / `-Profile`.

> **NeuTTS model in local dev:** the `neuphonic/neutts-mini-1` `.gguf` files are not tracked in Git (~122 MB). The server automatically looks for them in `$STOOD_DUB_NEUTTS_DIR`, `server/models/neutts/`, or `android/app/src/main/assets/neutts/`. If not present locally, it falls back to Hugging Face (accept the license at `https://huggingface.co/neuphonic/neutts-mini-1` and run `hf auth login` or set `HF_TOKEN`).

### 2. Chromium Extension (`extension/`)
```bash
# Linux / Windows PowerShell
cd extension
npm ci
npm run typecheck
npm run test
npm run build
npm run audit:manifest
npm run package        # Runs all of the above and builds release/stood-dub-extension-v<VER>.zip
```

### 3. Graphical Installer (`installer/`)
**Linux:**
```bash
cd installer
CGO_ENABLED=1 go vet ./...
CGO_ENABLED=1 go test -v ./internal/...
CGO_ENABLED=1 go build -trimpath -o bin/stood-dub-installer-linux-amd64 ./cmd/stood-dub-installer
```
**Windows (PowerShell):**
```powershell
cd installer
$env:CGO_ENABLED = "1"
go vet ./...
go test -v ./internal/...
go build -trimpath -ldflags "-H=windowsgui -s -w" -o bin\stood-dub-installer-windows-amd64.exe .\cmd\stood-dub-installer
```

### 4. Android (`android/`)
```bash
cd android
./gradlew testDebugUnitTest        # Windows: .\gradlew.bat testDebugUnitTest
./gradlew assembleDebug            # Windows: .\gradlew.bat assembleDebug
```
See [`android/README.en.md`](android/README.en.md) for building NeuTTS native libraries and release signing.

---

## Local End-to-End (E2E) Testing

1. **Build local release artifacts** (creates `dist-release/` with the extension, server packages with bundled NeuTTS, and installers):
   - **Linux:** `./scripts/build-release.sh`
   - **Windows:** `powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1`
2. **Test the graphical installer against your local build:**
   - **Linux:** `./dist-release/stood-dub-installer-v1.0.0-linux-amd64 --local-release-dir ./dist-release --debug`
   - **Windows:** `.\dist-release\stood-dub-installer-v1.0.0-windows-amd64.exe --local-release-dir .\dist-release --debug`
3. **Test in your browser (Chrome / Brave / Edge):**
   - Load `extension/dist/` at `chrome://extensions` (or `brave://extensions` / `edge://extensions`) in **Developer mode**.
   - Copy the **extension ID** and register the Native Messaging Host:
     - **Linux:** `./server/scripts/register-native-host.sh <EXTENSION_ID>`
     - **Windows:** `server\scripts\register-native-host.bat <EXTENSION_ID>`
   - Open an English video (e.g. YouTube), open the **Stood Dub** popup, pick `en → es`, click **Start dubbing**, and verify:
     - Starting/stopping the server from the popup with no visible console window.
     - Speaker voice capture (~5 s) and continuous dubbed playback.
     - Video sync (`Auto` / `Live` / `Offset`) and RAM unloading (`POST http://127.0.0.1:8765/models/unload`).
4. **Cleanup after testing:** run `scripts/uninstall.sh` (Linux) or `scripts\uninstall.bat` (Windows) and remove the unpacked extension from the browser.

---

## Packaging and Publishing Releases Locally

Releases are built and uploaded locally via two symmetric scripts:

- **From Linux:**
  ```bash
  ./scripts/build-release.sh --cws-extension-id <32_CHAR_ID>
  ```
  - Builds the Linux installer and, if `mingw-w64` is installed, **cross-compiles the Windows `.exe`** as well.
  - Preserves any existing `.exe` in `dist-release/` if cross-compilation is skipped.
- **From Windows (PowerShell):**
  ```powershell
  powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1 -CwsExtensionId <32_CHAR_ID>
  ```
  - Builds the Windows installer and, if WSL has Go + Fyne dependencies, **also builds the Linux binary via WSL**.
  - Preserves any existing Linux binary in `dist-release/` if WSL is not set up.

Both scripts automatically bundle the 3 NeuTTS Mini 1 `.gguf` files from `STOOD_DUB_NEUTTS_DIR`, `server/models/neutts/`, or `android/app/src/main/assets/neutts/` and generate a unified `dist-release/SHA256SUMS.txt`.

Publish to GitHub Releases using `gh`:
```bash
git tag v1.0.0
git push origin v1.0.0
gh release create v1.0.0 dist-release/* --title "Stood Dub v1.0.0" --generate-notes
```

---

## Contributing (Pull Requests)

Contributions are welcome! To submit a change:

1. **Fork** the repository and create a descriptive branch from `main`:
   ```bash
   git checkout -b feat/my-improvement
   ```
2. Follow the project principles (see [`specs/constitution.en.md`](specs/constitution.en.md)):
   - **100% local & private:** no telemetry, analytics, or external cloud inference calls.
   - **Least privilege:** do not broaden extension permissions or require admin/`sudo` privileges in installers.
   - **Windows + Linux compatibility:** avoid POSIX-only assumptions or OS-specific hardcoded paths.
3. Run the checks for every module you touched before opening a PR:
   - `server/`: `uv run pytest -v`
   - `extension/`: `npm run package` (runs `typecheck`, `vitest`, `build`, and MV3 manifest audit)
   - `installer/`: `go vet ./...` and `go test ./internal/...`
   - `android/`: `./gradlew testDebugUnitTest`
4. Never commit large binary models (`.gguf`, `.bin`, `.onnx`), `dist-release/` outputs, or environment/secret files (`.venv/`, `node_modules/`, `keystore.properties`).
5. Open a **Pull Request** against `main` describing the problem, your solution, and how you tested it (including your OS).

---

## Additional Documentation

- **Project Constitution:** [Español](specs/constitution.md) | [English](specs/constitution.en.md)
- **Tech Stack:** [Español](specs/tech-stack.md) | [English](specs/tech-stack.en.md)
- **Roadmap:** [Español](specs/roadmap.md) | [English](specs/roadmap.en.md)
- **Stood Keyboard (`android/`):** [Español](android/README.md) | [English](android/README.en.md)
- **Stood Dub — Local Server (`server/`):** [`server/README.md`](server/README.md)
- **Stood Dub — Chromium Extension (`extension/`):** [`extension/README.md`](extension/README.md)
- **Stood Dub — Graphical Installer (`installer/`):** [`installer/README.md`](installer/README.md)
- **Privacy Policy (Stood Dub):** [`docs/privacy-stood-dub.md`](docs/privacy-stood-dub.md)

> Per-phase specifications under `specs/YYYY-MM-DD-*/` are kept in Spanish as internal development documentation.
