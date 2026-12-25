# Stood Keyboard (Android)

> 🌐 **Idioma:** Español | [English](README.en.md)

Proyecto Android de **Stood Keyboard** (Fase 4: traducción local 100 % offline con ML Kit, gestión de perfiles y clonación de voz con `neutts-mini-1` vía NDK/JNI en CPU).

## Requisitos
- JDK 21 (`JAVA_HOME` apuntando a Java 21)
- Android SDK 35 (`ANDROID_HOME` configurado)
- **Android NDK r28+** (`ndk/28.2.13676358`, obligatorio por alineamiento de 16 KB en `neuphonic/neutts`)
- CMake `3.22.1` (instalado desde el SDK Manager) y Ninja
- Herramientas de host para compilar `neutts.aar` (ICU): `git`, `make`, `curl`, `zip`, `unzip`, `python3`, `clang`/`clang++`
- Dispositivo físico Android `arm64-v8a` con depuración USB (`adb`) para validación manual

## 1. Compilar el motor nativo (`neutts.aar`)
El script clona `neuphonic/neutts` en `android/.neutts-build/` (ignorado en Git), compila `libneutts.so` para `arm64-v8a` **sin telemetría** y copia los artefactos locales:

```bash
./android/scripts/build-neutts-android.sh
```

Artefactos generados (todos ignorados por Git):
- `android/app/libs/neutts.aar` (paquete Prefab con `libneutts.so` y `neutts.h`)
- `android/app/src/main/assets/neutts/neutts-data/`
- `android/app/src/main/assets/neutts/voices/` (`carmen.mtv`, `amelia.mtv`)

## 2. Proveer los pesos de `neutts-mini-1` (local)
`neuphonic/neutts-mini-1` está bajo *NeuTTS Open License 1.1* y requiere aceptar los términos manualmente en [Hugging Face](https://huggingface.co/neuphonic/neutts-mini-1).

Descarga los pesos CPU (`--cpu-only`, añadiendo `--cloning` para clonación local de voz y `--japanese` si quieres soporte de japonés offline ~107 MB) con el script del propio repositorio:

```bash
hf auth login
./android/.neutts-build/neutts/runtime/scripts/get_models.sh --cpu-only --cloning --japanese android/app/src/main/assets/neutts
```

Los ficheros necesarios son:
- `neutts-backbone-q8_0.gguf`
- `neutts-decoder-q8_0.gguf`
- `neutts-data/` (generado por `build-neutts-android.sh`)
- `voices/*.mtv` (p. ej. `carmen.mtv`, `amelia.mtv`, generados por `build-neutts-android.sh`)
- `neutts-voice-encoder-q8_0.gguf` *(necesario solo para **crear/clonar** nuevos perfiles de voz desde grabación o archivo importado; si falta, la síntesis con voces existentes sigue funcionando)*
- `japanese/` *(opcional, solo necesario para síntesis en japonés `ja`, ~107 MB)*

> **Alternativa de desarrollo (`adb push`):** en lugar de incluir los `.gguf` dentro de `assets/neutts/`, puedes subirlos directamente al almacenamiento privado de la app:
> ```bash
> adb shell mkdir -p /data/user/0/com.quantizity.stoodKeyboard/files/neutts
> adb push neutts-backbone-q8_0.gguf neutts-decoder-q8_0.gguf neutts-voice-encoder-q8_0.gguf /data/user/0/com.quantizity.stoodKeyboard/files/neutts/
> ```

## 3. Traducción local on-device (Google ML Kit)
La pestaña **Idiomas** integra `com.google.mlkit:translate` y `com.google.mlkit:language-id` para ofrecer traducción y detección automática de idioma **100 % offline** entre los 9 idiomas soportados (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`):
- **Descarga explícita de paquetes:** Cada paquete pesa ~30 MB y solo se descarga cuando el usuario pulsa **Descargar**. Por defecto las descargas requieren **Wi-Fi** (`allowMobileDataForModels = false`, configurable en la propia pantalla y persistido en DataStore).
- **Traducción offline tras la descarga:** La traducción valida previamente que los paquetes necesarios estén descargados y **no** realiza descargas automáticas ni envía texto a servidores externos. Una vez descargados, la **Prueba rápida de traducción** funciona en modo avión.
- **Detección automática local:** `com.google.mlkit:language-id` (~1 MB empaquetado) detecta el idioma origen en local cuando se selecciona **Detectar**.

## Estructura de paquetes
Bajo `app/src/main/java/com/quantizity/stoodKeyboard/`:
- `ui/` — tema Material 3 claro/oscuro, navegación inferior (`NavigationBar`) y las 4 pantallas (`Inicio` con síntesis usando el perfil activo, `Perfiles de voz` con grabación, importación, gestión y prueba rápida, `Idiomas` con gestión de paquetes ML Kit y prueba rápida de traducción, `Ajustes`).
- `domain/` — modelos de dominio (`ThemeMode`, `AppSettings`, `SupportedLanguage`, `VoiceProfile`), repositorios (`SettingsRepository`, `VoiceProfileRepository`), contratos de traducción (`LanguageModelManager`, `TranslationService`, `LanguagePackInfo`, `TranslationResult`, `TranslationException`) y contratos TTS (`TtsEngine`, `TtsEngineState`, `SynthesisResult`, `VoiceReference`, `VoiceQualityWarning`, `VoiceCreationResult`).
- `data/` — persistencia DataStore, repositorio local de perfiles (`filesDir/profiles/` + `profiles.json` vía `org.json`), adaptadores ML Kit (`MlKitLanguageMapper`, `MlKitLanguageModelManager`, `MlKitTranslationService`) y motor TTS (`NeuTtsNativeBridge`, `NeuTtsModelStorage`, `NeuTtsEngine`).
- `audio/` — constantes PCM, utilidades puras (`AudioProcessingUtils`), grabador (`AndroidAudioRecorder` con `AudioRecord`), decodificador (`AndroidAudioFileDecoder` con WAV directo y `MediaExtractor`+`MediaCodec`) y reproductor (`AndroidAudioPlayer` con `AudioTrack`).
- `di/` — inyección manual mediante `AppContainer`.
- `app/src/main/cpp/` — puente JNI nativo (`libstood_tts_jni.so`) enlazado contra `neutts::neutts`.

## Comandos
Ejecutar desde `android/`:

```bash
# Compilar APK debug (arm64-v8a)
./gradlew assembleDebug

# Ejecutar tests unitarios (JUnit 5 + MockK)
./gradlew testDebugUnitTest

# Verificación de Lint
./gradlew lintDebug

# Instalar y lanzar en dispositivo físico conectado
./gradlew installDebug
adb shell am start -n com.quantizity.stoodKeyboard/.MainActivity
```
