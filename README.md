# Stood

> 🌐 **Idioma:** Español | [English](README.en.md)

**Stood** es una suite de herramientas **100 % locales y orientadas a la privacidad** que combina transcripción, traducción automática por IA y clonación/síntesis de voz en **CPU** (sin GPU dedicada ni APIs de pago en la nube), basada en `neuphonic/neutts-mini-1`.

---

## Arquitectura del repositorio (4 módulos)

| Carpeta | Producto / Componente | Stack principal | Documentación |
| :--- | :--- | :--- | :--- |
| **`android/`** | **Stood Keyboard** — App y teclado Android para escribir en un idioma, traducir localmente (ML Kit) y enviar notas de voz en otro idioma con la voz clonada del usuario. | Kotlin, Jetpack Compose, NDK/C++ (`neutts`), Gradle | [`android/README.md`](android/README.md) |
| **`extension/`** | **Stood Dub — Extensión Chromium (MV3)** — Captura el audio de la pestaña activa, lo envía por WebSocket al servidor local, reproduce el doblaje en tiempo real y sincroniza el vídeo mediante overlay `<canvas>`. | TypeScript, Vite, Vitest, Web Audio API, Manifest V3 | [`extension/README.md`](extension/README.md) |
| **`server/`** | **Stood Dub — Servidor Local CPU** — Pipeline de streaming (`Silero VAD ONNX` → `faster-whisper int8` → `CTranslate2 Opus-MT` → `NeuTTS Mini 1`), API REST/WebSocket en `127.0.0.1:8765` y Native Messaging Host. | Python 3.12 (`uv`), FastAPI, ONNX Runtime, CTranslate2 | [`server/README.md`](server/README.md) |
| **`installer/`** | **Stood Dub — Instalador Gráfico** — Binario nativo autocontenido para instalar/actualizar el servidor local en 1 clic, detectar navegadores Chromium, verificar SHA-256 y registrar Native Messaging. | Go 1.23+, Fyne v2 (CGO) | [`installer/README.md`](installer/README.md) |

---

## Instalación para usuarios finales (Stood Dub)

Descarga la última versión desde **[GitHub Releases](https://github.com/RealHemoglobin/stood/releases/latest)**.

> **Sin cuenta de Hugging Face:** los paquetes oficiales del servidor ya incluyen empaquetados los archivos GGUF de `neuphonic/neutts-mini-1` en `models/neutts/`, por lo que el usuario final no necesita iniciar sesión ni configurar tokens.

### Opción recomendada: Instalador gráfico en 1 clic
- **Windows (`amd64`):** descarga `stood-dub-installer-v<VERSION>-windows-amd64.exe` y haz doble clic.
  - No abre consola ni requiere permisos de administrador.
  - Al no estar firmado con certificado comercial Authenticode, SmartScreen puede mostrar aviso: verifica el hash en `SHA256SUMS.txt` y pulsa *Más información → Ejecutar de todas formas*.
- **Linux (`amd64`):** descarga `stood-dub-installer-v<VERSION>-linux-amd64`, concede permisos y ejecútalo:
  ```bash
  chmod +x stood-dub-installer-v<VERSION>-linux-amd64
  ./stood-dub-installer-v<VERSION>-linux-amd64
  ```

### Alternativa manual (sin interfaz gráfica)
- **Windows:** descomprime `stood-dub-server-v<VERSION>-windows.zip` y haz doble clic en `scripts\install.bat` (o ejecuta `powershell -ExecutionPolicy Bypass -File .\scripts\install.ps1`).
- **Linux (`systemd --user`):** descomprime `stood-dub-server-v<VERSION>-linux.tar.gz` y ejecuta `./scripts/install.sh`.
- **Extensión Chromium:** instálala desde Chrome Web Store o carga la carpeta descomprimida de `stood-dub-extension-v<VERSION>.zip` en `chrome://extensions` / `brave://extensions` / `edge://extensions` con **Modo desarrollador**.

### Verificación de integridad (SHA-256)
- **Linux:** `sha256sum -c SHA256SUMS.txt --ignore-missing`
- **Windows (PowerShell):** `Get-FileHash .\stood-dub-installer-v<VERSION>-windows-amd64.exe -Algorithm SHA256`

> El servidor arranca en modo ligero (sin modelos en RAM) y libera memoria automáticamente tras **5 minutos** de inactividad (`STOOD_DUB_IDLE_UNLOAD_SECONDS=300`).

---

## Guía para colaboradores: preparar el entorno local

### Dependencias según tu sistema operativo

#### Linux (Ubuntu / Debian)
```bash
# Herramientas base
sudo apt-get update
sudo apt-get install -y git curl python3 build-essential pkg-config

# Dependencias gráficas de Fyne (para compilar installer/)
sudo apt-get install -y libgl1-mesa-dev xorg-dev libxkbcommon-dev

# Opcional: cross-compilar el instalador .exe de Windows desde Linux
sudo apt-get install -y mingw-w64

# Go 1.23+ (los scripts lo detectan automáticamente en PATH o en ~/.local/go/bin)
mkdir -p ~/.local
curl -fsSL https://go.dev/dl/go1.23.6.linux-amd64.tar.gz | tar -C ~/.local -xzf -
echo 'export PATH="$HOME/.local/go/bin:$PATH"' >> ~/.bashrc
```
Instala además:
- **`uv`** (gestiona Python 3.12 automáticamente para `server/`): `curl -LsSf https://astral.sh/uv/install.sh | sh`
- **Node.js 20+ y `npm`** (para `extension/`): vía `nvm` o NodeSource.
- **Android Studio + JDK 17 + NDK** *(solo si vas a trabajar en `android/`)*: consulta [`android/README.md`](android/README.md).

#### Windows 10 / 11 (PowerShell)
```powershell
# Herramientas principales con winget
winget install Git.Git
winget install Python.Python.3.12
winget install OpenJS.NodeJS.LTS
winget install astral-sh.uv

# Para compilar installer/ (Go + CGO con MinGW-w64)
winget install GoLang.Go
winget install BrechtSanders.WinLibs.POSIX.UCRT

# Opcional: para publicar releases desde local
winget install GitHub.cli
```
> Cierra y vuelve a abrir PowerShell después de instalar para que se actualice el `PATH`.
> *(Opcional)* Si quieres compilar también el instalador gráfico de Linux desde Windows vía **WSL (Debian/Ubuntu)**, ejecuta en tu terminal WSL:
> ```bash
> sudo apt-get update && sudo apt-get install -y curl gcc pkg-config libgl1-mesa-dev xorg-dev libxkbcommon-dev
> mkdir -p ~/.local && curl -fsSL https://go.dev/dl/go1.23.6.linux-amd64.tar.gz | tar -C ~/.local -xzf -
> echo 'export PATH="$HOME/.local/go/bin:$PATH"' >> ~/.bashrc
> ```

---

## Cómo compilar y ejecutar los tests en local

### 1. Servidor (`server/`)
```bash
# Linux / Windows PowerShell
cd server
uv sync --dev
uv run pytest -v
```
Arrancar el servidor manualmente en modo desarrollo:
```bash
cd server
uv run stood-dub-server --host 127.0.0.1 --port 8765 --profile cpu-fast --whisper-model small --idle-unload-seconds 300
```

> **Perfiles adaptativos por hardware (`install.sh` / `install.ps1` e instalador gráfico):** se detecta automáticamente la GPU NVIDIA vía `nvidia-smi` y se recomienda:
> - `cpu-fast` *(~0,8 GB, sin GPU o < 6 GB VRAM)*: instalación ligera 100 % CPU sin PyTorch ni CUDA.
> - `gpu-balanced` *(~4,5 GB, 6–8 GB VRAM)*: `faster-whisper-large-v3-turbo` + `Qwen3-4B` (GPU, sin `HF_TOKEN`) + `NeuTTS Mini 1` (CPU).
> - `gpu-quality` *(~7,5 GB, ≥ 12 GB VRAM)*: `faster-whisper-large-v3` + `Qwen2.5-7B-Instruct` (GPU, sin `HF_TOKEN`) + `NeuTTS Mini 1` (CPU).
>
> Puedes elegir o cambiar el perfil en sitio desde el instalador gráfico o con `--profile <auto|cpu-fast|gpu-balanced|gpu-quality>` / `-Profile`.

> **Modelo NeuTTS en desarrollo local:** los archivos `.gguf` de `neuphonic/neutts-mini-1` no están en Git por tamaño (~122 MB). El servidor los busca automáticamente en `$STOOD_DUB_NEUTTS_DIR`, `server/models/neutts/` o `android/app/src/main/assets/neutts/`. Si no existen en disco, hará fallback a Hugging Face (requiere aceptar la licencia en `https://huggingface.co/neuphonic/neutts-mini-1` y ejecutar `hf auth login` o definir `HF_TOKEN`).

### 2. Extensión Chromium (`extension/`)
```bash
# Linux / Windows PowerShell
cd extension
npm ci
npm run typecheck
npm run test
npm run build
npm run audit:manifest
npm run package        # Ejecuta todo lo anterior y genera release/stood-dub-extension-v<VER>.zip
```

### 3. Instalador gráfico (`installer/`)
**Linux:**
```bash
cd installer
CGO_ENABLED=1 go vet ./...
CGO_ENABLED=1 go test -v ./internal/...
CGO_ENABLED=1 go build -trimpath -o bin/stood-dub-installer-linux-amd64 ./cmd/stood-dub-installer
```
**Windows (PowerShell):**
```powershell
cd installer
$env:CGO_ENABLED = "1"
go vet ./...
go test -v ./internal/...
go build -trimpath -ldflags "-H=windowsgui -s -w" -o bin\stood-dub-installer-windows-amd64.exe .\cmd\stood-dub-installer
```

### 4. Android (`android/`)
```bash
cd android
./gradlew testDebugUnitTest        # Windows: .\gradlew.bat testDebugUnitTest
./gradlew assembleDebug            # Windows: .\gradlew.bat assembleDebug
```
Consulta [`android/README.md`](android/README.md) para compilar las librerías nativas de NeuTTS y la firma de release.

---

## Cómo probar el flujo completo (E2E) en local

1. **Empaqueta en local** (genera `dist-release/` con la extensión, los paquetes del servidor con NeuTTS incluido y los instaladores):
   - **Linux:** `./scripts/build-release.sh`
   - **Windows:** `powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1`
2. **Prueba el instalador gráfico contra tu build local** sin subir nada a GitHub:
   - **Linux:** `./dist-release/stood-dub-installer-v1.0.0-linux-amd64 --local-release-dir ./dist-release --debug`
   - **Windows:** `.\dist-release\stood-dub-installer-v1.0.0-windows-amd64.exe --local-release-dir .\dist-release --debug`
3. **Prueba en navegador (Chrome / Brave / Edge):**
   - Carga `extension/dist/` en `chrome://extensions` (o `brave://extensions` / `edge://extensions`) en **Modo desarrollador**.
   - Copia el **ID de la extensión** y registra el Native Messaging Host:
     - **Linux:** `./server/scripts/register-native-host.sh <EXTENSION_ID>`
     - **Windows:** `server\scripts\register-native-host.bat <EXTENSION_ID>`
   - Abre un vídeo en inglés (p. ej. YouTube), abre el popup de **Stood Dub**, elige `en → es`, pulsa **Activar doblaje** y comprueba:
     - Inicio/parada del servidor desde el popup sin consola visible.
     - Captura de referencia (~5 s) y reproducción doblada en español.
     - Sincronización de vídeo (`Auto` / `Directo` / `Offset`) y liberación de RAM (`POST http://127.0.0.1:8765/models/unload`).
4. **Limpieza tras pruebas:** ejecuta `scripts/uninstall.sh` (Linux) o `scripts\uninstall.bat` (Windows) y elimina la extensión *unpacked* del navegador.

---

## Empaquetado y publicación de Releases desde local

Las releases se construyen y publican desde local (sin CI en la nube) mediante dos scripts simétricos:

- **Desde Linux:**
  ```bash
  ./scripts/build-release.sh --cws-extension-id <ID_32_CHARS>
  ```
  - Compila el instalador Linux y, si `mingw-w64` está instalado, **cross-compila también el `.exe` de Windows**.
  - Conserva cualquier `.exe` previo en `dist-release/` si no se cross-compila.
- **Desde Windows (PowerShell):**
  ```powershell
  powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1 -CwsExtensionId <ID_32_CHARS>
  ```
  - Compila el instalador Windows y, si WSL tiene Go + dependencias Fyne, **compila también el binario de Linux vía WSL**.
  - Conserva cualquier binario Linux previo en `dist-release/` si WSL no está configurado.

Ambos scripts empaquetan automáticamente los 3 archivos `.gguf` de NeuTTS Mini 1 desde `STOOD_DUB_NEUTTS_DIR`, `server/models/neutts/` o `android/app/src/main/assets/neutts/` y generan un `dist-release/SHA256SUMS.txt` unificado.

Publicar en GitHub Releases con `gh`:
```bash
git tag v1.0.0
git push origin v1.0.0
gh release create v1.0.0 dist-release/* --title "Stood Dub v1.0.0" --generate-notes
```

---

## Cómo colaborar (Pull Requests)

¡Las contribuciones son bienvenidas! Para enviar un cambio:

1. Haz **fork** del repositorio y crea una rama descriptiva desde `main`:
   ```bash
   git checkout -b feat/mi-mejora
   ```
2. Mantén los principios del proyecto (ver [`specs/constitution.md`](specs/constitution.md)):
   - **100 % local y privado:** no añadir telemetría, analítica ni llamadas a APIs externas de inferencia.
   - **Permisos mínimos:** no ampliar permisos de la extensión ni requerir privilegios de administrador/`sudo` en los instaladores.
   - **Compatibilidad Windows + Linux:** evita asumir rutas POSIX o utilidades exclusivas de un único SO.
3. Ejecuta las validaciones de los módulos que hayas tocado antes de abrir la PR:
   - `server/`: `uv run pytest -v`
   - `extension/`: `npm run package` (incluye `typecheck`, `vitest`, `build` y auditoría MV3)
   - `installer/`: `go vet ./...` y `go test ./internal/...`
   - `android/`: `./gradlew testDebugUnitTest`
4. No subas modelos binarios (`.gguf`, `.bin`, `.onnx`), artefactos de `dist-release/` ni ficheros de entorno (`.venv/`, `node_modules/`, `keystore.properties`).
5. Abre una **Pull Request** contra `main` explicando el problema, la solución y cómo lo has probado (indicando tu SO).

---

## Documentación adicional

- **Constitución del proyecto:** [Español](specs/constitution.md) | [English](specs/constitution.en.md)
- **Stack tecnológico:** [Español](specs/tech-stack.md) | [English](specs/tech-stack.en.md)
- **Roadmap:** [Español](specs/roadmap.md) | [English](specs/roadmap.en.md)
- **Stood Keyboard (`android/`):** [Español](android/README.md) | [English](android/README.en.md)
- **Stood Dub — Servidor local (`server/`):** [`server/README.md`](server/README.md)
- **Stood Dub — Extensión Chromium (`extension/`):** [`extension/README.md`](extension/README.md)
- **Stood Dub — Instalador gráfico (`installer/`):** [`installer/README.md`](installer/README.md)
- **Política de privacidad (Stood Dub):** [`docs/privacy-stood-dub.md`](docs/privacy-stood-dub.md)

> Las especificaciones técnicas de cada fase en `specs/YYYY-MM-DD-*/` se mantienen en español como documentación interna de desarrollo.
