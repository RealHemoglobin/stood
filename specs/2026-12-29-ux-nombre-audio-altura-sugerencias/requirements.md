# Requisitos — Fase 28: Mejoras de UX en producción — Nombre del audio compartido y altura fija de sugerencias (Android)

## Contexto
Esta especificación corresponde a la **Fase 28** (bloque *Evolución post-publicación — Stood Keyboard (Android)*) definida en `specs/roadmap.md`.

Tras el uso real en producción de **Stood Keyboard v1.0.0**, se han detectado tres fricciones de experiencia de usuario:
1. **Nombre técnico del archivo de audio compartido:** `SharedAudioStorage.createOutputFile` genera actualmente archivos con el patrón `stood_<idioma>_<timestamp>.m4a` (p. ej. `stood_en_1735481234567.m4a`). Al compartir el audio en WhatsApp, Telegram u otras apps de mensajería, el destinatario ve ese nombre técnico poco natural.
2. **Saltos visuales en la altura del teclado:** `KeyboardView` solo renderiza `KeyboardSuggestionStrip` (`36.dp`) cuando `uiState.suggestions.isNotEmpty()` y `!uiState.compositionState.isSensitiveField` en `KeyboardPanelMode.KEYBOARD`, y `KeyboardSuggestionStrip` retorna inmediatamente si la lista está vacía. En consecuencia, cada vez que aparecen o desaparecen sugerencias (o al abrir los paneles inline `LanguagePickerPanel` / `VoiceProfilePickerPanel`), la altura total del IME cambia dinámicamente y provoca saltos en el contenido de la app donde el usuario escribe.
3. **Texto guía de grabación demasiado corto para clonar bien la voz:** Las frases actuales de `VoiceProfileSamples.recordingGuideFor(...)` (unos 18–20 vocablos) se leen en apenas ~5 segundos, lo que deja una muestra demasiado breve y pobre en variedad fonética/prosódica para que `neutts-mini-1` capture bien el timbre vocal (cuando el límite de grabación permitido por `AudioConfig.MAX_RECORDING_DURATION_MS` es de 20 s).

El objetivo de esta fase es resolver estas tres fricciones con cambios quirúrgicos, bien probados y retrocompatibles, dejando la versión `1.0.1` (`versionCode = 3`) lista para validación en dispositivo físico y posterior publicación en Google Play.

## Alcance
- **Nombre amigable del archivo de audio compartido (`SharedAudioStorage`, `AudioFileStorage`, `VoiceTranslationPipeline` y flujo de compartición):**
  - Ampliar el contrato `AudioFileStorage.createOutputFile` (manteniendo un valor por defecto o firma limpia para no romper tests/callers innecesariamente) para recibir el texto sintetizado/traducido (`synthesizedText`, es decir, lo que escucha el destinatario) como base del nombre del archivo `.m4a`.
  - Implementar un generador/saneador determinista de nombre visible a partir del inicio de `synthesizedText`:
    - Conservar letras y dígitos Unicode (tildes, ñ, CJK, etc.) y espacios simples legibles (p. ej. `Hola buenos días.m4a`), eliminando o sustituyendo caracteres no permitidos en nombres de archivo (`/`, `\`, `:`, `*`, `?`, `"`, `<`, `>`, `|`, saltos de línea, caracteres de control y puntuación inicial/final redundante).
    - Colapsar espacios consecutivos y recortar a una longitud máxima razonable (~40 caracteres) respetando límites de palabra cuando sea posible para no cortar palabras a medias (y recorte seguro por caracteres en escrituras sin espacios como `zh`/`ja`).
    - Usar un *fallback* limpio (`Audio.m4a`) cuando el texto esté vacío o no contenga ningún carácter alfanumérico válido tras el saneado.
    - Resolver colisiones en `cacheDir/shared_audio/` con sufijos naturales (`Nombre (2).m4a`, `Nombre (3).m4a`, etc.) en lugar de añadir *timestamps* técnicos.
  - Verificar que `AudioShareHelper` (`FileProvider` + `ClipData`) y `KeyboardAudioSender` (`commitContent` / `ACTION_SEND`) propagan correctamente el nuevo nombre legible (`DISPLAY_NAME` vía `FileProvider` y `ClipData` / `description`) sin problemas de codificación de URIs con espacios o caracteres Unicode.
- **Altura fija de la barra de sugerencias (`KeyboardSuggestionStrip` y `KeyboardView`):**
  - Mantener siempre reservada la banda fija de `36.dp` de `KeyboardSuggestionStrip` mientras el teclado está en `KeyboardPanelMode.KEYBOARD`, mostrando un estado vacío limpio y discreto (sin elementos interactivos ni texto placeholder intrusivo) cuando `suggestions` está vacía, el campo es sensible (`isSensitiveField`) o el layout activo es de símbolos.
  - Ajustar la altura pasada a los paneles inline (`LanguagePickerPanel` y `VoiceProfilePickerPanel`) sumando la altura de la banda de sugerencias (`KEYBOARD_BODY_HEIGHT + SUGGESTION_STRIP_HEIGHT`) para que la altura total del teclado IME permanezca estrictamente constante al abrir/cerrar selectores de idioma o perfiles de voz y al escribir/borrar texto.
- **Texto guía de grabación de voz más largo (`VoiceProfileSamples` y `VoiceRecorderSheet`):**
  - Ampliar las frases guía de lectura en `VoiceProfileSamples.recordingGuideFor(language)` para los **9 idiomas soportados** (`es`, `en`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`), pasando de ~5 s de lectura a un texto natural de **~10–14 segundos** (aprox. 35–45 palabras en idiomas occidentales y longitud hablada equivalente en `zh`/`ja`/`ko`), con variedad fonética y entonación natural y siempre cómodamente por debajo del máximo de `20 s` (`AudioConfig.MAX_RECORDING_DURATION_MS`).
  - Ajustar `OutlinedTextField` en `VoiceRecorderSheet.kt` (`minLines`/`maxLines`, p. ej. `minLines = 3`, `maxLines = 6`) para que el texto guía más largo se lea cómodamente sin scroll incómodo durante la grabación.
- **Incremento de versión y pruebas unitarias:**
  - Incrementar en `android/app/build.gradle.kts` la versión a `versionCode = 3` y `versionName = "1.0.1"`.
  - Añadir/actualizar tests unitarios JVM en `SharedAudioStorageTest`, `VoiceTranslationPipelineTest`, tests de `VoiceProfileSamples` (longitud mínima adecuada para los 9 idiomas) y tests específicos de la lógica/estado de altura fija de la barra de sugerencias y compartición.

## Fuera de alcance
- Generación del build Release firmado (`.aab` / `.apk`) y subida a Google Play (se pospone hasta completar la validación manual en dispositivo físico).
- Cambios en `server/`, `extension/`, `installer/` o en los modelos de IA (`neutts-mini-1`, ML Kit).
- Rediseño visual del teclado, nuevos layouts o cambios en el motor de *swipe typing* (`SwipeTypingEngine`) o sus diccionarios.
- Inclusión de nuevas dependencias en `android/app/build.gradle.kts` o nuevos permisos en `AndroidManifest.xml`.

## Decisiones
1. **Base y formato del nombre de archivo:** Se utiliza el inicio del **texto traducido/sintetizado** (`textToSpeak`), en formato legible con espacios y caracteres Unicode seguros (ej. `Hola buenos días.m4a`, longitud máxima ~40 caracteres), *fallback* limpio `Audio.m4a` si no hay contenido válido y desambiguación de colisiones mediante sufijo ` (2)`, ` (3)`, etc. (sin prefijo `stood_` ni *timestamp* técnico).
2. **Estabilidad total de altura en el IME:** En `KeyboardPanelMode.KEYBOARD` la banda de `36.dp` está siempre presente (vacía si no hay candidatos o en campos sensibles), y en `LANGUAGE_PICKER` / `VOICE_PROFILE_PICKER` la altura del panel incluye esos `36.dp` adicionales para garantizar altura total invariante del contenedor IME.
3. **Versionado de la actualización:** Se actualiza `android/app/build.gradle.kts` a `versionCode = 3` y `versionName = "1.0.1"` dentro de esta fase, sin generar todavía el AAB firmado hasta validar manualmente en dispositivo.
4. **Criterios de cierre:** Suite unitaria (`testDebugUnitTest`), `lintRelease` y validación manual en dispositivo físico verificando el nombre visible en WhatsApp/Telegram y la ausencia de saltos de altura del teclado.

## Restricciones
- **Gobernanza del stack (`specs/tech-stack.md`):** No añadir nuevas librerías ni permisos. Mantener `minSdk 26`, `targetSdk 35`, ABI `arm64-v8a` y funcionamiento 100 % offline.
- **Compatibilidad de URIs y `FileProvider`:** Los nombres con espacios y caracteres Unicode deben abrirse y compartirse correctamente mediante `FileProvider.getUriForFile(...)`, `ACTION_SEND` y `InputConnectionCompat.commitContent` sin lanzar excepciones de ruta ni corrupción de `DISPLAY_NAME`.
- **Privacidad en campos sensibles:** En campos de contraseña o sensibles (`isSensitiveField == true`), la barra de sugerencias debe permanecer completamente vacía y no mostrar ni sugerir texto, conservando únicamente su altura reservada de `36.dp`.
- **Paridad de localización:** Si se modifica o añade algún recurso de texto (en principio no es necesario), debe mantenerse la paridad exacta en los 8 idiomas verificada por `LocalizationResourcesTest`.

## Entregables
- Actualización de `android/app/src/main/java/com/quantizity/stoodKeyboard/audio/SharedAudioStorage.kt` (y contrato `AudioFileStorage`) con saneado Unicode legible, límite de ~40 caracteres, *fallback* `Audio.m4a` y colisiones ` (2)`.
- Actualización de `android/app/src/main/java/com/quantizity/stoodKeyboard/domain/pipeline/VoiceTranslationPipeline.kt` para pasar `textToSpeak` a `audioFileStorage.createOutputFile(...)`.
- Revisión y ajuste (si aplica) de `AudioShareHelper.kt` y `KeyboardAudioSender.kt` para garantizar propagación limpia del nombre visible.
- Actualización de `android/app/src/main/java/com/quantizity/stoodKeyboard/ime/ui/KeyboardSuggestionStrip.kt` y `android/app/src/main/java/com/quantizity/stoodKeyboard/ime/ui/KeyboardView.kt` para altura fija de `36.dp` y altura invariante de paneles inline.
- Actualización de `android/app/src/main/java/com/quantizity/stoodKeyboard/ui/screens/profiles/VoiceProfileSamples.kt` (frases guía de ~10–14 s en los 9 idiomas) y ajuste de líneas visibles en `android/app/src/main/java/com/quantizity/stoodKeyboard/ui/screens/profiles/VoiceRecorderSheet.kt`.
- Actualización de versión en `android/app/build.gradle.kts` (`versionCode = 3`, `versionName = "1.0.1"`).
- Tests unitarios actualizados y ampliados en `android/app/src/test/java/com/quantizity/stoodKeyboard/` (`SharedAudioStorageTest.kt`, `VoiceTranslationPipelineTest.kt`, y tests de altura/comportamiento del IME).

## Supuestos abiertos
- Ninguno. Todas las decisiones de alcance, formato de nombre, comportamiento de altura fija, versionado y validación quedaron cerradas con el usuario.
