# Validación — Fase 3: Grabación de voz, perfiles y clonación local

## Criterios de finalización
- El usuario puede conceder el permiso de micrófono y grabar su propia voz (`AudioRecord` PCM 16-bit mono) leyendo un texto guía de 5–15 s con indicador de nivel de audio y cronómetro en tiempo real, preescucharla y guardarla como perfil local `.mtv` en menos de 1 minuto.
- El usuario puede importar un archivo de audio existente (`.wav`, `.m4a`, `.mp3`, `.ogg` o `.flac`), introducir su idioma y transcripción, preescucharlo y convertirlo localmente en un perfil `.mtv`.
- El usuario puede crear, renombrar, seleccionar por defecto y eliminar perfiles de voz en almacenamiento privado (`filesDir/profiles/`), manteniendo las voces integradas (`Carmen`, `Amelia`) como voces de ejemplo de solo lectura y fallback si no hay perfil propio activo.
- Al seleccionar un perfil propio por defecto, tanto la **prueba rápida en `Perfiles`** como la pantalla **`Inicio`** sintetizan frases en los idiomas soportados (incluyendo español e inglés) con el timbre vocal del perfil clonado, funcionando al **100 % en modo avión (sin internet)**.
- Si falta `neutts-voice-encoder-q8_0.gguf`, la síntesis con voces existentes sigue funcionando con normalidad y la UI muestra un mensaje claro al intentar crear un perfil nuevo.
- El proyecto compila sin errores, supera todos los tests unitarios (JUnit 5 + MockK) y `lintDebug` sin errores críticos.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Compilación de APK debug con puente JNI actualizado (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL`, compilación CMake de `libstood_tts_jni.so` con `nativeCreateVoice` sin errores y generación de `android/app/build/outputs/apk/debug/app-debug.apk`.

2. **Tests unitarios (JUnit 5 + MockK):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todos los tests de Fases 1 y 2 más los nuevos tests de `NeuTtsModelStorage`, `NeuTtsEngine` (`createVoice` y `VoiceReference`), `LocalVoiceProfileRepository`, utilidades de audio, `VoiceProfilesViewModel` y `HomeViewModel` en verde.

3. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), verificando en particular permisos de `RECORD_AUDIO` y recursos `strings.xml`.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)
1. **Preparación de pesos locales e instalación:**
   - Confirmar que `neutts-voice-encoder-q8_0.gguf` está disponible en `android/app/src/main/assets/neutts/` (o subido vía `adb push` a `/data/user/0/com.quantizity.stoodKeyboard/files/neutts/`).
   - Instalar el APK en el dispositivo físico:
     ```bash
     cd android && ./gradlew installDebug
     ```
   - Activar **Modo avión** (Wi-Fi y datos móviles desactivados).

2. **Flujo de grabación y clonación (< 1 minuto):**
   - Abrir la app e ir a la pestaña **Perfiles**.
   - Pulsar **Grabar voz**, conceder el permiso de micrófono y verificar que el indicador de nivel de audio reacciona a la voz y el temporizador avanza correctamente.
   - Leer el texto guía de 5–15 s, detener la grabación, preescuchar el clip y guardarlo con un nombre de perfil (p. ej. "Mi voz").
   - Comprobar que se genera el `.mtv` localmente, se muestran las advertencias de calidad si aplica y el perfil aparece en la lista en menos de 1 minuto desde el inicio del flujo.

3. **Flujo de importación de archivo de audio:**
   - Pulsar **Importar audio**, elegir un archivo `.wav` o `.m4a`/`.mp3` (de <= 20 s) del dispositivo, seleccionar su idioma, escribir la transcripción exacta, preescuchar y guardar el perfil.
   - Comprobar que se crea el nuevo perfil `.mtv` sin errores ni bloqueos de UI.

4. **Gestión de perfiles y persistencia:**
   - Renombrar un perfil propio y confirmar que el nuevo nombre se muestra inmediatamente y persiste tras cerrar y volver a abrir la app.
   - Seleccionar el perfil propio como predeterminado y comprobar en la pestaña **Inicio** que aparece indicado como voz activa.
   - Eliminar el perfil importado, confirmar el diálogo de borrado y verificar que desaparece de la lista (y que al borrar el perfil activo la selección vuelve de forma segura a otro perfil o a una voz integrada).

5. **Prueba de voz clonada en español e inglés (100 % offline):**
   - Desde la **prueba rápida de `Perfiles`** y desde **`Inicio`**, sintetizar y reproducir una frase en **español (`es`)** y otra en **inglés (`en`)** usando el perfil clonado del usuario.
   - Verificar que el audio es audible, refleja el timbre vocal del usuario, muestra el tiempo de síntesis en ms y no produce excepciones ni errores JNI en `adb logcat`.

6. **Verificación de privacidad y ausencia de binarios en Git:**
   - Confirmar que no existe permiso `INTERNET` en `AndroidManifest.xml` y que `git status --short` no incluye `neutts-voice-encoder-q8_0.gguf` ni archivos `.mtv` de usuario.

## Checklist de preparación para merge
- [x] Rama `feature/perfiles-clonacion-voz` limpia de binarios pesados (`git status` no incluye `.aar`, `.so`, `.gguf` ni audios `.mtv`/`.wav` temporales).
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito.
- [x] `cd android && ./gradlew lintDebug` finaliza sin errores críticos.
- [x] Prueba real en dispositivo físico `arm64-v8a` en **modo avión** superada: grabación < 1 min, importación de audio, renombrado/selección/eliminación de perfiles y síntesis audible con timbre clonado en español e inglés.
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (100 % offline, sin permisos de red ni dependencias externas no aprobadas).
- [x] `android/README.md` actualizado con instrucciones para `neutts-voice-encoder-q8_0.gguf`.

## Evidencia de implementación
- **Builds, tests y lint (2026-12-25):**
  - `cd android && ./gradlew assembleDebug` → `BUILD SUCCESSFUL` (CMake `libstood_tts_jni.so` con `nativeCreateVoice` en `arm64-v8a`).
  - `cd android && ./gradlew testDebugUnitTest` → `BUILD SUCCESSFUL` (29/29 tests JUnit 5 + MockK en verde).
  - `cd android && ./gradlew lintDebug` → `BUILD SUCCESSFUL` sin errores críticos.
- **Dispositivo físico (`SM-S938B` / `RZCY320GNMK`, Android 17, `arm64-v8a`):**
  - Instalada primero **sin** `neutts-voice-encoder-q8_0.gguf`: el motor abrió correctamente sin errores (`I StoodTtsJni: Modelo NeuTTS abierto (version=2.0.1, threads=4)`).
  - Descargado `neutts-voice-encoder-q8_0.gguf` (49 207 712 bytes) con `get_models.sh --cpu-only --cloning --japanese` y verificado con SHA-256.
  - Reinstalada con el encoder empaquetado en `assets/neutts/`: extraído automáticamente a `/data/user/0/com.quantizity.stoodKeyboard/files/neutts/neutts-voice-encoder-q8_0.gguf` y motor iniciado sin errores ni excepciones en `logcat`.
  - Permisos verificados con `dumpsys package`: `android.permission.RECORD_AUDIO` declarado y **sin** permiso `INTERNET`.
  - `git status -s` limpio de binarios (`.gguf`, `.mtv`, `.so`, `.aar`).
- **Validación manual confirmada por el usuario (2026-12-25):**
  - Todos los flujos probados correctamente en modo avión (grabación, importación, gestión de perfiles y síntesis con voz clonada en español e inglés).
