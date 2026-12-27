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
- [ ] **Detección y UI en instalador gráfico:** lanzar `installer/bin/stood-dub-installer` (con `--local-release-dir` o modo normal) y comprobar que muestra CPU, RAM y `NVIDIA GeForce RTX 4090` (`~24 GB VRAM`), recomienda `GPU Alta Calidad (~10.5 GB)`, muestra espacio estimado por perfil y oculta el selector de Whisper al elegir perfiles GPU.
- [ ] **Instalación/cambio de perfil con `install.sh`:** verificar en un directorio temporal o instalación real:
  - `./server/scripts/install.sh --profile cpu-fast --no-service --skip-models --yes` instala entorno ligero sin PyTorch.
  - `./server/scripts/install.sh --profile gpu-quality --no-service --yes` (con `env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN`) instala dependencias GPU con ruedas precompiladas CUDA 12.x + `qwen-tts`, verifica imports GPU y comprueba/descarga modelos sin solicitar token.
  - Cambio de perfil en sitio desde el instalador gráfico actualizando `version.json` y la unidad `systemd --user` (`STOOD_DUB_PROFILE`).
- [ ] **Verificación con el servidor arrancado:** `curl -fsS http://127.0.0.1:8765/health` refleja el `profile` configurado por el instalador.

### Windows (checklist diferido al cierre final)
- [ ] Ejecutar `stood-dub-installer-windows-amd64.exe` en un equipo Windows sin GPU dedicada → recomienda `CPU Rápido (~0.8 GB)` e instala `.venv` ligero sin PyTorch.
- [ ] Ejecutar `stood-dub-installer-windows-amd64.exe` (o `server\scripts\install.ps1 -Profile auto`) en Windows con GPU NVIDIA → detecta VRAM vía `nvidia-smi`, recomienda `gpu-balanced` o `gpu-quality`, instala ruedas CUDA 12.4 (`PyTorch` + `llama-cpp-python`) + `qwen-tts` y descarga modelos sin `HF_TOKEN`.
- [ ] Verificar que `launch-hidden.vbs` arranca `stood-dub-server.exe` con `--profile <perfil> --low-vram auto` y que el cambio de perfil en sitio actualiza `version.json` y la tarea programada.

## Checklist de preparación para merge
- [ ] `installer/internal/hardware/` implementado y cubierto con tests unitarios (`go test -v -race ./...`).
- [ ] `installer/internal/ui/app.go`, `state.go`, `runner.go` e `i18n.go` actualizados con detección de hardware, selector de 3 perfiles, espacio estimado, ocultación de Whisper en GPU y cambio de perfil en sitio.
- [ ] `server/scripts/install.sh`, `install.ps1`, `start.sh` y `start.ps1` actualizados con detección de hardware, `--profile`/`-Profile`, instalación condicional CPU vs. GPU y descarga anónima.
- [ ] `installer/README.md`, `server/README.md`, `README.md` y `README.en.md` actualizados.
- [ ] `go vet ./...`, `go test -v -race ./...`, build Linux, comprobación `GOOS=windows`, `bash -n` y `uv run pytest -v` en verde.
- [ ] Validación manual en Linux (RTX 4090) completada y evidencias registradas abajo.

## Evidencias de implementación
*(Completar durante la implementación de la Fase 25.)*
