# Stood Keyboard (Android)

> 🌐 **Idioma:** Español | [English](README.en.md)

Proyecto Android de **Stood Keyboard** (Fase 7: voz traducida y envío directo desde el teclado `InputMethodService` + pipeline completo 100 % offline `Texto → Traducción ML Kit → Voz clonada NeuTTS Mini 1 → .m4a AAC-LC`).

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

## 4. Pipeline completo y compartición de audio (`.m4a`)
La pantalla **Inicio** encadena de forma local, secuencial y cancelable el flujo completo:
1. **Traducción local:** `VoiceTranslationPipeline` invoca `TranslationService` (origen manual o autodetección con `language-id`). Si origen y destino coinciden, omite la traducción.
2. **Síntesis con voz clonada:** llama a `TtsEngine` usando el `VoiceProfile` activo (perfil clonado del usuario o voz de ejemplo integrada).
3. **Codificación `.m4a` (AAC-LC):** `AndroidAacAudioEncoder` codifica el PCM 16-bit mono a AAC-LC (`audio/mp4`, ~64 kbps mono) usando `MediaCodec` + `MediaMuxer` nativos de Android, sin librerías externas.
4. **Caché segura y compartición:** `SharedAudioStorage` guarda los `.m4a` en `cacheDir/shared_audio/` conservando automáticamente los últimos **5 archivos recientes** (y purgando los mayores de 24 h). `AudioShareHelper` los expone mediante `FileProvider` (`res/xml/file_paths.xml`, `FLAG_GRANT_READ_URI_PERMISSION`) y `Intent.ACTION_SEND` para compartirlos directamente en WhatsApp o Telegram.
5. **Vista previa real:** `AndroidAudioFilePlayer` (`MediaPlayer`) reproduce el propio `.m4a` generado con control de reproducción/pausa y barra de progreso antes de compartir.

## 5. Teclado del sistema (`InputMethodService`)
El servicio `StoodInputMethodService` está declarado en `AndroidManifest.xml` con `BIND_INPUT_METHOD` y metadatos `res/xml/method.xml`, y construido en **Jetpack Compose** respetando el tema Material 3 configurado en `Ajustes` (sin inicializar `NeuTtsEngine` al abrir el teclado para mantener arranque instantáneo y bajo consumo de memoria).

### Cómo activar y probar Stood Keyboard
1. Instala la app (`./gradlew installDebug`) y ábrela.
2. Ve a la pestaña **Ajustes** → tarjeta **Teclado Stood**.
3. Pulsa **Activar en Ajustes**, habilita **Stood Keyboard** en el sistema y vuelve a la app.
4. Pulsa **Seleccionar teclado** y elige **Stood Keyboard**.
5. Abre cualquier campo de texto (WhatsApp, Telegram, búsqueda, etc.) para escribir:
   - QWERTY con `Ñ`, mayúsculas (`Shift`) y Bloq Mayús (doble toque o pulsación larga).
   - Acentos básicos por pulsación larga en vocales (`a, e, i, o, u`), `n` y `c`.
   - Números y símbolos frecuentes (`?123`) y extendidos (`=\<`).
   - Borrado individual y continuo manteniendo pulsado `Backspace`.
   - `Enter` contextual (`Enviar`, `Buscar`, `Ir`, `Listo`, `Siguiente` o salto de línea).
   - Botón `🌐` para volver al teclado anterior en un toque (pulsación larga abre el selector de teclados del sistema).
   - La barra superior (`KeyboardTopBar`) muestra controles de voz traducida (idioma, perfil, generación, progreso cancelable y mini barra de resultado).

## 6. Voz traducida y envío directo desde el teclado (Fase 7)
Desde la barra superior de **Stood Keyboard** puedes traducir el texto escrito en el chat activo, sintetizarlo con tu perfil de voz clonada y enviarlo como audio `.m4a` sin salir de la conversación:
- **Requisitos previos:** tener descargados los paquetes ML Kit necesarios en la pestaña **Idiomas**, al menos un perfil de voz activo (propio o *built-in*) y los pesos de `neutts-mini-1` disponibles localmente.
- **Arranque instantáneo (carga bajo demanda):** abrir el teclado **no** inicializa `NeuTtsEngine`. La carga del motor nativo (~90 MB) se dispara únicamente la primera vez que pulsas **Audio** (`Cargando motor…`).
- **Selectores inline sin salir del chat:**
  - Pulsa el chip de idioma (p. ej. `Auto → EN` o `ES → EN`) para abrir el panel inline de idiomas, elegir origen/destino o intercambiarlos (`↔`).
  - Pulsa el chip del perfil de voz activo para elegir entre tus perfiles clonados y las voces de ejemplo integradas.
  - Ambas selecciones se persisten en `SettingsRepository` (DataStore) y se comparten automáticamente con la app principal.
- **Flujo de generación, preescucha y envío:**
  1. Escribe un mensaje en un campo no sensible y pulsa **Audio**.
  2. Se muestra el progreso por etapa (`Cargando motor…` → `Traduciendo…` → `Sintetizando voz…` → `Codificando audio…`) con botón **Cancelar**.
  3. Al terminar aparece la mini barra de resultado con vista previa del texto traducido, duración, botón **Play/Stop** para preescuchar el `.m4a`, botón **Enviar** y botón **Descartar (`✕`)**.
  4. Al pulsar **Enviar**, `KeyboardAudioSender` intenta en cascada:
     - `InputConnectionCompat.commitContent` cuando la app activa declara soporte para `audio/mp4` o `audio/*`.
     - `Intent.ACTION_SEND` dirigido directamente al paquete de la app activa (p. ej. WhatsApp o Telegram) si resuelve `audio/mp4` (con `FLAG_ACTIVITY_NEW_TASK` y `FLAG_GRANT_READ_URI_PERMISSION`).
     - `Intent.createChooser` como último fallback universal.
  5. Solo cuando el envío se lanza con éxito se limpia automáticamente el texto del campo de entrada; si cancelas, descartas o falla el envío, el texto escrito se conserva intacto.
- **Ciclo de vida y privacidad:** en campos de contraseña el botón permanece deshabilitado y no se lee el contenido. Al ocultar o destruir el teclado se detiene cualquier reproducción de preescucha y se cancelan trabajos pendientes.

## Estructura de paquetes
Bajo `app/src/main/java/com/quantizity/stoodKeyboard/`:
- `ime/` — servicio `StoodInputMethodService`, controlador de entrada (`KeyboardInputController`, `ImeConnection`/`AndroidImeConnection`), controlador de voz traducida (`KeyboardVoiceController`, `KeyboardVoiceModels`, `KeyboardAudioSender`/`AndroidAudioShareLauncher`), modelos y distribuciones (`KeyboardModels`, `KeyboardLayouts`), checker de estado (`ImeStatusChecker`) y componentes Compose en `ime/ui/` (`KeyboardView`, `KeyboardTopBar`, `KeyboardInlinePanels`, `KeyButton`).
- `ui/` — tema Material 3 claro/oscuro, navegación inferior (`NavigationBar`) y las 4 pantallas (`Inicio` con pipeline completo, vista previa `.m4a` y botón **Compartir audio**, `Perfiles de voz` con grabación, importación, gestión y prueba rápida, `Idiomas` con gestión de paquetes ML Kit y prueba rápida de traducción, `Ajustes`).
- `domain/` — modelos de dominio (`ThemeMode`, `AppSettings`, `SupportedLanguage`, `VoiceProfile`), orquestador del pipeline (`VoiceTranslationPipeline`, `PipelineStage`, `GeneratedVoiceAudio`), repositorios (`SettingsRepository`, `VoiceProfileRepository`), contratos de traducción (`LanguageModelManager`, `TranslationService`, `LanguagePackInfo`, `TranslationResult`, `TranslationException`) y contratos TTS (`TtsEngine`, `TtsEngineState`, `SynthesisResult`, `VoiceReference`, `VoiceQualityWarning`, `VoiceCreationResult`).
- `data/` — persistencia DataStore, repositorio local de perfiles (`filesDir/profiles/` + `profiles.json` vía `org.json`), adaptadores ML Kit (`MlKitLanguageMapper`, `MlKitLanguageModelManager`, `MlKitTranslationService`) y motor TTS (`NeuTtsNativeBridge`, `NeuTtsModelStorage`, `NeuTtsEngine`).
- `audio/` — constantes PCM, utilidades puras (`AudioProcessingUtils`, `AacAudioEncodingUtils`), grabador (`AndroidAudioRecorder` con `AudioRecord`), decodificador (`AndroidAudioFileDecoder`), codificador `.m4a` (`AndroidAacAudioEncoder` con `MediaCodec`+`MediaMuxer`), almacenamiento temporal (`SharedAudioStorage`), helper de compartición (`AudioShareHelper`), reproductor PCM (`AndroidAudioPlayer`) y reproductor de archivos `.m4a` (`AndroidAudioFilePlayer`).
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
