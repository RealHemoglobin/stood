# Requisitos — Fase 25: Instalación diferenciada por hardware en el instalador gráfico y scripts (`installer/` y `server/scripts/`)

## Contexto
Esta especificación corresponde a la **Fase 25** (bloque *Exploración y evolución — Perfiles de Alta Calidad en GPU (Servidor Adaptativo)*) definida en `specs/roadmap.md`.

Con la detección de hardware y arquitectura multi-perfil completadas en la Fase 23 (`hardware.py`, `profiles.py`, `stood-dub-hardware`) y los backends de Alta Calidad en GPU operativos en la Fase 24 (`gpu-balanced`, `gpu-quality`, `stood-dub-models --profile`, gestión de VRAM), falta adaptar la capa de instalación para que cualquier usuario pueda elegir entre la instalación ligera en **CPU** (`cpu-fast`) o los perfiles de **Alta Calidad en GPU** (`gpu-balanced` / `gpu-quality`) guiado automáticamente por el hardware de su equipo, sin tocar la extensión Chromium.

El objetivo es que los equipos sin GPU dedicada conserven una instalación pequeña y rápida (sin PyTorch ni CUDA), mientras que los equipos con GPU NVIDIA compatible reciban recomendación automática del perfil óptimo, instalación condicionada de runtimes CUDA precompilados y descarga 100 % anónima de modelos, soportando además el cambio de perfil o actualización en sitio sin romper configuraciones previas.

## Alcance
- **Detección nativa de hardware en el instalador gráfico (`installer/internal/hardware/`):**
  - Crear un paquete ligero en Go sin nuevas dependencias externas en `go.mod` que detecte:
    - Núcleos de CPU (`runtime.NumCPU()`).
    - RAM total del sistema (en Linux vía `/proc/meminfo`; en Windows vía llamada estándar o comando del SO / `GlobalMemoryStatusEx`).
    - GPU NVIDIA y VRAM total en MiB vía `nvidia-smi --query-gpu=name,memory.total --format=csv,noheader,nounits` (multiplataforma Linux/Windows), seleccionando la GPU NVIDIA de mayor VRAM cuando existan varias.
  - Clasificar el perfil recomendado con exactamente los mismos umbrales que `server/src/stood_dub/hardware.py`:
    - Sin GPU NVIDIA o `< 6144 MiB` (`< 6 GB`) → `cpu-fast`
    - `6144 MiB – 12287 MiB` (`6–11.9 GB`) → `gpu-balanced`
    - `≥ 12288 MiB` (`≥ 12 GB`) → `gpu-quality`
  - Exponer metadatos estáticos por perfil (`id`, etiqueta localizada ES/EN, requisitos mínimos, espacio estimado en disco: `~0.8 GB` para `cpu-fast`, `~5.5 GB` para `gpu-balanced`, `~10.5 GB` para `gpu-quality`, y latencia orientativa).
  - Diseñar el detector con sondas inyectables para pruebas unitarias deterministas (sin GPU, GPU 6/8 GB, GPU 12/24 GB, multi-GPU, salida malformada o ausencia de `nvidia-smi`).
- **Experiencia de selección de perfil en el instalador gráfico Go + Fyne (`installer/internal/ui/`, `i18n/`, `installer/`, `runner/`):**
  - Mostrar en la tarjeta del servidor una línea compacta con el hardware detectado (CPU, RAM, GPU/VRAM si aplica) y el perfil recomendado.
  - Incorporar un selector de 3 perfiles:
    - `CPU Rápido` (`cpu-fast`, ~0.8 GB)
    - `GPU Equilibrado (6–8 GB VRAM)` (`gpu-balanced`, ~5.5 GB)
    - `GPU Alta Calidad (12+ GB VRAM)` (`gpu-quality`, ~10.5 GB)
  - Preseleccionar el perfil guardado en `version.json` si el servidor ya está instalado; si es instalación nueva, preseleccionar el perfil recomendado por el hardware detectado, permitiendo siempre el cambio manual por el usuario (mostrando una advertencia informativa no bloqueante si elige un perfil GPU sin GPU compatible suficiente).
  - Mostrar el selector de tamaño de modelo Whisper (`small` / `base` / `tiny`) **solo cuando el perfil seleccionado es `cpu-fast`**, ocultándolo en `gpu-balanced` y `gpu-quality` (que usan modelos Whisper GPU fijos).
  - Mostrar de forma clara el espacio estimado en disco requerido por el perfil seleccionado y, en perfiles GPU, indicar que los modelos se descargan sin token de Hugging Face.
  - Soportar **cambio de perfil en sitio**: si el servidor ya está instalado y el usuario selecciona un perfil diferente al guardado en `version.json`, habilitar la acción para reconfigurar/cambiar el perfil (reinstalando dependencias/modelos según el perfil nuevo y preservando el resto de configuración y modelos ya cacheados).
  - Persistir el campo `profile` (`cpu-fast` | `gpu-balanced` | `gpu-quality`) en `version.json` (`VersionMetadata`) de forma 100 % retrocompatible (si un `version.json` previo no tiene `profile`, se asume `cpu-fast`).
  - Actualizar `runner.InstallOptions` y `BuildInstallCommandForOS` para pasar `--profile <id>` en Linux (`install.sh`) y `-Profile <id>` en Windows (`install.ps1`).
  - Actualizar las cadenas localizadas ES/EN en `installer/internal/i18n/i18n.go`.
- **Scripts de instalación diferenciada y arranque (`server/scripts/`):**
  - **`install.sh` (Linux) e `install.ps1` (Windows):**
    - Añadir parámetro `--profile <auto|cpu-fast|gpu-balanced|gpu-quality>` (Linux) y `-Profile <auto|cpu-fast|gpu-balanced|gpu-quality>` (Windows), con `auto` por defecto.
    - Añadir parámetro opcional `--low-vram <auto|on|off>` / `-LowVram <auto|on|off>` (por defecto `auto`).
    - Detectar automáticamente hardware (vía `nvidia-smi` antes de instalar, o delegando en `stood-dub-hardware --json` si ya existe `.venv`) para resolver `--profile auto` y mostrar al usuario el hardware detectado, perfil elegido y espacio estimado en disco (en modo interactivo permitir confirmar o cambiar entre `cpu-fast` / `gpu-balanced` / `gpu-quality`; en modo `--yes` / `-Yes` aplicar el perfil elegido o detectado sin preguntar).
    - **Instalación condicional de dependencias en `.venv`:**
      - Si el perfil es `cpu-fast`: ejecutar únicamente `uv sync --frozen` (fallback `uv sync`) manteniendo el entorno 100 % CPU ligero sin PyTorch ni CUDA.
      - Si el perfil es `gpu-balanced` o `gpu-quality`: instalar el extra `gpu` usando ruedas precompiladas CUDA 12.x (`uv sync --extra gpu` con índice oficial de PyTorch CUDA 12.4 y ruedas precompiladas de `llama-cpp-python` CUDA 12.4 para evitar compilación C++ desde código fuente), seguido de `uv pip install qwen-tts transformers==4.57.3`, y verificar los imports críticos GPU (`torch` CUDA, `llama_cpp`, `qwen_tts`) al terminar.
    - **Descarga de modelos sin tokens en perfiles GPU:**
      - Si `SKIP_MODELS` no está activo y el perfil es `gpu-balanced` o `gpu-quality`, invocar `stood-dub-models --profile <perfil>` con `HF_TOKEN` / `HUGGING_FACE_HUB_TOKEN` limpiados/desactivados para garantizar descarga 100 % anónima.
      - Si el perfil es `cpu-fast`, mantener el comportamiento actual de `stood-dub-models --whisper-model ... --lang-pair ...`.
    - **Persistencia del perfil en el servicio:**
      - En Linux (`systemd --user` en `stood-dub.service`): incluir `Environment="STOOD_DUB_PROFILE=<perfil>"`, `Environment="STOOD_DUB_LOW_VRAM=<low_vram>"` y `--profile <perfil> --low-vram <low_vram>` en `ExecStart` (reiniciando el servicio al actualizar o cambiar de perfil).
      - En Windows (`launch-hidden.vbs` / tarea programada): incluir `--profile <perfil> --low-vram <low_vram>` en la línea de arranque del servidor.
    - Actualizar `start.sh` y `start.ps1` para aceptar `--profile` / `-Profile` y `--low-vram` / `-LowVram` (respetando `STOOD_DUB_PROFILE` y `STOOD_DUB_LOW_VRAM` como fallback) cuando se arranque fuera del servicio.
- **Documentación:**
  - Actualizar `installer/README.md`, `server/README.md`, `README.md` y `README.en.md` explicando la detección automática de hardware, los 3 perfiles, espacio en disco, cambio de perfil y uso de `--profile` / `-Profile` en los scripts.

## Fuera de alcance
- Cambios en la extensión Chromium (`extension/`) o sincronización de vídeo VOD de 10–20 s (corresponde a la **Fase 26**).
- Cambios en Android (`android/`).
- Soporte de aceleración AMD ROCm o Vulkan en los instaladores (solo NVIDIA CUDA; Vulkan/ROCm siguen como hoja de ruta futura).
- Creación de un segundo entorno virtual separado (`.venv-gpu/`); se mantiene un único `.venv` gestionado por `install.sh` / `install.ps1` según el perfil elegido.
- Validación física en una máquina Windows real antes de cerrar la fase (se deja documentada en el checklist de validación para el cierre final, manteniendo tests Go cross-OS y revisión sintáctica de `install.ps1`).

## Decisiones
1. **Detección de hardware en `installer/`:** Sonda nativa ligera en Go (`installer/internal/hardware/`) usando `nvidia-smi` y APIs/archivos estándar del SO para CPU/RAM, sin nuevas dependencias en `go.mod`, aplicando los mismos umbrales que `stood-dub-hardware` (`< 6 GB` → `cpu-fast`, `6–11.9 GB` → `gpu-balanced`, `≥ 12 GB` → `gpu-quality`).
2. **UI de selección de perfil en Go + Fyne:** Línea compacta con el hardware detectado y perfil recomendado + selector de los 3 perfiles (`CPU Rápido` / `GPU Equilibrado` / `GPU Alta Calidad`) con indicación de espacio estimado en disco; selector de Whisper visible solo en `cpu-fast`; soporte de cambio de perfil en sitio guardando `profile` en `version.json` y en la definición del servicio (`systemd` / tarea Windows).
3. **Instalación condicional en `install.sh` e `install.ps1`:** En `cpu-fast`, `uv sync` ligero sin PyTorch; en `gpu-balanced` / `gpu-quality`, `uv sync --extra gpu` con índices de ruedas precompiladas CUDA 12.x (`PyTorch` cu124 + `llama-cpp-python` cu124) seguido de `uv pip install qwen-tts transformers==4.57.3` y verificación de imports GPU al finalizar.
4. **Nivel de validación:** Suite automatizada completa (`go test -v -race ./...`, `go vet ./...`, compilación Linux + comprobación `GOOS=windows` en `installer/`, `bash -n` en `server/scripts/*.sh` y `uv run pytest -v` en `server/`) más prueba manual en Linux (RTX 4090) del instalador gráfico y `install.sh`, dejando la ejecución en Windows real como checklist para el cierre final.

## Restricciones
- **Gobernanza de stack (`specs/tech-stack.md`):** No introducir nuevas dependencias externas en `installer/go.mod` ni librerías Python no aprobadas en `specs/tech-stack.md`.
- **Entorno CPU ligero preservado:** En equipos sin GPU o cuando se selecciona `cpu-fast`, `install.sh` / `install.ps1` no deben descargar PyTorch, CUDA, `llama-cpp-python` ni `qwen-tts`.
- **Descarga 100 % anónima en perfiles GPU:** La predescarga de modelos de `gpu-balanced` y `gpu-quality` desde scripts o instalador debe ejecutarse sin depender de `HF_TOKEN` ni `HUGGING_FACE_HUB_TOKEN`.
- **Retrocompatibilidad:** Los scripts deben seguir aceptando todas sus opciones actuales (`--whisper-model`, `--lang-pair`, `--port`, `--no-service`, `--skip-models`, `--extension-id`, `--yes`) y un `version.json` antiguo sin `profile` debe leerse sin error como `cpu-fast`.
- **Sin cambios en la extensión:** La carpeta `extension/` no se modifica en esta fase.

## Entregables
- `installer/internal/hardware/`: paquete Go de detección nativa de CPU, RAM y GPU NVIDIA/VRAM (`hardware.go`, `hardware_linux.go`, `hardware_windows.go`, `hardware_test.go`) con perfiles, umbrales y estimación de espacio en disco.
- Actualización de `installer/internal/installer/state.go` (campo `Profile` en `VersionMetadata` y retrocompatibilidad), `installer/internal/runner/runner.go` (`Profile` en `InstallOptions` y flags `--profile`/`-Profile`), `installer/internal/i18n/i18n.go` y `installer/internal/ui/app.go` (resumen de hardware, selector de perfil + espacio en disco, visibilidad condicional de Whisper y cambio de perfil en sitio).
- Tests unitarios en `installer/` (`hardware_test.go`, ampliación de `installer_test.go`, `runner_test.go`, `i18n_test.go`).
- Actualización de `server/scripts/install.sh`, `server/scripts/install.ps1`, `server/scripts/start.sh` y `server/scripts/start.ps1` para detección de hardware, `--profile` / `-Profile`, instalación condicional CPU vs. GPU (ruedas CUDA 12.x + `qwen-tts`), descarga anónima y persistencia del perfil en el servicio.
- Actualización de documentación: `installer/README.md`, `server/README.md`, `README.md` y `README.en.md`.

## Supuestos abiertos
- La compatibilidad exacta de ruedas precompiladas de `llama-cpp-python` CUDA 12.4 en Windows (`win_amd64`) se configurará mediante el índice oficial de ruedas `abetlen.github.io/llama-cpp-python/whl/cu124` (junto con `download.pytorch.org/whl/cu124`), y su verificación práctica en una máquina Windows real queda recogida en el checklist de validación final.
