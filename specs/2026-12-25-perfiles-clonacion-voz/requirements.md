# Requisitos — Fase 3: Grabación de voz, perfiles y clonación local

## Contexto
Esta especificación corresponde a la **Fase 3** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Sobre la arquitectura base de Fase 1 (`android/`, módulo `:app`, `com.quantizity.stoodKeyboard`, ABI `arm64-v8a`) y la integración nativa de `neutts-mini-1` de Fase 2 (`libneutts.so` + `libstood_tts_jni.so` + `NeuTtsEngine` + `AndroidAudioPlayer`), el objetivo de esta fase es permitir al usuario grabar su propia voz o importar un archivo de audio existente, codificarlo localmente en un perfil de voz `.mtv` con `neutts_voice_create_ex`, gestionar múltiples perfiles en almacenamiento privado y probar su voz clonada en los 9 idiomas soportados.

## Alcance
- **Permiso de micrófono y grabador de audio local (`AudioRecord`):**
  - Declarar `android.permission.RECORD_AUDIO` en `AndroidManifest.xml` y solicitarlo en tiempo de ejecución desde la pantalla de grabación (manejando denegación y opción para abrir ajustes del sistema).
  - Implementar `AndroidAudioRecorder` bajo `audio/` usando `android.media.AudioRecord` en PCM 16-bit mono (16 kHz, `AudioConfig.REFERENCE_SAMPLE_RATE_HZ`, compatible con el rango 8–192 kHz de `neutts_voice_create_ex`).
  - Exponer un indicador reactivo de nivel de entrada (amplitud RMS/pico normalizada `0f..1f`) y cronómetro en vivo durante la grabación.
  - Ofrecer un texto guía de 5–15 segundos (con selector de idioma de grabación entre los idiomas soportados y frases guía predefinidas de duración óptima ~6–10 s, además de permitir editar el texto guía si el usuario quiere leer otra frase), respetando el límite máximo de 20 s de `neutts_voice_create_ex`.
  - Permitir escuchar la grabación capturada antes de guardarla y volver a grabar si el usuario no está satisfecho.
- **Importación de archivo de audio existente como referencia vocal:**
  - Permitir seleccionar un archivo de audio del dispositivo mediante el selector nativo del sistema (`ActivityResultContracts.OpenDocument` / Storage Access Framework, sin requerir permisos amplios de almacenamiento).
  - Soportar `.wav` y formatos comprimidos habituales de Android (`.m4a`, `.mp3`, `.ogg`, `.flac`), decodificándolos localmente a PCM mono (`FloatArray` / `ShortArray` + `sampleRateHz`) mediante un decodificador propio basado en `android.media.MediaExtractor` + `android.media.MediaCodec` (con lectura directa opcional para WAV PCM sin compresión), sin añadir librerías externas.
  - Solicitar al usuario el **nombre del perfil**, el **idioma del audio** y la **transcripción exacta** de lo que dice el clip (requisito de `neutts_voice_create_ex` y `neutts_voice_open`), validando que la duración no exceda el límite permitido (~20 s) y permitiendo preescuchar el audio importado antes de crear el perfil.
- **Codificación local de voces `.mtv` (extensión del puente JNI y motor TTS):**
  - Ampliar `stood_tts_jni.cpp`, `NeuTtsNativeBridge` y `TtsEngine` para exponer `neutts_voice_create_ex` (`nativeCreateVoice`), recibiendo muestras mono `float` en `[-1, 1]`, frecuencia de muestreo, idioma, transcripción, ruta de `neutts-voice-encoder-q8_0.gguf` y ruta de salida `.mtv`, devolviendo la máscara de advertencias de calidad (`NEUTTS_VOICE_WARN_*`).
  - Ampliar `NeuTtsModelStorage` para localizar y extraer `neutts-voice-encoder-q8_0.gguf` desde `assets/neutts/` a `filesDir/neutts/` (o leerlo si se subió vía `adb push`). La ausencia de `neutts-voice-encoder-q8_0.gguf` **no debe bloquear** la carga del motor ni la síntesis con perfiles/voces `.mtv` ya existentes; en su lugar, al intentar crear/clonar un perfil nuevo se mostrará un aviso claro y accionable indicando el fichero faltante.
  - Traducir las advertencias devueltas por `neutts_voice_create_ex` (`SHORT`, `LONG`, `EDGE_NOISE`, `TIMING`, `TRANSCRIPT`, `NOISY`, `PHONE`, `ECHO`) a mensajes legibles para el usuario tras crear el perfil (la voz se guarda igualmente y el usuario puede probarla o regrabar).
  - Ampliar `TtsEngine.synthesize(...)` para aceptar una referencia de voz explícita (`VoiceReference`: ruta `.mtv`, transcripción e idioma de referencia) y reutilizar `neutts_voice_open` solo cuando cambie la voz activa.
- **Gestión de perfiles de voz en almacenamiento privado:**
  - Persistir los ficheros `.mtv` generados por el usuario en almacenamiento privado de la app (`filesDir/profiles/<profileId>.mtv`) y sus metadatos (`id`, `name`, `mtvFileName`, `languageCode`, `transcript`, `durationMs`, `createdAtEpochMs`, `qualityWarnings`, `source`) en `filesDir/profiles/profiles.json` usando `org.json` (sin añadir nuevas dependencias al stack).
  - Persistir el identificador del perfil activo por defecto (`activeVoiceProfileId`) en Jetpack DataStore (`AppSettings` / `SettingsRepository`).
  - Soportar CRUD completo desde la pestaña **Perfiles** (`VoiceProfilesScreen`):
    - **Crear** perfil (desde grabación o importación de archivo).
    - **Listar** perfiles propios + sección diferenciada de voces de ejemplo integradas (`Carmen`, `Amelia`) de solo lectura.
    - **Seleccionar por defecto** cualquier perfil propio (o volver a una voz de ejemplo integrada si el usuario lo desea).
    - **Renombrar** perfiles propios (con validación de nombre no vacío).
    - **Eliminar** perfiles propios (con confirmación, borrado del `.mtv` en disco y reasignación automática del perfil activo a otro perfil propio o fallback a voz de ejemplo si no queda ninguno).
- **Convivencia con voces de ejemplo y prueba rápida de voz clonada:**
  - Mantener `carmen.mtv` y `amelia.mtv` como voces integradas de solo lectura / fallback cuando el usuario no tiene un perfil propio activo.
  - Cuando el usuario tiene un perfil propio seleccionado por defecto, utilizar ese perfil tanto en la **prueba rápida de `Perfiles`** como en la pestaña **`Inicio` (`HomeScreen`)** para sintetizar en cualquiera de los 9 idiomas soportados (`SupportedLanguage`), mostrando claramente qué voz está activa.
  - Incluir en `VoiceProfilesScreen` un panel/diálogo de **Prueba rápida** que permita elegir idioma entre los 9 soportados (con frases de ejemplo por idioma, editables), pulsar **Probar voz** y escuchar el resultado con el timbre del perfil seleccionado (mostrando latencia de síntesis y botón **Detener**).
- **Tests unitarios y documentación:**
  - Añadir tests unitarios (JUnit 5 + MockK) cubriendo el repositorio de perfiles (`VoiceProfileRepository` + serialización JSON + borrado/fallback), `NeuTtsEngine` con `createVoice` y `VoiceReference`, `NeuTtsModelStorage` con `neutts-voice-encoder-q8_0.gguf`, decodificación/validación de audio y `VoiceProfilesViewModel` / `HomeViewModel`.
  - Actualizar `android/README.md` documentando la descarga y colocación de `neutts-voice-encoder-q8_0.gguf` junto con el resto de pesos de `neutts-mini-1`.

## Fuera de alcance
- Traducción automática on-device con Google ML Kit (Fase 4).
- Codificación de audio de salida a `.m4a`/`.ogg` y compartición vía `FileProvider` / `Intent.ACTION_SEND` (Fase 5).
- Implementación del teclado Android `InputMethodService` (Fases 6 y 7).
- Flujo de onboarding guiado y descarga automática de `neutts-voice-encoder-q8_0.gguf` desde la app (Fase 8).
- Transcripción automática (STT) del audio importado dentro de la app Android (no forma parte del stack de Producto 1; la transcripción de clips importados se introduce manualmente).
- Importación directa de archivos `.mtv` precompilados externos.
- Internacionalización completa a los 8 idiomas objetivo (Fase 9).

## Decisiones
1. **Importación de audio y transcripción:** Se soportan `.wav`, `.m4a`, `.mp3`, `.ogg` y `.flac` decodificados localmente con `MediaExtractor` + `MediaCodec` (más lectura directa para WAV PCM), pidiendo al usuario idioma y transcripción del clip antes de invocar `neutts_voice_create_ex`.
2. **Convivencia con voces integradas (`Carmen`, `Amelia`):** Se mantienen como voces de ejemplo de solo lectura y fallback automático si no hay un perfil propio activo. Al seleccionar un perfil propio como predeterminado, se utiliza tanto en la prueba rápida de `Perfiles` como en `Inicio` para sintetizar en cualquiera de los 9 idiomas.
3. **Persistencia de perfiles y provisión del encoder:** Los metadatos se guardan en `filesDir/profiles/profiles.json` usando `org.json` (cero dependencias nuevas), los archivos `.mtv` en `filesDir/profiles/`, y `activeVoiceProfileId` en Jetpack DataStore. `neutts-voice-encoder-q8_0.gguf` se provee en `assets/neutts/` o `filesDir/neutts/` siguiendo el mismo patrón que backbone/decoder, mostrando aviso claro si falta sin bloquear la síntesis con voces ya creadas.
4. **Criterio de validación:** Compilación `assembleDebug`, tests unitarios `testDebugUnitTest`, `lintDebug` y verificación manual en dispositivo físico `arm64-v8a` en **modo avión** (grabar voz en menos de 1 minuto, importar un audio existente, renombrar/seleccionar/eliminar perfiles y escuchar frases sintetizadas en español e inglés con la voz clonada).

## Restricciones
- **Privacidad (Local-First):** Grabación, decodificación, creación de `.mtv`, almacenamiento de perfiles y síntesis 100 % locales en el dispositivo. No añadir `INTERNET` ni enviar audio fuera del teléfono.
- **Gobernanza del stack (`specs/tech-stack.md`):** Usar únicamente APIs estándar de Android (`AudioRecord`, `AudioTrack`, `MediaExtractor`, `MediaCodec`, `org.json`, Storage Access Framework), Android NDK/CMake/JNI (`neutts.h`), Jetpack Compose Material 3, Jetpack DataStore, Kotlin Coroutines, JUnit 5 y MockK. Sin nuevas librerías externas.
- **Requisitos técnicos de `neutts_voice_create_ex`:**
  - Audio mono en `float` normalizado `[-1, 1]`, frecuencia entre 8 000 y 192 000 Hz, máximo 20 s de habla (recomendado 5–15 s; óptimo 5–8 s).
  - Requiere `neutts-voice-encoder-q8_0.gguf` (solo durante la llamada de creación) y una transcripción no vacía en el idioma del audio.
- **Hilos y estabilidad:** Toda grabación (`AudioRecord`), decodificación (`MediaExtractor`/`MediaCodec`), codificación `.mtv` (`neutts_voice_create_ex`) y I/O en disco deben ejecutarse fuera del hilo principal (`Dispatchers.IO` / `Dispatchers.Default`), liberando determinísticamente `AudioRecord`, `MediaExtractor` y `MediaCodec` incluso ante cancelación o error.
- **Compatibilidad:** `minSdk 26`, `targetSdk 35`, `compileSdk 35`, ABI `arm64-v8a`.

## Entregables
- Permiso `RECORD_AUDIO` en `android/app/src/main/AndroidManifest.xml`.
- Extensión nativa JNI en `android/app/src/main/cpp/stood_tts_jni.cpp` (`nativeCreateVoice` sobre `neutts_voice_create_ex`).
- Actualización de contratos y motor TTS:
  - `domain/tts/` (`VoiceReference`, `VoiceCreationResult`, `VoiceQualityWarning`, actualización de `TtsEngine`).
  - `data/tts/` (`NeuTtsNativeBridge`, `NeuTtsModelStorage` con soporte opcional para `neutts-voice-encoder-q8_0.gguf`, `NeuTtsEngine`).
- Componentes de audio en `audio/`:
  - `AndroidAudioRecorder.kt` (`AudioRecord` PCM 16-bit mono con nivel de audio en tiempo real y límite de duración).
  - `AndroidAudioFileDecoder.kt` (decodificador local `.wav`/`.m4a`/`.mp3`/`.ogg`/`.flac` con `MediaExtractor` + `MediaCodec` a PCM mono).
- Capa de perfiles de voz:
  - `domain/model/VoiceProfile.kt` y `domain/repository/VoiceProfileRepository.kt`.
  - `data/repository/LocalVoiceProfileRepository.kt` (almacenamiento en `filesDir/profiles/` + `profiles.json` con `org.json`).
  - `activeVoiceProfileId` en `AppSettings`, `AppPreferencesDataSource` y `DataStoreSettingsRepository`.
  - Registro en `di/AppContainer.kt`.
- UI completa de perfiles y conexión con `Inicio`:
  - `ui/screens/profiles/VoiceProfilesViewModel.kt`, `VoiceProfilesScreen.kt` y diálogos/hojas de grabación, importación, renombrado y prueba rápida.
  - Actualización de `HomeViewModel.kt` y `HomeScreen.kt` para sintetizar con el perfil de voz activo y mostrar su nombre.
  - Textos en `android/app/src/main/res/values/strings.xml`.
- Tests unitarios (JUnit 5 + MockK) bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/`.
- Documentación actualizada en `android/README.md` sobre `neutts-voice-encoder-q8_0.gguf`.

## Supuestos abiertos
- Se asume que `neutts-voice-encoder-q8_0.gguf` se descarga desde el mismo repositorio Hugging Face de `neuphonic/neutts-mini-1` (tras aceptar la licencia) y se coloca en `android/app/src/main/assets/neutts/` o en `filesDir/neutts/` vía `adb push`, al igual que el backbone y el decoder en la Fase 2.
