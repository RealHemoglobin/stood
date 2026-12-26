# Plan de Implementación — Fase 7: Voz traducida y envío directo desde el teclado

## Resumen técnico
Conectar el pipeline local existente (`VoiceTranslationPipeline` + `NeuTtsEngine` + `AudioFilePlayer` + `FileProvider`) con el teclado `StoodInputMethodService` mediante un controlador dedicado y testeable (`KeyboardVoiceController`) y una estrategia de envío en cascada (`KeyboardAudioSender`: `InputConnectionCompat.commitContent` → `Intent.ACTION_SEND` dirigido al paquete activo → `Intent.createChooser`). El teclado mantiene su arranque instantáneo cargando `NeuTtsEngine` únicamente bajo demanda al pulsar generar audio.

---

## Tareas ordenadas

### 1. Persistir par de idiomas en `SettingsRepository` y sincronizar con la app
- Añadir `sourceLanguageCode: String? = null` (null = detección automática) y `targetLanguageCode: String = SupportedLanguage.ENGLISH.code` a `AppSettings`.
- Actualizar `AppPreferencesDataSource`, `SettingsRepository` y `DataStoreSettingsRepository` con métodos `setSourceLanguageCode(code: String?)` y `setTargetLanguageCode(code: String)`.
- Revisar `HomeViewModel` para que lea/persista el par de idiomas seleccionado de forma coherente con `SettingsRepository` (manteniendo compatibilidad con los tests existentes de Fase 5).

### 2. Extender `ImeConnection` y crear `KeyboardAudioSender`
- Extender `ImeConnection` y `AndroidImeConnection` con:
  - `readFullText(maxChars: Int = 2000): String` (lectura segura del texto antes y después del cursor).
  - `clearCurrentText()` (borrado seguro del texto del campo mediante `getTextBeforeCursor`/`getTextAfterCursor` + `deleteSurroundingText`, manejando selección y conexiones nulas sin excepciones).
  - `commitAudioContent(contentUri: Uri, description: String, mimeType: String, editorInfo: EditorInfo?): Boolean` usando `EditorInfoCompat.getContentMimeTypes` + `InputConnectionCompat.commitContent` con `INPUT_CONTENT_GRANT_READ_URI_PERMISSION`.
- Crear `KeyboardAudioSender` (con interfaz `AudioShareLauncher` inyectable para pruebas unitarias) que implemente:
  1. Verificación de MIME soportado (`audio/mp4` o `audio/*`) e intento de `commitAudioContent`.
  2. Fallback a `Intent.ACTION_SEND` con `FileProvider` URI, `FLAG_ACTIVITY_NEW_TASK` y `FLAG_GRANT_READ_URI_PERMISSION`, fijando `setPackage(targetPackageName)` si `targetPackageName` es válido, distinto al de Stood y resuelve en `PackageManager`.
  3. Último fallback a `Intent.createChooser(...)` con `FLAG_ACTIVITY_NEW_TASK` y `FLAG_GRANT_READ_URI_PERMISSION`.
- Reutilizar `AudioShareHelper.buildShareIntent(...)` donde encaje para evitar duplicar la construcción de URI y `ClipData`.

### 3. Diseñar modelos de estado y `KeyboardVoiceController`
- Crear `KeyboardVoiceModels.kt` con:
  - `KeyboardPanelMode` (`KEYBOARD`, `LANGUAGE_PICKER`, `VOICE_PROFILE_PICKER`).
  - `VoicePipelineUiStatus`: `Idle`, `LoadingEngine`, `Processing(stage: PipelineStage)`, `Ready(audio: GeneratedVoiceAudio, isPlayingPreview: Boolean)`, `Error(message: String, canOpenApp: Boolean)`.
  - `KeyboardVoiceUiState` (idioma origen/destino activos, lista de idiomas descargados, perfil de voz activo y perfiles disponibles, `panelMode`, `pipelineStatus`, `isSending`).
  - `AudioSendResult` (`CommittedInline`, `SharedToActiveApp`, `SharedViaChooser`, `Failed(reason: String)`).
- Crear `KeyboardVoiceController` en Kotlin puro (inyectando `SettingsRepository`, `VoiceProfileRepository`, `builtInVoicesProvider`, `LanguageModelManager`, `TtsEngine`, `VoiceTranslationPipeline`, `AudioFilePlayer`, `ImeConnection`, `KeyboardAudioSender` y `CoroutineScope`):
  - Observar `SettingsRepository.settings` y `VoiceProfileRepository.profiles` + voces *built-in* para mantener sincronizados el par de idiomas y el perfil activo.
  - Exponer acciones de selección rápida: `openLanguagePicker()`, `openVoiceProfilePicker()`, `closeInlinePanel()`, `selectSourceLanguage(SupportedLanguage?)`, `selectTargetLanguage(SupportedLanguage)`, `swapLanguages()`, `selectVoiceProfile(VoiceProfile)`.
  - Exponer `onGenerateVoiceAudio(isSensitiveField: Boolean)`:
    - Validar campo no sensible y texto no vacío (`readFullText()`).
    - Cancelar cualquier reproducción de preescucha previa.
    - Si `ttsEngine.state.value !is TtsEngineState.Ready`, emitir `LoadingEngine` y llamar a `ttsEngine.initialize()` bajo demanda.
    - Ejecutar `voiceTranslationPipeline.execute(...)` actualizando etapas (`TRANSLATING`, `SYNTHESIZING`, `ENCODING`) en un `Job` cancelable.
    - Mapear errores (modelo de idioma faltante, texto vacío, motor no listo, fallo genérico) a mensajes claros con `canOpenApp` cuando corresponda.
  - Exponer `onCancelGeneration()`, `onTogglePreviewPlayback()`, `onDiscardGeneratedAudio()`, `onDismissError()`.
  - Exponer `onSendGeneratedAudio(targetPackageName: String?, editorInfo: EditorInfo?)`:
    - Detener preescucha si está activa.
    - Invocar `KeyboardAudioSender.send(...)`.
    - Solo si el resultado es exitoso, llamar a `imeConnection.clearCurrentText()` y reiniciar a `Idle`; si falla, mostrar error y conservar el texto y el audio generado.
  - Exponer `onWindowHidden()` (detiene reproducción de preescucha y cierra paneles inline) y `onDestroy()` (detiene reproducción y cancela trabajos).

### 4. Actualizar `KeyboardTopBar`, crear `KeyboardInlinePanels` e integrar en `KeyboardView`
- Añadir todas las cadenas necesarias en `android/app/src/main/res/values/strings.xml`.
- Actualizar `KeyboardTopBar.kt` para soportar los estados de `VoicePipelineUiStatus`:
  - **Idle:** chips compactos de idioma (`Auto → EN` / `ES → EN`), chip de perfil de voz activo, botón principal **Traducir y generar audio** (habilitado solo cuando `compositionState.isReadyForVoice && !compositionState.isSensitiveField`) y botón discreto de ajustes/abrir app.
  - **LoadingEngine / Processing:** indicador circular compacto, etiqueta de etapa actual y botón **Cancelar**.
  - **Ready:** mini barra de resultado con texto traducido (1 línea con elipsis) + duración, botón **Play/Stop**, botón **Enviar** y botón **Descartar (`✕`)**.
  - **Error:** mensaje conciso con botón opcional **Abrir app** (si `canOpenApp`) y botón cerrar.
- Crear `KeyboardInlinePanels.kt`:
  - `LanguagePickerPanel`: selector compacto de idioma origen (`Auto` + 9 idiomas) y destino (9 idiomas), botón `↔` de intercambio, indicador discreto de estado de descarga del paquete y botón cerrar.
  - `VoiceProfilePickerPanel`: lista compacta seleccionable de perfiles del usuario + voces *built-in*, indicador de perfil activo, acceso rápido a abrir la app para crear/gestionar perfiles y botón cerrar.
- Actualizar `KeyboardView.kt` para recibir `voiceUiState` y callbacks, alternando en el área inferior entre la rejilla QWERTY y el panel inline activo (`LANGUAGE_PICKER` / `VOICE_PROFILE_PICKER`) con altura equivalente a las 4 filas del teclado para evitar saltos de layout.

### 5. Integrar en `StoodInputMethodService`
- Conectar `KeyboardVoiceController` en `StoodInputMethodService.onCreate()` usando las dependencias de `(application as StoodApplication).container` (sin invocar `ttsEngine.initialize()` en `onCreate`).
- Guardar la referencia de `currentInputEditorInfo` (`packageName` y `EditorInfo`) en `onStartInputView` y pasarla al enviar audio.
- Propagar `onWindowHidden()` y `onDestroy()` hacia `KeyboardVoiceController` para detener `AudioFilePlayer` y cancelar corrutinas limpiamente.
- Refrescar el estado de composición en `KeyboardInputController` tras `clearCurrentText()` para que la barra superior vuelva inmediatamente al estado "sin texto".

### 6. Tests unitarios (JUnit 5 + MockK)
- Crear/actualizar tests bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/ime/`:
  - `KeyboardAudioSenderTest`: verifica prioridad `commitContent` cuando MIME es soportado, fallback a `ACTION_SEND` dirigido al paquete activo cuando `commitContent` no aplica o devuelve `false`, fallback a chooser cuando la app activa no acepta `audio/mp4`, y manejo de errores.
  - `KeyboardVoiceControllerTest`: verifica carga bajo demanda de `TtsEngine`, flujo completo `Idle → LoadingEngine → Processing → Ready`, cancelación limpia en vuelo, errores por texto vacío / campo sensible / idioma no descargado, preescucha Play/Stop, envío con limpieza de texto en éxito y conservación en fallo/descarte, y persistencia de idiomas/perfil vía `SettingsRepository`.
- Actualizar tests existentes de `DataStoreSettingsRepository` / `HomeViewModel` si se ven afectados por los nuevos campos de `AppSettings`.

### 7. Documentación y verificación final
- Actualizar `android/README.md` con una sección de **Voz traducida y envío desde el teclado** (requisitos previos, flujo de uso en WhatsApp/Telegram, selectores inline y comportamiento de `commitContent` / `ACTION_SEND`).
- Ejecutar las validaciones automatizadas (`assembleDebug`, `testDebugUnitTest`, `lintDebug`) y completar la validación manual en dispositivo físico `arm64-v8a` siguiendo `validation.md`.
