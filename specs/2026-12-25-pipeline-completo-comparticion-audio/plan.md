# Plan de Implementación — Fase 5: Pipeline completo en app y compartición de audio

## Enfoque técnico
- **Orquestación desacoplada en dominio:** Un caso de uso `VoiceTranslationPipeline` en `domain/pipeline/` coordina `TranslationService`, `TtsEngine`, `AudioEncoder` y `SharedAudioStorage`. Recibe un callback `onStageChanged(PipelineStage)` para informar de cada etapa (`TRANSLATING` → `SYNTHESIZING` → `ENCODING`) y respeta la cancelación cooperativa de coroutines (`ensureActive()`), limpiando cualquier archivo temporal parcial si se cancela o falla.
- **Codificación nativa `.m4a` sin librerías externas:** `AndroidAacAudioEncoder` implementa `AudioEncoder` usando `MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)` (perfil `AACObjectLC`, bitrate `64_000` bps, mono, `sampleRateHz` del `SynthesisResult`) junto con `MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)`. Convierte el `ShortArray` PCM 16-bit a bytes little-endian, alimenta los buffers de entrada en chunks y drena todos los buffers de salida hasta `BUFFER_FLAG_END_OF_STREAM`, ignorando buffers `BUFFER_FLAG_CODEC_CONFIG` al escribir al muxer y liberando ambos recursos en `finally`.
- **Caché compartida segura para apps de terceros:** `SharedAudioStorage` escribe los `.m4a` en `cacheDir/shared_audio/` con nombre `stood_<lang>_<timestamp>.m4a` y ejecuta una limpieza determinista conservando los últimos `5` archivos más recientes (y eliminando los más antiguos o mayores de 24 h), evitando borrar el archivo mientras WhatsApp o Telegram leen el `content://` URI.
- **Vista previa fiel al archivo final:** `AndroidAudioFilePlayer` (basado en `MediaPlayer`) reproduce directamente el archivo `.m4a` generado y publica `AudioPlaybackState(isPlaying, positionMs, durationMs)` mediante un bucle ligero de sondeo en coroutine mientras reproduce, verificando de paso que el `.m4a` codificado es válido y reproducible.
- **UI de `Inicio` clara y autocontenida:** `HomeViewModel` y `HomeScreen` se renuevan para ofrecer el flujo completo en una sola pantalla (selector origen Auto/Manual → destino con intercambio, selector de perfil de voz activo, campo de texto, progreso por etapa con botón cancelar, tarjeta de resultado con texto traducido, reproductor con barra de progreso y botón **Compartir audio** vía `FileProvider` + `Intent.ACTION_SEND`).

## Tareas numeradas

1. **Configurar `FileProvider` y utilidades de almacenamiento y compartición**
   - Crear `android/app/src/main/res/xml/file_paths.xml` declarando `<cache-path name="shared_audio" path="shared_audio/" />`.
   - Registrar `<provider android:name="androidx.core.content.FileProvider" ... />` en `android/app/src/main/AndroidManifest.xml` con `authorities="${applicationId}.fileprovider"`, `exported="false"` y `grantUriPermissions="true"`.
   - Crear `audio/SharedAudioStorage.kt` con interfaz `AudioFileStorage` e implementación `SharedAudioStorage(baseDir: File, maxRetainedFiles: Int = 5, maxFileAgeMs: Long = 24h, clockMs: () -> Long)`:
     - `createOutputFile(targetLanguageCode: String): File` (crea el directorio si no existe y devuelve un nombre único `stood_<lang>_<timestamp>.m4a`).
     - `pruneOldFiles(excludeFile: File? = null)` (elimina archivos que superen la antigüedad máxima o el límite de `maxRetainedFiles`, conservando siempre los más recientes y el excluido).
     - `deleteFile(file: File)` (limpieza inmediata si falla o se cancela una codificación).
   - Crear `audio/AudioShareHelper.kt` para construir el `Intent.ACTION_SEND` (tipo `audio/mp4`, `FileProvider.getUriForFile`, `EXTRA_STREAM`, `ClipData.newRawUri`, `FLAG_GRANT_READ_URI_PERMISSION`) y lanzarlo con `Intent.createChooser`, manejando `ActivityNotFoundException` sin crash.

2. **Implementar codificación `.m4a` (AAC-LC) con `MediaCodec` + `MediaMuxer`**
   - Completar el contrato `AudioEncoder` y el modelo `EncodedAudio(file: File, sizeBytes: Long, durationMs: Long, mimeType: String, encodingTimeMs: Long)` en `audio/AudioConfig.kt`.
   - Crear `audio/AndroidAacAudioEncoder.kt` implementando `AudioEncoder`:
     - Validar entradas (`pcm16.isNotEmpty()`, `sampleRateHz > 0`).
     - Extraer helper puro `pcm16ToLittleEndianBytes(pcm16: ShortArray): ByteArray` (y cálculo de duración/timestamps en microsegundos) para poder cubrirlo con tests unitarios en JVM.
     - Configurar `MediaFormat.createAudioFormat(MIMETYPE_AUDIO_AAC, sampleRateHz, 1)` con `KEY_AAC_PROFILE = AACObjectLC`, `KEY_BIT_RATE = 64_000` y `KEY_MAX_INPUT_SIZE`.
     - Alimentar el `MediaCodec` por bloques con `presentationTimeUs` exacto basado en muestras procesadas, iniciar `MediaMuxer` al recibir `INFO_OUTPUT_FORMAT_CHANGED` y escribir cada muestra codificada hasta `BUFFER_FLAG_END_OF_STREAM`.
     - Ejecutar en `Dispatchers.IO`, comprobar `currentCoroutineContext().ensureActive()` durante el bucle, liberar `MediaCodec`/`MediaMuxer` en `finally` y borrar el archivo parcial ante cualquier excepción o cancelación.

3. **Implementar reproductor de vista previa de archivos `.m4a`**
   - Definir en `audio/AudioFilePlayer.kt`:
     - `data class AudioPlaybackState(val filePath: String? = null, val isPlaying: Boolean = false, val positionMs: Long = 0L, val durationMs: Long = 0L)`
     - Interfaz `AudioFilePlayer` con `val playbackState: StateFlow<AudioPlaybackState>`, `fun playOrResume(file: File): Result<Unit>`, `fun pause()`, `fun seekTo(positionMs: Long)`, `fun stop()`, `fun release()`.
   - Implementar `AndroidAudioFilePlayer` sobre `MediaPlayer` con `AudioAttributes` (`USAGE_MEDIA`, `CONTENT_TYPE_SPEECH`), actualización periódica de `positionMs` mientras reproduce, reinicio limpio al finalizar (`OnCompletionListener`) y liberación segura de recursos en `stop()` / `release()`.

4. **Implementar el orquestador del pipeline en `domain/pipeline/`**
   - Crear `domain/pipeline/PipelineStage.kt` (`TRANSLATING`, `SYNTHESIZING`, `ENCODING`).
   - Crear `domain/pipeline/GeneratedVoiceAudio.kt` con todos los datos del resultado (texto original, texto sintetizado/traducido, `sourceLanguage`, `targetLanguage`, `wasAutoDetected`, `wasTranslated`, `voiceProfileName`, `audioFile`, `fileSizeBytes`, `audioDurationMs`, `translationTimeMs`, `synthesisTimeMs`, `encodingTimeMs`).
   - Crear `domain/pipeline/VoiceTranslationPipeline.kt`:
     - Recibir `TranslationService`, `TtsEngine`, `AudioEncoder` y `AudioFileStorage`.
     - Método `suspend fun execute(text: String, sourceLanguage: SupportedLanguage?, targetLanguage: SupportedLanguage, voiceProfile: VoiceProfile?, onStageChanged: (PipelineStage) -> Unit = {}): Result<GeneratedVoiceAudio>`.
     - Flujo:
       1. Validar texto no vacío y estado `Ready` del motor TTS.
       2. Si `sourceLanguage == null` o `sourceLanguage != targetLanguage`: emitir `TRANSLATING` y llamar a `translationService.translate(...)`; si `sourceLanguage == targetLanguage`, omitir traducción (`wasTranslated = false`, `translationTimeMs = 0L`).
       3. Comprobar cancelación (`ensureActive()`), emitir `SYNTHESIZING` y llamar a `ttsEngine.synthesize(text = textToSpeak, language = targetLanguage, voiceReference = voiceProfile?.toVoiceReference())`.
       4. Comprobar cancelación, emitir `ENCODING`, reservar archivo vía `audioFileStorage.createOutputFile(targetLanguage.code)` y llamar a `audioEncoder.encodePcmToM4a(...)`.
       5. Si la codificación tiene éxito, ejecutar `audioFileStorage.pruneOldFiles(excludeFile = outputFile)` y devolver `Result.success(GeneratedVoiceAudio(...))`.
       6. Si falla o se cancela durante/tras crear el archivo, eliminar el archivo parcial con `audioFileStorage.deleteFile(outputFile)` y propagar `CancellationException` si fue cancelación.

5. **Registrar los nuevos componentes en `AppContainer` y renovar `HomeViewModel` y `HomeScreen`**
   - Registrar en `di/AppContainer.kt`: `audioFileStorage`, `audioEncoder`, `audioFilePlayer`, `voiceTranslationPipeline`.
   - Actualizar `ui/screens/home/HomeViewModel.kt`:
     - Exponer en `HomeUiState`: estado del motor TTS, `inputText`, `sourceLanguage: SupportedLanguage?` (`null` = Detectar automáticamente), `targetLanguage: SupportedLanguage` (por defecto `EN`), `availableProfiles: List<VoiceProfile>`, `activeVoiceProfile: VoiceProfile?`, `currentStage: PipelineStage?`, `generatedAudio: GeneratedVoiceAudio?`, `playbackState: AudioPlaybackState`, `errorMessage: String?`, `missingLanguagePacks: Set<SupportedLanguage>`.
     - Acciones: `onInputTextChanged`, `onSourceLanguageSelected`, `onTargetLanguageSelected`, `onSwapLanguages`, `onVoiceProfileSelected` (actualizando `SettingsRepository`), `generateAudio` (guardando el `Job` activo), `cancelGeneration`, `togglePlayback`, `seekPlayback`, `stopPlayback`, `initializeEngine`.
     - Al generar un nuevo audio o limpiar el ViewModel, detener cualquier reproducción activa y cancelar jobs en curso; en `onCleared()`, liberar `audioFilePlayer`.
   - Actualizar `ui/screens/home/HomeScreen.kt` (y crear `ui/screens/home/AudioPreviewCard.kt` para mantener el archivo limpio y modular):
     - Tarjeta de estado del motor (solo visible cuando no está `Ready` o en versión compacta).
     - Selector de idiomas (`Origen [Detectar / 9 idiomas]` ⇄ `Destino [9 idiomas]`) y selector compacto de **Perfil de voz activo**.
     - Campo de texto multilínea y botón principal **"Traducir y generar audio"** (o **"Generar audio"** si `sourceLanguage == targetLanguage`) con barra/indicador de etapa (`Traduciendo…`, `Sintetizando voz…`, `Codificando .m4a…`) y botón **Cancelar**.
     - Si faltan paquetes de idioma, mostrar aviso claro con los idiomas faltantes y un botón **"Ir a Idiomas"** que navega a la pestaña `Idiomas`.
     - Tarjeta `AudioPreviewCard` cuando `generatedAudio != null`: muestra el texto traducido (con badge de idioma detectado si aplica), controles play/pause + slider/barra de progreso + tiempo actual/duración, métricas compactas (latencias y tamaño en KB) y botón **"Compartir audio"** que dispara `AudioShareHelper.shareAudio(context, audioFile)`.
   - Actualizar `ui/navigation/StoodApp.kt` (inyectar las dependencias del `AppContainer` en `HomeViewModel` y pasar callback `onNavigateToLanguages`) y añadir todas las cadenas visibles a `android/app/src/main/res/values/strings.xml`.

6. **Escribir tests unitarios (JUnit 5 + MockK)**
   - `SharedAudioStorageTest`: creación de archivos únicos en subcarpeta `shared_audio`, retención exacta de los últimos N archivos, purga por antigüedad (> 24 h) y preservación del archivo excluido.
   - `AacAudioEncodingUtilsTest`: conversión `pcm16ToLittleEndianBytes`, cálculo de duración y timestamps en microsegundos para distintos tamaños de muestra y frecuencias.
   - `VoiceTranslationPipelineTest`:
     - Flujo completo con traducción + síntesis + codificación y orden exacto de `PipelineStage`.
     - Flujo con autodetección (`sourceLanguage = null`) y propagación de `wasAutoDetected`.
     - Atajo sin traducción cuando `sourceLanguage == targetLanguage`.
     - Fallo por paquetes no descargados (`TranslationException.ModelsNotDownloaded`) sin invocar TTS ni codificador.
     - Fallo en codificación eliminando el archivo temporal parcial.
     - Cancelación cooperativa a mitad del pipeline limpiando recursos.
   - `HomeViewModelTest`: actualizar y ampliar los tests existentes cubriendo selección de idiomas/intercambio, selección de perfil activo, generación exitosa, cancelación, manejo de `ModelsNotDownloaded`, y control de reproducción/vista previa.

7. **Actualizar documentación y ejecutar validación completa**
   - Actualizar `android/README.md` documentando el pipeline completo en `Inicio`, la codificación `.m4a` (AAC-LC) y la compartición con `FileProvider` + `Intent.ACTION_SEND`.
   - Ejecutar `assembleDebug`, `testDebugUnitTest` y `lintDebug`.
   - Realizar la validación manual en dispositivo físico `arm64-v8a` (pipeline completo en modo avión + envío real a WhatsApp y Telegram) y registrar la evidencia en `validation.md`.
