# Stood

> 🌐 **Idioma:** Español | [English](README.en.md)

**Stood** es una suite de herramientas **100 % locales y orientadas a la privacidad** que combina traducción automática por IA y clonación/síntesis de voz en CPU (sin GPU dedicada ni APIs de pago en la nube), basada en `neuphonic/neutts-mini-1`.

## Productos
1. **Stood Keyboard (Android)** — ubicado en [`android/`](android/README.md). Teclado y aplicación Android para escribir en un idioma, traducirlo localmente y enviar notas de voz en otro idioma con la voz clonada del usuario. *(Completado.)*
2. **Stood Dub (Extensión Chromium + Servidor Local PC)** — ubicado en [`server/`](server/README.md) y [`extension/`](extension/README.md). Doblaje local en tiempo real para vídeos y directos en navegador, con sincronización automática de vídeo y clonación de voz en CPU. *(v1.0.0 lista para Chrome Web Store y GitHub Releases.)*

## Inicio rápido — Stood Dub

Descarga la última versión desde **[GitHub Releases](https://github.com/RealHemoglobin/stood/releases/latest)**:

- **Linux (1 paso, servicio `systemd --user` en segundo plano):**
  Descomprime `stood-dub-server-v1.0.0-linux.tar.gz` y ejecuta:
  ```bash
  ./scripts/install.sh
  ```
- **Windows (1 paso, sin permisos de administrador ni consola visible):**
  Descomprime `stood-dub-server-v1.0.0-windows.zip` y haz doble clic en `scripts\install.bat` (o ejecuta `powershell -ExecutionPolicy Bypass -File .\scripts\install.ps1`).
- **Extensión Chromium:** consulta [`extension/README.md`](extension/README.md) para instalarla desde el `.zip` de producción (`npm run package`) o prepararla para Chrome Web Store.

> El servidor arranca en modo ligero (sin modelos cargados en RAM) y los libera automáticamente tras **5 minutos** de inactividad (`STOOD_DUB_IDLE_UNLOAD_SECONDS=300`). Consulta la guía completa en [`server/README.md`](server/README.md).

## Documentación
- **Constitución:** [Español](specs/constitution.md) | [English](specs/constitution.en.md)
- **Stack tecnológico:** [Español](specs/tech-stack.md) | [English](specs/tech-stack.en.md)
- **Roadmap:** [Español](specs/roadmap.md) | [English](specs/roadmap.en.md)
- **Stood Keyboard (`android/`):** [Español](android/README.md) | [English](android/README.en.md)
- **Stood Dub — Servidor local (`server/`):** [Guía de instalación y API](server/README.md)
- **Stood Dub — Extensión Chromium (`extension/`):** [Guía de extensión](extension/README.md)
- **Política de privacidad (Stood Dub):** [`docs/privacy-stood-dub.md`](docs/privacy-stood-dub.md)

> Las especificaciones técnicas de cada fase en `specs/YYYY-MM-DD-*/` se mantienen en español como documentación interna de desarrollo.
