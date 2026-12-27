# Stood

> 🌐 **Idioma:** Español | [English](README.en.md)

**Stood** es una suite de herramientas **100 % locales y orientadas a la privacidad** que combina traducción automática por IA y clonación/síntesis de voz en CPU (sin GPU dedicada ni APIs de pago en la nube), basada en `neuphonic/neutts-mini-1`.

## Productos
1. **Stood Keyboard (Android)** — ubicado en [`android/`](android/README.md). Teclado y aplicación Android para escribir en un idioma, traducirlo localmente y enviar notas de voz en otro idioma con la voz clonada del usuario. *(Completado.)*
2. **Stood Dub (Extensión Chromium + Servidor Local PC)** — ubicado en [`server/`](server/README.md) y [`extension/`](extension/README.md). Doblaje local en tiempo real para vídeos y directos en navegador, con sincronización automática de vídeo y clonación de voz en CPU. *(v1.0.0 lista para Chrome Web Store y GitHub Releases.)*

## Inicio rápido — Stood Dub

Descarga la última versión desde **[GitHub Releases](https://github.com/RealHemoglobin/stood/releases/latest)**:

### Opción recomendada: Instalador gráfico en 1 clic
- **Windows:** descarga `stood-dub-installer-v1.0.0-windows-amd64.exe` y ábrelo (no abre consola ni requiere permisos de administrador; si SmartScreen avisa por falta de firma comercial, pulsa *Más información → Ejecutar de todas formas*).
- **Linux:** descarga `stood-dub-installer-v1.0.0-linux-amd64`, concede permisos y ejecútalo:
  ```bash
  chmod +x stood-dub-installer-v1.0.0-linux-amd64
  ./stood-dub-installer-v1.0.0-linux-amd64
  ```

El instalador gráfico detecta tu navegador, te ayuda a instalar la extensión desde Chrome Web Store si falta, descarga y verifica el servidor local por SHA-256, lo actualiza en sitio preservando `.venv`/modelos y registra Native Messaging automáticamente. Consulta todos los detalles y flags en [`installer/README.md`](installer/README.md).

### Alternativa manual (scripts sin interfaz gráfica)
- **Linux (servicio `systemd --user` en segundo plano):**
  Descomprime `stood-dub-server-v1.0.0-linux.tar.gz` y ejecuta:
  ```bash
  ./scripts/install.sh
  ```
- **Windows (sin permisos de administrador ni consola visible):**
  Descomprime `stood-dub-server-v1.0.0-windows.zip` y haz doble clic en `scripts\install.bat` (o ejecuta `powershell -ExecutionPolicy Bypass -File .\scripts\install.ps1`).
- **Extensión Chromium:** consulta [`extension/README.md`](extension/README.md) para instalarla desde el `.zip` de producción (`npm run package`) o prepararla para Chrome Web Store.

> El servidor arranca en modo ligero (sin modelos cargados en RAM) y los libera automáticamente tras **5 minutos** de inactividad (`STOOD_DUB_IDLE_UNLOAD_SECONDS=300`). Consulta la guía completa en [`server/README.md`](server/README.md).

### Distribución pública y releases (CI/CD)
- **Repositorio público:** `RealHemoglobin/stood` aloja las GitHub Releases oficiales y la política de privacidad pública en `https://github.com/RealHemoglobin/stood/blob/main/docs/privacy-stood-dub.md`.
- **Variable opcional de CI:** `STOOD_DUB_CWS_EXTENSION_ID` (en *Settings → Secrets and variables → Actions → Variables*) permite inyectar el ID definitivo de Chrome Web Store en los instaladores y paquetes al publicar un tag `vX.Y.Z`.
- **Integridad:** todos los artefactos se listan en un único `SHA256SUMS.txt` verificado antes de publicar.

## Documentación
- **Constitución:** [Español](specs/constitution.md) | [English](specs/constitution.en.md)
- **Stack tecnológico:** [Español](specs/tech-stack.md) | [English](specs/tech-stack.en.md)
- **Roadmap:** [Español](specs/roadmap.md) | [English](specs/roadmap.en.md)
- **Stood Keyboard (`android/`):** [Español](android/README.md) | [English](android/README.en.md)
- **Stood Dub — Instalador gráfico (`installer/`):** [Guía de instalación y compilación](installer/README.md)
- **Stood Dub — Servidor local (`server/`):** [Guía de instalación y API](server/README.md)
- **Stood Dub — Extensión Chromium (`extension/`):** [Guía de extensión](extension/README.md)
- **Política de privacidad (Stood Dub):** [`docs/privacy-stood-dub.md`](docs/privacy-stood-dub.md)

> Las especificaciones técnicas de cada fase en `specs/YYYY-MM-DD-*/` se mantienen en español como documentación interna de desarrollo.
