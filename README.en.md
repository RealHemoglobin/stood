# Stood

> 🌐 **Language:** [Español](README.md) | English

**Stood** is a **100% local, privacy-first** suite of tools combining on-device AI translation and voice cloning/synthesis on CPU (no dedicated GPU or paid cloud APIs), built on `neuphonic/neutts-mini-1`.

## Products
1. **Stood Keyboard (Android)** — located in [`android/`](android/README.en.md). Android app and keyboard to type in one language, translate locally, and send voice notes in another language using the user's cloned voice. *(Completed.)*
2. **Stood Dub (Chromium Extension + Local PC Server)** — located in [`server/`](server/README.md) and [`extension/`](extension/README.md). Real-time local dubbing for browser videos and livestreams with automatic video sync and CPU voice cloning. *(v1.0.0 ready for Chrome Web Store and GitHub Releases.)*

## Quick Start — Stood Dub

Download the latest release from **[GitHub Releases](https://github.com/RealHemoglobin/stood/releases/latest)**:

### Recommended: 1-Click Graphical Installer
- **Windows:** download `stood-dub-installer-v1.0.0-windows-amd64.exe` and open it (no console window or admin rights; if SmartScreen warns about an unsigned binary, click *More info → Run anyway*).
- **Linux:** download `stood-dub-installer-v1.0.0-linux-amd64`, make it executable, and run it:
  ```bash
  chmod +x stood-dub-installer-v1.0.0-linux-amd64
  ./stood-dub-installer-v1.0.0-linux-amd64
  ```

The graphical installer detects your browser, helps you install the extension from the Chrome Web Store if missing, downloads and SHA-256-verifies the local server, updates it in place while preserving `.venv`/models, and registers Native Messaging automatically. See [`installer/README.md`](installer/README.md) for details and CLI flags.

### Manual Alternative (headless scripts)
- **Linux (background `systemd --user` service):**
  Extract `stood-dub-server-v1.0.0-linux.tar.gz` and run:
  ```bash
  ./scripts/install.sh
  ```
- **Windows (no admin rights or visible console window):**
  Extract `stood-dub-server-v1.0.0-windows.zip` and double-click `scripts\install.bat` (or run `powershell -ExecutionPolicy Bypass -File .\scripts\install.ps1`).
- **Chromium Extension:** see [`extension/README.md`](extension/README.md) to install from the production `.zip` (`npm run package`) or publish to the Chrome Web Store.

> The server starts in lightweight mode (no heavy models loaded in RAM) and automatically unloads them after **5 minutes** of inactivity (`STOOD_DUB_IDLE_UNLOAD_SECONDS=300`). See the full guide in [`server/README.md`](server/README.md).

### Public Distribution & Releases (CI/CD)
- **Public repository:** `RealHemoglobin/stood` hosts official GitHub Releases and the public privacy policy at `https://github.com/RealHemoglobin/stood/blob/main/docs/privacy-stood-dub.md`.
- **Optional CI variable:** `STOOD_DUB_CWS_EXTENSION_ID` (*Settings → Secrets and variables → Actions → Variables*) injects the final Chrome Web Store extension ID into installers and server packages when tagging `vX.Y.Z`.
- **Integrity:** all artifacts are listed in a single unified `SHA256SUMS.txt` verified before publishing.

## Documentation
- **Constitution:** [Español](specs/constitution.md) | [English](specs/constitution.en.md)
- **Tech Stack:** [Español](specs/tech-stack.md) | [English](specs/tech-stack.en.md)
- **Roadmap:** [Español](specs/roadmap.md) | [English](specs/roadmap.en.md)
- **Stood Keyboard (`android/`):** [Español](android/README.md) | [English](android/README.en.md)
- **Stood Dub — Graphical Installer (`installer/`):** [Installation & Build Guide](installer/README.md)
- **Stood Dub — Local Server (`server/`):** [Installation & API Guide](server/README.md)
- **Stood Dub — Chromium Extension (`extension/`):** [Extension Guide](extension/README.md)
- **Privacy Policy (Stood Dub):** [`docs/privacy-stood-dub.md`](docs/privacy-stood-dub.md)

> Per-phase specifications under `specs/YYYY-MM-DD-*/` are kept in Spanish as internal development documentation.
