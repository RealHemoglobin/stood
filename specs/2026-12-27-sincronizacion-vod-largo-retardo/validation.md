# Validación — Fase 26: Sincronización de vídeo VOD de largo retardo (10–20 s) en la extensión (`extension/src/sync/`)

## Criterios de finalización
- `checkServerHealth` lee de forma retrocompatible `profile` y `expected_latency_s` desde `GET /health` sin romper compatibilidad con servidores antiguos ni requerir cambios en `server/`.
- `AdaptiveDelayEstimator` escala automáticamente a ventanas de 10–20 s cuando el servidor anuncia perfil GPU (`gpu-balanced` / `gpu-quality`) o latencia esperada > 4.5 s, y conserva exactamente los límites y comportamiento previos (2–4 s, buffer 5 s) en perfil `cpu-fast`.
- En perfiles de largo retardo (`maxBufferMs > 5000 ms`), el controlador VOD utiliza un buffer comprimido (`Blob` JPEG/WebP) acotado por `maxBytes` y `maxFrames`, manteniendo el consumo de memoria controlado (~15–30 MB típicos, tope estricto ≤ 48 MB) y liberando cada `ImageBitmap` renderizado sin fugas.
- En perfil `cpu-fast` (`maxBufferMs <= 5000 ms`), la ruta directa de `ImageBitmap` se mantiene intacta.
- Los eventos `pause`, `play`, `seeking`, `emptied`, `ended` y `stop` se gestionan de forma segura en VOD (reloj lógico pausable sin expiración prematura del buffer al pausar y limpieza inmediata al hacer `seek`).
- La UI del popup (`extension/src/popup/`), `manifest.json` y `extension/package.json` permanecen sin cambios de alcance ni nuevas dependencias/permisos.
- Todas las validaciones automatizadas y la validación manual en Chromium (Linux) sobre VOD en perfil GPU y CPU pasan correctamente.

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
   - Resultado esperado: 100 % de los tests en verde, incluyendo los nuevos tests de `delay-estimator` (10–20 s + retrocompatibilidad 2–4 s), `frame-buffer` (ventana 20 s, `maxBytes`, `PausableMediaClock`, `seek`) y `health` (`profile` / `expected_latency_s`).

3. **Build de producción de la extensión (`extension/`):**
   ```bash
   cd extension && npm run build
   ```
   - Resultado esperado: código `0`, bundles generados correctamente (incluyendo `video-sync.content.js`).

4. **Auditoría de Manifest V3 (`extension/`):**
   ```bash
   cd extension && npm run audit:manifest
   ```
   - Resultado esperado: código `0`, sin advertencias ni permisos inesperados.

5. **Verificación de alcance (`git status`):**
   ```bash
   git status --short
   ```
   - Resultado esperado: cambios acotados a `extension/` (sin modificaciones en `server/`, `installer/`, `android/`, `extension/package.json` ni `extension/public/manifest.json`).

## Validaciones manuales requeridas

### Chromium en Linux
- [x] **VOD en perfil GPU (`gpu-quality` o `gpu-balanced`) en YouTube:** validado por el usuario en YouTube con perfil `gpu-quality` (mejora sustancial en sincronización con margen residual de ~1–2 s).
- [ ] **VOD en `<video>` HTML5 estándar con perfil GPU:** comprobar sincronización, **pausa y reanudación** (sin perder sincronización ni vaciar el buffer tras pausar varios segundos) y **seek** adelante/atrás (limpieza limpia del overlay y resincronización sin frames fantasma).
- [ ] **Retrocompatibilidad en perfil CPU (`cpu-fast`):** arrancar el servidor en `--profile cpu-fast`, verificar en YouTube que el retardo sigue en el rango habitual de 2–4 s (`maxBufferMs = 5 s`) con fluidez y comportamiento idénticos a la versión anterior.

## Checklist de preparación para merge
- [x] `extension/src/shared/health.ts` y `extension/src/shared/messages.ts` actualizados de forma retrocompatible.
- [x] `extension/src/sync/delay-estimator.ts` ampliado con `resolveDelayProfile` y soporte de 10–20 s.
- [x] `extension/src/sync/frame-buffer.ts` ampliado con límite `maxBytes` y `PausableMediaClock`.
- [x] `extension/src/background/background.ts` y `extension/src/content/video-sync.content.ts` actualizados con buffer comprimido adaptativo (> 5 s), ruta rápida `ImageBitmap` (≤ 5 s) y gestión de pausa/reanudación/seek.
- [x] Control de volumen de salida (`dubVolume`) añadido a petición del usuario en `config.ts`, `messages.ts`, `offscreen.ts`, `background.ts`, `popup.html` y `popup.ts`.
- [x] Tests Vitest añadidos y en verde (`npm run test`).
- [x] `npm run typecheck`, `npm run build` y `npm run audit:manifest` en verde.
- [x] Fase marcada como completada por el usuario tras validación en YouTube con `gpu-quality`.

## Evidencias de implementación
- `cd extension && npm run typecheck`: OK (0 errores).
- `cd extension && npm run test`: **10 archivos, 63 tests en verde**.
- `cd extension && npm run build`: OK (`dist/video-sync.content.js` 23.48 kB).
- `cd extension && npm run audit:manifest`: `[OK] Manifest V3 audit passed: Stood Dub v1.0.0 (16 files in dist/)`.
- Nota de compatibilidad: `extension/src/shared/health.ts` parsea tanto las claves reales del servidor `{ min, typical, max }` en `expected_latency_s` como `{ min_s, typical_s, max_s }`.
- Validación manual: confirmada por el usuario en YouTube con perfil `gpu-quality`.
