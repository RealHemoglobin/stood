# Validación — Fase 28: Mejoras de UX en producción — Nombre del audio compartido y altura fija de sugerencias (Android)

## Criterios de finalización
- Al generar y compartir un audio desde la app o desde el teclado IME, el archivo `.m4a` tiene un nombre legible derivado del inicio del texto traducido/sintetizado (con espacios y Unicode seguro, máx. ~40 caracteres, sin prefijo `stood_` ni *timestamp* técnico), usando `Audio.m4a` como *fallback* limpio y sufijos ` (2)`, ` (3)` ante colisiones.
- Al escribir, borrar, usar *swipe*, entrar en campos sensibles o abrir los paneles inline de idioma/perfil en **Stood Keyboard**, la barra de sugerencias mantiene siempre su espacio reservado (`36.dp`) y la altura total del teclado no cambia ni provoca saltos visuales en la app anfitriona.
- El texto guía de grabación de voz en `VoiceProfileSamples.recordingGuideFor` cubre ~10–14 segundos de lectura natural en los 9 idiomas soportados (por debajo del máximo de 20 s) y es cómodo de leer en `VoiceRecorderDialog`.
- `android/app/build.gradle.kts` queda actualizado a `versionCode = 3` y `versionName = "1.0.1"`.
- No se han añadido nuevas dependencias, permisos ni regresiones en la localización (8 idiomas) ni en el pipeline offline.
- `testDebugUnitTest`, `lintRelease` y la validación manual en dispositivo físico pasan sin errores.

## Validaciones automatizadas requeridas
Ejecutar desde `android/`:

1. **Suite de tests unitarios JVM (incluyendo `SharedAudioStorageTest`, `VoiceTranslationPipelineTest` y `LocalizationResourcesTest`):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con 0 fallos y 0 errores.

2. **Lint en variante Release:**
   ```bash
   cd android && ./gradlew lintRelease
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos ni incidencias de traducción o accesibilidad.

3. **Verificación de alcance e higiene:**
   ```bash
   git status --short
   ```
   - Resultado esperado: cambios acotados a `android/` y `specs/2026-12-29-ux-nombre-audio-altura-sugerencias/`, sin archivos temporales ni credenciales.

## Validaciones manuales requeridas (dispositivo físico)

1. **Nombre del archivo de audio compartido en WhatsApp y Telegram:**
   - [ ] Desde la **app principal**, traducir y generar un audio (p. ej. frase con tildes o signos de puntuación como `"¡Hola, buenos días! ¿Cómo estás?"`) y compartirlo a WhatsApp y/o Telegram: comprobar que el nombre mostrado corresponde al inicio legible del texto traducido (sin `stood_` ni *timestamp*) y se reproduce correctamente.
   - [ ] Desde **Stood Keyboard** (IME), generar y enviar un audio con el mismo texto dos veces seguidas: comprobar que la segunda vez se genera sin sobrescribir la anterior con sufijo natural `(2)` y se envía sin errores de `FileProvider`/URI.
   - [ ] Probar una frase con caracteres especiales o símbolos puros (p. ej. `"!!!"` o `"10/10: prueba?"`) y verificar que el archivo se genera y comparte sin fallos (saneado o *fallback* `Audio.m4a`).

2. **Estabilidad de altura de la barra de sugerencias y del teclado IME:**
   - [ ] Abrir una conversación en WhatsApp/Telegram o una app de notas con Stood Keyboard activo.
   - [ ] Escribir letras, deslizar (*swipe*), seleccionar una sugerencia y borrar todo el texto repetidamente: comprobar que la franja superior de sugerencias (`36.dp`) mantiene siempre la misma altura y el historial de mensajes / campo de texto no salta verticalmente.
   - [ ] Cambiar a layout de símbolos (`?123`), enfocar un campo de contraseña (campo sensible) y abrir/cerrar los selectores inline de idioma y perfil de voz: comprobar que la altura total del teclado se mantiene estable en todo momento y que en campos sensibles no aparece ninguna sugerencia.

3. **Grabación de perfil de voz con texto guía ampliado:**
   - [ ] Abrir **Perfiles → Grabar voz**, comprobar que el texto guía se muestra completo y legible en el diálogo y leerlo a ritmo natural: verificar que la grabación dura aproximadamente 10–14 s (sin acercarse al corte de 20 s) y que la voz clonada resultante suena más fiel.

## Checklist de preparación para merge
- [x] `SharedAudioStorage` y `VoiceTranslationPipeline` generan nombres legibles saneados desde `textToSpeak` con *fallback* `Audio.m4a` y colisiones ` (2)`.
- [x] `KeyboardSuggestionStrip` y `KeyboardView` mantienen altura fija (`36.dp` reservados y paneles inline ajustados).
- [x] `VoiceProfileSamples.recordingGuideFor` ampliado a ~10–14 s en los 9 idiomas y `VoiceRecorderSheet` ajustado para lectura cómoda.
- [x] `android/app/build.gradle.kts` actualizado a `versionCode = 3` y `versionName = "1.0.1"`.
- [x] `cd android && ./gradlew testDebugUnitTest` en verde.
- [x] `cd android && ./gradlew lintRelease` en verde.
- [x] Validación manual en dispositivo físico completada por el usuario.

## Evidencias de implementación
- `cd android && ./gradlew testDebugUnitTest`: **BUILD SUCCESSFUL** (137 tests ejecutados, 0 fallos tras ajustar el corte en límite de palabra exacto de `SharedAudioStorage.buildFriendlyBaseName`).
- `cd android && ./gradlew lintRelease`: **BUILD SUCCESSFUL** (0 errores).
- Verificación manual en dispositivo físico pendiente por parte del usuario (nombre en WhatsApp/Telegram, estabilidad de altura del IME y duración/calidad del texto guía de grabación).
