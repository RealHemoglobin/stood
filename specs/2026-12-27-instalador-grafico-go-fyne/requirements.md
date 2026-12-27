# Requisitos — Fase 20: Instalador gráfico multiplataforma en Go + Fyne (detección, instalación y actualización)

## Contexto
Esta especificación corresponde a la **Fase 20** (del **Bloque B — Producto 2: Stood Dub**) definida en `specs/roadmap.md`.

Tras completar el servidor local ligero (Fase 17), el control vía Native Messaging Host (Fase 18) y el empaquetado/distribución en GitHub Releases para Chrome Web Store (Fase 19), el siguiente paso es eliminar cualquier fricción de instalación para usuarios finales de Windows y Linux mediante un **instalador ejecutable nativo, ligero y autocontenido** escrito en **Go + Fyne** (sin JRE ni dependencia de WebView). Este instalador unifica en una sola ventana gráfica:
- La detección del estado del servidor local y de actualizaciones en GitHub Releases.
- La detección automática de navegadores Chromium instalados y de si la extensión Stood Dub ya está instalada.
- El guiado en un clic hacia la ficha de Chrome Web Store por navegador (con modo alternativo de extracción del `.zip` local para betas previas a publicación en CWS).
- La instalación y actualización en sitio de `stood-dub-server` reutilizando `install.sh` / `install.ps1` (preservando modelos y configuración) y el registro automático del Native Messaging Host en todos los navegadores detectados.

## Alcance
- **Gobernanza del stack (`specs/tech-stack.md` y `specs/tech-stack.en.md`):**
  - Registrar explícitamente **Go 1.23+** y **Fyne v2** (`fyne.io/fyne/v2`) dentro de la sección de Empaquetado y Distribución del Producto 2 como tecnología aprobada para el instalador gráfico multiplataforma (`installer/`).
- **Módulo `installer/` en Go + Fyne (`installer/go.mod`, `cmd/stood-dub-installer/`, `internal/`):**
  - Arquitectura modular separando lógica de negocio testable en headless (`internal/`) de la interfaz gráfica Fyne (`internal/ui/`):
    - `internal/config`: constantes configurables en tiempo de compilación (`-ldflags`) y sobrescribibles por variables de entorno (`STOOD_DUB_REPO` por defecto `RealHemoglobin/stood`, `STOOD_DUB_CWS_EXTENSION_ID`, `STOOD_DUB_CWS_URL`) y flags CLI (`--local-release-dir` para pruebas offline/desarrollo, `--install-dir` opcional para pruebas).
    - `internal/i18n`: localización bilingüe **ES/EN** con detección automática del idioma del sistema operativo (`LANG`/`LC_ALL` en Linux, locale de usuario en Windows) y **inglés** como idioma por defecto si no es español.
    - `internal/browsers`: detección en solo lectura de navegadores instalados (**Google Chrome**, **Brave**, **Microsoft Edge**, y **Chromium** en Linux) comprobando rutas estándar de binarios y perfiles en Linux y Windows, además de escaneo en solo lectura de directorios `Extensions/<CWS_ID>/` en cada perfil (`Default`, `Profile *`) para saber si la extensión oficial ya está instalada.
    - `internal/releases`: cliente HTTP hacia GitHub Releases API (`https://api.github.com/repos/<owner>/<repo>/releases/latest`) + proveedor local para `--local-release-dir`, comparación de versiones semver (`vX.Y.Z`), descarga de `SHA256SUMS.txt` y del artefacto correspondiente al SO (`stood-dub-server-vX.Y.Z-linux.tar.gz` o `stood-dub-server-vX.Y.Z-windows.zip`, y `stood-dub-extension-vX.Y.Z.zip` cuando se use el modo beta) y verificación estricta SHA-256 antes de extraer o ejecutar nada.
    - `internal/installer`: gestión de la ruta fija de usuario para el servidor (`~/.local/share/stood-dub/server` en Linux, `%LOCALAPPDATA%\StoodDub\server` en Windows), persistencia de metadatos locales (`version.json` con versión instalada, fecha y modelo Whisper elegido), detección de estado (`No instalado` / `Instalado vX.Y.Z` / `Actualización disponible vX.Y.Z → vA.B.C`), extracción segura (protección frente a *Zip Slip* / *Tar Slip*), y actualización en sitio sin borrar la caché de modelos descargados ni la configuración de usuario.
    - `internal/runner`: orquestación multiplataforma de `install.sh` (Linux) e `install.ps1` (Windows) en modo no interactivo (`--yes` / `-Yes`) pasando el modelo Whisper seleccionado (`tiny` / `base` / `small`), la opción de arranque automático (`--no-service` / `-NoService` si el usuario lo desmarca), y los IDs de extensión (`STOOD_DUB_CWS_EXTENSION_ID` + ID unpacked opcional), transmitiendo `stdout`/`stderr` línea a línea al panel de logs y soportando cancelación limpia.
    - `internal/ui`: interfaz gráfica Fyne v2 en una sola ventana limpia y responsiva, con estética coherente con Stood Dub (tema personalizado adaptado a claro/oscuro según el sistema, acento Teal `#0F766E` / `#14B8A6`, icono de la app embebido vía `go:embed`):
      - Cabecera con icono de Stood, título, versión del instalador y estado general detectado.
      - Tarjeta **Servidor local**: estado actual (`No instalado` / `Instalado vX.Y.Z` / `Actualización disponible`), selector de modelo Whisper (`tiny`, `base`, `small`), casilla de arranque automático en segundo plano y botón principal contextual (**Instalar servidor** / **Actualizar servidor** / **Reinstalar**).
      - Tarjeta **Extensión de navegador**: listado de navegadores Chromium detectados con estado de la extensión (`Instalada` / `No detectada`).
        - Si hay un ID oficial de Chrome Web Store configurado: botón por navegador para abrir directamente la ficha de CWS en ese navegador concreto.
        - Si el ID de CWS aún está vacío (estado previo a publicación en tienda) o el usuario despliega las opciones beta: aviso claro y botón **"Extraer extensión (.zip) para carga manual"** (descarga/copia verificada por SHA-256 y extracción a una carpeta accesible + apertura del directorio) junto con un campo opcional para introducir un **Extension ID unpacked** (32 caracteres `a-p`) y registrar el Native Messaging Host sin abrir terminal.
      - Barra de progreso indeterminada/determinada durante descargas e instalación, botón **Cancelar** y panel desplegable (**Accordion**) de **Logs en tiempo real** con opción de copiar logs.
- **Tests unitarios en Go (`go test ./...`):**
  - Cobertura de detección de navegadores y perfiles `Extensions/<ID>/` usando árboles temporales (`t.TempDir()`).
  - Comparación de versiones semver (`v1.0.0`, `1.0.1`, prereleases, entradas inválidas).
  - Parseo de `SHA256SUMS.txt` y verificación de integridad SHA-256 (éxito, mismatch y archivo ausente).
  - Extracción segura `.tar.gz` y `.zip` rechazando rutas maliciosas (`../`).
  - Construcción de comandos/argumentos para `install.sh` e `install.ps1` y propagación de variables de entorno/IDs de extensión.
  - Selección de idioma ES/EN con fallback a inglés.

## Fuera de alcance
- Compilación automatizada en GitHub Actions (`.github/workflows/release.yml`), publicación del binario `.exe` de Windows en Releases y actualización del enlace de descarga del popup (corresponde a la **Fase 21**).
- Firma de código con certificados comerciales (Authenticode en Windows / notarización macOS) o paquetes `.msi`/`.deb`/`.AppImage`.
- Soporte de macOS o navegadores no Chromium (Firefox, Safari).
- Modificaciones en el pipeline de IA del servidor Python (`server/src/stood_dub/`) o en la app Android.

## Decisiones
1. **Origen de paquetes y ruta de instalación:** El instalador descarga los artefactos desde GitHub Releases (verificando siempre `SHA256SUMS.txt`) e instala/actualiza el servidor en una ruta fija de usuario (`~/.local/share/stood-dub/server` en Linux y `%LOCALAPPDATA%\StoodDub\server` en Windows) registrando la versión en `version.json`. Además admite `--local-release-dir <dir>` para operar 100 % offline con los artefactos generados por `./scripts/build-release.sh` (p. ej. `dist-release/`).
2. **Idioma de UI y gobernanza de stack:** La interfaz es bilingüe **ES/EN** detectada automáticamente según el idioma del sistema operativo (con inglés como fallback). Se actualizan `specs/tech-stack.md` y `specs/tech-stack.en.md` aprobando formalmente Go 1.23+ y Fyne v2.
3. **Estado previo a publicación en Chrome Web Store:** El repositorio, ID de CWS y URL de CWS son configurables mediante `-ldflags` y variables de entorno (`STOOD_DUB_REPO`, `STOOD_DUB_CWS_EXTENSION_ID`, `STOOD_DUB_CWS_URL`). Mientras el ID de CWS esté vacío, el instalador no muestra enlaces rotos: indica que la publicación en CWS está pendiente y ofrece el modo alternativo **"Extraer extensión (.zip) para carga manual"** + un campo opcional para registrar un Extension ID unpacked (32 caracteres `a-p`) en Native Messaging.
4. **Alcance de validación en Fase 20:** Se instala/configura Go localmente durante la implementación, se valida `go vet ./...`, `go test -v ./...`, `go build` nativo en Linux y prueba visual/manual de la ventana Fyne en Linux (incluyendo instalación/actualización contra `--local-release-dir dist-release`). La compilación Windows `.exe` y el CI/CD quedan para la Fase 21, documentando un checklist manual para Windows.

## Restricciones
- **Privacidad y seguridad (`specs/constitution.md`):**
  - El instalador únicamente realiza peticiones de red hacia GitHub (`api.github.com` / `github.com` para consultar y descargar releases oficiales) o abre la ficha de Chrome Web Store cuando el usuario pulsa explícitamente el botón correspondiente. Cero telemetría, cero analítica.
  - Todo artefacto descargado (`.tar.gz`, `.zip`) debe superar la comprobación SHA-256 contra `SHA256SUMS.txt` antes de descomprimirse o ejecutarse.
  - La detección de navegadores y extensión es estrictamente de **solo lectura** (nunca modifica perfiles del navegador ni inyecta extensiones sin consentimiento del usuario).
- **Preservación de datos al actualizar:** Actualizar el servidor en `~/.local/share/stood-dub/server` (o `%LOCALAPPDATA%\StoodDub\server`) reemplaza únicamente el código/scripts del servidor sin eliminar la caché de modelos de IA (`~/.cache/huggingface`, `~/.cache/stood-dub` / `%LOCALAPPDATA%\StoodDub`) ni la configuración del servicio salvo la re-ejecución limpia de `install.sh` / `install.ps1`.
- **Higiene del repositorio:** Los binarios compilados localmente (`installer/bin/`, `installer/stood-dub-installer*`) deben quedar excluidos en `.gitignore`.

## Entregables
- Actualización de `specs/tech-stack.md` y `specs/tech-stack.en.md` incorporando Go 1.23+ y Fyne v2 en Producto 2.
- Módulo completo `installer/`:
  - `installer/go.mod`, `installer/go.sum`.
  - `installer/cmd/stood-dub-installer/main.go`.
  - `installer/internal/config/` (configuración, ldflags, env y CLI flags).
  - `installer/internal/i18n/` (traducciones ES/EN y detección de locale).
  - `installer/internal/browsers/` (detección Linux/Windows de Chrome, Brave, Edge, Chromium y escaneo de `Extensions/<ID>/` + lanzamiento de URL en navegador concreto).
  - `installer/internal/releases/` (cliente GitHub Releases, proveedor `--local-release-dir`, semver y verificación `SHA256SUMS.txt`).
  - `installer/internal/installer/` (estado local, `version.json`, extracción segura `.tar.gz`/`.zip`, instalación/actualización en sitio y extracción de extensión beta `.zip`).
  - `installer/internal/runner/` (ejecución streaming de `install.sh` / `install.ps1` con cancelación y captura de logs).
  - `installer/internal/ui/` (tema Stood Teal claro/oscuro, recursos embebidos y ventana Fyne completa).
  - Tests unitarios `*_test.go` en los paquetes de `installer/internal/`.
- `.gitignore` actualizado para ignorar binarios locales de `installer/`.
- Evidencia de validación registrada en `specs/2026-12-27-instalador-grafico-go-fyne/validation.md`.

## Supuestos abiertos
- En este equipo Linux se instalará/configurará Go 1.23+ (p. ej. en `/usr/local/go` o `~/.local/go`) al inicio de la implementación, ya que actualmente no está en `PATH` (las librerías `gcc`, `pkg-config` y X11/OpenGL de Fyne ya están presentes).
- Si el repositorio `RealHemoglobin/stood` aún es privado o no tiene una GitHub Release publicada durante las pruebas de Fase 20, el instalador mostrará un estado claro sin bloquearse y podrá validarse de extremo a extremo mediante `--local-release-dir dist-release` (artefactos generados por `./scripts/build-release.sh`).
- La verificación ejecutando el binario nativo en Windows 10/11 queda documentada como checklist manual y se automatizará su compilación en la Fase 21.
