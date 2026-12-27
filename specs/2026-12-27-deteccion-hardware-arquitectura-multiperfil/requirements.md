# Requisitos — Fase 23: Detección automática de hardware y arquitectura multi-perfil del servidor (`server/`)

## Contexto
Esta especificación corresponde a la **Fase 23** (bloque *Exploración y evolución — Perfiles de Alta Calidad en GPU (Servidor Adaptativo)*) definida en `specs/roadmap.md`.

Tras seleccionar y validar los modelos GPU sin tokens en la Fase 22 (`docs/gpu-models-benchmark.md`, `specs/tech-stack.md`), el servidor local (`server/`) necesita preparar su base arquitectónica antes de incorporar los motores pesados de GPU en la Fase 24. Actualmente, `SharedDubbingEngine` acopla directamente las clases concretas de CPU (`LocalTranscriber`, `LocalTranslator`, `LocalVoiceCloner`) y carece de detección de hardware o noción de perfiles.

El objetivo de esta fase es introducir:
1. Un módulo ligero de **detección automática de hardware** (CPU, RAM, GPU y VRAM) sin añadir dependencias externas a `server/pyproject.toml`.
2. Una **arquitectura modular multi-perfil** con interfaces desacopladas (`STTBackend`, `TranslatorBackend`, `TTSBackend`) y un registro de perfiles (`cpu-fast`, `gpu-balanced`, `gpu-quality`), migrando el perfil actual **CPU Ligero (`cpu-fast`)** de forma 100 % retrocompatible por defecto.
3. Una ampliación retrocompatible de la API REST (`/health`, `/models` y el nuevo endpoint `GET /capabilities`) junto con un CLI de diagnóstico (`stood-dub-hardware --json`) reutilizable más adelante por el instalador gráfico Go + Fyne (Fase 25) y la extensión (Fase 26).

## Alcance
- **Módulo de detección de hardware (`stood_dub.hardware`):**
  - Detección de CPU (núcleos lógicos, arquitectura y nombre de procesador cuando esté disponible).
  - Detección de RAM total y disponible del sistema (en MiB/GiB) usando solo biblioteca estándar de Python (`/proc/meminfo` en Linux, `ctypes` `GlobalMemoryStatusEx` en Windows, fallback seguro en otros POSIX).
  - Detección de GPUs NVIDIA y su VRAM total/libre vía `nvidia-smi` (subproceso con timeout acotado, sin depender de PyTorch ni `nvidia-ml-py`).
  - Detección informativa *best-effort* de GPUs no-NVIDIA (p. ej. `lspci` en Linux o `wmic`/`powershell` CIM en Windows) marcada claramente como no acelerada por CUDA hoy, sin fallar nunca si las utilidades del sistema no existen.
  - Clasificador determinista que propone un perfil recomendado (`cpu-fast`, `gpu-balanced`, `gpu-quality`) con motivo legible, según las reglas acordadas en `specs/tech-stack.md` y `docs/gpu-models-benchmark.md`:
    - Sin GPU NVIDIA CUDA o `< 6 GiB` VRAM → `cpu-fast`.
    - NVIDIA CUDA con `6–11.9 GiB` VRAM (target `6–8 GB`) → `gpu-balanced`.
    - NVIDIA CUDA con `≥ 12 GiB` VRAM → `gpu-quality`.
  - Caché en memoria con opción de refresco o inyección de sonda (*probe*) para pruebas deterministas.
- **Interfaces de backends y registro de perfiles (`stood_dub.backends`, `stood_dub.profiles`):**
  - Definición de contratos tipados (`typing.Protocol` o ABC) para:
    - `STTBackend` (`transcribe`, `transcribe_reference`, `unload`/`close`, `is_loaded`, `device`).
    - `TranslatorBackend` (`translate`, `is_loaded`, `unload`/`close`, soporte opcional de contexto de frases previas para los futuros backends LLM sin romper `LocalTranslator`).
    - `TTSBackend` (`sample_rate`, `clone_speaker`, `synthesize`, `unload`/`close`, `is_loaded`, `device`).
  - Adaptación de los motores CPU existentes (`LocalTranscriber`, `LocalTranslator`, `LocalVoiceCloner`) para cumplir exactamente estas interfaces y poder descargarse/recargarse limpiamente.
  - Registro declarativo de perfiles (`ProfileSpec` + `ProfileRegistry`) para los tres perfiles oficiales:
    - `cpu-fast`: implementado y disponible por defecto (`device="cpu"`, latencia estimada `2.0–4.0 s`, requisitos mínimos `0 GB VRAM`, modelos `faster-whisper` `small`/`base`/`tiny`, `ct2fast-opus-mt-*`, `neutts-mini-1`).
    - `gpu-balanced`: registrado con metadatos completos (`6–8 GB VRAM`, latencia estimada `6.0–12.0 s`, modelos aprobados en Fase 22) y estado `available=False` en Fase 23 con razón explícita (backend GPU pendiente de Fase 24 / dependencias no instaladas).
    - `gpu-quality`: registrado con metadatos completos (`≥ 12 GB VRAM`, latencia estimada `8.0–16.0 s`, modelos aprobados en Fase 22) y estado `available=False` en Fase 23 con razón explícita.
  - Fábricas de backends por perfil registradas en `ProfileRegistry`, de modo que la Fase 24 solo necesite registrar las fábricas GPU sin reescribir `SharedDubbingEngine`.
- **Integración en `ServerConfig`, `SharedDubbingEngine` y `server_cli.py`:**
  - Nuevo campo `profile: str = "cpu-fast"` en `ServerConfig`, configurable mediante `STOOD_DUB_PROFILE` y flag `--profile` en `stood-dub-server`.
  - Comportamiento de selección al arrancar:
    - Por defecto se usa siempre `cpu-fast`.
    - Si se especifica un perfil desconocido o un perfil GPU todavía no disponible/implementado en este entorno, se devuelve un error claro y accionable (indicando que el perfil no está disponible aún y cómo usar `cpu-fast`), sin fallos crípticos ni carga parcial.
  - Refactorización interna de `SharedDubbingEngine` para instanciar y gestionar `stt`, `translator` y `tts` a través de `ProfileRegistry` y las interfaces de backend, manteniendo intactos el hilo serializado de inferencia, la cola de sesiones, `preload()`, `unload_models()` e `IdleUnloadMonitor`.
- **Ampliación retrocompatible de REST y CLI de diagnóstico:**
  - `GET /health`: conserva todas las claves actuales y añade de forma aditiva `profile` (perfil activo), `recommended_profile`, `expected_latency_s` (rango/estimación) y resumen de `hardware` (o resumen compacto).
  - `GET /models`: conserva todas las claves actuales y añade metadatos del perfil activo y estado de perfiles registrados.
  - `GET /capabilities`: nuevo endpoint que expone la detección de hardware detallada, el perfil activo, el perfil recomendado, la lista de perfiles con requisitos (VRAM/RAM/disco), modelos asociados, latencia estimada y disponibilidad (`available`, `unavailable_reason`).
  - Nuevo entrypoint CLI `stood-dub-hardware` en `server/pyproject.toml` (`--json` para salida JSON estable consumible por scripts y por el instalador Go en Fase 25, y salida legible por defecto).

## Fuera de alcance
- Implementación real de los backends GPU (`faster-whisper` CUDA, `llama-cpp-python` GGUF, `qwen-tts` / `PyTorch`) y descarga de modelos GPU (corresponde a la **Fase 24**).
- Adición de nuevas dependencias externas en `server/pyproject.toml` (ni PyTorch, ni `psutil`, ni `nvidia-ml-py`).
- Cambio de perfil en caliente vía `PATCH /config` (el perfil se fija al arrancar el servidor; se evita complejidad innecesaria mientras solo `cpu-fast` es ejecutable).
- Cambios en la extensión Chromium (`extension/`), en el instalador gráfico Go (`installer/`), en scripts de instalación (`server/scripts/`) o en Android (`android/`).
- Cambios disruptivos en el protocolo WebSocket `/ws/dub` o eliminación/renombrado de campos existentes en `/health`, `/models` o `/config`.

## Decisiones
1. **Selección de perfil por defecto:** El servidor arranca siempre en `cpu-fast` salvo que el usuario especifique `STOOD_DUB_PROFILE` o `--profile`. Si se solicita un perfil GPU aún no disponible (o cuyas dependencias no estén instaladas), el servidor falla de forma temprana con un mensaje claro y explícito en lugar de fallar en mitad de una sesión.
2. **Detección de hardware sin nuevas dependencias:** Se emplea únicamente la biblioteca estándar de Python (`os`, `platform`, `shutil`, `subprocess`, `ctypes`, `pathlib`) más `nvidia-smi` para GPUs NVIDIA/VRAM, y detección informativa *best-effort* de GPUs no-NVIDIA (`lspci` en Linux / CIM-PowerShell en Windows) sin añadir ningún paquete nuevo a `server/pyproject.toml`.
3. **Superficie REST y CLI:** Se amplían `/health` y `/models` de forma 100 % retrocompatible (solo campos aditivos), se añade `GET /capabilities` con el inventario completo de hardware y perfiles, y se publica el CLI `stood-dub-hardware` (`--json`) para diagnóstico y futura integración con el instalador Go.
4. **Cobertura de validación:** Se exigirá suite `pytest` completa con mocks de hardware (sin GPU, 6–8 GB, ≥ 12 GB, `nvidia-smi` ausente/error/timeout, GPUs no-NVIDIA), tests de contratos de backends y API, y una verificación real en la máquina local con RTX 4090 comprobando detección real y cero regresiones en `cpu-fast`.

## Restricciones
- **Gobernanza de stack (`specs/tech-stack.md`):** No se introduce ninguna dependencia Python nueva en `server/pyproject.toml`; el entorno `.venv` CPU sigue libre de PyTorch, CUDA y librerías nativas adicionales.
- **Privacidad y ejecución local (`specs/constitution.md`):** La detección de hardware es 100 % local, sin llamadas de red ni telemetría.
- **Retrocompatibilidad estricta:** Todos los clientes existentes (extensión Chromium MV3, `stood-dub-client`, `stood-dub-native-host`, tests existentes `test_api.py`, `test_session.py`, `test_idle_unload.py`) deben seguir funcionando sin modificar ninguna llamada ni contrato previo.
- **Robustez ante timeouts/fallos de sistema:** Cualquier invocación a `nvidia-smi`, `lspci` o utilidades de Windows debe usar timeout corto (p. ej. `2–3 s`) y capturar `FileNotFoundError`, `OSError` y `TimeoutExpired` sin propagar excepciones al arranque del servidor.
- **Multiplataforma:** El código de detección de RAM y GPU debe cubrir Linux y Windows (y degradar limpiamente en otros sistemas POSIX).

## Entregables
- `server/src/stood_dub/hardware.py`: detección de CPU, RAM y GPU/VRAM (NVIDIA + informativa no-NVIDIA), clasificación de perfil recomendado y serialización JSON.
- `server/src/stood_dub/hardware_cli.py` + entrypoint `stood-dub-hardware` en `server/pyproject.toml`.
- `server/src/stood_dub/backends.py`: interfaces (`STTBackend`, `TranslatorBackend`, `TTSBackend`) y utilidades comunes de contrato.
- `server/src/stood_dub/profiles.py`: `ProfileSpec`, `ProfileRegistry`, metadatos oficiales de `cpu-fast`, `gpu-balanced` y `gpu-quality`, y registro de fábricas para `cpu-fast`.
- Refactorización de `server/src/stood_dub/stt.py`, `translator.py`, `tts.py`, `engine.py`, `api.py` y `server_cli.py` para usar la nueva arquitectura multi-perfil y exponer `/capabilities` + campos aditivos en `/health` y `/models`.
- Tests unitarios en `server/tests/` (`test_hardware.py`, `test_profiles_backends.py` y ampliación de `test_api.py`).
- Actualización breve de `server/README.md` documentando `GET /capabilities`, `--profile` / `STOOD_DUB_PROFILE` y `stood-dub-hardware --json`.

## Supuestos abiertos
- En Windows, la detección informativa de GPUs no-NVIDIA mediante PowerShell/CIM (`Get-CimInstance Win32_VideoController`) se verificará mediante tests unitarios con mocks en esta fase (el entorno actual es Linux con RTX 4090) y quedará lista para validación manual en Windows en la Fase 25.
