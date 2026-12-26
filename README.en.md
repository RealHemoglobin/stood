# Stood

> 🌐 **Language:** [Español](README.md) | English

**Stood** is a **100% local, privacy-first** suite of tools combining on-device AI translation and voice cloning/synthesis on CPU (no dedicated GPU or paid cloud APIs), built on `neuphonic/neutts-mini-1`.

## Products
1. **Stood Keyboard (Android)** — located in [`android/`](android/README.en.md). Android app and keyboard to type in one language, translate locally, and send voice notes in another language using the user's cloned voice. *(Completed.)*
2. **Stood Dub (Chromium Extension + Local PC Server)** — located in [`server/`](server/README.md) and [`extension/`](extension/README.md). Real-time local dubbing for browser videos and livestreams with automatic video sync and CPU voice cloning. *(1-step installers for Windows and Linux available.)*

## Quick Start — Stood Dub

- **Linux (1 step, background `systemd --user` service):**
  ```bash
  ./server/scripts/install.sh
  ```
- **Windows (1 step, no admin rights or visible console window):**
  Double-click `server\scripts\install.bat` or run in PowerShell:
  ```powershell
  powershell -ExecutionPolicy Bypass -File .\server\scripts\install.ps1
  ```
- **Chromium Extension:** see [`extension/README.md`](extension/README.md) to load it in developer mode and connect to `http://127.0.0.1:8765`.

> The server starts in lightweight mode (no heavy models loaded in RAM) and automatically unloads them after **5 minutes** of inactivity (`STOOD_DUB_IDLE_UNLOAD_SECONDS=300`). See the full guide in [`server/README.md`](server/README.md).

## Documentation
- **Constitution:** [Español](specs/constitution.md) | [English](specs/constitution.en.md)
- **Tech Stack:** [Español](specs/tech-stack.md) | [English](specs/tech-stack.en.md)
- **Roadmap:** [Español](specs/roadmap.md) | [English](specs/roadmap.en.md)
- **Stood Keyboard (`android/`):** [Español](android/README.md) | [English](android/README.en.md)
- **Stood Dub — Local Server (`server/`):** [Installation & API Guide](server/README.md)
- **Stood Dub — Chromium Extension (`extension/`):** [Extension Guide](extension/README.md)

> Per-phase specifications under `specs/YYYY-MM-DD-*/` are kept in Spanish as internal development documentation.
