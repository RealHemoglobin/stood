# Validación — Fase 20: Instalador gráfico multiplataforma en Go + Fyne (detección, instalación y actualización)

## Criterios de finalización
- `specs/tech-stack.md` y `specs/tech-stack.en.md` documentan y aprueban formalmente **Go 1.23+** y **Fyne v2** para el instalador multiplataforma del Producto 2.
- Existe el módulo `installer/` en Go + Fyne, compila sin advertencias en Linux (`go vet ./...` y `go build`) y supera al 100 % su suite de tests unitarios (`go test -v ./...`).
- El instalador detecta automáticamente los navegadores Chromium instalados en el equipo (Chrome, Brave, Edge, Chromium en Linux) y comprueba en solo lectura si la extensión oficial está instalada en sus perfiles (`Extensions/<CWS_ID>/`).
- Cuando hay un ID oficial de Chrome Web Store configurado, ofrece botones por navegador para abrir la ficha directamente en ese navegador; cuando el ID está vacío o el usuario elige el modo beta, permite extraer el `.zip` de la extensión verificado por SHA-256 e introducir un Extension ID unpacked opcional para registrar el Native Messaging Host.
- El instalador detecta el estado del servidor local (`No instalado` / `Instalado vX.Y.Z` / `Actualización disponible`), verifica siempre `SHA256SUMS.txt` antes de extraer/ejecutar y reutiliza `install.sh` / `install.ps1` preservando los modelos descargados y la configuración al actualizar.
- La interfaz Fyne se adapta al idioma del sistema (ES/EN con inglés como fallback), muestra progreso en tiempo real y un panel desplegable de logs con cancelación limpia.

## Validaciones automatizadas requeridas

1. **Verificación de entorno Go y análisis estático (`go vet`):**
   ```bash
   cd installer && go version && go vet ./...
   ```
   - Resultado esperado: Go 1.23+ disponible y `go vet ./...` finaliza con código de salida `0` sin avisos.

2. **Suite completa de tests unitarios en Go (`go test`):**
   ```bash
   cd installer && go test -v -race ./...
   ```
   - Resultado esperado: 100 % de tests en verde en `config`, `i18n`, `browsers`, `releases`, `installer` y `runner` sin data races.

3. **Compilación del binario nativo Linux (`go build`):**
   ```bash
   cd installer && mkdir -p bin && go build -o bin/stood-dub-installer ./cmd/stood-dub-installer && ls -lh bin/stood-dub-installer
   ```
   - Resultado esperado: binario `installer/bin/stood-dub-installer` generado con código de salida `0`.

4. **Comprobación de compilación de tipos para Windows (`GOOS=windows` en paquetes sin CGO):**
   ```bash
   cd installer && GOOS=windows GOARCH=amd64 go test -c ./internal/config ./internal/i18n ./internal/browsers ./internal/releases ./internal/installer ./internal/runner && rm -f *.test.exe
   ```
   - Resultado esperado: todos los paquetes de lógica multiplataforma compilan limpiamente para `windows/amd64` (verificando los archivos `*_windows.go` aunque el binario gráfico `.exe` con CGO/Fyne se compile en Fase 21).

5. **Higiene de Git y sin regresiones en artefactos:**
   ```bash
   git status --short
   ```
   - Resultado esperado: ningún binario compilado (`installer/bin/`) ni artefacto de `dist-release/` rastreado por Git.

## Validaciones manuales requeridas

1. **Prueba visual y funcional en Linux (ventana Fyne + `--local-release-dir`):**
   - Generar artefactos locales con `./scripts/build-release.sh` (si no existen en `dist-release/`).
   - Ejecutar `./installer/bin/stood-dub-installer --local-release-dir ./dist-release` en el escritorio Linux.
   - Comprobar visualmente:
     - Ventana limpia con icono de Stood, tema claro/oscuro legible y textos correctamente localizados (probar también `LANG=en_US.UTF-8` para verificar el fallback/cambio a inglés).
     - Detección correcta de los navegadores Chromium instalados en la máquina Linux.
     - Estado del servidor detectado correctamente (`No instalado` o `Instalado v1.0.0`).
     - Cambio de selector de modelo Whisper (`tiny` / `base` / `small`) y casilla de arranque automático.
     - Ejecución de instalación o actualización con barra de progreso y panel desplegable de logs en tiempo real funcionando sin congelar la UI.
     - Modo beta: pulsar **"Extraer extensión (.zip)"**, verificar que comprueba SHA-256, extrae la carpeta con `manifest.json` en raíz y permite copiar/abrir la ruta.

2. **Prueba de simulación de estado "Extensión ya instalada" y "Actualización disponible":**
   - Arrancar con `STOOD_DUB_CWS_EXTENSION_ID` apuntando a un ID presente en un perfil local (o perfil de prueba) y comprobar que el instalador marca la extensión como detectada y ofrece únicamente instalar/actualizar el servidor.
   - Modificar temporalmente `version.json` a `0.9.0` en un `--install-dir` temporal y comprobar que el instalador muestra **"Actualización disponible (v0.9.0 → v1.0.0)"** y actualiza preservando ficheros de modelos/estado.

3. **Checklist manual para Windows (para ejecutar en entorno Windows / Fase 21):**
   - Ejecutar el binario Windows `.exe` en Windows 10/11 con Chrome/Brave/Edge instalados.
   - Verificar detección de navegadores en `%ProgramFiles%` / `%LOCALAPPDATA%` y escaneo de `User Data\Default\Extensions\<CWS_ID>`.
   - Verificar ejecución de `install.ps1` en streaming desde la UI, registro de Native Messaging y apertura de Chrome Web Store en el navegador elegido.

## Checklist de preparación para merge
- [x] `specs/tech-stack.md` y `specs/tech-stack.en.md` actualizados con Go 1.23+ y Fyne v2.
- [x] `cd installer && go vet ./...` finaliza con código `0`.
- [x] `cd installer && go test -v -race ./...` pasa al 100 %.
- [x] `cd installer && go build -o bin/stood-dub-installer ./cmd/stood-dub-installer` compila sin errores.
- [x] Paquetes `internal/*` compilan limpiamente con `GOOS=windows GOARCH=amd64`.
- [x] Prueba visual y funcional de la ventana Fyne en Linux completada y documentada.
- [x] `git status --short` limpio de binarios locales (`installer/bin/` ignorado en `.gitignore`).

## Evidencias de implementación
- **Toolchain instalado:** `go version go1.24.11 linux/amd64` en `~/.local/go/bin/go`.
- **Dependencias Fyne v2:** `fyne.io/fyne/v2 v2.6.0` resuelto en `installer/go.mod` / `installer/go.sum` tras `go mod tidy`.
- **`go vet ./...`:** salida `0`, sin advertencias.
- **`go test -v -race ./internal/config ./internal/i18n ./internal/browsers ./internal/releases ./internal/installer ./internal/runner`:** salida `0`, todos los tests en verde sin data races:
  - `internal/config`: `TestIsValidExtensionID`, `TestLoadPrecedenceAndDeriveURL` (incluyendo flag `--debug`) — PASS.
  - `internal/i18n`: `TestDetect` (6 subcasos), `TestGetReturnsPopulatedCatalogs` — PASS.
  - `internal/browsers`: `TestScanExtensionInUserDataDir` — PASS.
  - `internal/releases`: `TestCompareVersion`, `TestParseAndVerifySHA256`, `TestFetchLatestMock`, `TestLoadLocalRelease` — PASS.
  - `internal/installer`: `TestEvaluateStateAndMetadata`, `TestExtractZipRejectsZipSlip`, `TestExtractTarGzRejectsTarSlip`, `TestInstallServerFromArchivePreservesVenv` — PASS.
  - `internal/runner`: `TestBuildInstallCommandLinux`, `TestBuildInstallCommandWindows`, `TestBuildRegisterHostCommand` — PASS.
- **Compilación nativa Linux:** `installer/bin/stood-dub-installer` generado (`31M`, código de salida `0`).
- **Comprobación de compilación cruzada Windows (`GOOS=windows GOARCH=amd64`):** todos los paquetes `internal/{config,i18n,browsers,releases,installer,runner}` compilaron sin errores (archivos `*.test.exe` eliminados tras la comprobación).
- **Higiene de Git:** `git status --short` muestra únicamente `.gitignore`, `specs/tech-stack.md`, `specs/tech-stack.en.md`, `specs/roadmap.md`, `specs/roadmap.en.md`, `specs/2026-12-27-instalador-grafico-go-fyne/validation.md` e `installer/` (excluyendo `installer/bin/`).
- **Validación visual/manual en Linux:** aprobada por el usuario tras simplificar la UI (botón de refresco compacto y alineado, ruta editable con selector de carpeta, selector de modelo de transcripción sin mencionar Whisper, solo estado y botón `Web Store`/`Registrar` por navegador sin modo `.zip`/dev, logs ocultos salvo `--debug`, y ventana sin scroll vertical inicial `640×620`).
- **Pendiente para Fase 21:** ejecutar el checklist manual en Windows 10/11 y automatizar la compilación `.exe` en CI/CD.
