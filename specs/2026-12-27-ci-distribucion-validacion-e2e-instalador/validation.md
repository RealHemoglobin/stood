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
- [ ] `.github/workflows/release.yml` actualizado y validado sintácticamente.
- [ ] `scripts/build-release.sh` compila el instalador Linux y genera `SHA256SUMS.txt` válido.
- [ ] Popup de `extension/` actualizado con `VITE_STOOD_DUB_RELEASES_URL` y textos del instalador gráfico.
- [ ] `installer/README.md`, `README.md` y `README.en.md` actualizados y coherentes.
- [ ] Suites automatizadas (`go vet`, `go test -race`, `pytest`, `tsc`, `vitest`, `npm run package`, `bash -n`) en verde al 100 %.
- [ ] Validación E2E en Linux completada y evidenciada en este documento.
- [ ] `git status --short` limpio de artefactos temporales o binarios locales.

## Evidencias de implementación
*(Pendiente de completar durante la implementación de la Fase 21.)*
