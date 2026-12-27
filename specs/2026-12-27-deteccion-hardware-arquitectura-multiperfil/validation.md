# Validación — Fase 23: Detección automática de hardware y arquitectura multi-perfil del servidor (`server/`)

## Criterios de finalización
- `stood_dub.hardware` detecta CPU, RAM y GPU/VRAM (NVIDIA vía `nvidia-smi` + detección informativa no-NVIDIA) usando únicamente la biblioteca estándar de Python, sin añadir nuevas dependencias en `server/pyproject.toml`.
- El clasificador recomienda correctamente `cpu-fast` (`sin GPU` o `< 6 GB VRAM`), `gpu-balanced` (`6–11.9 GB VRAM`) y `gpu-quality` (`≥ 12 GB VRAM`), degradando de forma segura ante ausencia, error o timeout de `nvidia-smi`.
- Los motores CPU existentes (`LocalTranscriber`, `LocalTranslator`, `LocalVoiceCloner`) implementan las interfaces `STTBackend`, `TranslatorBackend` y `TTSBackend` y se instancian desde `ProfileRegistry` dentro de `SharedDubbingEngine`.
- El servidor arranca en `cpu-fast` por defecto y devuelve un error claro si se solicita un perfil desconocido o un perfil GPU todavía no disponible vía `STOOD_DUB_PROFILE` o `--profile`.
- `GET /health` y `GET /models` mantienen 100 % retrocompatibilidad con sus claves previas e incorporan metadatos de perfil, latencia esperada y resumen de hardware; `GET /capabilities` expone el informe completo de hardware y perfiles.
- El CLI `stood-dub-hardware --json` devuelve un JSON válido y estable en la máquina local.
- Toda la suite `pytest` (tests previos + nuevos) pasa al 100 % sin regresiones en el perfil `cpu-fast`.

## Validaciones automatizadas requeridas

1. **Suite completa del servidor (`pytest`):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de los tests en verde (los 67 tests existentes más los nuevos tests de `test_hardware.py`, `test_profiles_backends.py` y `test_api.py`).

2. **Verificación de CLI de hardware en JSON (máquina local con RTX 4090):**
   ```bash
   cd server && uv run stood-dub-hardware --json
   ```
   - Resultado esperado: código de salida `0`, JSON válido detectando CPU, RAM, `NVIDIA GeForce RTX 4090` (`~24564 MiB` VRAM), `cuda_available: true`, `recommended_profile: "gpu-quality"`, `cpu-fast` con `available: true`, y `gpu-balanced` / `gpu-quality` con `available: false` y motivo claro.

3. **Verificación de error controlado al pedir un perfil GPU no disponible aún:**
   ```bash
   cd server && uv run stood-dub-server --profile gpu-quality
   ```
   - Resultado esperado: salida limpia con código distinto de `0` y mensaje claro indicando que el perfil `gpu-quality` aún no tiene backends GPU instalados y sugiriendo usar `cpu-fast` (sin traceback no controlado).

4. **Comprobación de dependencias intactas en `server/pyproject.toml`:**
   ```bash
   git diff main -- server/pyproject.toml
   ```
   - Resultado esperado: solo se añade el entrypoint `stood-dub-hardware` en `[project.scripts]`; la lista `dependencies` no añade ningún paquete nuevo.

## Validaciones manuales requeridas
- [x] **Verificación en vivo de endpoints REST en la máquina local:** arrancado `stood-dub-server --port 18765`, consultados `GET /health`, `GET /models` y `GET /capabilities` con `curl`, confirmando `profile: "cpu-fast"`, `recommended_profile: "gpu-quality"` (RTX 4090 `24564 MiB` detectada) y cierre limpio del proceso.
- [x] **Revisión rápida de retrocompatibilidad con la extensión:** `GET /health` conserva todas las claves previas (`status`, `version`, `active_sessions`, `rss_mb`, `models_loaded`, `input_sample_rate`, `output_sample_rate`, `sample_format`, `idle_unload_seconds`, `idle_seconds`, `last_unload_at`).

## Checklist de preparación para merge
- [x] `server/pyproject.toml` no añade dependencias externas pesadas (solo el script `stood-dub-hardware`).
- [x] `stood_dub.hardware` y `stood_dub.hardware_cli` cubren Linux y Windows con manejo seguro de errores/timeouts.
- [x] `stood_dub.backends` y `stood_dub.profiles` desacoplan `SharedDubbingEngine` de las clases concretas CPU y dejan el registro listo para enchufar los backends GPU en Fase 24.
- [x] `GET /health`, `GET /models` y `GET /capabilities` verificados por tests automatizados y prueba local.
- [x] `server/README.md` actualizado con la nueva superficie REST/CLI y `--profile`.
- [x] `cd server && uv run pytest -v` pasa al 100 % (`77 passed in 1.05s`).
- [x] `git status --short` limpio de archivos temporales o cachés.

## Evidencias de implementación
- **`cd server && uv run pytest -v`**: `77 passed in 1.05s` (incluye los 67 tests previos + `test_hardware.py` [6] + `test_profiles_backends.py` [4] + ampliación de `test_api.py`).
- **`cd server && uv run stood-dub-hardware --json`**: código `0`, detecta `AMD Ryzen 9 9950X 16-Core Processor` (`32` cores), `60898 MiB` RAM (`39705 MiB` libres), `NVIDIA GeForce RTX 4090` (`24564 MiB` VRAM, driver `580.196.07`, `cuda_supported: true`), GPU integrada AMD Radeon (`cuda_supported: false`), `recommended_profile: "gpu-quality"`, `cpu-fast` con `available: true` y `gpu-balanced`/`gpu-quality` con `available: false`.
- **`cd server && uv run stood-dub-server --profile gpu-quality`**: código `2`, mensaje claro en stderr sin traceback: `Error: Profile 'gpu-quality' is not available: GPU backends are not installed in this build yet (planned for Phase 24). Use --profile cpu-fast (or STOOD_DUB_PROFILE=cpu-fast).`
- **`git diff main -- server/pyproject.toml`**: únicamente se añade `stood-dub-hardware = "stood_dub.hardware_cli:main"` en `[project.scripts]`.
- **Prueba en vivo REST (`127.0.0.1:18765`)**:
  - `GET /health`: `status="ok"`, `profile="cpu-fast"`, `recommended_profile="gpu-quality"`, `expected_latency_s={"min":2.0,"typical":2.5,"max":4.0}`, `hardware_summary={"cpu_cores":32,"ram_total_mb":60898,"cuda_available":true,"gpu_name":"NVIDIA GeForce RTX 4090","vram_total_mb":24564}`, `rss_mb=60.54`, todas las claves previas intactas.
  - `GET /models`: incluye `profile="cpu-fast"` y `profiles_available=["cpu-fast"]` manteniendo todas las claves previas.
  - `GET /capabilities`: expone `version`, `active_profile`, `recommended_profile`, `recommendation_reason`, `hardware` y `profiles`.
