# Requisitos — Fase 21: Compilación automatizada del instalador (CI/CD), distribución pública y validación E2E

## Contexto
Esta especificación corresponde a la **Fase 21** (última fase del **Bloque B — Producto 2: Stood Dub**) definida en `specs/roadmap.md`.

Tras completar el instalador gráfico multiplataforma en Go + Fyne en la Fase 20 (`installer/`), el objetivo de esta fase es cerrar el ciclo completo de distribución pública de **Stood Dub**:
1. Automatizar en GitHub Actions la compilación nativa del instalador gráfico para **Linux (`amd64`)** y **Windows (`amd64`, `.exe`)** junto con el paquete de extensión y los paquetes del servidor, consolidando un único `SHA256SUMS.txt` en cada GitHub Release.
2. Consolidar y documentar la distribución pública en el repositorio principal **`RealHemoglobin/stood`** (Releases públicas + URL pública de la política de privacidad `docs/privacy-stood-dub.md`).
3. Actualizar el popup de la extensión Chromium y la documentación de usuario (`README.md`, `README.en.md`, `installer/README.md`) para que el punto de entrada recomendado sea el instalador gráfico en 1 clic.
4. Validar extremo a extremo (E2E) en Linux los escenarios reales de instalación limpia, flujo *CWS primero* y actualización en sitio, dejando un checklist manual detallado para Windows y el primer `workflow_dispatch` en GitHub Actions.

## Alcance
- **CI/CD multiplataforma (`.github/workflows/release.yml`):**
  - Refactorizar el workflow `Stood Dub Release` en jobs nativos por plataforma:
    - **Job Linux (`ubuntu-latest`):** valida scripts shell (`bash -n`), ejecuta tests del servidor (`uv run pytest -v`), tests y build de la extensión (`npm ci`, `npm run package`), tests de Go (`go vet ./...`, `go test -v -race ./...`), compila el binario nativo del instalador Linux (`stood-dub-installer-v<VERSION>-linux-amd64`) con dependencias gráficas de Fyne y genera los paquetes del servidor (`linux.tar.gz`, `windows.zip`) y la extensión (`.zip`).
    - **Job Windows (`windows-latest`):** instala Go y toolchain MinGW-w64 (CGO requerido por Fyne v2), ejecuta `go vet ./...` y `go test -v ./...` en Windows, y compila el ejecutable gráfico sin ventana de consola (`-ldflags "-H=windowsgui ..."`) como `stood-dub-installer-v<VERSION>-windows-amd64.exe`.
    - **Job de publicación (`publish-release`):** descarga los artefactos de ambos jobs, genera un **`SHA256SUMS.txt` unificado** que incluye los 5 artefactos (`extension.zip`, `server-linux.tar.gz`, `server-windows.zip`, `installer-linux-amd64`, `installer-windows-amd64.exe`), verifica `sha256sum -c SHA256SUMS.txt`, sube el bundle como artifact del workflow y (en push de tag `v*` o `workflow_dispatch` con `publish_release=true`) publica la GitHub Release con notas actualizadas destacando el instalador gráfico en 1 clic.
  - Inyección en tiempo de compilación (`-ldflags`) en ambos binarios del instalador de:
    - `AppVersion` (`<VERSION>`),
    - `DefaultRepo` (`vars.STOOD_DUB_REPO` o `RealHemoglobin/stood` por defecto),
    - `DefaultCWSExtensionID` (`vars.STOOD_DUB_CWS_EXTENSION_ID` si está configurada),
    - `DefaultCWSURL` (`vars.STOOD_DUB_CWS_URL` si está configurada).
- **Script local de build (`scripts/build-release.sh`):**
  - Añadir compilación del instalador gráfico Linux (`stood-dub-installer-v<VERSION>-linux-amd64`) con los mismos `-ldflags` cuando `go` esté disponible en el entorno (permitiendo omitirlo explícitamente con `--skip-installer` o `STOOD_DUB_SKIP_INSTALLER=1` para entornos sin Go/Fyne), incluyendo el binario en `dist-release/SHA256SUMS.txt` cuando se genere.
  - Asegurar que `scripts/build-release.sh` sigue generando y verificando el paquete `.zip` de la extensión y los paquetes del servidor para Linux y Windows sin regresiones.
- **Actualización del popup de la extensión (`extension/`):**
  - Hacer `SERVER_RELEASES_URL` en `extension/src/shared/config.ts` configurable en tiempo de build mediante la variable Vite `VITE_STOOD_DUB_RELEASES_URL` (manteniendo `https://github.com/RealHemoglobin/stood/releases/latest` como valor por defecto y validando que sea una URL `https://` válida).
  - Actualizar los textos y enlaces de descarga del servidor en `extension/src/popup/popup.html` / `extension/src/popup/popup.ts` para orientar al usuario hacia la descarga del **instalador gráfico (Windows / Linux)** desde GitHub Releases.
  - Añadir o actualizar tests unitarios en `extension/tests/` cubriendo la resolución de `SERVER_RELEASES_URL` y el comportamiento del popup.
- **Estrategia de distribución pública y documentación (`README.md`, `README.en.md`, `installer/README.md`):**
  - Documentar la estrategia oficial: repositorio principal `RealHemoglobin/stood` público con GitHub Releases y política de privacidad en `https://github.com/RealHemoglobin/stood/blob/main/docs/privacy-stood-dub.md`, incluyendo los requisitos de configuración del repositorio (visibilidad pública, variable opcional `STOOD_DUB_CWS_EXTENSION_ID`, publicación por tag `vX.Y.Z`).
  - Crear `installer/README.md` con guía de uso para usuarios finales (Windows y Linux), verificación de `SHA256SUMS.txt`, notas sobre Windows SmartScreen y `chmod +x` en Linux, flags de desarrollador (`--local-release-dir`, `--install-dir`, `--debug`, `--lang`) y comandos de compilación local.
  - Actualizar `README.md` y `README.en.md` colocando el **instalador gráfico en 1 clic** como método principal de instalación de Stood Dub (manteniendo los scripts manuales como alternativa avanzada) y enlazando a `installer/README.md`.
- **Validación E2E (Linux) y checklist Windows / GitHub Actions:**
  - Ejecutar en Linux una validación E2E real del binario del instalador generado por `scripts/build-release.sh` contra `--local-release-dir dist-release` en un directorio aislado (`--install-dir <tmp>`), cubriendo:
    1. Instalación limpia desde cero.
    2. Detección de navegadores instalados y escenario *CWS primero* (perfil simulado con `Extensions/<CWS_ID>/1.0.0_0/`).
    3. Actualización en sitio desde una versión previa (`0.9.0` → `1.0.0`) verificando la preservación de `.venv` y datos de usuario.
  - Documentar un checklist manual reproducible para validar el `.exe` en Windows 10/11 y el primer `workflow_dispatch` (dry-run) en GitHub Actions.

## Fuera de alcance
- Firma comercial de ejecutables con certificados de pago (Authenticode en Windows / notarización macOS) o generadores de instaladores nativos (`.msi`, `.deb`, `.AppImage`).
- Compilación o soporte para macOS o PC ARM64 (`linux/arm64`, `windows/arm64`).
- Publicación automatizada en Chrome Web Store desde GitHub Actions (la subida del `.zip` a la consola de CWS sigue siendo manual).
- Cambios en el pipeline de IA del servidor Python (`server/src/stood_dub/`) o en el Producto 1 (`android/`).

## Decisiones
1. **Estrategia de distribución pública:** El repositorio principal `RealHemoglobin/stood` será público; tanto las GitHub Releases (instaladores, servidor y extensión) como la política de privacidad (`docs/privacy-stood-dub.md`) se servirán directamente desde `RealHemoglobin/stood` sin repositorio espejo.
2. **Compilación multiplataforma en CI/CD y local:** Se usarán **runners nativos** en `.github/workflows/release.yml` (`ubuntu-latest` para Linux `amd64` + core y `windows-latest` con MinGW/WinGUI para Windows `amd64` `.exe`), consolidando todos los artefactos en un único `SHA256SUMS.txt`. Además, `scripts/build-release.sh` compilará el binario Linux del instalador localmente cuando `go` esté disponible y lo incluirá en `dist-release/SHA256SUMS.txt`.
3. **Actualización del popup de la extensión:** Se actualizan los textos del popup para referenciar explícitamente el instalador gráfico (Windows / Linux) y se hace `SERVER_RELEASES_URL` configurable en build mediante `VITE_STOOD_DUB_RELEASES_URL` (con fallback a `https://github.com/RealHemoglobin/stood/releases/latest`).
4. **Alcance de la validación E2E:** Se ejecutará validación E2E real en Linux (instalación limpia, flujo CWS primero, actualización en sitio y detección de navegadores en directorio aislado) junto con todas las suites automatizadas (Go, Python, TypeScript/Vitest, YAML y `build-release.sh`), dejando documentado un checklist manual detallado para Windows y para el primer dry-run en GitHub Actions.

## Restricciones
- **Gobernanza del stack (`specs/tech-stack.md`):** No se introducen nuevas tecnologías ni dependencias de runtime fuera de las ya aprobadas (Go 1.23+, Fyne v2, Python 3.12 + `uv`, TypeScript + Vite, GitHub Actions).
- **Privacidad y seguridad (`specs/constitution.md`):**
  - El popup solo enlaza a URLs `https://` seguras de GitHub Releases (sin telemetría ni trackers).
  - Todos los artefactos publicados en GitHub Releases deben aparecer en `SHA256SUMS.txt` y verificarse con `sha256sum -c` antes de publicar.
- **Compatibilidad de actualización:** Los nombres de los artefactos del servidor (`stood-dub-server-v<VERSION>-linux.tar.gz` y `stood-dub-server-v<VERSION>-windows.zip`) y de la extensión (`stood-dub-extension-v<VERSION>.zip`) deben mantenerse exactamente iguales para preservar la compatibilidad con `installer/internal/releases/`.
- **Higiene del repositorio:** `dist-release/` e `installer/bin/` siguen ignorados en `.gitignore`; ningún binario compilado debe entrar en Git.

## Entregables
- `.github/workflows/release.yml` actualizado con jobs nativos Linux + Windows y publicación unificada con `SHA256SUMS.txt`.
- `scripts/build-release.sh` actualizado para compilar el instalador Linux cuando Go esté disponible y añadirlo a `SHA256SUMS.txt`.
- `extension/src/shared/config.ts`, `extension/src/popup/popup.html`, `extension/src/popup/popup.ts` y tests unitarios actualizados con soporte `VITE_STOOD_DUB_RELEASES_URL` y textos orientados al instalador gráfico.
- `installer/README.md` nuevo y `README.md` / `README.en.md` actualizados con el flujo de instalación en 1 clic y la estrategia de distribución pública.
- Evidencias de validación automatizada, validación E2E real en Linux y checklist manual para Windows y GitHub Actions en `specs/2026-12-27-ci-distribucion-validacion-e2e-instalador/validation.md`.

## Supuestos abiertos
- La verificación en ejecución del binario `.exe` en Windows 10/11 y el disparo del primer `workflow_dispatch` en GitHub Actions requieren ejecutarse desde un equipo Windows y sobre GitHub remoto tras hacer `push` de la rama/tag, por lo que quedan recogidos como checklist manual verificable en `validation.md`.
- La variable de repositorio `STOOD_DUB_CWS_EXTENSION_ID` en GitHub Actions se rellenará cuando la ficha de Chrome Web Store tenga ID definitivo; mientras esté vacía, los binarios y paquetes se compilan igualmente sin error y el instalador informa claramente del estado.
