# Plan de Implementación — Fase 20: Instalador gráfico multiplataforma en Go + Fyne (detección, instalación y actualización)

## Resumen técnico
La Fase 20 introduce el módulo `installer/` en **Go + Fyne v2** siguiendo una arquitectura limpia en dos capas:
1. **Núcleo multiplataforma sin GUI (`installer/internal/{config,i18n,browsers,releases,installer,runner}`):** 100 % testable en headless con `go test ./...`, sin dependencias de ventana ni llamadas reales a red en los tests.
2. **Interfaz gráfica Fyne v2 (`installer/internal/ui` + `installer/cmd/stood-dub-installer`):** una sola ventana con tema Stood (claro/oscuro automático, acento Teal), icono embebido, tarjetas de estado de servidor y navegadores, controles de modelo Whisper y arranque automático, barra de progreso y panel desplegable de logs en tiempo real.

---

## Tareas ordenadas

### 1. Actualizar gobernanza de stack y preparar entorno Go local
- Actualizar `specs/tech-stack.md` y `specs/tech-stack.en.md` añadiendo **Go 1.23+** y **Fyne v2 (`fyne.io/fyne/v2`)** bajo el apartado de *Empaquetado y Distribución* del Producto 2 (Stood Dub), justificando binario nativo autocontenido sin JRE ni WebView.
- Verificar/instalar el toolchain de **Go** (1.23+) en el entorno Linux de desarrollo y comprobar `go version`.
- Actualizar `.gitignore` para excluir `installer/bin/` y binarios compilados (`installer/stood-dub-installer`, `installer/stood-dub-installer.exe`).

### 2. Inicializar módulo `installer/` y paquetes `config` e `i18n`
- Crear `installer/go.mod` (`module github.com/RealHemoglobin/stood/installer`, Go 1.23+) y añadir `fyne.io/fyne/v2`.
- Implementar `installer/internal/config`:
  - Variables inyectables vía `-ldflags`: `AppVersion`, `DefaultRepo` (`RealHemoglobin/stood`), `DefaultCWSExtensionID` (`""`), `DefaultCWSURL` (`""`).
  - Resolución de configuración combinando flags CLI (`--local-release-dir`, `--install-dir`, `--lang`), variables de entorno (`STOOD_DUB_REPO`, `STOOD_DUB_CWS_EXTENSION_ID`, `STOOD_DUB_CWS_URL`) y valores por defecto.
  - Validación de Extension ID Chromium (`^[a-p]{32}$`) y construcción automática de la URL de Chrome Web Store (`https://chromewebstore.google.com/detail/<id>`) cuando `CWSExtensionID` es válido y `CWSURL` no está sobrescrita.
- Implementar `installer/internal/i18n`:
  - Catálogo tipado de cadenas en **español (`es`)** e **inglés (`en`)**.
  - Detección automática del idioma del SO (`LC_ALL`, `LC_MESSAGES`, `LANG` en Linux; idioma de interfaz en Windows) con **inglés** como fallback para cualquier otro idioma.

### 3. Implementar detección de navegadores y extensión (`installer/internal/browsers`)
- Definir el modelo `BrowserInfo` (`ID`, `Name`, `ExecutablePath`, `UserDataDir`, `Installed`, `ExtensionInstalled`, `DetectedProfiles`).
- Implementar detección en solo lectura por plataforma (`browsers_linux.go`, `browsers_windows.go` y lógica compartida):
  - **Linux:** Google Chrome (`google-chrome`, `google-chrome-stable` + `~/.config/google-chrome`), Brave (`brave-browser`, `brave` + `~/.config/BraveSoftware/Brave-Browser`), Microsoft Edge (`microsoft-edge`, `microsoft-edge-stable` + `~/.config/microsoft-edge`) y Chromium (`chromium`, `chromium-browser` + `~/.config/chromium` / snap/flatpak si existen).
  - **Windows:** rutas estándar en `%ProgramFiles%`, `%ProgramFiles(x86)%` y `%LOCALAPPDATA%` para Chrome, Brave y Edge, con sus `User Data` en `%LOCALAPPDATA%`.
- Implementar escaneo en solo lectura de perfiles (`Default`, `Profile *`) comprobando la existencia de `Extensions/<CWS_ID>/` con al menos un subdirectorio de versión válido.
- Implementar helper `OpenURL(browser BrowserInfo, url string)` que lanza la URL directamente con el ejecutable del navegador elegido (y fallback al navegador por defecto del SO si no se especifica).

### 4. Implementar cliente de Releases, semver y verificación SHA-256 (`installer/internal/releases`)
- Implementar comparador semver (`ParseVersion`, `CompareVersion`, `IsNewer`) tolerando prefijo `v` y sufijos pre-release.
- Implementar proveedor remoto de GitHub Releases (`GET https://api.github.com/repos/<repo>/releases/latest` con `Accept: application/vnd.github+json`, `User-Agent: stood-dub-installer/<version>`, timeout y soporte de error claro ante rate-limit, falta de red o repositorio sin releases).
- Implementar proveedor local (`--local-release-dir`) que detecta automáticamente los artefactos `stood-dub-server-v*-<os>.*`, `stood-dub-extension-v*.zip` y `SHA256SUMS.txt` en un directorio local.
- Implementar parser de `SHA256SUMS.txt` y verificación criptográfica `VerifySHA256(filePath, expectedHex)` con reporte de progreso de descarga (`io.Reader` envuelto con callback de bytes).

### 5. Implementar gestión de estado local, extracción segura y actualización (`installer/internal/installer`)
- Definir rutas estándar de usuario:
  - Linux: `~/.local/share/stood-dub/server` y `~/.local/share/stood-dub/version.json`.
  - Windows: `%LOCALAPPDATA%\StoodDub\server` y `%LOCALAPPDATA%\StoodDub\version.json`.
- Implementar lectura/escritura atómica de `version.json` (`version`, `installed_at`, `whisper_model`, `auto_start`, `install_dir`) y cálculo de estado (`NotInstalled`, `Installed`, `UpdateAvailable`).
- Implementar extracción segura de `.tar.gz` (preservando permisos `+x` en `scripts/*.sh`) y `.zip` con validación anti *path traversal* (rechazar rutas absolutas o con `..`).
- Implementar actualización en sitio:
  - Extraer la nueva versión a un directorio temporal hermano y reemplazar los ficheros del servidor conservando el `.venv` si es compatible o dejándolo listo para que `install.sh` / `install.ps1` ejecute `uv sync` sin tocar las cachés de modelos (`~/.cache/huggingface`, `~/.cache/stood-dub`, `%LOCALAPPDATA%\StoodDub`).
- Implementar extracción de extensión beta (`ExtractExtensionZip`): verifica SHA-256 de `stood-dub-extension-v*.zip`, la extrae en una carpeta limpia accesible al usuario (p. ej. `~/.local/share/stood-dub/extension-vX.Y.Z` o `%LOCALAPPDATA%\StoodDub\extension-vX.Y.Z`) y devuelve la ruta lista para "Cargar descomprimida" en `chrome://extensions`.

### 6. Implementar orquestador de scripts (`installer/internal/runner`)
- Implementar `BuildInstallCommand(opts InstallOptions)` con lógica específica por SO (`runner_linux.go` y `runner_windows.go`):
  - **Linux:** ejecuta `bash <serverDir>/scripts/install.sh --yes --whisper-model <model>` (+ `--no-service` si el arranque automático está desactivado, + `--extension-id <id>` si el usuario proporcionó un ID unpacked) inyectando `STOOD_DUB_CWS_EXTENSION_ID` en el entorno cuando proceda.
  - **Windows:** ejecuta `powershell -NoProfile -ExecutionPolicy Bypass -File <serverDir>\scripts\install.ps1 -Yes -WhisperModel <model>` (+ `-NoService`, + `-ExtensionId <id>`) con el mismo entorno.
- Ejecutar con `exec.CommandContext` para permitir cancelación limpia desde la UI y leer `stdout` y `stderr` en streaming enviando cada línea a un callback thread-safe hacia el panel de logs.

### 7. Construir la interfaz gráfica Fyne v2 (`installer/internal/ui` y `cmd/stood-dub-installer`)
- Embeber el icono de Stood (`extension/public/icons/icon-128.png` copiado como asset embebido en `installer/internal/ui/assets/`) mediante `//go:embed`.
- Implementar tema personalizado (`theme.go`) que respete el modo claro/oscuro del sistema con acento Teal de Stood (`#0F766E` / `#14B8A6`).
- Implementar la ventana principal única (`app.go`, tamaño inicial ~`680x620`, redimensionable):
  - **Cabecera:** icono, nombre **Stood Dub Installer**, versión y badge de estado general + botón discreto de refrescar detección.
  - **Sección Servidor local:**
    - Estado (`No instalado` / `Instalado vX.Y.Z` / `Actualización disponible vX.Y.Z → vA.B.C` / aviso si no se pudo consultar GitHub Releases).
    - Selector de modelo Whisper (`tiny`, `base`, `small`, por defecto `small`) con breve descripción de RAM/velocidad.
    - Checkbox **Iniciar automáticamente en segundo plano** (activado por defecto).
    - Botón principal contextual (**Instalar servidor** / **Actualizar servidor** / **Reinstalar servidor**) + botón **Cancelar** durante la ejecución.
  - **Sección Extensión de navegador:**
    - Lista de navegadores detectados (Chrome, Brave, Edge, Chromium) mostrando si la extensión CWS está detectada (`Instalada` / `No detectada`) y botón **"Abrir en <Navegador>"** cuando el ID/URL de CWS está configurado.
    - Si la extensión ya está instalada en al menos un navegador: banner claro indicando que solo necesita instalar/actualizar el servidor y registrar Native Messaging.
    - Bloque colapsable (o visible automáticamente si el ID CWS está vacío) para **Instalación manual / Beta (.zip)**: botón **"Extraer extensión (.zip)"** (extrae y abre la carpeta / copia la ruta) + campo de entrada opcional **Extension ID (modo desarrollador)** con validación en vivo (`32` caracteres `a-p`) para registrarlo automáticamente en Native Messaging al instalar/actualizar.
  - **Progreso y Logs:**
    - Etiqueta de paso actual + `widget.ProgressBar` / `widget.ProgressBarInfinite`.
    - `widget.Accordion` desplegable **"Ver logs detallados"** con vista de texto monoespaciado con autoscroll y botón **"Copiar logs"**.
- Asegurar que todas las actualizaciones de widgets Fyne desde goroutines se ejecutan de forma segura (`fyne.Do(...)` en Fyne v2.6+ o mecanismo equivalente thread-safe).

### 8. Escribir tests unitarios completos en Go (`installer/internal/.../*_test.go`)
- `config/config_test.go`: precedencia flags/env/ldflags, validación de Extension ID y derivación de URL CWS.
- `i18n/i18n_test.go`: detección de `es_ES.UTF-8`, `en_US.UTF-8`, `de_DE.UTF-8` (fallback a inglés) y consistencia de claves.
- `browsers/browsers_test.go`: detección simulada de perfiles `Default` y `Profile 1` con/sin `Extensions/<CWS_ID>/1.0.0_0/`.
- `releases/releases_test.go`: comparación semver, parseo de `SHA256SUMS.txt`, verificación SHA-256 (correcta y corrupta), servidor HTTP mock (`httptest.NewServer`) para `releases/latest` y proveedor `--local-release-dir`.
- `installer/installer_test.go`: cálculo de estado `NotInstalled`/`Installed`/`UpdateAvailable`, persistencia de `version.json`, extracción segura `.tar.gz`/`.zip` y rechazo de *Zip Slip* / *Tar Slip*.
- `runner/runner_test.go`: construcción exacta de argumentos para `install.sh` e `install.ps1` según `WhisperModel`, `AutoStart` y `ExtensionIDs`.

### 9. Validación integral y registro de evidencias
- Ejecutar `go vet ./...`, `go test -v ./...` y `go build` en `installer/`.
- Verificar ausencia de regresiones en `server/` (`uv run pytest -v`) si se tocó algo transversal y validar higiene de Git (`git status --short`).
- Lanzar el binario compilado en Linux con `--local-release-dir dist-release` (usando los artefactos generados por `./scripts/build-release.sh`) para validar visualmente la ventana Fyne, la detección de navegadores y el flujo de instalación/actualización.
- Registrar todas las evidencias en `specs/2026-12-27-instalador-grafico-go-fyne/validation.md`.
