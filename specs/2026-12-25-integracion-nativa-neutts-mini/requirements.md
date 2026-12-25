# Requisitos — Fase 2: Integración nativa de NeuTTS Mini 1 (NDK/JNI)

## Contexto
Esta especificación corresponde a la **Fase 2** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Sobre el esqueleto Android creado en la Fase 1 (`android/`, módulo `:app`, `com.quantizity.stoodKeyboard`, ABI `arm64-v8a`), el objetivo es compilar e integrar el motor nativo de `neuphonic/neutts` (`libneutts.so`), enlazarlo desde Kotlin mediante JNI, cargar localmente los pesos cuantizados de `neutts-mini-1` en memoria y ofrecer una pantalla mínima de prueba ("Texto → Sintetizar y reproducir") que funcione 100 % offline en CPU y muestre la latencia de síntesis.

## Alcance
- **Compilación reproducible de `libneutts.so` (`neutts.aar`):**
  - Crear un script reproducible (p. ej. `android/scripts/build-neutts-android.sh`) que clone/actualice `neuphonic/neutts` fuera de Git (o en un directorio de trabajo ignorado) y ejecute su compilación Android para `arm64-v8a` (verificando requisitos de NDK `r28+` y CMake), generando `neutts.aar` (con Prefab, `libneutts.so`, `neutts.h` y `neutts-data/`).
  - Actualizar `.gitignore` para excluir los binarios pesados generados (`neutts.aar`, pesos GGUF, archivos de voz `.mtv`/`.wav` de prueba y directorios de build temporal de `neutts`).
- **Puente nativo JNI + CMake:**
  - Configurar `externalNativeBuild` (CMake) y `buildFeatures { prefab = true }` en `android/app/build.gradle.kts` para `arm64-v8a`.
  - Implementar la librería puente `libstood_tts_jni.so` (`android/app/src/main/cpp/CMakeLists.txt` y puente C/C++) enlazada contra `neutts::neutts`, exponiendo operaciones seguras hacia Kotlin: inicialización del motor con rutas de modelo/datos, carga de voz de referencia, síntesis de texto a PCM float/16-bit, consulta de frecuencia de muestreo y liberación de recursos nativos (`close`/`release`).
  - Crear el wrapper Kotlin de bajo nivel y el servicio/repositorio de dominio (`TtsEngine` / `NeuTtsEngine`) manteniendo la separación por capas (`ui` → `domain` ← `data`/`tts`, más `audio`).
- **Gestión local de pesos `neutts-mini-1` y voz de referencia de prueba:**
  - Soportar la provisión local de los pesos cuantizados (`neutts-mini-1` GGUF `Q8_0`: backbone + decoder) y una voz de referencia de prueba + `neutts-data/` mediante **assets ignorados en Git** (`android/app/src/main/assets/neutts/`) que se extraen automáticamente al almacenamiento interno privado de la app (`filesDir/neutts/`) en el primer arranque (sin bloquear el hilo principal).
  - Soportar como alternativa/fallback la presencia directa de dichos ficheros en `filesDir/neutts/` (por ejemplo colocados manualmente vía `adb push` en desarrollo), validando su integridad/existencia antes de inicializar el motor nativo.
  - Mostrar un estado claro y accionable en la UI si faltan los pesos o `neutts-data` (sin provocar cierres inesperados).
- **Reproducción de audio PCM local:**
  - Implementar un reproductor PCM ligero basado en `android.media.AudioTrack` bajo el paquete `audio/` (implementando el contrato `AudioPlayer` creado en Fase 1) para reproducir el audio sintetizado en memoria con soporte para detener la reproducción actual antes de iniciar otra.
- **Pantalla mínima de prueba integrada en la pestaña `Inicio` (`HomeScreen`):**
  - Integrar en `Inicio` el panel interactivo de prueba de síntesis offline:
    - Indicador del estado del motor nativo (no inicializado, extrayendo/cargando modelo, listo, sintetizando, error/faltan pesos).
    - Campo de texto editable con frase de prueba inicial.
    - Selector de idioma (entre los 9 idiomas soportados en `SupportedLanguage`).
    - Botón **Sintetizar y reproducir** (y botón **Detener** si está reproduciendo o cancelar/deshabilitar mientras sintetiza).
    - Visualización de métricas tras cada ejecución: tiempo total de síntesis en milisegundos (y duración del audio generado / RTF si aporta claridad).
  - Conectar `HomeScreen` con un `HomeViewModel` (inyectado desde `AppContainer`) ejecutando la carga del modelo y la síntesis en un `CoroutineDispatcher` de fondo (`Dispatchers.Default` / `Dispatchers.IO`).
- **Tests unitarios y documentación local:**
  - Añadir tests unitarios con JUnit 5 + MockK para el gestor de activos/modelo, la lógica del `TtsEngine`/repositorio (con puente JNI mockeado o interfaz de bindings) y `HomeViewModel` (estados, medición de latencia y manejo de errores).
  - Documentar en `android/README.md` los pasos reproducibles para compilar `neutts.aar`, descargar los pesos de `neutts-mini-1` desde Hugging Face (tras aceptar la licencia) y colocarlos en `assets/neutts/` o vía `adb push`.

## Fuera de alcance
- Grabación de voz desde micrófono (`AudioRecord`), importación de audios del usuario y gestión de múltiples perfiles de voz (Fase 3).
- Traducción automática on-device con Google ML Kit (Fase 4).
- Codificación a `.m4a`/`.ogg` (`MediaCodec`/`MediaMuxer`) y compartición vía `FileProvider` / `Intent.ACTION_SEND` (Fase 5).
- Implementación del teclado del sistema `InputMethodService` (Fases 6 y 7).
- Descarga automática de pesos desde Hugging Face dentro de la propia app y flujo de onboarding completo (Fase 8).
- Internacionalización completa a los 8 idiomas objetivo (Fase 9).
- Subir a Git binarios pesados (`neutts.aar`, `libneutts.so`, pesos `.gguf` o audios de referencia propietarios).

## Decisiones
1. **Compilación e integración nativa:** Se utilizará un script reproducible fuera de Git para compilar `neutts.aar` a partir de `neuphonic/neutts` (`runtime/scripts/build_android.sh`, requiriendo NDK `r28+` si el script lo exige), enlazándolo al módulo `:app` mediante Prefab (`buildFeatures { prefab = true }`) y un puente JNI propio en CMake (`libstood_tts_jni.so`). Ningún binario pesado ni peso del modelo se commitea al repositorio.
2. **Provisión de pesos de `neutts-mini-1`:** Los pesos cuantizados, `neutts-data/` y la voz de referencia de prueba se colocan localmente en `android/app/src/main/assets/neutts/` (ignorado por Git) para quedar disponibles en el APK debug y extraerse a `filesDir/neutts/` al arrancar; también se admite su provisión directa en `filesDir/neutts/` vía `adb push`.
3. **Ubicación de la UI de prueba:** La interfaz "Texto → Sintetizar y reproducir" se integra directamente en la pestaña **Inicio** (`HomeScreen`), manteniendo la barra de navegación inferior de 4 pestañas de la Fase 1.
4. **Criterio de validación:** Compilación `assembleDebug`, tests unitarios JUnit 5/MockK y verificación manual real en dispositivo físico `arm64-v8a` en **modo avión**, confirmando audio audible y latencia medida en pantalla.

## Restricciones
- **Privacidad (Local-First):** Ejecución 100 % offline en CPU. No añadir permisos de `INTERNET` ni llamadas a red en la app durante esta fase.
- **Gobernanza del stack (`specs/tech-stack.md`):** Utilizar únicamente Android NDK + CMake + JNI, `libneutts.so` (`neuphonic/neutts`), `neutts-mini-1` (`Q8_0` GGUF), `AudioTrack` del SDK de Android, Kotlin Coroutines, Jetpack Compose Material 3, JUnit 5 y MockK. Sin nuevas librerías externas ni frameworks de DI.
- **Compatibilidad de hardware:** `minSdk 26`, `targetSdk 35`, `compileSdk 35`, ABI `arm64-v8a`.
- **Licencia de modelo:** `neutts-mini-1` está bajo *NeuTTS Open License 1.1* y requiere aceptación manual en Hugging Face por parte del desarrollador; los pesos no deben distribuirse dentro del repositorio Git.
- **Gestión básica de hilos y memoria:** Nunca cargar el modelo ni sintetizar en el hilo principal (`Main`); garantizar liberación determinista del puntero/handle nativo cuando se cierre el motor o falle la inicialización.

## Entregables
- Script reproducible de compilación nativa: `android/scripts/build-neutts-android.sh` (y/o verificación de requisitos NDK/CMake).
- Actualización de `.gitignore` para `android/app/libs/neutts.aar`, `android/app/src/main/assets/neutts/` y carpetas temporales de compilación de `neutts`.
- Configuración NDK/CMake/Prefab en `android/app/build.gradle.kts` y código nativo JNI en `android/app/src/main/cpp/` (`CMakeLists.txt` + puente C/C++).
- Capa Kotlin de motor TTS y gestor de archivos de modelo bajo `android/app/src/main/java/com/quantizity/stoodKeyboard/`:
  - Contratos de dominio en `domain/tts/` (modelo de estado del motor, resultado de síntesis con latencia, interfaz `TtsEngine`).
  - Implementación nativa y gestor de extracción/validación de pesos en `data/tts/` (`NeuTtsNativeBridge`, `NeuTtsModelStorage`, `NeuTtsEngine`).
  - Reproductor PCM en `audio/AndroidAudioPlayer.kt` implementando `AudioPlayer`.
  - Registro de dependencias en `di/AppContainer.kt`.
- UI de prueba actualizada en `ui/screens/home/HomeScreen.kt` y `ui/screens/home/HomeViewModel.kt`.
- Tests unitarios (JUnit 5 + MockK) en `android/app/src/test/java/com/quantizity/stoodKeyboard/` cubriendo `NeuTtsModelStorage`, `NeuTtsEngine` y `HomeViewModel`.
- Documentación actualizada en `android/README.md` con el flujo paso a paso de NDK, compilación de `neutts.aar` y provisión de pesos `neutts-mini-1`.

## Supuestos abiertos
- En el entorno local actual está instalado Android NDK `27.2.12479018`; durante la implementación se verificará si `neuphonic/neutts` compila con NDK 27 o si es necesario instalar NDK `r28+` vía `sdkmanager` (lo cual se documentará en `android/README.md` y en el script de build).
- El formato exacto de nombres de archivo de los pesos de `neuphonic/neutts-mini-1` y de la voz de prueba (`.gguf`, `.mtv`/`.wav`, `neutts-data/`) se ajustará a los artefactos reales publicados en Hugging Face y a la API exacta de `neutts.h` al compilar `neuphonic/neutts`.
