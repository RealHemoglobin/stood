# Validación — Fase 25: Instalación diferenciada por hardware en el instalador gráfico y scripts (`installer/` y `server/scripts/`)

## Criterios de finalización
- `installer/internal/hardware` detecta CPU, RAM y GPU NVIDIA/VRAM de forma nativa en Go (sin nuevas dependencias en `go.mod`) y clasifica `cpu-fast`, `gpu-balanced` y `gpu-quality` con los mismos umbrales que `stood-dub-hardware` (`< 6 GB`, `6–11.9 GB`, `≥ 12 GB`).
- El instalador gráfico Go + Fyne muestra el hardware detectado, sugiere el perfil óptimo, permite elegir manualmente entre los 3 perfiles mostrando el espacio estimado en disco, oculta el selector de Whisper en perfiles GPU, persiste `profile` en `version.json` (retrocompatible) y permite cambiar de perfil en sitio.
- `server/scripts/install.sh` e `install.ps1` soportan `--profile` / `-Profile` (`auto`, `cpu-fast`, `gpu-balanced`, `gpu-quality`) y `--low-vram` / `-LowVram`:
  - En `cpu-fast` mantienen una instalación ligera (`uv sync` sin PyTorch ni CUDA).
  - En `gpu-balanced` / `gpu-quality` instalan el extra `gpu` con ruedas precompiladas CUDA 12.x (`PyTorch` + `llama-cpp-python`), instalan `qwen-tts` + `transformers==4.57.3`, verifican imports GPU y descargan los modelos GPU de forma 100 % anónima sin `HF_TOKEN`.
  - Persisten el perfil elegido en la configuración del servicio (`systemd --user` en Linux y `launch-hidden.vbs` en Windows).
- `extension/` permanece sin cambios.
- Todas las pruebas automatizadas pasan en verde y la prueba manual en Linux (RTX 4090) queda verificada; el checklist de Windows queda documentado para el cierre final.

## Validaciones automatizadas requeridas

1. **Tests unitarios y análisis estático del instalador Go (`installer/`):**
   ```bash
   cd installer && go vet ./... && go test -v -race ./...
   ```
   - Resultado esperado: `0` avisos en `go vet` y 100 % de tests en verde (incluyendo `internal/hardware`, `internal/installer`, `internal/runner`, `internal/i18n`, `internal/browsers`, `internal/config`, `internal/releases`).

2. **Compilación nativa Linux y comprobación cruzada Windows de paquetes headless (`installer/`):**
   ```bash
   cd installer && go build -o bin/stood-dub-installer ./cmd/stood-dub-installer
   cd installer && GOOS=windows GOARCH=amd64 go build ./internal/hardware ./internal/installer ./internal/runner ./internal/i18n ./internal/browsers ./internal/config ./internal/releases
   ```
   - Resultado esperado: ambos comandos terminan con código `0` y generan el binario Linux sin errores.

3. **Comprobación sintáctica de scripts Linux (`server/scripts/`):**
   ```bash
   bash -n server/scripts/install.sh server/scripts/start.sh server/scripts/stop.sh server/scripts/uninstall.sh server/scripts/register-native-host.sh
   ```
   - Resultado esperado: código `0` sin errores de sintaxis.

4. **Suite de tests del servidor (`server/`, sin regresiones):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de los tests en verde (88+ tests).

5. **Verificación de alcance (`git diff`):**
   ```bash
   git status --short
   ```
   - Resultado esperado: ningún cambio en `extension/` ni `android/`, y `installer/go.mod` sin nuevas dependencias externas.

## Validaciones manuales requeridas

### Linux (RTX 4090 — requerido en esta fase)
- [x] **Detección y UI en instalador gráfico:** validado por el usuario en Linux (incluyendo selector de tema claro/oscuro y contraste de logs en tema claro).
- [x] **Instalación/cambio de perfil con `install.sh`:** validado por el usuario en Linux.
- [x] **Verificación con el servidor arrancado:** validado por el usuario en Linux.

### Windows
- [x] Validado por el usuario en Windows.

## Checklist de preparación para merge
- [x] `installer/internal/hardware/` implementado y cubierto con tests unitarios (`go test -v -race ./...`).
- [x] `installer/internal/ui/app.go`, `state.go`, `runner.go` e `i18n.go` actualizados con detección de hardware, selector de 3 perfiles, espacio estimado, ocultación de Whisper en GPU y cambio de perfil en sitio.
- [x] `server/scripts/install.sh`, `install.ps1`, `start.sh` y `start.ps1` actualizados con detección de hardware, `--profile`/`-Profile`, instalación condicional CPU vs. GPU y descarga anónima (STT/traducción GPU).
- [x] `installer/README.md`, `server/README.md`, `README.md` y `README.en.md` actualizados.
- [x] `go vet ./...`, `go test -v -race ./...`, build Linux, comprobación `GOOS=windows`, `bash -n` y `uv run pytest -v` en verde.
- [x] Validación manual en Linux y Windows completada por el usuario.

## Evidencias de implementación
- **Tests y builds Go (`installer/`):** `go vet ./...` sin avisos; `go test -v -race ./...` en verde para `browsers`, `config`, `hardware`, `i18n`, `installer`, `releases` y `runner`; compilación nativa Linux (`installer/bin/stood-dub-installer`) y cross-build `GOOS=windows GOARCH=amd64` de todos los paquetes headless exitosos.
- **Scripts Linux (`server/scripts/`):** `bash -n` sin errores en `install.sh`, `start.sh`, `stop.sh`, `uninstall.sh` y `register-native-host.sh`; `./server/scripts/install.sh --help` muestra `--profile` y `--low-vram`.
- **Tests servidor (`server/`):** `uv run pytest -v` → `87 passed in 3.95s` (tras unificar el TTS en `neuphonic/neutts-mini-1` para los 3 perfiles y eliminar `gpu_tts.py`/`qwen-tts`).
- **Alcance:** 0 cambios en `extension/`, `android/` e `installer/go.mod`.
- **Hardware detectado en máquina de desarrollo:** `NVIDIA GeForce RTX 4090, 24564` MiB (`nvidia-smi --query-gpu=name,memory.total --format=csv,noheader,nounits`).
- **Validación manual y cierre:** confirmada por el usuario en Linux y Windows. Ajustes post-validación aplicados: botón de tema claro/oscuro persistente (`☀`/`☾`), contraste de logs en tema claro, TTS `neuphonic/neutts-mini-1` (CPU) en `gpu-balanced`/`gpu-quality` y limpieza de `gpu_tts.py`/`qwen-tts`.
