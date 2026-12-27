# Validación — Fase 27: Estudio de viabilidad y sincronización en directos (Twitch / YouTube Live)

## Criterios de finalización
- Existe el documento técnico `docs/live-sync-feasibility.md` con:
  - Comparativa argumentada de buffer comprimido `Blob` (JPEG/WebP, Fase 26) vs. `WebCodecs` vs. `MediaRecorder` y análisis técnico del DVR nativo frente a `chrome.tabCapture`.
  - Matriz de plataformas y limitaciones confirmadas (Twitch, YouTube Live, HLS/LL-HLS, DRM, CORS, anuncios, ABR).
  - Mediciones reales de consumo de RAM y estabilidad en directos con retardo de 10–20 s.
- En directos compatibles (sin DRM ni CORS), el modo `"auto"` activa automáticamente el mecanismo de sincronización seleccionado con memoria estrictamente acotada y sin bloquear la reproducción; ante DRM, CORS, errores persistentes o selección manual de modo `"live"`, realiza fallback limpio a modo sin retardo visual manteniendo el audio doblado continuo.
- El controlador gestiona de forma segura `waiting`/`stalled`/`playing`, cambios de resolución ABR y cambios de `<video>` (p. ej. anuncios) sin fugas de memoria ni overlays bloqueados.
- No hay regresiones en VOD (2–4 s en CPU y 10–20 s en GPU) ni nuevas dependencias npm o permisos adicionales en `manifest.json`.
- Todas las validaciones automatizadas y la validación manual en Chromium (Linux) sobre Twitch y YouTube Live pasan y quedan documentadas.

## Validaciones automatizadas requeridas

1. **Verificación de tipos TypeScript (`extension/`):**
   ```bash
   cd extension && npm run typecheck
   ```
   - Resultado esperado: código `0`, sin errores de tipos.

2. **Suite de tests unitarios Vitest (`extension/`):**
   ```bash
   cd extension && npm run test
   ```
   - Resultado esperado: 100 % de los tests en verde, incluyendo los nuevos tests de `video-classifier.test.ts` (directos en modo `auto` y fallbacks) y `frame-buffer.test.ts` (estabilidad continua, `waiting`/`stalled`, límites de memoria).

3. **Build de producción de la extensión (`extension/`):**
   ```bash
   cd extension && npm run build
   ```
   - Resultado esperado: código `0`, bundles generados correctamente (incluyendo `dist/video-sync.content.js`).

4. **Auditoría de Manifest V3 (`extension/`):**
   ```bash
   cd extension && npm run audit:manifest
   ```
   - Resultado esperado: código `0`, sin advertencias ni permisos inesperados.

5. **Verificación de alcance (`git status`):**
   ```bash
   git status --short
   ```
   - Resultado esperado: cambios acotados a `docs/live-sync-feasibility.md`, `extension/` y `specs/` (sin cambios en `server/`, `installer/`, `android/`, `extension/package.json` ni nuevos permisos en `extension/public/manifest.json`).

## Validaciones manuales requeridas

### Chromium en Linux
- [ ] **YouTube Live en perfil GPU (retardo 10–20 s, modo `Auto`):** verificar que el directo se sincroniza automáticamente con la voz doblada, registrar consumo de RAM de la pestaña durante varios minutos continuos y comprobar estabilidad ante cambio de calidad o microcortes.
- [ ] **Twitch en directo en perfil GPU (retardo 10–20 s, modo `Auto`):** verificar comportamiento real (sincronización automática o fallback claro si hay restricción de captura/anuncios), registrar consumo de RAM de la pestaña y validar que el reproductor y el audio doblado nunca se bloquean.
- [ ] **Cambio manual a modo `Directo` (`live`) y vuelta a `Auto`:** verificar que el overlay se oculta al instante, libera memoria y el audio doblado continúa sin cortes.
- [ ] **Regresión VOD y perfil CPU (`cpu-fast`):** comprobar en un VOD de YouTube que la sincronización sigue funcionando sin regresiones.

## Checklist de preparación para merge
- [ ] `docs/live-sync-feasibility.md` completado con comparativa técnica, matriz de plataformas y mediciones reales de RAM/estabilidad.
- [ ] `extension/src/sync/video-classifier.ts` actualizado con la política acordada para directos compatibles y fallbacks.
- [ ] `extension/src/content/video-sync.content.ts` y `extension/src/sync/frame-buffer.ts` endurecidos para directos continuos (`waiting`/`stalled`, ABR, anuncios, límites de memoria y fallback limpio).
- [ ] Tests Vitest actualizados y en verde (`npm run test`).
- [ ] `npm run typecheck`, `npm run build` y `npm run audit:manifest` en verde.
- [ ] Validación manual en Chromium (Linux) sobre Twitch y YouTube Live completada y documentada.

## Evidencias de implementación
*(Pendiente de rellenar durante la implementación de la Fase 27.)*
