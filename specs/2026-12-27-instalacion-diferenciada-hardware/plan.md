# Plan de Implementación — Fase 25: Instalación diferenciada por hardware en el instalador gráfico y scripts (`installer/` y `server/scripts/`)

## Orden de ejecución y tareas

### 1. Crear paquete de detección nativa de hardware y catálogo de perfiles en Go (`installer/internal/hardware/`)
- Crear `installer/internal/hardware/hardware.go`:
  - Definir constantes de perfiles (`ProfileCPUFast = "cpu-fast"`, `ProfileGPUBalanced = "gpu-balanced"`, `ProfileGPUQuality = "gpu-quality"`), umbrales de VRAM (`6144 MiB` y `12288 MiB`, idénticos a `server/src/stood_dub/hardware.py`) y metadatos (`ProfileInfo`: `ID`, `DiskSpaceGB`, `MinVRAMMB`, `RequiresGPU`, `AnonymousModels`).
  - Definir estructuras `GPUInfo` (`Name`, `VRAMMB`, `Vendor`), `Report` (`CPUCores`, `RAMMB`, `GPUs`, `PrimaryGPU`, `RecommendedProfile`) y helpers (`ClassifyProfile`, `ParseNvidiaSMIOutput`, `NormalizeProfile`, `SummaryText`).
  - Implementar detección de GPU NVIDIA vía `nvidia-smi --query-gpu=name,memory.total --format=csv,noheader,nounits` con timeout corto (`3s`) y función de ejecución inyectable para tests.
- Crear `installer/internal/hardware/hardware_linux.go` y `installer/internal/hardware/hardware_windows.go`:
  - Linux: leer `MemTotal` desde `/proc/meminfo` (sin dependencias externas).
  - Windows: obtener RAM física total vía `syscall` (`kernel32.dll` `GlobalMemoryStatusEx`) sin dependencias externas.
- Crear `installer/internal/hardware/hardware_test.go`:
  - Cubrir parsing de `nvidia-smi` (una GPU, varias GPUs eligiendo la de mayor VRAM, valores decimales/vacíos, error o binario ausente), parsing de `/proc/meminfo`, clasificación en los 3 tramos (`< 6144`, `6144..12287`, `>= 12288`) y normalización de perfiles.

### 2. Extender estado persistido, orquestador de comandos y localización en `installer/`
- En `installer/internal/installer/state.go`:
  - Añadir `Profile string \`json:"profile,omitempty"\`` a `VersionMetadata` y helper `EffectiveProfile()` que devuelva `"cpu-fast"` si el campo viene vacío (retrocompatibilidad con instalaciones previas).
- En `installer/internal/runner/runner.go`:
  - Añadir `Profile string` y `LowVRAM string` a `InstallOptions`.
  - Actualizar `BuildInstallCommandForOS` para emitir `--profile <id>` (Linux) / `-Profile <id>` (Windows) normalizado (`cpu-fast` por defecto si está vacío), y solo incluir `--whisper-model` / `-WhisperModel` cuando el perfil sea `cpu-fast` (o mantenerlo compatible si se pasa).
- En `installer/internal/i18n/i18n.go`:
  - Añadir cadenas ES y EN para: etiqueta de hardware detectado (con/sin GPU NVIDIA), nombres y descripciones de los 3 perfiles, etiqueta de perfil recomendado, espacio estimado en disco, nota de descarga sin token en GPU, aviso no bloqueante si se elige GPU sin VRAM suficiente y etiqueta del botón para cambiar de perfil en sitio ("Cambiar perfil" / "Switch profile").
- Ampliar tests en `installer/internal/installer/installer_test.go`, `installer/internal/runner/runner_test.go` e `installer/internal/i18n/i18n_test.go`.

### 3. Actualizar la interfaz gráfica Fyne para selección guiada por hardware y cambio de perfil (`installer/internal/ui/app.go`)
- Ejecutar `hardware.Detect(ctx)` al refrescar estado y guardar el `hardware.Report` en el controlador.
- Añadir en la tarjeta del servidor:
  - Línea compacta de hardware detectado (ej. `Hardware: 16 CPU · 32 GB RAM · RTX 4090 (24 GB VRAM) — Recomendado: GPU Alta Calidad`) con estilo discreto y sin introducir scroll vertical innecesario.
  - Selector de perfil con las 3 opciones (`CPU Rápido (~0.8 GB)`, `GPU Equilibrado (~5.5 GB)`, `GPU Alta Calidad (~10.5 GB)`), preseleccionando el perfil instalado si existe `version.json` o el perfil recomendado en instalaciones nuevas.
  - Indicación dinámica de espacio estimado en disco y aviso suave si el usuario selecciona un perfil GPU en un equipo sin GPU compatible o con VRAM inferior al mínimo.
  - Visibilidad condicional de la fila de modelo Whisper (`small`/`base`/`tiny`): visible únicamente cuando el perfil seleccionado es `cpu-fast`.
- Soportar cambio de perfil en sitio:
  - Si `serverState == StateInstalled` y el perfil seleccionado difiere de `meta.EffectiveProfile()`, mostrar botón principal activo ("Cambiar perfil" / "Switch profile") que ejecute el script de instalación con el nuevo perfil, actualice `version.json` y preserve `.venv`/modelos previos compatibles.
  - Pasar `Profile` en `runner.InstallOptions` y guardarlo en `VersionMetadata` al completar la instalación/actualización.

### 4. Actualizar `server/scripts/install.sh` y `server/scripts/start.sh` (Linux)
- En `server/scripts/install.sh`:
  - Añadir flags `--profile <auto|cpu-fast|gpu-balanced|gpu-quality>` (defecto `auto`) y `--low-vram <auto|on|off>` (defecto `auto`), validando valores permitidos y actualizando `usage()`.
  - Implementar función ligera `detect_hardware_profile` en bash usando `nvidia-smi` (con umbrales `6144` y `12288 MiB`) para mostrar hardware detectado, perfil recomendado y espacio estimado en disco; en modo interactivo sin `--profile` explícito y sin `--yes`, permitir elegir perfil.
  - Implementar instalación condicional de dependencias:
    - `cpu-fast`: `uv sync --frozen || uv sync` (100 % CPU ligero sin PyTorch ni CUDA).
    - `gpu-balanced` / `gpu-quality`: `uv sync --extra gpu` usando `--extra-index-url https://download.pytorch.org/whl/cu124` y `--extra-index-url https://abetlen.github.io/llama-cpp-python/whl/cu124` (permitiendo sobrescribir vía variables de entorno `STOOD_DUB_TORCH_INDEX_URL` / `STOOD_DUB_LLAMA_CPP_INDEX_URL`), seguido de `uv pip install qwen-tts transformers==4.57.3`, y comprobación final de imports GPU (`torch.cuda.is_available()`, `llama_cpp`, `qwen_tts`).
  - Descarga de modelos según perfil:
    - En perfiles GPU: ejecutar `env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN uv run stood-dub-models --profile "${PROFILE}"` (100 % anónimo).
    - En `cpu-fast`: mantener `uv run stood-dub-models --whisper-model ... --lang-pair ...`.
  - Persistir `STOOD_DUB_PROFILE`, `STOOD_DUB_LOW_VRAM`, `--profile` y `--low-vram` en la unidad `systemd --user` (`stood-dub.service`) y en el fallback `start.sh`; usar `systemctl --user restart` si el servicio ya estaba activo para aplicar cambios de perfil en sitio.
- En `server/scripts/start.sh`:
  - Añadir soporte de `--profile` y `--low-vram` (con fallback a `STOOD_DUB_PROFILE` y `STOOD_DUB_LOW_VRAM`) pasándolos a `stood-dub-server`.

### 5. Actualizar `server/scripts/install.ps1` y `server/scripts/start.ps1` (Windows)
- En `server/scripts/install.ps1`:
  - Añadir parámetros `-Profile` (`auto`, `cpu-fast`, `gpu-balanced`, `gpu-quality`; defecto `auto`) y `-LowVram` (`auto`, `on`, `off`; defecto `auto`).
  - Implementar `Detect-HardwareProfile` vía `nvidia-smi` con los mismos umbrales (`6144` / `12288 MiB`), mostrando hardware detectado, perfil y espacio estimado en disco (y selección interactiva cuando no se pasa `-Yes` ni `-Profile` explícito).
  - Implementar instalación condicional de dependencias:
    - `cpu-fast`: `uv sync --frozen` (fallback `uv sync`), sin PyTorch ni CUDA.
    - `gpu-balanced` / `gpu-quality`: `uv sync --extra gpu` con índices de ruedas precompiladas CUDA 12.4 (`PyTorch` cu124 + `llama-cpp-python` cu124, sobrescribibles por variables de entorno) + `uv pip install qwen-tts transformers==4.57.3` + verificación de imports GPU.
  - Descarga de modelos GPU sin tokens limpiando temporalmente `HF_TOKEN` y `HUGGING_FACE_HUB_TOKEN` en el proceso hijo al invocar `uv run stood-dub-models --profile $ResolvedProfile`.
  - Actualizar `Write-HiddenLauncher` para pasar `--profile $ResolvedProfile --low-vram $LowVram` a `stood-dub-server.exe` y actualizar la descripción del servicio/tarea.
- En `server/scripts/start.ps1`:
  - Añadir soporte de `-Profile` y `-LowVram` (con fallback a `$env:STOOD_DUB_PROFILE` / `$env:STOOD_DUB_LOW_VRAM`) y pasarlo al arranque del servidor.

### 6. Actualizar documentación y verificación automatizada + manual en Linux
- Actualizar `installer/README.md`, `server/README.md`, `README.md` y `README.en.md` documentando:
  - Detección automática de hardware y perfiles (`cpu-fast`, `gpu-balanced`, `gpu-quality`) con sus requisitos y espacio estimado en disco.
  - Uso de `--profile` / `-Profile` y `--low-vram` / `-LowVram` en `install.sh` / `install.ps1`.
  - Cambio de perfil en sitio desde el instalador gráfico y descarga anónima sin `HF_TOKEN` en perfiles GPU.
- Ejecutar todas las validaciones automatizadas:
  - `cd installer && go vet ./... && go test -v -race ./...`
  - Compilación nativa Linux del binario `installer/bin/stood-dub-installer` y comprobación cruzada `GOOS=windows GOARCH=amd64 go test -c` / `go build` en paquetes headless.
  - `bash -n server/scripts/install.sh server/scripts/start.sh`
  - `cd server && uv run pytest -v` (verificando 0 regresiones en el servidor).
- Realizar validación manual en Linux (RTX 4090) del instalador gráfico (`--local-release-dir` / binario compilado) y de `install.sh` (detección GPU → recomendación `gpu-quality`, opción `cpu-fast` ligera, cambio de perfil en sitio y descarga anónima sin `HF_TOKEN`).
- Registrar todas las evidencias en `validation.md` y dejar el checklist de Windows preparado para el cierre final.
