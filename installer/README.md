# Stood Dub — Instalador Gráfico (`installer/`)

Instalador y actualizador gráfico multiplataforma (**Windows** y **Linux**) desarrollado en **Go + Fyne v2** para **Stood Dub**. Genera un binario nativo autocontenido (sin JRE ni WebView) que simplifica la puesta en marcha en 1 clic.

## Descarga y uso (usuarios finales)

Descarga el binario correspondiente a tu sistema operativo desde **[GitHub Releases](https://github.com/RealHemoglobin/stood/releases/latest)**:

### Windows (`amd64`)
1. Descarga `stood-dub-installer-v<VERSION>-windows-amd64.exe` y `SHA256SUMS.txt`.
2. *(Opcional recomendado)* Verifica la integridad en PowerShell:
   ```powershell
   Get-FileHash .\stood-dub-installer-v<VERSION>-windows-amd64.exe -Algorithm SHA256
   ```
   Compara el hash obtenido con la línea correspondiente en `SHA256SUMS.txt`.
3. Haz doble clic en `stood-dub-installer-v<VERSION>-windows-amd64.exe`.
   - El ejecutable se compila con `-H=windowsgui`, por lo que **no abre ventana de consola** ni requiere permisos de administrador.
   - **Nota sobre SmartScreen:** al no contar con un certificado comercial de firma de código (Authenticode), Windows SmartScreen puede mostrar un aviso de *"Editor desconocido"*. Si verificaste la suma SHA-256 oficial, pulsa **Más información → Ejecutar de todas formas**.

### Linux (`amd64`)
1. Descarga `stood-dub-installer-v<VERSION>-linux-amd64` y `SHA256SUMS.txt`.
2. *(Opcional recomendado)* Verifica la integridad:
   ```bash
   sha256sum -c SHA256SUMS.txt --ignore-missing
   ```
3. Concede permisos de ejecución y ábrelo:
   ```bash
   chmod +x stood-dub-installer-v<VERSION>-linux-amd64
   ./stood-dub-installer-v<VERSION>-linux-amd64
   ```

## Flujos soportados

- **Detección automática de hardware y perfiles:** detecta núcleos de CPU, RAM y GPU NVIDIA (`nvidia-smi`), muestra el perfil recomendado (`cpu-fast`, `gpu-balanced` o `gpu-quality`) con su espacio estimado en disco (`~0.8 GB`, `~4.5 GB`, `~7.5 GB`) y oculta el selector de Whisper cuando se elige un perfil GPU. En perfiles GPU, STT y traducción se descargan de forma **100 % anónima** (sin `HF_TOKEN`) y la clonación de voz usa `NeuTTS Mini 1` (CPU).
- **Instalación limpia:** detecta los navegadores Chromium instalados (Chrome, Brave, Edge, Chromium), ofrece abrir Chrome Web Store si falta la extensión, descarga el paquete del servidor local desde GitHub Releases, verifica su suma **SHA-256**, lo extrae de forma segura, ejecuta la instalación del entorno Python (`uv`) con el perfil seleccionado y registra el host de **Native Messaging**.
- **Cambio de perfil en sitio:** si el servidor ya está instalado y seleccionas un perfil distinto al guardado en `version.json`, el botón principal cambia a **Cambiar perfil** para reconfigurar el entorno y el servicio preservando el resto de la instalación.
- **Flujo *CWS primero*:** si la extensión ya está instalada desde Chrome Web Store en algún perfil detectado, el instalador la marca como detectada y permite instalar/actualizar solo el servidor local y pulsar **Registrar** para vincular el control automático.
- **Actualización en sitio:** si ya existe una versión previa del servidor en el directorio de instalación, actualiza los archivos del servidor y `version.json` **preservando `.venv`, los modelos descargados y la configuración del usuario**.

## Flags de línea de comandos y variables de entorno

| Flag / Variable | Descripción | Valor por defecto |
| :--- | :--- | :--- |
| `--local-release-dir <ruta>` | Usa un directorio local de artefactos (ej. `dist-release/`) en lugar de consultar GitHub Releases. | *(vacío → GitHub Releases)* |
| `--install-dir <ruta>` | Sobrescribe el directorio de instalación del servidor local. | Ruta estándar por SO |
| `--lang <es\|en>` | Fuerza el idioma de la interfaz. | Idioma del sistema |
| `--repo <owner/repo>` / `STOOD_DUB_REPO` | Repositorio de GitHub de donde obtener las Releases. | `RealHemoglobin/stood` |
| `--cws-extension-id <id>` / `STOOD_DUB_CWS_EXTENSION_ID` | ID de 32 caracteres (`a-p`) de la extensión en Chrome Web Store. | Inyectado en `-ldflags` |
| `--cws-url <url>` / `STOOD_DUB_CWS_URL` | URL de la ficha de Chrome Web Store. | Derivada del ID si es válido |
| `--debug` | Muestra el panel de logs detallados en la interfaz del instalador. | `false` |

## Compilación local (desarrolladores)

Requiere **Go 1.23+** (ver `installer/go.mod`) y **CGO** habilitado para Fyne v2.

### Linux (Ubuntu / Debian)
Instala las dependencias gráficas de Fyne:
```bash
sudo apt-get update && sudo apt-get install -y libgl1-mesa-dev xorg-dev libxkbcommon-dev
```

Compila y ejecuta los tests:
```bash
cd installer
go vet ./...
go test -v -race ./...
CGO_ENABLED=1 go build -trimpath \
  -ldflags "-s -w -X github.com/RealHemoglobin/stood/installer/internal/config.AppVersion=1.0.0" \
  -o bin/stood-dub-installer-linux-amd64 \
  ./cmd/stood-dub-installer
```

También puedes generar todos los artefactos (extensión + servidor Linux/Windows + instalador Linux + `SHA256SUMS.txt`) desde la raíz del repo:
```bash
./scripts/build-release.sh
# O para omitir el binario Go del instalador:
./scripts/build-release.sh --skip-installer
```

### Windows (MSYS2 / MinGW-w64)
Con `gcc` de MinGW-w64 en `PATH`:
```bash
cd installer
CGO_ENABLED=1 go build -trimpath \
  -ldflags "-H=windowsgui -s -w -X github.com/RealHemoglobin/stood/installer/internal/config.AppVersion=1.0.0" \
  -o bin/stood-dub-installer-windows-amd64.exe \
  ./cmd/stood-dub-installer
```

## CI/CD y distribución pública

El workflow [`.github/workflows/release.yml`](../.github/workflows/release.yml) compila nativamente en `ubuntu-latest` y `windows-latest`, genera un único `SHA256SUMS.txt` con los 5 artefactos y publica la GitHub Release en el repositorio público **`RealHemoglobin/stood`**:
- `stood-dub-installer-v<VERSION>-windows-amd64.exe`
- `stood-dub-installer-v<VERSION>-linux-amd64`
- `stood-dub-extension-v<VERSION>.zip`
- `stood-dub-server-v<VERSION>-linux.tar.gz`
- `stood-dub-server-v<VERSION>-windows.zip`
- `SHA256SUMS.txt`

La política de privacidad pública se sirve en [`docs/privacy-stood-dub.md`](../docs/privacy-stood-dub.md).
