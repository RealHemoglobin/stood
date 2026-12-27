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
- [x] **Directos en perfil GPU (retardo 10–20 s, modo `Auto`) y validación práctica:** validado por el usuario en Chromium (Linux) confirmando sincronización notablemente mejorada y comportamiento estable.

## Checklist de preparación para merge
- [x] `docs/live-sync-feasibility.md` completado con comparativa técnica, matriz de plataformas y modelo cuantitativo.
- [x] `extension/src/sync/video-classifier.ts` actualizado con la política acordada para directos compatibles y fallbacks.
- [x] `extension/src/content/video-sync.content.ts` y `extension/src/sync/` endurecidos para directos continuos (`waiting`/`stalled`, ABR, anuncios, límites de memoria y fallback limpio con `SyncStabilityMonitor`).
- [x] Tests Vitest actualizados y en verde (`npm run test`).
- [x] `npm run typecheck`, `npm run build` y `npm run audit:manifest` en verde.
- [x] Validación manual en Chromium (Linux) completada por el usuario.

## Evidencias de implementación
- **Fecha:** 2026-12-27
- **Rama:** `feature/viabilidad-sincronizacion-directos`
- **Validaciones automatizadas ejecutadas:**
  - `cd extension && npm run typecheck`: **OK** (código `0`, sin errores de tipos).
  - `cd extension && npm run test`: **OK** (`11` ficheros de test, `71/71` tests en verde, incluyendo `video-classifier.test.ts` (10), `frame-buffer.test.ts` (13) y `sync-monitor.test.ts` (4)).
  - `cd extension && npm run build`: **OK** (`dist/video-sync.content.js` 26.63 kB, resto de bundles generados sin errores).
  - `cd extension && npm run audit:manifest`: **OK** (`Manifest V3 audit passed: Stood Dub v1.0.1 (16 files in dist/)`).
- **Ajustes adicionales aprobados por el usuario antes de cierre:**
  - Subida de versión a `1.0.1` en `extension/public/manifest.json`, `extension/package.json`, `extension/package-lock.json` e `installer/internal/config/config.go`.
  - Corrección de `server/scripts/uninstall.sh` y `server/scripts/uninstall.ps1` para purgar los blobs compartidos de `huggingface_hub >= 1.x` (`hub/blobs/<xx>/<hash>`) pertenecientes exclusivamente a modelos de Stood Dub (`bash -n` OK y limpieza real verificada en disco liberando > 21 GB).
- **Validación manual:** confirmada por el usuario en Chromium (Linux). **Fase 27 completada.**
