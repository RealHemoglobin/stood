# Plan de Implementación — Fase 2: Integración nativa de NeuTTS Mini 1 (NDK/JNI)

## Enfoque técnico
- **Compilación desacoplada y reproducible del motor nativo:** Un script en `android/scripts/build-neutts-android.sh` compila `neuphonic/neutts` para `arm64-v8a` y deposita `neutts.aar` (con soporte Prefab, `libneutts.so` y `neutts.h`) en `android/app/libs/neutts.aar` y `neutts-data/` en `android/app/src/main/assets/neutts/neutts-data/` (ambas rutas ignoradas en Git).
- **Puente JNI fino y seguro:** El módulo `:app` habilita `buildFeatures { prefab = true }` y `externalNativeBuild.cmake` para compilar `libstood_tts_jni.so`, que enlaza contra `neutts::neutts` y traduce entre la C API (`neutts.h`) y Kotlin con manejo explícito de handles nativos (`Long`) y errores descriptivos.
- **Extracción lazy de modelo a `filesDir`:** `NeuTtsModelStorage` comprueba si los pesos cuantizados (`neutts-mini-1`), la voz de referencia de prueba y `neutts-data/` ya existen en `filesDir/neutts/`; si no, intenta copiarlos desde `assets/neutts/` en un hilo de I/O. Si tampoco existen en assets ni en `filesDir` (p. ej. falta `adb push`), devuelve un estado claro de "pesos faltantes" con la ruta esperada.
- **Reproducción PCM sin dependencias externas:** `AndroidAudioPlayer` utiliza `android.media.AudioTrack` (PCM 16-bit o float mono a la frecuencia devuelta por el motor) para reproducir el buffer sintetizado de forma cancelable.
- **UI reactiva en `Inicio`:** `HomeViewModel` gestiona el ciclo de vida del motor, la selección de idioma, el texto de entrada, la medición de latencia (`System.nanoTime()` / `measureTimedValue`) y la reproducción, exponiendo un `StateFlow<HomeUiState>` a `HomeScreen`.

## Tareas numeradas

1. **Preparar `.gitignore` y script reproducible de compilación de `libneutts.so` (`neutts.aar`)**
   - Actualizar `.gitignore` en la raíz del repositorio para ignorar `android/app/libs/neutts.aar`, `android/app/src/main/assets/neutts/`, y directorios temporales de compilación (p. ej. `android/.neutts-build/`).
   - Crear `android/scripts/build-neutts-android.sh`:
     - Verificar herramientas requeridas (`git`, `cmake`, `ANDROID_NDK` o detección automática en `$ANDROID_HOME/ndk/` priorizando `r28+` e indicando el comando `sdkmanager` si hace falta actualizar desde NDK 27).
     - Clonar/actualizar `https://github.com/neuphonic/neutts.git` (con submódulos `ggml`) en un directorio temporal ignorado.
     - Ejecutar `runtime/scripts/build_android.sh` para `arm64-v8a`.
     - Copiar los artefactos resultantes (`neutts.aar` a `android/app/libs/` y `neutts-data/` a `android/app/src/main/assets/neutts/neutts-data/`).
   - Ejecutar el script en el entorno local para verificar la generación real de `neutts.aar` e inspeccionar la cabecera `neutts.h` generada para alinear con exactitud las firmas C en la tarea 3.

2. **Configurar Gradle (`:app`) para NDK, CMake y Prefab**
   - Actualizar `android/app/build.gradle.kts`:
     - Activar `buildFeatures { prefab = true }`.
     - Añadir `externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }`.
     - Configurar `androidResources { noCompress += listOf("gguf", "mtv", "wav", "bin", "dat") }` (o equivalente) para optimizar el tamaño y la lectura/extracción de pesos desde assets.
     - Incluir `implementation(files("libs/neutts.aar"))` (verificando además un mensaje claro si `neutts.aar` aún no fue generado con el script).
   - Confirmar que se mantiene `ndk { abiFilters += listOf("arm64-v8a") }` y que no se introducen permisos de red en `AndroidManifest.xml`.

3. **Implementar el puente nativo C/C++ (CMake + JNI)**
   - Crear `android/app/src/main/cpp/CMakeLists.txt` enlazando `stood_tts_jni` contra `neutts::neutts` y `log`.
   - Crear `android/app/src/main/cpp/stood_tts_jni.cpp` (o `.c`) con las funciones JNI para `NeuTtsNativeBridge`:
     - `nativeCreate(modelDir: String, dataDir: String, voicePath: String, threads: Int): Long` (ajustado a la API exacta de `neutts.h` tras la tarea 1).
     - `nativeSynthesize(handle: Long, text: String, languageCode: String): ShortArray` (o `FloatArray` convertido a PCM 16-bit).
     - `nativeGetSampleRate(handle: Long): Int`.
     - `nativeDestroy(handle: Long)`.
     - Propagación segura de errores nativos (códigos o excepciones `IllegalStateException`/`RuntimeException` con mensaje legible, sin fugas de memoria ni `SIGSEGV` ante handles nulos).

4. **Definir contratos de dominio TTS y capa de almacenamiento/motor en `data/tts/`**
   - En `domain/tts/`:
     - Crear `TtsEngineState` (`Uninitialized`, `PreparingAssets`, `LoadingModel`, `Ready`, `Synthesizing`, `MissingAssets(expectedDir, missingFiles)`, `Error(message)`).
     - Crear `SynthesisResult(pcm16: ShortArray, sampleRateHz: Int, synthesisTimeMs: Long, audioDurationMs: Long)`.
     - Crear la interfaz `TtsEngine` (`state: StateFlow<TtsEngineState>`, `initialize()`, `synthesize(text: String, language: SupportedLanguage): Result<SynthesisResult>`, `release()`).
   - En `data/tts/`:
     - Crear `NeuTtsNativeBridge` (interfaz + implementación `JniNeuTtsNativeBridge` con `System.loadLibrary("stood_tts_jni")`) para desacoplar las llamadas JNI y permitir tests unitarios con MockK.
     - Crear `NeuTtsModelStorage` para localizar y validar los archivos requeridos (`neutts-data/`, pesos GGUF de `neutts-mini-1` y voz de referencia de prueba) en `filesDir/neutts/`, extrayéndolos desde `AssetManager` (`assets/neutts/`) cuando existan en el APK y aún no estén en `filesDir`.
     - Implementar `NeuTtsEngine` sincronizando acceso concurrente (`Mutex`), midiendo el tiempo real de síntesis en milisegundos, calculando la duración del audio resultante y gestionando la liberación limpia de recursos nativos.

5. **Implementar reproductor PCM local (`AudioPlayer`) y conectar `AppContainer`**
   - En `audio/AudioConfig.kt`: ampliar el contrato `AudioPlayer` con operaciones claras (`play(pcm16: ShortArray, sampleRateHz: Int, onCompleted: () -> Unit)`, `stop()`, `isPlaying`).
   - Crear `audio/AndroidAudioPlayer.kt` usando `android.media.AudioTrack` (`USAGE_MEDIA`, `CONTENT_TYPE_SPEECH`, `ENCODING_PCM_16BIT`, `CHANNEL_OUT_MONO`) en modo estático/streaming seguro en hilo de fondo, asegurando parada limpia antes de reproducir un nuevo clip.
   - Registrar `ttsEngine: TtsEngine` y `audioPlayer: AudioPlayer` en `di/AppContainer.kt` (`DefaultAppContainer`).

6. **Integrar la pantalla mínima de prueba en `HomeScreen` y `HomeViewModel`**
   - Crear `ui/screens/home/HomeViewModel.kt` con estado `HomeUiState` (estado del motor, texto de entrada, idioma seleccionado, estado de reproducción, última latencia en ms, duración del audio y mensaje de error/guía).
   - Actualizar `ui/screens/home/HomeScreen.kt` y `ui/navigation/StoodApp.kt` (pasando las dependencias desde `AppContainer`) para mostrar:
     - Tarjeta de estado del motor nativo `neutts-mini-1` (con botón de reintentar / recargar si faltan pesos o hubo error).
     - Campo `OutlinedTextField` para escribir el texto a sintetizar (con frase de prueba por defecto).
     - Selector compacto de idioma (`SupportedLanguage`) mediante `FilterChip` o menú desplegable Material 3.
     - Botón principal **Sintetizar y reproducir** y acción **Detener** cuando haya reproducción activa.
     - Tarjeta de resultados mostrando el tiempo de síntesis en ms y la duración del audio generado.
   - Añadir todos los textos visibles a `android/app/src/main/res/values/strings.xml` (sin textos hardcodeados).

7. **Escribir tests unitarios (JUnit 5 + MockK)**
   - `NeuTtsModelStorageTest`: verificar detección de archivos faltantes, validación cuando ya existen en `filesDir` y extracción correcta cuando se proveen desde assets (usando `@TempDir` y `AssetManager` mockeado/abstracción de origen).
   - `NeuTtsEngineTest`: verificar transiciones de `TtsEngineState`, medición de `synthesisTimeMs` y `audioDurationMs`, manejo de errores nativos y llamada a `nativeDestroy` en `release()` usando MockK sobre `NeuTtsNativeBridge`.
   - `HomeViewModelTest`: verificar inicialización del motor, flujo exitoso de síntesis + reproducción con actualización de latencia, validación de texto vacío y manejo de errores usando `StandardTestDispatcher` y MockK.

8. **Documentación local y validación completa en dispositivo físico**
   - Actualizar `android/README.md` con:
     - Requisitos de NDK/CMake y ejecución de `android/scripts/build-neutts-android.sh`.
     - Cómo descargar los pesos de `neuphonic/neutts-mini-1` desde Hugging Face (previa aceptación de licencia) y colocarlos en `android/app/src/main/assets/neutts/` o subirlos vía `adb push` a `/data/user/0/com.quantizity.stoodKeyboard/files/neutts/`.
   - Ejecutar `assembleDebug`, `testDebugUnitTest`, `lintDebug` y la prueba real en dispositivo físico `arm64-v8a` en **modo avión** siguiendo `validation.md`.
   - Registrar la evidencia completa (comandos, resultados y latencia medida en dispositivo) en `validation.md`.
