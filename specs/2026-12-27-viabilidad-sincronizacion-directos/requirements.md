# Requisitos — Fase 27: Estudio de viabilidad y sincronización en directos (Twitch / YouTube Live)

## Contexto
Esta especificación corresponde a la **Fase 27** (bloque *Exploración y evolución — Perfiles de Alta Calidad en GPU (Servidor Adaptativo)*) definida en `specs/roadmap.md`.

Tras completar la sincronización VOD de largo retardo (10–20 s) en la Fase 26 mediante un buffer visual comprimido (`Blob` JPEG en `OffscreenCanvas`, acotado a `40 MB` y `480` frames a `20 fps`), los vídeos VOD en perfiles GPU ya mantienen imagen y voz sincronizadas sin desbordar la memoria de la pestaña. Sin embargo, en **retransmisiones en directo** (`Twitch`, `YouTube Live`, streams HLS/LL-HLS), `resolveEffectiveSyncMode` (`extension/src/sync/video-classifier.ts`) fuerza actualmente el modo `"live"` (sin buffer visual) cuando el modo configurado es `"auto"`, y todavía no se ha evaluado formalmente:
- Qué enfoque técnico de buffer visual ofrece mejor equilibrio entre consumo de RAM, carga de CPU/GPU, fluidez y estabilidad en sesiones continuas de directos con retardos de 10–20 s (`OffscreenCanvas` JPEG/WebP de Fase 26 vs. `WebCodecs` `VideoEncoder`/`VideoDecoder` vs. `MediaRecorder`).
- Por qué el control de retardo/DVR nativo del reproductor (p. ej. retroceder 15 s en YouTube Live DVR) **no** introduce por sí solo un desfase entre el audio capturado por `chrome.tabCapture` y el vídeo mostrado, frente a un buffer visual sobre el propio fotograma reproducido.
- Cómo se comportan en la práctica Twitch (sin DVR, LL-HLS, cambios de calidad ABR, anuncios mid-roll/pre-roll, cambios de elemento `<video>`) y YouTube Live (con/sin DVR, cambios de latencia, anuncios, badge `LIVE`) frente a DRM (`mediaKeys`), CORS (`tainted canvas`) y memoria prolongada.

El objetivo de esta fase es realizar el **estudio de viabilidad técnico** con mediciones reales y, sobre sus conclusiones, **implementar en `extension/` el mecanismo viable de sincronización automática en directos compatibles (sin DRM/CORS)** junto con un **fallback limpio y observable** a modo directo cuando una plataforma o stream no sea sincronizable o supere los límites seguros.

## Alcance
- **Estudio de viabilidad técnico y matriz de plataformas (`docs/live-sync-feasibility.md`):**
  - Análisis comparativo de las tres arquitecturas de buffer de vídeo en navegador para 10–20 s en directos continuos (sin nuevas dependencias npm):
    1. **Buffer de fotogramas comprimidos `Blob` (JPEG/WebP vía `OffscreenCanvas.convertToBlob`, base de Fase 26):** medición real de RAM, uso de CPU/GPU, latencia de codificación/decodificación, estabilidad en sesiones largas y comportamiento ante cambios de resolución ABR.
    2. **Buffer de chunks comprimidos con `WebCodecs` (`VideoEncoder` / `VideoDecoder` con GOP/keyframes periódicos en memoria):** evaluación de soporte en Chromium (Linux/Windows), consumo de RAM esperado (inter-frame vs. intra-frame), complejidad de gestión de *keyframes* al recortar la cola circular de 20 s, recuperación ante *reset*/ABR y presión sobre decoders hardware.
    3. **`MediaRecorder` + `MediaSource` (MSE) / `Blob` circular:** evaluación de latencia de segmentación, sobrecarga de remuxing y viabilidad real en Content Scripts.
  - Análisis de **control de DVR/retardo del reproductor** (YouTube Live DVR vs. Twitch sin DVR) explicando técnicamente su interacción con `chrome.tabCapture` y por qué el audio capturado siempre corresponde al punto de reproducción del `<video>`.
  - Matriz de restricciones por plataforma (**Twitch**, **YouTube Live**, **streams HLS/LL-HLS genéricos**): DRM (`mediaKeys`), CORS (`SecurityError` / *tainted canvas*), cambios de resolución ABR, pausas/rebuffering de red, inserción de anuncios y cambios dinámicos de `<video>`.
  - Decisión técnica fundamentada sobre qué motor utilizar en producción (reutilizando/endureciendo el buffer comprimido de Fase 26 o incorporando `WebCodecs` si demuestra ventaja neta y estabilidad superior sin dependencias externas).
- **Soporte de sincronización en directos compatibles en `extension/src/sync/` y `extension/src/content/video-sync.content.ts`:**
  - Actualizar `resolveEffectiveSyncMode` (`extension/src/sync/video-classifier.ts`) para que, si el estudio confirma estabilidad y RAM acotada, el modo `"auto"` **active automáticamente el buffer visual en directos compatibles** (sin `mediaKeys` DRM y sin error de captura CORS/unsupported), manteniendo `isLiveDetected: true` para telemetría/estado y cayendo automáticamente a modo `"live"` (sin retardo visual, audio continuo) ante DRM, CORS, pérdida persistente de captura, *stalls* críticos o si el usuario selecciona explícitamente el modo `"live"`.
  - Endurecer el controlador de sincronización (`extension/src/content/video-sync.content.ts` y `extension/src/sync/frame-buffer.ts`) para las particularidades de retransmisiones en directo:
    - Manejo seguro de **rebuffering / `waiting` / `stalled`** y recuperación tras microcortes de red sin dejar el overlay congelado indefinidamente ni acumular deriva.
    - Manejo limpio de **cambios dinámicos de resolución (ABR)** y cambios de `<video>` (anuncios en Twitch/YouTube Live, cambio de canal) sin errores de `drawImage` ni fugas de memoria.
    - Monitorización y acotación estricta de memoria (`maxBytes`, `maxFrames`, liberación inmediata de `ImageBitmap` / `VideoFrame`) en sesiones continuas, con **fallback automático a modo `"live"`** si el pipeline visual falla de forma sostenida (p. ej. errores repetidos de captura/decodificación o degradación severa de FPS) para nunca bloquear el reproductor ni el audio doblado.
    - Opcionalmente, adaptación del texto de estado en el popup (`extension/src/popup/popup.ts`) únicamente si es necesario distinguir con claridad cuándo un directo está sincronizado vs. en fallback sin retardo (sin añadir controles nuevos ni cambiar el layout).
- **Pruebas unitarias en Vitest (`extension/tests/`):**
  - Actualizar y ampliar `extension/tests/video-classifier.test.ts` cubriendo directos compatibles en modo `"auto"` (Twitch, YouTube Live, HLS), fallback ante DRM/CORS/incompatible y respeto estricto al modo `"live"` manual.
  - Ampliar `extension/tests/frame-buffer.test.ts` (y tests del motor elegido si aplica) cubriendo escenarios de directo continuo: cambios de resolución, microcortes/`waiting`, límites estrictos de memoria en ventanas de 10–20 s y degradación segura.

## Fuera de alcance
- Cambios en el servidor Python (`server/`), instalador (`installer/`) o app Android (`android/`).
- Nuevas dependencias npm en `extension/package.json` o nuevos permisos en `extension/public/manifest.json`.
- Evasión de DRM (`EME` / `mediaKeys`), bloqueo de anuncios en Twitch/YouTube o interceptación de manifiestos HLS/LL-HLS mediante `webRequest`/`declarativeNetRequest`.
- Rediseño del popup de la extensión (se mantiene la UI actual y el selector `Auto / Sincronizado / Directo`).

## Decisiones
1. **Estudio + implementación en la misma fase:** Primero se elabora y valida el análisis técnico comparativo (buffer `Blob` JPEG/WebP de Fase 26 vs. `WebCodecs` vs. `MediaRecorder`, más DVR/CORS/DRM en Twitch y YouTube Live) y a continuación se implementa en `extension/` la solución que demuestre mejor estabilidad y control de RAM sin dependencias externas, junto con un fallback claro.
2. **Modo `Auto` sincronizado en directos compatibles:** Si el estudio confirma estabilidad y memoria acotada, en modo `"auto"` los directos sin DRM ni bloqueo CORS activarán automáticamente el buffer visual (2–4 s en CPU, 10–20 s en GPU) y harán fallback limpio a modo `"live"` (sin retardo visual) ante cualquier restricción (DRM, CORS, errores de captura o elección manual `"live"`).
3. **Motor sin dependencias externas:** Toda comparación e implementación se realiza con APIs nativas del navegador (Chromium MV3), preservando `extension/package.json` y `manifest.json` sin cambios de permisos ni paquetes nuevos.
4. **Criterios de cierre:** Informe `docs/live-sync-feasibility.md` con mediciones reales de RAM y estabilidad + suite automatizada (`typecheck`, `test`, `build`, `audit:manifest`) + validación manual en Chromium (Linux) sobre Twitch y YouTube Live.

## Restricciones
- **Gobernanza de stack (`specs/tech-stack.md`):** No introducir nuevas dependencias npm ni permisos en `manifest.json`. Si se adoptase `WebCodecs` en producción, documentarlo como API estándar de Chromium en `specs/tech-stack.md` si procede tras la decisión técnica.
- **No bloquear nunca el directo ni el audio doblado:** Ante `DRM`, `CORS`, anuncios, cambios de calidad ABR o fallos repetidos de captura/render, el controlador debe ocultar el overlay y conmutar limpiamente a modo `"live"` manteniendo el audio doblado continuo.
- **Presupuesto estricto de memoria:** En directos de 10–20 s en perfil GPU, la memoria del buffer visual debe permanecer estrictamente acotada (≤ 40–48 MB para el buffer de fotogramas y sin crecimiento monotónico del heap/GPU en sesiones prolongadas).
- **Retrocompatibilidad VOD y CPU:** No degradar la sincronización VOD (Fase 16 y Fase 26) ni el comportamiento en perfil `cpu-fast` (2–4 s).

## Entregables
- Documento técnico de viabilidad y mediciones: `docs/live-sync-feasibility.md`.
- Actualización de `extension/src/sync/video-classifier.ts` (política de modo `"auto"` para directos compatibles y motivos de fallback claros).
- Actualización de `extension/src/content/video-sync.content.ts` y `extension/src/sync/frame-buffer.ts` (endurecimiento para directos: `waiting`/`stalled`, cambios de resolución ABR, cambios de `<video>` en anuncios, límites de memoria y fallback automático ante degradación; más el motor elegido en el estudio).
- Ajuste mínimo de mensajes/estado en `extension/src/shared/messages.ts` y `extension/src/popup/popup.ts` solo si es necesario reflejar con claridad el estado de directo sincronizado vs. fallback.
- Tests unitarios actualizados y ampliados en `extension/tests/` (`video-classifier.test.ts`, `frame-buffer.test.ts` y nuevos tests si se introduce algún módulo auxiliar en `extension/src/sync/`).

## Supuestos abiertos
- La elección final entre mantener/optimizar el buffer comprimido `Blob` (JPEG/WebP) de Fase 26 frente a añadir un backend `WebCodecs` para directos de 10–20 s quedará cerrada explícitamente en `docs/live-sync-feasibility.md` tras las pruebas comparativas en Chromium antes de finalizar los cambios en `video-sync.content.ts`.
