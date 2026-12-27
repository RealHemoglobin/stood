# Validación — Fase 21: Compilación automatizada del instalador (CI/CD), distribución pública y validación E2E

## Criterios de finalización
- `.github/workflows/release.yml` es YAML válido y define jobs nativos para Linux (`ubuntu-latest`) y Windows (`windows-latest`), compilando `stood-dub-installer-v<VERSION>-linux-amd64` y `stood-dub-installer-v<VERSION>-windows-amd64.exe` con `-ldflags` (`AppVersion`, `DefaultRepo`, `DefaultCWSExtensionID`, `DefaultCWSURL`, y `-H=windowsgui` en Windows) y publicando un `SHA256SUMS.txt` unificado junto con la extensión y los paquetes del servidor.
- `scripts/build-release.sh` compila el binario Linux del instalador cuando Go está disponible (soportando `--skip-installer`), genera todos los artefactos en `dist-release/` y pasa `sha256sum -c SHA256SUMS.txt`.
- El popup de la extensión (`extension/`) referencia explícitamente la descarga del instalador gráfico (Windows / Linux) y permite configurar la URL mediante `VITE_STOOD_DUB_RELEASES_URL` con fallback seguro a `https://github.com/RealHemoglobin/stood/releases/latest`.
- `installer/README.md`, `README.md` y `README.en.md` documentan la instalación en 1 clic con el instalador gráfico y la estrategia de distribución pública en `RealHemoglobin/stood` (Releases + política de privacidad).
- Todas las suites automatizadas (Go, Python, TypeScript/Vitest, sintaxis shell y YAML) pasan al 100 % sin regresiones.
- La validación E2E real en Linux (instalación limpia, flujo CWS primero + detección de navegadores y actualización en sitio preservando `.venv`) se ejecuta y queda evidenciada, junto con un checklist manual completo para Windows y GitHub Actions.

## Validaciones automatizadas requeridas

1. **Sintaxis de scripts shell y workflow YAML:**
   ```bash
   bash -n server/scripts/*.sh scripts/*.sh && python3 -c 'import yaml; yaml.safe_load(open(".github/workflows/release.yml"))'
   ```
   - Resultado esperado: código de salida `0`, sin errores de sintaxis.

2. **Suite de Go del instalador (`go vet` y `go test -race`):**
   ```bash
   cd installer && go vet ./... && go test -v -race ./...
   ```
   - Resultado esperado: código de salida `0`, 100 % de tests en verde sin data races.

3. **Suite de Python del servidor (`pytest`):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de tests en verde sin regresiones.

4. **Verificación de tipos, tests y empaquetado de la extensión (`tsc`, `vitest`, `package`):**
   ```bash
   cd extension && npx tsc --noEmit && npm test && npm run package
   ```
   - Resultado esperado: compilación limpia sin errores de tipos, 100 % de tests Vitest en verde (incluyendo tests de `resolveServerReleasesUrl`) y `.zip` MV3 válido.

5. **Build local completo de release e integridad SHA-256:**
   ```bash
   ./scripts/build-release.sh && (cd dist-release && sha256sum -c SHA256SUMS.txt)
   ```
   - Resultado esperado: `dist-release/` contiene `stood-dub-extension-v*.zip`, `stood-dub-server-v*-linux.tar.gz`, `stood-dub-server-v*-windows.zip`, `stood-dub-installer-v*-linux-amd64` y `SHA256SUMS.txt` con todas las sumas `OK`.

6. **Higiene de Git:**
   ```bash
   git status --short
   ```
   - Resultado esperado: ningún binario compilado (`dist-release/`, `installer/bin/`) rastreado por Git.

## Validaciones E2E y manuales requeridas

### A. Validación E2E en Linux (ejecutable durante la fase en directorio aislado)
1. **Instalación limpia desde `dist-release/`:**
   - Ejecutar el flujo de instalación con `--local-release-dir dist-release` y un `--install-dir` temporal aislado.
   - Comprobar verificación SHA-256, extracción segura sin errores, creación de `version.json` con la versión actual y presencia de `scripts/install.sh` ejecutable.
2. **Flujo CWS primero y detección de navegadores:**
   - Verificar detección de navegadores Chromium instalados en Linux y simular un perfil con `Extensions/<CWS_ID>/1.0.0_0/` comprobando que el instalador detecta la extensión instalada y habilita el flujo de registro de Native Messaging.
3. **Actualización en sitio preservando `.venv` y datos:**
   - Inicializar un directorio temporal con `version.json` en `0.9.0` y un `.venv` con fichero centinela.
   - Ejecutar la actualización a `1.0.0` desde `dist-release/` y comprobar que `version.json` se actualiza a `1.0.0` mientras `.venv` y el fichero centinela permanecen intactos.
4. **Verificación visual rápida del popup actualizado:**
   - Comprobar en el build de `extension/dist` que los enlaces del popup muestran el texto del instalador gráfico y apuntan a `https://github.com/RealHemoglobin/stood/releases/latest`.

### B. Checklist manual para Windows 10/11 (post-build en GitHub Actions)
- [ ] Descargar `stood-dub-installer-v<VERSION>-windows-amd64.exe` y `SHA256SUMS.txt` desde el workflow artifact o GitHub Release.
- [ ] Verificar la suma SHA-256 con `Get-FileHash .\stood-dub-installer-v<VERSION>-windows-amd64.exe -Algorithm SHA256`.
- [ ] Ejecutar el `.exe` (aceptando el aviso de SmartScreen si no está firmado comercialmente) y comprobar que **no abre ventana de consola** (`-H=windowsgui`).
- [ ] Verificar detección de Chrome, Brave y Edge instalados en Windows y apertura de Chrome Web Store al pulsar **Web Store**.
- [ ] Ejecutar instalación limpia del servidor local y comprobar creación del servicio/arranque oculto y registro de Native Messaging.
- [ ] Simular o ejecutar una actualización desde una versión anterior comprobando que los modelos descargados y `.venv` se conservan.

### C. Checklist manual para GitHub Actions y distribución pública
- [ ] Asegurar que el repositorio `RealHemoglobin/stood` es público y que `https://github.com/RealHemoglobin/stood/blob/main/docs/privacy-stood-dub.md` es accesible sin autenticación.
- [ ] Configurar (cuando esté disponible) la variable de repositorio `STOOD_DUB_CWS_EXTENSION_ID` en GitHub (`Settings → Secrets and variables → Actions → Variables`).
- [ ] Ejecutar un dry-run manual desde la pestaña **Actions → Stood Dub Release → Run workflow** (`publish_release = false`) y confirmar que los 3 jobs (`build-linux-and-core`, `build-installer-windows`, `publish-release`) terminan en verde y suben el artifact con los 5 ficheros + `SHA256SUMS.txt`.
- [ ] Publicar el tag `v1.0.0` (o siguiente versión) y verificar que la GitHub Release adjunta todos los artefactos y que el instalador detecta `releases/latest` correctamente.

## Checklist de preparación para merge
- [x] `.github/workflows/release.yml` actualizado y validado sintácticamente.
- [x] `scripts/build-release.sh` compila el instalador Linux y genera `SHA256SUMS.txt` válido.
- [x] Popup de `extension/` actualizado con `VITE_STOOD_DUB_RELEASES_URL` y textos del instalador gráfico.
- [x] `installer/README.md`, `README.md` y `README.en.md` actualizados y coherentes.
- [x] Suites automatizadas (`go vet`, `go test -race`, `pytest`, `tsc`, `vitest`, `npm run package`, `bash -n`) en verde al 100 %.
- [x] Validación E2E en Linux completada y evidenciada en este documento.
- [x] `git status --short` limpio de artefactos temporales o binarios locales.

## Evidencias de implementación (2026-12-27)

### 1. Validaciones automatizadas
- **Shell y YAML:** `bash -n server/scripts/*.sh scripts/*.sh && python3 -c 'import yaml; yaml.safe_load(open(".github/workflows/release.yml"))'` → `exit 0` (`SHELL_AND_YAML_OK`).
- **Go (`installer/`):** `go vet ./... && go test -v -race ./...` → `exit 0`, 100 % en verde sin data races (`browsers`, `config`, `i18n`, `installer`, `releases`, `runner`).
- **Python (`server/`):** `uv run pytest -v` → `65 passed in 1.42s`.
- **Extensión (`extension/`):** `npx tsc --noEmit && npm test && npm run package` → `9 test files, 51 passed`, auditoría MV3 superada (`16 files in dist/`), generado `extension/release/stood-dub-extension-v1.0.0.zip` (`45.6 KB`).
- **Build local de release:** `./scripts/build-release.sh && (cd dist-release && sha256sum -c SHA256SUMS.txt)` → `exit 0`, todos los hashes `OK`:
  - `91c5f64953cc542625d3d1167f77412a91e4e281d5cf945027d09b9fbf775c1d  stood-dub-extension-v1.0.0.zip` (`46K`)
  - `81da0656aa3d6be8d8964a0f38a8e72fb8df9b4a458896ca41217208af42e4c8  stood-dub-server-v1.0.0-linux.tar.gz` (`123K`)
  - `629bd08cb99b937e91e7dc9c0d9b657b543a3866104c74d82ddf84de0dc6e10d  stood-dub-server-v1.0.0-windows.zip` (`143K`)
  - `f27f1522679e8609303172659ba0ea543a7756c9816a9af61e10dcf91af9f875  stood-dub-installer-v1.0.0-linux-amd64` (`24M`)

### 2. Validación E2E en Linux (directorio aislado)
Ejecutado contra los artefactos reales de `dist-release/` y directorios temporales aislados:
- **Binario compilado (`stood-dub-installer-v1.0.0-linux-amd64 -h`):** arranca correctamente y expone los flags esperados (`-cws-extension-id`, `-cws-url`, `-debug`, `-install-dir`, `-lang`, `-local-release-dir`, `-repo`).
- **Escenario 1 — Instalación limpia:** `LoadLocalRelease` cargó `v1.0.0`, `VerifySHA256` validó `stood-dub-server-v1.0.0-linux.tar.gz`, extracción segura y `WriteMetadata` escribieron `version.json` con `version=1.0.0` y `scripts/install.sh` quedó ejecutable (`mode=755`).
- **Escenario 2 — Detección de navegadores y flujo *CWS primero*:** `browsers.Detect("")` detectó 4 navegadores en el host (`chrome`, `brave`, `edge`, `chromium`); el perfil simulado con `Default/Extensions/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/1.0.0_0/manifest.json` devolvió `detected=true profiles=[Default]`.
- **Escenario 3 — Actualización en sitio (`0.9.0` → `1.0.0`):** `EvaluateState` devolvió `update_available` → tras `InstallServerFromArchive` y `WriteMetadata` pasó a `installed` (`v1.0.0`), preservando intactos `.venv/bin/python` y `models/user-model.bin`.
- **Popup actualizado (`extension/dist/popup.html`):** `downloadServerLink` y `downloadServerSettingsLink` muestran `Descargar instalador (Windows / Linux)` y apuntan a `https://github.com/RealHemoglobin/stood/releases/latest`.

### 3. Pendiente / no verificable localmente
- Ejecución del binario `.exe` en **Windows 10/11** y verificación visual de ausencia de consola (`-H=windowsgui`) / SmartScreen (checklist en sección **B**).
- Ejecución remota del workflow `.github/workflows/release.yml` en **GitHub Actions** (`workflow_dispatch` dry-run y publicación de tag `v1.0.0`) y configuración de `STOOD_DUB_CWS_EXTENSION_ID` cuando la ficha de CWS esté publicada (checklist en sección **C**).
