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
- [ ] **Verificación en vivo de endpoints REST en la máquina local:** arrancar `cd server && uv run stood-dub-server --port 8765`, consultar `GET /health`, `GET /models` y `GET /capabilities` (con `curl`), confirmar que el perfil activo es `cpu-fast`, el perfil recomendado es `gpu-quality` (RTX 4090 detectada) y detener el servidor limpiamente.
- [ ] **Revisión rápida de retrocompatibilidad con la extensión (opcional/smoke):** comprobar que la respuesta de `/health` conserva exactamente todas las claves esperadas por la extensión (`status`, `version`, `active_sessions`, `rss_mb`, `models_loaded`, `input_sample_rate`, `output_sample_rate`, `sample_format`, `idle_unload_seconds`, `idle_seconds`, `last_unload_at`).

## Checklist de preparación para merge
- [ ] `server/pyproject.toml` no añade dependencias externas pesadas (solo el script `stood-dub-hardware`).
- [ ] `stood_dub.hardware` y `stood_dub.hardware_cli` cubren Linux y Windows con manejo seguro de errores/timeouts.
- [ ] `stood_dub.backends` y `stood_dub.profiles` desacoplan `SharedDubbingEngine` de las clases concretas CPU y dejan el registro listo para enchufar los backends GPU en Fase 24.
- [ ] `GET /health`, `GET /models` y `GET /capabilities` verificados por tests automatizados y prueba local.
- [ ] `server/README.md` actualizado con la nueva superficie REST/CLI y `--profile`.
- [ ] `cd server && uv run pytest -v` pasa al 100 %.
- [ ] `git status --short` limpio de archivos temporales o cachés.

## Evidencias de implementación
*(A completar durante la implementación de la Fase 23 con las salidas reales de `pytest`, `stood-dub-hardware --json` y comprobación de `/health` y `/capabilities`.)*
