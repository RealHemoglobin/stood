# Validación — Fase 2: Integración nativa de NeuTTS Mini 1 (NDK/JNI)

## Criterios de finalización
- `libneutts.so` (`neutts.aar`) se compila de forma reproducible para `arm64-v8a` mediante `android/scripts/build-neutts-android.sh` y se enlaza vía Prefab con el puente JNI propio (`libstood_tts_jni.so`) compilado por CMake.
- Ningún binario pesado (`neutts.aar`, `libneutts.so`, pesos `.gguf` ni muestras de voz) queda versionado en Git (`.gitignore` lo excluye correctamente).
- La app extrae automáticamente los pesos cuantizados de `neutts-mini-1`, `neutts-data/` y la voz de referencia desde `assets/neutts/` a `filesDir/neutts/` (o los lee si se cargaron manualmente vía `adb push`), mostrando un estado claro si faltan.
- En la pestaña **Inicio**, el usuario puede escribir texto, seleccionar idioma, pulsar **Sintetizar y reproducir**, escuchar el audio generado en CPU y ver el tiempo de síntesis en milisegundos.
- La síntesis y reproducción funcionan al **100 % en modo avión (sin internet)** en un dispositivo físico Android `arm64-v8a` sin crashes ni bloqueos de UI.
- El proyecto compila sin errores y supera todos los tests unitarios JUnit 5 + MockK.

## Validaciones automatizadas requeridas
Ejecutar con `ANDROID_HOME` y JDK 21 activos (tras generar `neutts.aar` con el script de compilación nativa):

1. **Compilación nativa de `neutts.aar` (`arm64-v8a`):**
   ```bash
   ./android/scripts/build-neutts-android.sh
   ```
   - Resultado esperado: generación sin errores de `android/app/libs/neutts.aar` y `android/app/src/main/assets/neutts/neutts-data/`.

2. **Compilación de APK debug con puente JNI (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL`, compilación CMake de `libstood_tts_jni.so` sin errores y empaquetado de `libneutts.so` + `libstood_tts_jni.so` en `arm64-v8a` dentro de `android/app/build/outputs/apk/debug/app-debug.apk`.

3. **Tests unitarios (JUnit 5 + MockK):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todos los tests existentes de Fase 1 más los nuevos tests de `NeuTtsModelStorage`, `NeuTtsEngine` y `HomeViewModel` en verde.

4. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`).

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)
1. **Verificación del dispositivo y librerías nativas en el APK:**
   ```bash
   adb devices
   adb shell getprop ro.product.cpu.abi
   unzip -l android/app/build/outputs/apk/debug/app-debug.apk | grep -E "lib/(arm64-v8a)/lib(neutts|stood_tts_jni)\.so"
   ```
   - Confirmar dispositivo autorizado `arm64-v8a` y presencia de ambas librerías `.so` en el APK.

2. **Instalación con pesos locales de `neutts-mini-1` y activación de modo avión:**
   ```bash
   cd android && ./gradlew installDebug
   ```
   - Activar **Modo avión** (Wi-Fi y datos móviles desactivados) en el teléfono físico.
   - Abrir la app (`adb shell am start -n com.quantizity.stoodKeyboard/.MainActivity`).

3. **Comprobación funcional 100 % offline en pantalla `Inicio`:**
   - Verificar que la app extrae/carga los pesos locales sin bloquear la UI y pasa a estado **Listo**.
   - Introducir una frase en español (y otra en inglés), pulsar **Sintetizar y reproducir** y comprobar:
     - Se escucha audio audible y coherente por el altavoz del teléfono.
     - Se muestra en pantalla el tiempo de síntesis en milisegundos.
     - No aparecen excepciones fatales ni errores JNI en `adb logcat`.
   - Probar el botón **Detener** durante la reproducción y repetir una segunda síntesis consecutiva para verificar estabilidad y ausencia de fugas o bloqueos.

4. **Comprobación de estado sin pesos (manejo de errores):**
   - Limpiar datos de la app o probar en un entorno sin pesos en `assets/neutts/` ni `filesDir/neutts/` (si procede) y confirmar que la UI muestra un mensaje claro indicando que faltan los pesos en lugar de cerrarse inesperadamente.

## Checklist de preparación para merge
- [x] Rama `feature/integracion-nativa-neutts-mini` limpia de binarios pesados (`git status` no incluye `neutts.aar`, `.so`, `.gguf` ni archivos de audio de prueba).
- [x] `./android/scripts/build-neutts-android.sh` genera `neutts.aar` de forma reproducible.
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito.
- [x] `cd android && ./gradlew lintDebug` finaliza sin errores críticos.
- [x] Prueba real en dispositivo físico `arm64-v8a` en **modo avión** superada: audio audible generado en CPU y latencia medida mostrada en pantalla (incluyendo japonés `ja` tras añadir `japanese/`).
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (sin permisos de internet ni dependencias no aprobadas; telemetría nativa desactivada con `NEUTTS_TELEMETRY_DEFAULT=-1` y `options.telemetry = 0`).
- [x] `android/README.md` actualizado con instrucciones claras de NDK, build nativo y pesos `neutts-mini-1`.

## Evidencia de implementación
- **Android NDK:** instalado `ndk/28.2.13676358` en `$ANDROID_HOME/ndk/`.
- **Compilación de `neutts.aar` (`./android/scripts/build-neutts-android.sh`):** `OK` en 1m6s. Generado `android/app/libs/neutts.aar` (8,6 MB, `arm64-v8a`, 3 niveles CPU: `baseline`, `a11`, `a13`, alineamiento 16 KB, telemetría desactivada: `default -1, URL none`), `assets/neutts/neutts-data/` y voces de prueba `carmen.mtv` y `amelia.mtv`.
- **Pesos locales `neutts-mini-1` (SHA-256 verificado con `get_models.sh --cpu-only --japanese`):**
  - `neutts-backbone-q8_0.gguf` (52 MB)
  - `neutts-decoder-q8_0.gguf` (24 MB)
  - `japanese/` (9 archivos, 103 MB)
- **Salida de `cd android && ./gradlew assembleDebug testDebugUnitTest lintDebug`:** `BUILD SUCCESSFUL in 11s` (53 actionable tasks: 36 executed, 17 up-to-date).
  - APK (`android/app/build/outputs/apk/debug/app-debug.apk`): contiene `lib/arm64-v8a/libneutts.so` (10 332 408 B), `lib/arm64-v8a/libstood_tts_jni.so` (337 072 B), `assets/neutts/neutts-data/` y `assets/neutts/voices/{amelia,carmen}.mtv`.
  - Tests unitarios: **15/15 superados** (0 fallos, 0 errores):
    - `DataStoreSettingsRepositoryTest`: 2/2
    - `NeuTtsEngineTest`: 3/3
    - `NeuTtsModelStorageTest`: 3/3
    - `SupportedLanguageTest`: 2/2
    - `HomeViewModelTest`: 3/3
    - `SettingsViewModelTest`: 2/2
  - Lint: informe generado en `android/app/build/reports/lint-results-debug.html` sin errores críticos.
- **Verificación en dispositivo físico `arm64-v8a` (`SM-S938B`, Android 17):**
  - Arranque confirmado en `adb logcat`: `I StoodTtsJni: Modelo NeuTTS abierto (version=2.0.1, threads=4)`.
  - Corregido drenado de `AudioTrack` (`MODE_STREAM`) en `AndroidAudioPlayer.kt` tras detectar que `track.release()` cortaba el buffer antes de reproducirse.
  - Añadido diccionario japonés `japanese/` en `assets/neutts/japanese/` con extracción automática en `NeuTtsModelStorage.kt`.
  - **Validación manual confirmada por el usuario:** audio audible y síntesis operativa (incluyendo japonés `ja`), Fase 2 dada por completada.
