# Plan de Implementación — Fase 23: Detección automática de hardware y arquitectura multi-perfil del servidor (`server/`)

## Orden de ejecución y tareas

### 1. Implementar módulo de detección de hardware (`server/src/stood_dub/hardware.py`)
- Definir dataclasses inmutables y serializables (`CPUInfo`, `MemoryInfo`, `GPUInfo`, `HardwareReport`) con método `to_dict()`.
- Implementar detección de CPU (`os.cpu_count()`, `platform.machine()`, nombre de modelo desde `/proc/cpuinfo` en Linux o `platform.processor()` / registro en Windows).
- Implementar detección de RAM total y disponible usando solo stdlib (`/proc/meminfo` en Linux, `ctypes` `GlobalMemoryStatusEx` en Windows, fallback `os.sysconf` cuando aplique).
- Implementar detección de GPU NVIDIA mediante `nvidia-smi --query-gpu=name,memory.total,memory.free,driver_version --format=csv,noheader,nounits` con timeout corto (`3 s`) y parseo tolerante de múltiples GPUs (seleccionando la de mayor VRAM para la recomendación).
- Implementar detección informativa *best-effort* de GPUs no-NVIDIA (`lspci` en Linux, PowerShell `Get-CimInstance Win32_VideoController` en Windows) marcando `vendor`, `cuda_supported=False` y `vram_mb` si está disponible, sin fallar si la herramienta no existe.
- Implementar `recommend_profile(report: HardwareReport) -> tuple[str, str]` aplicando los umbrales de la Fase 22:
  - Sin GPU NVIDIA CUDA o `< 6144 MiB` (`< 6 GB`) → `cpu-fast`.
  - NVIDIA CUDA con `6144–12287 MiB` (`6–11.9 GB`) → `gpu-balanced`.
  - NVIDIA CUDA con `≥ 12288 MiB` (`≥ 12 GB`) → `gpu-quality`.
- Exponer `detect_hardware(*, force_refresh: bool = False)` con caché segura para no lanzar subprocesos repetidos en cada `GET /health`.

### 2. Crear CLI de diagnóstico de hardware (`server/src/stood_dub/hardware_cli.py`)
- Implementar `stood-dub-hardware` con flags `--json` (salida JSON estable y formateada con hardware detectado, perfil recomendado y catálogo de perfiles) y `--pretty` / salida legible en consola por defecto.
- Registrar el script `stood-dub-hardware = "stood_dub.hardware_cli:main"` en `server/pyproject.toml` (sin añadir dependencias externas).

### 3. Definir interfaces de backends y adaptar los motores CPU (`backends.py`, `stt.py`, `translator.py`, `tts.py`)
- Crear `server/src/stood_dub/backends.py` con protocolos tipados (`@runtime_checkable` `Protocol`):
  - `STTBackend`: `device`, `is_loaded`, `transcribe(audio_16k, *, language=None, beam_size=1) -> TranscriptionResult`, `transcribe_reference(ref_audio_16k, *, language=None) -> TranscriptionResult`, `unload() -> bool`.
  - `TranslatorBackend`: `device`, `is_loaded`, `translate(text, source_lang, target_lang, *, context=None) -> TranslationResult`, `unload() -> bool`.
  - `TTSBackend`: `device`, `sample_rate`, `is_loaded`, `clone_speaker(ref_audio_path, ref_text) -> str`, `synthesize(text, *, language=None) -> SynthesisResult`, `unload() -> bool`.
- Adaptar `LocalTranscriber` (`stt.py`), `LocalTranslator` (`translator.py`) y `LocalVoiceCloner` (`tts.py`) para cumplir los protocolos (añadiendo propiedades `device="cpu"`, `is_loaded`, método `unload() -> bool` y parámetro opcional `context: Sequence[str] | None = None` en `LocalTranslator.translate`, preservando el 100 % de las firmas y comportamientos existentes).

### 4. Crear registro de perfiles (`server/src/stood_dub/profiles.py`)
- Definir `LatencyEstimate`, `ProfileRequirements`, `ProfileModels`, `ProfileSpec` y `ProfileUnavailableError` / `UnknownProfileError`.
- Declarar las especificaciones oficiales de:
  - `cpu-fast`: disponible por defecto, `min_vram_gb=0`, `recommended_ram_gb=4`, `disk_gb=1.2`, latencia esperada `2.0–4.0 s` (`typical_s=2.5`), modelos CPU actuales.
  - `gpu-balanced`: `min_vram_gb=6`, `recommended_ram_gb=8`, `disk_gb=6.5`, latencia esperada `6.0–12.0 s` (`typical_s=8.0`), modelos aprobados en Fase 22 (`mobiuslabsgmbh/faster-whisper-large-v3-turbo`, `Qwen/Qwen3-4B-GGUF`, `Qwen/Qwen3-TTS-12Hz-0.6B-Base`).
  - `gpu-quality`: `min_vram_gb=12`, `recommended_ram_gb=16`, `disk_gb=12.0`, latencia esperada `8.0–16.0 s` (`typical_s=10.5`), modelos aprobados en Fase 22 (`Systran/faster-whisper-large-v3`, `Qwen/Qwen2.5-7B-Instruct-GGUF` / `Qwen/Qwen3-8B-GGUF`, `Qwen/Qwen3-TTS-12Hz-1.7B-Base`).
- Implementar `ProfileRegistry` que permite registrar fábricas `(stt_factory, translator_factory, tts_factory)` por perfil, consultar disponibilidad (`is_available`, `unavailable_reason`), validar compatibilidad de perfil y construir instancias de los 3 backends a partir de `ServerConfig`.
- Registrar por defecto las fábricas del perfil `cpu-fast` usando `LocalTranscriber`, `LocalTranslator` y `LocalVoiceCloner`.

### 5. Refactorizar `SharedDubbingEngine`, `ServerConfig` y `server_cli.py`
- Añadir `profile: str = "cpu-fast"` a `ServerConfig` con soporte para `STOOD_DUB_PROFILE` y flag `--profile` en `server_cli.py`.
- Validar en `SharedDubbingEngine.__init__` que el perfil solicitado existe y está disponible en el `ProfileRegistry`; si es desconocido o un perfil GPU no disponible todavía, lanzar un error claro (`ValueError` / `ProfileUnavailableError`) capturado limpiamente por `server_cli.py` con código de salida distinto de cero y mensaje accionable.
- Desacoplar la creación de `stt`, `translator` y `tts` dentro de `SharedDubbingEngine` delegando en `ProfileRegistry.create_backends(...)`, manteniendo compatibilidad con la inyección directa de mocks (`stt=`, `translator=`, `tts=`) en tests existentes.
- Exponer en `SharedDubbingEngine` helpers `get_hardware_report()`, `get_capabilities()` y enriquecer `list_models_status()` con el perfil activo y perfiles registrados sin romper ninguna clave existente.

### 6. Ampliar endpoints REST de forma retrocompatible (`server/src/stood_dub/api.py`)
- En `GET /health`: mantener todas las claves existentes y añadir:
  - `profile`: identificador del perfil activo (`"cpu-fast"`).
  - `recommended_profile`: perfil sugerido según hardware.
  - `expected_latency_s`: diccionario `{"min": ..., "typical": ..., "max": ...}`.
  - `hardware_summary`: resumen compacto (`cpu_cores`, `ram_total_mb`, `cuda_available`, `gpu_name`, `vram_total_mb`).
- En `GET /models`: mantener todas las claves existentes y añadir `profile` y `profiles_available`.
- Añadir `GET /capabilities` devolviendo:
  - `version`, `active_profile`, `recommended_profile`, `recommendation_reason`,
  - `hardware`: informe completo de `HardwareReport.to_dict()`,
  - `profiles`: lista/diccionario de perfiles con requisitos, modelos, latencia esperada, `available` y `unavailable_reason`.

### 7. Escribir tests automatizados (`server/tests/`)
- `server/tests/test_hardware.py`:
  - Mocks de `nvidia-smi` para: sin GPU (`FileNotFoundError`), timeout, error de salida, GPU con `4 GB` VRAM (`cpu-fast`), GPU con `8 GB` VRAM (`gpu-balanced`), GPU con `24 GB` VRAM (`gpu-quality`), multi-GPU (elige la mayor VRAM).
  - Mocks de detección de RAM (Linux `/proc/meminfo` y Windows `GlobalMemoryStatusEx`) y GPUs no-NVIDIA informativas (`lspci` / PowerShell).
  - Test del CLI `stood-dub-hardware --json` verificando esquema JSON válido.
- `server/tests/test_profiles_backends.py`:
  - Verificación `isinstance(..., STTBackend / TranslatorBackend / TTSBackend)` para los 3 adaptadores CPU y pruebas de `unload()` / `is_loaded`.
  - Pruebas de `ProfileRegistry`: resolución de `cpu-fast`, error claro al solicitar `gpu-balanced` o `gpu-quality` sin backend registrado, error en perfil desconocido, y registro dinámico de un perfil mock (simulando cómo se conectará la Fase 24).
  - Pruebas de `ServerConfig.from_env()` con `STOOD_DUB_PROFILE` y `server_cli.py --profile`.
- Ampliación de `server/tests/test_api.py`:
  - Verificar que `/health` y `/models` conservan todas las claves previas e incluyen los nuevos campos de perfil/latencia/hardware.
  - Verificar contrato completo de `GET /capabilities`.
  - Verificar que el flujo existente de `POST /models/unload` e `IdleUnloadMonitor` sigue pasando al 100 %.

### 8. Documentación y verificación final
- Actualizar `server/README.md` documentando el nuevo endpoint `GET /capabilities`, los campos añadidos en `/health`, la variable `STOOD_DUB_PROFILE` / `--profile` y el comando `stood-dub-hardware --json`.
- Ejecutar la suite completa `pytest`, comprobar el CLI `stood-dub-hardware --json` y el servidor real en la RTX 4090 local, y registrar las evidencias en `validation.md`.
