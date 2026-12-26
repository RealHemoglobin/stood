# Validación — Fase 15: Extensión Chromium MVP (captura y sustitución de audio)

## Criterios de finalización
- La extensión **Manifest V3** en `extension/` compila limpiamente en TypeScript + Vite (`extension/dist/`) sin errores de tipos ni advertencias de Manifest V3.
- Los permisos en `manifest.json` son mínimos y estrictamente locales (`tabCapture`, `offscreen`, `storage`, `activeTab`, `host_permissions` solo para `http://127.0.0.1/*` y `http://localhost/*`).
- La suite de tests unitarios offline (`Vitest`) cubre remuestreo/codificación PCM16 (`16 kHz` / `24 kHz`), cola de reproducción continua, validación de URL local y protocolo WebSocket `/ws/dub`, pasando al 100 %.
- La extensión se carga sin errores en un navegador Chromium (Chrome, Brave o Edge), detecta el estado del servidor local (`GET /health`) y muestra un aviso claro con reintento si el servidor está caído.
- Al activar el doblaje en una pestaña con vídeo (p. ej. YouTube), la extensión silencia (o atenúa según el deslizador `0–100 %`) el audio original, captura el audio en vivo hacia `ws://127.0.0.1:8765/ws/dub` y reproduce de forma continua el audio doblado con la voz clonada del locutor.
- Solo se mantiene 1 pestaña doblada activa a la vez; desactivar el doblaje o cerrar la pestaña capturada libera el `MediaStream`, el `AudioContext`, el WebSocket y el Offscreen Document, dejando `active_sessions == 0` en el servidor local.

## Validaciones automatizadas requeridas

1. **Instalación de dependencias y comprobación de tipos TypeScript:**
   ```bash
   cd extension && npm install && npm run typecheck
   ```
   - Resultado esperado: código de salida `0`, sin errores de tipos en `src/` ni `tests/`.

2. **Suite de tests unitarios offline (`Vitest`):**
   ```bash
   cd extension && npm run test
   ```
   - Resultado esperado: 100 % de tests en verde (0 fallos, 0 errores) cubriendo `pcm.test.ts`, `playback-queue.test.ts`, `config.test.ts` y `dub-client.test.ts`.

3. **Build de producción de la extensión MV3:**
   ```bash
   cd extension && npm run build
   ```
   - Resultado esperado: genera `extension/dist/` con `manifest.json`, `background.js`, `popup.html`, `offscreen.html`, `pcm-capture.worklet.js` e iconos sin errores de empaquetado.

4. **Verificación de regresión del servidor local (Fase 14):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: `36 passed` (sin regresiones en el servidor local).

5. **Verificación de higiene del repositorio:**
   ```bash
   git status --short
   ```
   - Resultado esperado: sin `extension/node_modules/`, sin `extension/dist/` ni archivos temporales rastreados por Git.

## Validaciones manuales requeridas

1. **Carga de la extensión descomprimida en Chromium (Chrome / Brave / Edge):**
   - Abrir `chrome://extensions` (o equivalente en Brave/Edge), activar **Modo desarrollador** y cargar `extension/dist/`.
   - Comprobar que aparece con su icono y sin errores ni advertencias en el panel de errores de la extensión.

2. **Estado con servidor detenido y recuperación:**
   - Con `stood-dub-server` apagado, abrir el popup de Stood Dub.
   - Verificar que muestra estado **Desconectado**, aviso claro de cómo arrancar el servidor y deshabilita/protege el arranque del doblaje.
   - Arrancar el servidor local:
     ```bash
     cd server && HF_HUB_OFFLINE=1 uv run stood-dub-server --host 127.0.0.1 --port 8765 --whisper-model base
     ```
   - Pulsar **Reintentar** en el popup y comprobar que cambia a **Conectado**.

3. **Prueba end-to-end en YouTube (captura, clonación y sustitución de audio):**
   - Abrir un vídeo hablado en inglés en YouTube, seleccionar origen `Inglés` (o `Auto`) → destino `Español` y pulsar **Activar doblaje**.
   - Verificar:
     - El audio original queda silenciado por defecto (`0 %`).
     - El popup indica captura inicial de referencia (~5 s) y pasa a estado **Doblando en vivo**.
     - Tras los primeros segundos se escucha el doblaje continuo en español manteniendo el timbre vocal del locutor, sin cortes abruptos ni solapamientos.
     - Al subir el deslizador de **Volumen original** (p. ej. `20 %`), se escucha el audio original de fondo junto con la voz doblada; al bajarlo a `0 %`, vuelve a silenciarse.
     - Al pulsar **Re-capturar voz**, el servidor vuelve a capturar la referencia vocal sin necesidad de reiniciar la extensión.

4. **Comportamiento multi-pestaña y limpieza de recursos:**
   - Cambiar a otra pestaña mientras el vídeo sigue doblándose y comprobar que el audio doblado continúa sin interrupciones y el popup informa de qué pestaña está activa.
   - Pulsar **Desactivar doblaje** (y repetir cerrando directamente la pestaña de YouTube) y comprobar que:
     - Se restaura/libera la captura (desaparece el indicador azul de pestaña compartida en el navegador).
     - `GET http://127.0.0.1:8765/sessions` devuelve `active_sessions: 0`.

5. **Comprobación visual claro/oscuro:**
   - Verificar legibilidad y contraste del popup en modo claro y modo oscuro del sistema/navegador.

## Checklist de preparación para merge
- [x] Rama `feature/extension-chromium-mvp` limpia de `node_modules/`, `dist/` y artefactos temporales (`git status`).
- [x] `cd extension && npm run typecheck` finaliza con código `0`.
- [x] `cd extension && npm run test` pasa al 100 % (0 fallos).
- [x] `cd extension && npm run build` genera `extension/dist/` completo y válido para Manifest V3.
- [x] `cd server && uv run pytest -v` mantiene el 100 % de tests en verde.
- [x] Prueba manual en navegador Chromium (YouTube/Twitch) con `stood-dub-server` validada por el usuario.
- [x] `extension/README.md` documenta instalación, build, tests y carga en navegador.
- [x] Cumplimiento verificado de `specs/constitution.md` (100 % local en `127.0.0.1`/`localhost`) y `specs/tech-stack.md` (TypeScript + Vite + MV3 + Web Audio API + WebSocket).

## Evidencia de implementación
- **Fecha:** 2026-12-26 (`feature/extension-chromium-mvp`)
- **Typecheck (`cd extension && npm run typecheck`):** código de salida `0`, sin errores de tipos.
- **Tests unitarios offline (`cd extension && npm run test`):** `4 passed (4)`, `19 passed (19)` (`pcm.test.ts`, `playback-queue.test.ts`, `config.test.ts`, `dub-client.test.ts`).
- **Build de producción MV3 (`cd extension && npm run build`):** generado `extension/dist/` con `manifest.json`, `background.js`, `popup.html`, `popup.js`, `assets/popup-*.css`, `offscreen.html`, `offscreen.js`, `pcm-capture.worklet.js`, `chunks/*` e `icons/icon-{16,32,48,128}.png`.
- **Corrección adicional en `server/src/stood_dub/translator.py`:** sustituidos los repositorios Opus-MT con error `404` por repositorios CTranslate2 verificados en Hugging Face para los 9 idiomas (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`) con pivote automático vía `en`, y añadido `shared_vocabulary.json` en `allow_patterns`. Prueba real `it → es` verificada (`'Ciao a tutti, benvenuti nel mio canale!' -> 'Bienvenidos a mi canal.'`).
- **Regresión del servidor local (`cd server && uv run pytest -v`):** `36 passed in 0.31s`.
- **Higiene de Git (`git status --short`):** sin `extension/node_modules/` ni `extension/dist/` rastreados.
- **Verificación manual:** validada por el usuario en navegador Chromium conectado a `stood-dub-server`. Fase 15 marcada como **completada**.
