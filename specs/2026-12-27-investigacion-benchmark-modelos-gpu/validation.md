# Validación — Fase 22: Investigación, benchmark y selección de modelos Open-Source de Alta Calidad (GPU, sin tokens)

## Criterios de finalización
- Existe un entorno de benchmark reproducible y aislado en `server/benchmarks/` que no altera `server/pyproject.toml` ni introduce regresiones en el perfil CPU actual.
- Se ha completado la criba documentada de candidatos (licencia permisiva, descarga anónima verificada sin `HF_TOKEN` y soporte de los 9 idiomas de Stood Dub) y se han ejecutado benchmarks reales en la GPU local (RTX 4090) sobre los top 2–3 candidatos por etapa (STT, Traducción IA contextual y TTS clonado *zero-shot*).
- El informe `docs/gpu-models-benchmark.md` documenta la comparativa A/B (CPU actual vs. candidatos GPU), tiempos por etapa y E2E dentro del presupuesto objetivo (**≤ 10–20 s**), pico de VRAM, consumo de RAM, tamaño en disco, definición de los perfiles (`cpu-fast`, `gpu-balanced`, `gpu-quality`) y estrategia de aceleración (NVIDIA CUDA + análisis de viabilidad Vulkan/ROCm).
- Se ha verificado empíricamente la descarga 100 % anónima (sin `HF_TOKEN` ni credenciales en caché) de todos los modelos ganadores propuestos.
- El usuario ha revisado las muestras de audio A/B y el informe, y ha aprobado explícitamente los modelos y runtimes antes de actualizar `specs/tech-stack.md` y `specs/tech-stack.en.md`.
- `specs/tech-stack.md` y `specs/tech-stack.en.md` reflejan de forma coherente y bilingüe los runtimes y modelos GPU aprobados tras el visto bueno del usuario.

## Validaciones automatizadas requeridas

1. **No regresión del servidor CPU actual (`pytest`):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de los tests existentes en verde (`65 passed` o superior) sin cambios en `server/pyproject.toml`.

2. **Verificación de descarga 100 % anónima de los modelos ganadores:**
   ```bash
   env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN HF_HOME=/tmp/stood-anon-check uv run --project server/benchmarks python server/benchmarks/check_anonymous_download.py
   ```
   - Resultado esperado: código de salida `0`; todos los repositorios/archivos ganadores responden y se descargan sin autenticación ni formularios *gated*.

3. **Ejecución reproducible del benchmark y exportación de métricas JSON:**
   ```bash
   uv run --project server/benchmarks python server/benchmarks/run_benchmarks.py --summary
   ```
   - Resultado esperado: código de salida `0`, métricas registradas con latencia total E2E dentro del presupuesto (≤ 10–20 s) y picos de VRAM compatibles con `gpu-balanced` (≤ 6–8 GB) y `gpu-quality` (≤ 12–16 GB). *(El comando exacto se ajustará al nombre final del entrypoint en `server/benchmarks/`.)*

4. **Higiene de Git y exclusión de artefactos pesados:**
   ```bash
   git status --short
   ```
   - Resultado esperado: ningún peso de modelo, caché, `.venv` ni archivo `.wav` generado aparece rastreado o sin ignorar por Git.

## Validaciones manuales requeridas
- [ ] **Escucha A/B en `EN → ES`:** el usuario escucha las muestras generadas en `server/benchmarks/outputs/ab_samples/` comparando el baseline CPU actual (`neutts-mini-1` + `ct2fast-opus-mt`) frente a los candidatos GPU en `jo.wav` y en los clips realistas, valorando fidelidad de clonación vocal, naturalidad y ausencia de artefactos.
- [ ] **Revisión multilingüe rápida (`ES → EN` y par extra `FR/JA → ES`):** comprobar que la traducción mantiene sentido y modismos y que la clonación *cross-lingual* conserva el timbre del locutor.
- [ ] **Revisión y aprobación del stack tecnológico:** el usuario revisa `docs/gpu-models-benchmark.md` y confirma explícitamente los modelos/runtimes ganadores para `gpu-balanced` y `gpu-quality` antes de aplicar los cambios en `specs/tech-stack.md` y `specs/tech-stack.en.md`.

## Checklist de preparación para merge
- [ ] `server/benchmarks/` contiene scripts reproducibles y `README.md` de uso, completamente aislado de `server/pyproject.toml`.
- [ ] `.gitignore` excluye salidas, cachés y entornos virtuales de `server/benchmarks/`.
- [ ] `docs/gpu-models-benchmark.md` incluye matriz de criba, métricas medidas en RTX 4090, perfiles de hardware (`cpu-fast`, `gpu-balanced`, `gpu-quality`) y estrategia de aceleración (CUDA + viabilidad Vulkan/ROCm).
- [ ] Descarga anónima sin `HF_TOKEN` verificada para todos los ganadores.
- [ ] Validación A/B manual completada y aprobada por el usuario.
- [ ] `specs/tech-stack.md` y `specs/tech-stack.en.md` actualizados tras aprobación explícita del usuario.
- [ ] `cd server && uv run pytest -v` en verde al 100 % y `git status --short` limpio de artefactos pesados.

## Evidencias de implementación
*(Pendiente de rellenar al ejecutar la implementación de la Fase 22.)*
