# Plan de Implementación — Fase 28: Mejoras de UX en producción — Nombre del audio compartido y altura fija de sugerencias (Android)

## Tareas

1. **Diseñar e implementar el generador de nombres legibles en `SharedAudioStorage`**
   - Actualizar `AudioFileStorage.createOutputFile` en `android/app/src/main/java/com/quantizity/stoodKeyboard/audio/SharedAudioStorage.kt` para aceptar el texto base (p. ej. `suggestedText: String = ""`, manteniendo `targetLanguageCode: String` o reemplazándolo de forma limpia según los callers existentes).
   - Extraer una función pura y testeable (p. ej. `SharedAudioStorage.buildFriendlyBaseName(text: String, maxLength: Int = 40): String`) que:
     - Elimine caracteres de control, saltos de línea y caracteres prohibidos en sistemas de archivos (`/ \ : * ? " < > |`) sustituyéndolos por espacio.
     - Conserve letras y dígitos Unicode (`Char.isLetterOrDigit()`) y separadores seguros (espacios, guiones simples cuando estén entre palabras), descartando puntuación sobrante en los bordes (`.`, `,`, `!`, `?`, `…`, comillas).
     - Colapse espacios múltiples en uno solo y recorte a `maxLength` (~40 caracteres) priorizando no partir la última palabra cuando existan espacios (y recorte limpio por código/carácter en idiomas CJK sin espacios).
     - Devuelva `"Audio"` si tras sanear no queda ningún carácter válido.
   - Resolver colisiones en `sharedDir` generando `"$baseName.$M4A_EXTENSION"`, `"$baseName (2).$M4A_EXTENSION"`, `"$baseName (3).$M4A_EXTENSION"`, etc., sin prefijo `stood_` ni *timestamp*.
   - Verificar que `pruneOldFiles` sigue funcionando correctamente con nombres arbitrarios terminados en `.m4a` y ordenados por `lastModified()`.

2. **Conectar `textToSpeak` en `VoiceTranslationPipeline` y revisar la propagación en compartición**
   - Actualizar `VoiceTranslationPipeline.kt` para pasar `textToSpeak` al invocar `audioFileStorage.createOutputFile(...)`.
   - Revisar `AudioShareHelper.kt` (`buildShareIntent`, `ClipData.newRawUri`) y `KeyboardAudioSender.kt` (`commitContent` / `ACTION_SEND`) para confirmar que `FileProvider.getUriForFile` expone el `DISPLAY_NAME` legible correctamente con espacios y caracteres Unicode, y que no queda ningún fallback con prefijo `stood_` expuesto innecesariamente al usuario.

3. **Fijar la altura de `KeyboardSuggestionStrip` y de los paneles inline en `KeyboardView`**
   - Modificar `KeyboardSuggestionStrip` en `android/app/src/main/java/com/quantizity/stoodKeyboard/ime/ui/KeyboardSuggestionStrip.kt`:
     - Eliminar el `if (suggestions.isEmpty()) return` para que siempre renderice el `Surface` con `.fillMaxWidth().height(SUGGESTION_STRIP_HEIGHT)` (`36.dp`), incluso cuando no haya sugerencias o estén ocultas.
     - Cuando `suggestions.isEmpty()`, renderizar la banda vacía de forma limpia (sin separadores ni elementos clicables ni `contentDescription` engañosa si está vacía).
     - Exponer `SUGGESTION_STRIP_HEIGHT` (p. ej. `internal val SUGGESTION_STRIP_HEIGHT = 36.dp`) para reutilizar la constante exacta en `KeyboardView`.
   - Modificar `KeyboardView.kt` en `android/app/src/main/java/com/quantizity/stoodKeyboard/ime/ui/KeyboardView.kt`:
     - En `KeyboardPanelMode.KEYBOARD`, renderizar siempre `KeyboardSuggestionStrip` pasando `emptyList()` cuando `uiState.compositionState.isSensitiveField` sea `true` o `uiState.layoutMode != KeyboardLayoutMode.ALPHABET`, y `uiState.suggestions` en caso contrario.
     - En `KeyboardPanelMode.LANGUAGE_PICKER` y `KeyboardPanelMode.VOICE_PROFILE_PICKER`, pasar `height = KEYBOARD_BODY_HEIGHT + SUGGESTION_STRIP_HEIGHT` para que la altura total del teclado IME sea idéntica en todos los modos y nunca provoque saltos de pantalla en la app anfitriona.
   - Revisar `KeyboardInlinePanels.kt` para confirmar que ambos paneles se adaptan limpiamente a la nueva altura sin recortes ni espacios desproporcionados.

4. **Ampliar el texto guía de grabación de voz (`VoiceProfileSamples` y `VoiceRecorderSheet`)**
   - Actualizar `VoiceProfileSamples.recordingGuideFor(language)` en `android/app/src/main/java/com/quantizity/stoodKeyboard/ui/screens/profiles/VoiceProfileSamples.kt` para los 9 idiomas (`ES`, `EN`, `FR`, `DE`, `PT`, `IT`, `ZH`, `JA`, `KO`) con textos naturales y fonéticamente variados pensados para leerse en **~10–14 segundos** (aprox. 35–45 palabras en idiomas con espacios y duración equivalente en `ZH`/`JA`/`KO`), manteniendo siempre margen cómodo respecto al límite de `20 s` (`AudioConfig.MAX_RECORDING_DURATION_MS`).
   - Revisar `VoiceRecorderSheet.kt` y ampliar `minLines` / `maxLines` del `OutlinedTextField` del texto guía (p. ej. `minLines = 3`, `maxLines = 6`) para que todo el párrafo sea legible de un vistazo durante la grabación.

5. **Actualizar la versión de la app Android**
   - Editar `android/app/build.gradle.kts` para subir:
     - `versionCode = 3`
     - `versionName = "1.0.1"`

6. **Escribir y actualizar tests unitarios**
   - Ampliar `SharedAudioStorageTest.kt` cubriendo:
     - Frases normales con espacios y tildes/ñ (ej. `"¡Hola, buenos días!"` → `"Hola buenos días.m4a"`).
     - Textos largos (> 40 caracteres) recortados limpiamente sin partir palabras.
     - Caracteres prohibidos (`/\:*?"<>|`), emojis/símbolos puros, saltos de línea y espacios múltiples.
     - Escrituras CJK (chino/japonés/coreano) sin espacios.
     - *Fallback* a `"Audio.m4a"` cuando el texto está vacío o solo contiene símbolos.
     - Colisiones sucesivas (`"Hola.m4a"`, `"Hola (2).m4a"`, `"Hola (3).m4a"`) y funcionamiento de `pruneOldFiles`.
   - Actualizar `VoiceTranslationPipelineTest.kt` verificando que se pasa el texto traducido/sintetizado (`textToSpeak`) a `AudioFileStorage.createOutputFile` (y el texto original cuando no hubo traducción).
   - Añadir test unitario para `VoiceProfileSamples.recordingGuideFor` verificando que todos los idiomas soportados devuelven una guía más larga y no vacía (p. ej. número mínimo de palabras en idiomas occidentales y de caracteres en CJK).
   - Revisar y añadir/actualizar tests unitarios de estado del teclado (por ejemplo en `KeyboardInputControllerTest.kt` o un test dedicado de constantes/layout de sugerencias) verificando el comportamiento con sugerencias vacías, campos sensibles y altura invariante.

7. **Ejecutar validaciones automatizadas y preparar verificación manual**
   - Ejecutar `cd android && ./gradlew testDebugUnitTest` y `cd android && ./gradlew lintRelease`.
   - Comprobar `git status --short` y `git diff --stat` para confirmar que los cambios se limitan al alcance de la Fase 28.
   - Registrar los resultados y facilitar los pasos de prueba manual en dispositivo físico en `validation.md`.
