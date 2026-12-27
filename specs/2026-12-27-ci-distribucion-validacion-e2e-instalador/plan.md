# Plan de Implementación — Fase 21: Compilación automatizada del instalador (CI/CD), distribución pública y validación E2E

## Resumen técnico
La Fase 21 completa la distribución de **Stood Dub** en cuatro frentes coordinados sin romper la compatibilidad con el instalador de Fase 20 ni con los artefactos de Fase 19:
1. **Build local y CI/CD multiplataforma:** extender `scripts/build-release.sh` (instalador Linux opcional) y dividir `.github/workflows/release.yml` en jobs nativos (`ubuntu-latest` + `windows-latest` + `publish-release`) que inyectan `-ldflags` y generan un `SHA256SUMS.txt` unificado.
2. **Popup de la extensión:** hacer configurable la URL de releases vía `VITE_STOOD_DUB_RELEASES_URL` y actualizar la redacción para guiar al usuario hacia el instalador gráfico (Windows / Linux).
3. **Documentación pública:** crear `installer/README.md` y actualizar `README.md` y `README.en.md` con el flujo oficial sobre `RealHemoglobin/stood` público (Releases + política de privacidad).
4. **Validación integral y E2E en Linux:** ejecutar todas las suites automatizadas, verificar el build de release completo y correr pruebas E2E reales del instalador Linux en directorio aislado, registrando evidencias y checklist de Windows/CI en `validation.md`.

---

## Tareas ordenadas

### 1. Extender `scripts/build-release.sh` con compilación del instalador Linux
- Revisar `scripts/build-release.sh` y añadir soporte para compilar `installer/cmd/stood-dub-installer` en Linux (`stood-dub-installer-v${VERSION}-linux-amd64`) cuando `go` esté disponible en `PATH` (o en `~/.local/go/bin` si existe), salvo que se pase `--skip-installer` o `STOOD_DUB_SKIP_INSTALLER=1`.
- Inyectar `-ldflags` coherentes con `installer/internal/config/config.go`:
  - `-s -w`
  - `-X github.com/RealHemoglobin/stood/installer/internal/config.AppVersion=${VERSION}`
  - `-X github.com/RealHemoglobin/stood/installer/internal/config.DefaultRepo=${REPO}` (`STOOD_DUB_REPO` o `RealHemoglobin/stood`)
  - `-X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSExtensionID=${CWS_EXT_ID}`
  - `-X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSURL=${CWS_URL}`
- Incluir `stood-dub-installer-v${VERSION}-linux-amd64` en `dist-release/SHA256SUMS.txt` cuando se haya generado y validar integridad con `sha256sum -c SHA256SUMS.txt`.
- Mantener la validación sintáctica limpia con `bash -n scripts/build-release.sh`.

### 2. Actualizar `.github/workflows/release.yml` con jobs nativos Linux y Windows
- Estructurar el workflow en 3 jobs:
  1. **`build-linux-and-core` (`ubuntu-latest`):**
     - `actions/checkout@v4`, `setup-python@v5` (3.12), `setup-uv@v5`, `setup-node@v4` (22), `setup-go@v5` (`go-version-file: installer/go.mod`).
     - Instalar paquetes de sistema necesarios para compilar Fyne v2 en Ubuntu (`libgl1-mesa-dev`, `xorg-dev`, `libxkbcommon-dev`).
     - Ejecutar `bash -n server/scripts/*.sh scripts/*.sh`, `uv run pytest -v` (en `server/`), `go vet ./...` y `go test -v -race ./...` (en `installer/`).
     - Ejecutar `npm ci` (en `extension/`) y `./scripts/build-release.sh "${VERSION}"` generando extensión, paquetes del servidor Linux/Windows e instalador Linux.
     - Exponer `version` como `output` del job y subir los artefactos producidos con `actions/upload-artifact@v4`.
  2. **`build-installer-windows` (`windows-latest`):**
     - `actions/checkout@v4`, `setup-go@v5` (`go-version-file: installer/go.mod`) y `msys2/setup-msys2@v2` (o MinGW-w64 preinstalado en `windows-latest`, asegurando `gcc` en `PATH` y `CGO_ENABLED=1`).
     - Ejecutar `go vet ./...` y `go test -v ./internal/...` en `installer/`.
     - Compilar `stood-dub-installer-v${VERSION}-windows-amd64.exe` con `-ldflags "-H=windowsgui -s -w -X ..."` para ocultar la consola en Windows e inyectar `AppVersion`, `DefaultRepo`, `DefaultCWSExtensionID` y `DefaultCWSURL`.
     - Subir el ejecutable Windows con `actions/upload-artifact@v4`.
  3. **`publish-release` (`ubuntu-latest`, `needs: [build-linux-and-core, build-installer-windows]`):**
     - Descargar los artefactos de ambos jobs en `dist-release/`.
     - Regenerar un `SHA256SUMS.txt` unificado y ordenado cubriendo los 5 ficheros:
       - `stood-dub-installer-v${VERSION}-windows-amd64.exe`
       - `stood-dub-installer-v${VERSION}-linux-amd64`
       - `stood-dub-extension-v${VERSION}.zip`
       - `stood-dub-server-v${VERSION}-linux.tar.gz`
       - `stood-dub-server-v${VERSION}-windows.zip`
     - Verificar con `(cd dist-release && sha256sum -c SHA256SUMS.txt)`.
     - Subir el paquete final consolidado como artifact del workflow (`stood-dub-release-v${VERSION}`).
     - Publicar GitHub Release (`softprops/action-gh-release@v2`) cuando `github.event_name == 'push' || inputs.publish_release == true`, con notas de release actualizadas destacando el instalador gráfico en 1 clic para Windows y Linux, la verificación SHA-256 y el enlace público a `docs/privacy-stood-dub.md`.
- Validar sintaxis YAML de `.github/workflows/release.yml` con Python (`yaml.safe_load`) y verificar que todas las expresiones/nombres de artefactos coinciden.

### 3. Actualizar popup y configuración de releases en `extension/`
- En `extension/src/shared/config.ts`:
  - Añadir helper `resolveServerReleasesUrl(raw?: string): string` que acepte `VITE_STOOD_DUB_RELEASES_URL` (vía `import.meta.env?.VITE_STOOD_DUB_RELEASES_URL`) si es una URL `https://` válida, y haga fallback seguro a `https://github.com/RealHemoglobin/stood/releases/latest`.
  - Exportar `SERVER_RELEASES_URL = resolveServerReleasesUrl(...)`.
- En `extension/src/popup/popup.html` y `extension/src/popup/popup.ts`:
  - Actualizar el texto y tooltips de los enlaces de descarga (`downloadServerLink`, `downloadServerSettingsLink`) para indicar claramente la descarga del **instalador gráfico (Windows / Linux)** desde GitHub Releases (p. ej. "Descargar instalador (Windows / Linux)").
- Actualizar/añadir tests unitarios en `extension/tests/` verificando `resolveServerReleasesUrl` (valor por defecto, override válido `https://`, rechazo de `http://` o cadenas inválidas) y comprobando que `npm test`, `npx tsc --noEmit` y `npm run package` pasan al 100 %.

### 4. Crear `installer/README.md` y actualizar `README.md` y `README.en.md`
- Crear `installer/README.md` cubriendo:
  - Descarga y ejecución en **Windows** (`stood-dub-installer-vX.Y.Z-windows-amd64.exe`, nota sobre aviso de SmartScreen al no tener firma comercial) y **Linux** (`chmod +x stood-dub-installer-vX.Y.Z-linux-amd64 && ./stood-dub-installer-vX.Y.Z-linux-amd64`).
  - Flujos soportados: instalación limpia, flujo *CWS primero* (extensión ya instalada → solo servidor + botón Registrar), y actualización en sitio preservando modelos y configuración.
  - Verificación de integridad con `SHA256SUMS.txt`.
  - Flags CLI y variables de entorno (`--local-release-dir`, `--install-dir`, `--lang`, `--debug`, `STOOD_DUB_REPO`, `STOOD_DUB_CWS_EXTENSION_ID`).
  - Compilación local en Linux y Windows (Go 1.24+, dependencias Fyne, `-ldflags`).
- Actualizar `README.md` y `README.en.md`:
  - Destacar el **instalador gráfico en 1 clic** (Windows y Linux) como método recomendado de inicio rápido en `RealHemoglobin/stood/releases/latest`.
  - Mantener los scripts manuales (`install.sh` / `install.bat`) como alternativa sin interfaz gráfica.
  - Documentar claramente la estrategia de distribución pública (repositorio público `RealHemoglobin/stood`, política de privacidad pública en `docs/privacy-stood-dub.md`, variable opcional `STOOD_DUB_CWS_EXTENSION_ID` para CI y publicación mediante tag `vX.Y.Z`).
  - Enlazar `installer/README.md` en la sección de Documentación.

### 5. Ejecutar suites automatizadas y build de release local
- Ejecutar y verificar en verde:
  - `bash -n server/scripts/*.sh scripts/*.sh`
  - `python3 -c 'import yaml; yaml.safe_load(open(".github/workflows/release.yml"))'`
  - `cd installer && go vet ./... && go test -v -race ./...`
  - `cd server && uv run pytest -v`
  - `cd extension && npx tsc --noEmit && npm test`
  - `./scripts/build-release.sh` y `(cd dist-release && sha256sum -c SHA256SUMS.txt)`

### 6. Ejecutar validación E2E real en Linux (directorio aislado)
- Usando los artefactos reales de `dist-release/` y el binario `dist-release/stood-dub-installer-v<VERSION>-linux-amd64` (con un `--install-dir` temporal aislado para no alterar la instalación personal del usuario):
  1. **Escenario 1 — Instalación limpia:** comprobar que el paquete de servidor se valida por SHA-256, se extrae de forma segura, escribe `version.json` con la versión actual y deja los scripts ejecutables listos.
  2. **Escenario 2 — Flujo CWS primero y detección de navegadores:** simular un perfil Chromium temporal con `Extensions/<CWS_ID>/1.0.0_0/` y verificar que el instalador detecta la extensión como instalada y ofrece el flujo de servidor + registro de Native Messaging.
  3. **Escenario 3 — Actualización en sitio:** sembrar una versión previa `0.9.0` con un `.venv` / fichero centinela en el directorio aislado, ejecutar la actualización a `1.0.0` desde `dist-release/` y comprobar que `version.json` pasa a `1.0.0` preservando `.venv` y el fichero centinela.
  4. **Comprobación de arranque del binario compilado:** verificar que `stood-dub-installer-v<VERSION>-linux-amd64` arranca con `--local-release-dir dist-release` (y `--help` / versión inyectada por `-ldflags`).

### 7. Registrar evidencias y checklist de merge en `validation.md`
- Documentar en `specs/2026-12-27-ci-distribucion-validacion-e2e-instalador/validation.md` todos los comandos ejecutados, resultados obtenidos y el checklist manual para Windows 10/11 y el primer dry-run en GitHub Actions.
- Verificar `git status --short` limpio de binarios y artefactos ignorados (`dist-release/`, `installer/bin/`).
