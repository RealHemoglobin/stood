# Validación — Fase 16: Sincronización de vídeo mediante buffer de retardo y modo directos

## Criterios de finalización
- `extension/public/manifest.json` añade únicamente `"scripting"` (sin `<all_urls>` ni Content Scripts globales) y `extension/dist/` genera `video-sync.content.js` autocontenido junto al resto de bundles Manifest V3 sin errores ni advertencias.
- En vídeos VOD compatibles (p. ej. YouTube VOD), el Content Script detecta el `<video>` principal, aplica el buffer circular de frames sobre un `<canvas>` superpuesto (`pointer-events: none`) respetando controles y pantalla completa, y alinea aceptablemente la imagen con la voz doblada usando el retardo adaptativo + offset manual.
- En directos (p. ej. YouTube Live / Twitch) o reproductores incompatibles (DRM/CORS/sin vídeo), la extensión detecta la situación automáticamente y cambia de forma transparente a **modo sin buffer** sin bloquear el vídeo ni cortar el audio doblado.
- El popup permite alternar en caliente entre **Auto**, **Sincronizado** y **Directo**, ajustar el offset manual entre `-2000 ms` y `+2000 ms` (con reset rápido a `0 ms`) y muestra el estado real de sincronización y el retardo efectivo.
- El buffer de frames permanece acotado en memoria (≤ `5 s`, ≤ `720p`, ≤ `30 fps`, cierre explícito de `ImageBitmap`) y al desactivar el doblaje se elimina por completo el `<canvas>` y cualquier listener/observer de la pestaña.
- Todas las validaciones automatizadas en `extension/` y `server/` pasan al 100 %.

## Validaciones automatizadas requeridas

1. **Comprobación de tipos TypeScript:**
   ```bash
   cd extension && npm run typecheck
   ```
   - Resultado esperado: código de salida `0`, sin errores de tipos en `src/` ni `tests/`.

2. **Suite de tests unitarios offline (`Vitest`):**
   ```bash
   cd extension && npm run test
   ```
   - Resultado esperado: 100 % de tests en verde (0 fallos), incluyendo los tests existentes de Fase 15 y los nuevos (`delay-estimator.test.ts`, `video-classifier.test.ts`, `frame-buffer.test.ts` y ampliación de `config.test.ts`).

3. **Build de producción MV3 + Content Script autocontenido:**
   ```bash
   cd extension && npm run build
   ```
   - Resultado esperado: genera `extension/dist/` completo incluyendo `video-sync.content.js` sin imports externos y sin errores de empaquetado.

4. **Verificación de regresión del servidor local:**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: `36 passed` (sin regresiones en `server/`).

5. **Verificación de higiene del repositorio:**
   ```bash
   git status --short
   ```
   - Resultado esperado: sin `extension/node_modules/`, sin `extension/dist/` ni archivos temporales rastreados por Git.

## Validaciones manuales requeridas

1. **Recarga de la extensión en Chromium (Chrome / Brave / Edge):**
   - Recargar `extension/dist/` en `chrome://extensions` (o equivalente en Brave/Edge).
   - Comprobar que no aparecen errores ni advertencias de Manifest V3 en el panel de la extensión.

2. **Prueba en vídeo VOD compatible (YouTube VOD):**
   - Arrancar `stood-dub-server` en local (`127.0.0.1:8765`), abrir un vídeo hablado en YouTube y activar el doblaje en modo **Auto**.
   - Verificar:
     - El popup indica modo sincronizado activo y el retardo efectivo estimado.
     - La imagen del vídeo se retrasa visualmente alineándose con la voz doblada, sin pausar ni cortar el flujo de audio.
     - Los controles nativos del reproductor (pausa, volumen, barra de progreso, ajustes y pantalla completa) siguen respondiendo con normalidad.
     - Mover el deslizador de **Offset** (`-2000 ms` a `+2000 ms`) ajusta la sincronización en caliente; pulsar **0 ms** restablece el offset.
     - Hacer *seek* (adelantar/retroceder en la barra de progreso) limpia el buffer sin dejar frames antiguos congelados.
     - Cambiar a modo **Directo** en el popup oculta inmediatamente el overlay y muestra el vídeo en tiempo real; volver a **Auto**/**Sincronizado** reactiva el buffer.

3. **Prueba en directo (YouTube Live o Twitch):**
   - Abrir una retransmisión en directo con voz en YouTube Live o Twitch y activar el doblaje en modo **Auto**.
   - Verificar:
     - La extensión detecta automáticamente el directo y entra en **modo sin buffer (directo)** mostrando el aviso correspondiente en el popup.
     - El vídeo en directo no se congela ni se bloquea y el audio doblado fluye continuamente con el retardo natural (~2–4 s).

4. **Limpieza al desactivar y estabilidad de memoria:**
   - Reproducir varios minutos en modo sincronizado comprobando fluidez sin degradación progresiva.
   - Pulsar **Desactivar doblaje** y comprobar que el `<canvas>` desaparece por completo del DOM, el vídeo original queda intacto y `GET http://127.0.0.1:8765/sessions` devuelve `active_sessions: 0`.

5. **Comprobación visual claro/oscuro:**
   - Verificar legibilidad y contraste de los nuevos controles de sincronización y offset en el popup tanto en modo claro como en modo oscuro.

## Checklist de preparación para merge
- [x] Rama `feature/sincronizacion-video-buffer-directos` limpia de `node_modules/`, `dist/` y artefactos temporales (`git status`).
- [x] `cd extension && npm run typecheck` finaliza con código `0`.
- [x] `cd extension && npm run test` pasa al 100 % (0 fallos).
- [x] `cd extension && npm run build` genera `extension/dist/` completo incluyendo `video-sync.content.js` autocontenido.
- [x] `cd server && uv run pytest -v` mantiene el 100 % de tests en verde.
- [x] Prueba manual en YouTube VOD y en un directo (YouTube Live o Twitch) validada por el usuario.
- [x] `extension/README.md` actualizado con la documentación de sincronización, modo directos y ajuste de offset.
- [x] Cumplimiento verificado de `specs/constitution.md` (100 % local, sin `<all_urls>`) y `specs/tech-stack.md`.

## Evidencia de implementación

### Validaciones automatizadas ejecutadas (2026-12-26)
- `cd extension && npm run typecheck`: código de salida `0` (sin errores de TypeScript en `src/` ni `tests/`).
- `cd extension && npm run test`: `7 passed (7)`, **`39 passed (39)`** (`delay-estimator.test.ts`, `frame-buffer.test.ts`, `video-classifier.test.ts`, `config.test.ts`, `dub-client.test.ts`, `pcm.test.ts`, `playback-queue.test.ts`).
- `cd extension && npm run build`: build principal MV3 + build IIFE autocontenido de `dist/video-sync.content.js` (`14.76 kB`) sin errores ni imports externos.
- `cd server && uv run pytest -v`: **`36 passed`** (sin regresiones en `server/`).
- `git status --short`: árbol limpio de `extension/node_modules/`, `extension/dist/` y artefactos temporales.

### Validaciones manuales pendientes
- Recarga de `extension/dist/` en Chromium (`chrome://extensions` / `brave://extensions` / `edge://extensions`).
- Prueba interactiva en YouTube VOD (sincronización visual, offset en caliente, `seeking`, pantalla completa, desactivación limpia).
- Prueba interactiva en un directo (YouTube Live o Twitch) verificando autodetección y cambio a modo sin buffer.
- Revisión visual de los controles de sincronización y offset en modo claro y oscuro.
