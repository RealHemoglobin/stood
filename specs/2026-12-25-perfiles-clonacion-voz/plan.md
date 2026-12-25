# Plan de Implementación — Fase 3: Grabación de voz, perfiles y clonación local

## Enfoque técnico
- **Clonación nativa sobre `neutts_voice_create_ex`:** Se extiende `stood_tts_jni.cpp` con `nativeCreateVoice`, que convierte el audio mono PCM a `float` `[-1, 1]` (o recibe `FloatArray` directamente), invoca `neutts_voice_create_ex` usando `neutts-voice-encoder-q8_0.gguf`, escribe el fichero `.mtv` en `filesDir/profiles/` y devuelve el bitmask `uint32_t` de advertencias (`NEUTTS_VOICE_WARN_*`).
- **Separación de modelos requeridos vs. encoder opcional al arranque:** `NeuTtsModelStorage` extrae también `neutts-voice-encoder-q8_0.gguf` si está disponible en `assets/neutts/`, pero no bloquea `TtsEngineState.Ready` si falta; en su lugar expone la ruta del encoder cuando existe y `TtsEngine.createVoice(...)` devuelve un error descriptivo cuando falta el archivo.
- **Captura y decodificación 100 % SDK Android:**
  - `AndroidAudioRecorder` captura PCM 16-bit mono a 16 kHz con `AudioRecord` en `Dispatchers.IO`, emitiendo nivel RMS normalizado (`StateFlow<Float>`) y duración transcurrida (`StateFlow<Long>`), con parada automática al alcanzar 20 s.
  - `AndroidAudioFileDecoder` lee la `Uri` seleccionada con `ContentResolver`, decodifica WAV PCM directamente o cualquier formato soportado por Android (`.m4a`, `.mp3`, `.ogg`, `.flac`) vía `MediaExtractor` + `MediaCodec`, mezcla a mono si es estéreo, valida duración máxima (20 s) y devuelve `DecodedAudio(pcm16, sampleRateHz, durationMs)`.
- **Persistencia local limpia sin nuevas dependencias:** `LocalVoiceProfileRepository` almacena cada `.mtv` en `filesDir/profiles/<id>.mtv` y el índice en `filesDir/profiles/profiles.json` usando `org.json` (con escritura atómica vía archivo `.tmp` + `renameTo`), mientras `SettingsRepository` (DataStore) persiste `activeVoiceProfileId`.
- **Integración transversal del perfil activo:** Tanto `VoiceProfilesViewModel` (prueba rápida) como `HomeViewModel` (pantalla `Inicio`) resuelven el perfil activo combinando `VoiceProfileRepository` + `SettingsRepository` + voces integradas (`Carmen`, `Amelia`) como fallback de solo lectura, pasando una `VoiceReference` explícita a `TtsEngine.synthesize(...)`.

## Tareas numeradas

1. **Extender el puente nativo JNI (`stood_tts_jni.cpp`) y contratos TTS para clonación y selección de voz**
   - Añadir `Java_com_quantizity_stoodKeyboard_data_tts_JniNeuTtsNativeBridge_nativeCreateVoice` en `android/app/src/main/cpp/stood_tts_jni.cpp`:
     - Recibir `handle`, `encoderPath`, `pcm16: ShortArray` (convertido a `std::vector<float>` en `[-1, 1]`), `sampleRate`, `transcript`, `language`, `outPath`.
     - Validar argumentos y estado del modelo, invocar `neutts_voice_create_ex(...)` y devolver `jint` con el bitmask `out_warnings` (lanzando `IllegalStateException` con `neutts_last_error()` si falla).
   - En `domain/tts/`:
     - Crear `VoiceReference(filePath: String, transcript: String, languageCode: String)`.
     - Crear `VoiceQualityWarning` (enum mapeando los 8 bits `NEUTTS_VOICE_WARN_*`: `SHORT`, `LONG`, `EDGE_NOISE`, `TIMING`, `TRANSCRIPT`, `NOISY`, `PHONE`, `ECHO`) y `VoiceCreationResult(mtvFilePath: String, warnings: Set<VoiceQualityWarning>, creationTimeMs: Long)`.
     - Actualizar `TtsEngine`:
       - Añadir parámetro opcional `voiceReference: VoiceReference? = null` en `synthesize(text, language, voiceReference)`.
       - Añadir `suspend fun createVoice(pcm16: ShortArray, sampleRateHz: Int, transcript: String, language: SupportedLanguage, outputFilePath: String): Result<VoiceCreationResult>`.
       - Añadir `fun isVoiceEncoderAvailable(): Boolean` (o exponerlo en estado/propiedad) para informar en UI si `neutts-voice-encoder-q8_0.gguf` está presente.
   - En `data/tts/`:
     - Actualizar `NeuTtsModelStorage` para extraer y localizar `neutts-voice-encoder-q8_0.gguf` (`VOICE_ENCODER_FILE_NAME`) sin incluirlo en `missingFiles` obligatorios del arranque, exponiendo `encoderFile: File?` en `NeuTtsModelPaths`.
     - Actualizar `NeuTtsNativeBridge` (`createVoice(...)`) y `NeuTtsEngine` para soportar `VoiceReference` explícito (reabriendo `neutts_voice_open` si cambia ruta, transcripción o idioma de referencia) y `createVoice(...)` protegido con `mutex`.

2. **Implementar grabación local (`AudioRecord`) y decodificación de audio importado (`MediaExtractor`/`MediaCodec`)**
   - Añadir `<uses-permission android:name="android.permission.RECORD_AUDIO" />` en `android/app/src/main/AndroidManifest.xml`.
   - En `audio/AudioConfig.kt`: definir contratos claros para `AudioRecorder` (`isRecording`, `amplitudeLevel`, `elapsedMs`, `start()`, `stop(): RecordedAudio?`, `cancel()`) y `AudioFileDecoder` (`decode(uri: Uri): Result<DecodedAudio>`), junto con constantes `MIN_RECOMMENDED_DURATION_MS = 5_000L`, `MAX_RECOMMENDED_DURATION_MS = 15_000L`, `MAX_RECORDING_DURATION_MS = 20_000L`.
   - Implementar `audio/AndroidAudioRecorder.kt` usando `AudioRecord` (`MediaRecorder.AudioSource.VOICE_RECOGNITION` o `MIC`, `16_000 Hz`, `CHANNEL_IN_MONO`, `ENCODING_PCM_16BIT`), acumulando muestras en memoria en `Dispatchers.IO`, calculando amplitud normalizada y liberando el hardware en `finally`.
   - Implementar `audio/AndroidAudioFileDecoder.kt`:
     - Soporte para decodificación de pistas de audio locales mediante `MediaExtractor` + `MediaCodec` (cubriendo `.m4a`, `.mp3`, `.ogg`, `.flac`, `.wav`), convirtiendo multicanal a mono (promedio de canales) y validando duración > 0 y <= 20 s (rechazando clips vacíos o demasiado largos con mensaje claro).
     - Extracción de lógica pura de conversión PCM (mezcla estéreo/multicanal a mono, lectura de cabecera WAV y cálculo de duración/amplitud) a funciones puras testeables sin dependencias de Android.

3. **Implementar modelo de dominio y repositorio local de perfiles de voz + preferencia activa en DataStore**
   - Crear `domain/model/VoiceProfile.kt`:
     - `VoiceProfile(id, name, mtvFilePath, languageCode, transcript, durationMs, createdAtEpochMs, warnings, isBuiltIn, source)` y `VoiceProfileSource` (`RECORDED`, `IMPORTED`, `BUILT_IN`).
     - Extensión `toVoiceReference(): VoiceReference`.
   - Crear `domain/repository/VoiceProfileRepository.kt` con:
     - `profiles: Flow<List<VoiceProfile>>`
     - `suspend fun createProfile(name, pcm16, sampleRateHz, durationMs, transcript, language, source): Result<VoiceProfile>`
     - `suspend fun renameProfile(id: String, newName: String): Result<Unit>`
     - `suspend fun deleteProfile(id: String): Result<Unit>`
   - Implementar `data/repository/LocalVoiceProfileRepository.kt`:
     - Almacenamiento en `filesDir/profiles/` (`<uuid>.mtv` y `profiles.json` escrito de forma atómica).
     - Serialización/deserialización con `org.json.JSONArray`/`JSONObject` (aislada en un parser testeable en JVM).
     - Limpieza de archivos `.mtv` huérfanos o eliminación del `.mtv` cuando se borra un perfil o falla el guardado.
   - Actualizar `AppSettings`, `AppPreferencesDataSource` y `DataStoreSettingsRepository` para persistir `activeVoiceProfileId: String?` (null = fallback automático a voces integradas).
   - Registrar `audioRecorder`, `audioFileDecoder`, `voiceProfileRepository` en `di/AppContainer.kt`.

4. **Construir `VoiceProfilesViewModel` y la UI completa en `VoiceProfilesScreen`**
   - Crear `ui/screens/profiles/VoiceProfilesViewModel.kt` con `StateFlow<VoiceProfilesUiState>`:
     - Lista de perfiles propios + voces integradas (`Carmen`, `Amelia`) derivadas de `NeuTtsModelStorage`, marcando cuál está activo por defecto.
     - Estado del flujo de **Grabación**: idioma de grabación, texto guía sugerido de 5–15 s (editable), estado grabando/detenido, nivel de volumen en vivo (`0f..1f`), temporizador, preescucha con `AudioPlayer`, nombre del perfil y acción Guardar (codificando `.mtv`).
     - Estado del flujo de **Importación**: archivo seleccionado (`Uri` + nombre), audio decodificado + duración, preescucha, selector de idioma del clip, campo de transcripción, nombre del perfil y acción Guardar.
     - Acciones de gestión: seleccionar por defecto, renombrar (diálogo), eliminar (diálogo de confirmación con reasignación automática del activo si se elimina el seleccionado).
     - Estado de **Prueba rápida**: selector del perfil a probar (por defecto el activo), selector de los 9 idiomas (`SupportedLanguage`), texto de prueba sugerido por idioma (editable), botón **Probar voz** / **Detener** y visualización de latencia en ms.
     - Visualización clara de advertencias `VoiceQualityWarning` tras crear un perfil y aviso accionable si falta `neutts-voice-encoder-q8_0.gguf`.
   - Implementar `ui/screens/profiles/VoiceProfilesScreen.kt` (y subcomponentes ordenados en el mismo paquete: `VoiceRecorderSheet.kt`, `VoiceImportDialog.kt`, `VoiceQuickTestSection.kt`) con Material 3, gestión de permiso `RECORD_AUDIO` vía `ActivityResultContracts.RequestPermission` y selector de archivo vía `ActivityResultContracts.OpenDocument` (`arrayOf("audio/*")`).
   - Actualizar `ui/navigation/StoodApp.kt` para inyectar `VoiceProfilesViewModel` en `VoiceProfilesScreen`.

5. **Conectar el perfil de voz activo con la pantalla `Inicio` (`HomeViewModel` y `HomeScreen`)**
   - Actualizar `HomeViewModel` para observar `voiceProfileRepository.profiles` y `settingsRepository.settings` (`activeVoiceProfileId`), resolviendo el perfil activo (o fallback a voz integrada).
   - Pasar `activeVoiceReference` a `ttsEngine.synthesize(...)` al sintetizar desde `Inicio`.
   - Mostrar en `HomeScreen` un indicador compacto de la voz activa actual (nombre del perfil propio o voz de ejemplo integrada) para que el usuario confirme de un vistazo con qué voz está sintetizando.
   - Mover todos los nuevos textos visibles a `android/app/src/main/res/values/strings.xml` (sin literales de UI hardcodeados).

6. **Escribir tests unitarios (JUnit 5 + MockK)**
   - `NeuTtsModelStorageTest`: ampliar tests para comprobar extracción/detección opcional de `neutts-voice-encoder-q8_0.gguf` sin marcar el motor como incompleto si falta el encoder.
   - `NeuTtsEngineTest`: añadir tests para `createVoice(...)` (éxito con warnings decodificados, error cuando falta encoder, propagación de error nativo) y `synthesize(...)` con `VoiceReference` explícito (reapertura de voz al cambiar perfil).
   - `LocalVoiceProfileRepositoryTest`: probar creación (invocando `TtsEngine.createVoice` mockeado), persistencia y recarga desde `profiles.json`, renombrado, validación de nombres vacíos y borrado físico del `.mtv`.
   - `AudioProcessingUtilsTest`: probar mezcla estéreo → mono, cálculo de amplitud RMS normalizada y validación de duración de audio (mínimo/máximo 20 s).
   - `VoiceProfilesViewModelTest` y `HomeViewModelTest`: probar flujos de grabación/importación, selección por defecto, borrado con reasignación de perfil activo, prueba rápida en español e inglés y uso del perfil activo en `HomeViewModel`.

7. **Actualizar documentación y ejecutar validación completa**
   - Actualizar `android/README.md` (y `android/README.en.md` si aplica) indicando cómo descargar y colocar `neutts-voice-encoder-q8_0.gguf` en `assets/neutts/` o `filesDir/neutts/` para habilitar la clonación de voz local.
   - Ejecutar `assembleDebug`, `testDebugUnitTest` y `lintDebug`.
   - Realizar la validación manual completa en dispositivo físico `arm64-v8a` en **modo avión** según `validation.md` y documentar la evidencia obtenida en `validation.md`.
