# Validación — Fase 7: Voz traducida y envío directo desde el teclado

## Criterios de finalización
- La barra superior de **Stood Keyboard** muestra el selector rápido de idioma (`Origen → Destino`), el perfil de voz activo y el botón **"Traducir y generar audio"**, habilitado solo cuando hay texto en un campo no sensible.
- Los selectores inline de idioma y perfil de voz se despliegan dentro del teclado sin salir de la app activa, permiten elegir en 1 toque y persisten la elección en `SettingsRepository` (sincronizados con la app principal).
- Abrir el teclado sigue siendo instantáneo (no inicializa `NeuTtsEngine` hasta que el usuario solicita generar audio).
- Al pulsar **"Traducir y generar audio"**, el pipeline se ejecuta de forma asíncrona y cancelable mostrando el progreso por etapa (`Cargando motor…` → `Traduciendo…` → `Sintetizando voz…` → `Codificando audio…`).
- Al finalizar, aparece la mini barra de resultado con el texto traducido, botón **Play/Stop** para preescuchar el `.m4a`, botón **Enviar** y botón **Descartar**.
- El envío intenta `InputConnectionCompat.commitContent` si la app declara soporte para `audio/mp4` o `audio/*`, y si no, usa el fallback `Intent.ACTION_SEND` dirigido a la app activa (o selector del sistema si la app no resuelve `audio/mp4`).
- El texto del campo de entrada se limpia automáticamente **solo** cuando el envío se lanza con éxito, conservándose si el usuario cancela, descarta o ocurre un error.
- El proyecto compila sin errores, supera todos los tests unitarios (JUnit 5 + MockK) y pasa `lintDebug` sin errores críticos.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` y generación correcta de `android/app/build/outputs/apk/debug/app-debug.apk`.

2. **Tests unitarios (JUnit 5 + MockK):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todas las suites previas (Fases 1–6) más las nuevas suites `KeyboardAudioSenderTest` y `KeyboardVoiceControllerTest` en verde (0 fallos, 0 errores).

3. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), verificando el uso correcto de `Intent.FLAG_ACTIVITY_NEW_TASK`, `FileProvider`, `InputConnectionCompat` y compatibilidad desde `minSdk 26`.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)
**Requisitos previos en el dispositivo:** tener los paquetes ML Kit necesarios descargados (p. ej. `es` y `en`), al menos un perfil de voz clonado activo y **Stood Keyboard** seleccionado como teclado. Activar **Modo Avión** (sin conexión a internet) antes de empezar las pruebas.

1. **Instalación y apertura instantánea:**
   - Instalar el APK en el dispositivo físico:
     ```bash
     cd android && ./gradlew installDebug
     ```
   - Abrir un chat en **WhatsApp** y tocar el campo de mensaje:
     - Verificar que el teclado abre de forma inmediata (sin congelamiento inicial) y muestra en la barra superior el par de idiomas, el perfil de voz activo y el botón de voz deshabilitado mientras el campo está vacío.

2. **Selectores inline sin salir del chat:**
   - Tocar el chip de idiomas en la barra superior: verificar que aparece el panel inline sobre el área de teclas, seleccionar `ES → EN` (o `Auto → EN`) y confirmar que vuelve al QWERTY mostrando el nuevo par.
   - Tocar el chip de perfil de voz: verificar que lista el perfil clonado del usuario y las voces *built-in*, seleccionar el perfil clonado y confirmar que queda activo.
   - Abrir brevemente la app principal y comprobar que el par de idiomas y perfil seleccionados se reflejan también allí.

3. **Generación, cancelación, preescucha y envío en WhatsApp (modo avión):**
   - Escribir una frase en español (p. ej. `"Hola, te envío este mensaje traducido con mi propia voz."`).
   - Pulsar **"Traducir y generar audio"** y probar primero el botón **Cancelar** durante la generación: confirmar que vuelve al estado normal sin cerrar el teclado y conservando el texto escrito.
   - Pulsar de nuevo **"Traducir y generar audio"** y esperar a que termine (observar las etapas de progreso).
   - En la mini barra de resultado:
     - Verificar que se ve la vista previa del texto traducido en inglés y la duración.
     - Pulsar **Play** y confirmar que se escucha la voz clonada en inglés; probar **Stop** y comprobar que detiene la reproducción.
     - Pulsar **Enviar**: verificar que se entrega a WhatsApp (`commitContent` o `ACTION_SEND` directo a WhatsApp), confirmar envío en el chat y comprobar que el archivo llega como audio reproducible.
     - Volver al chat y verificar que el texto original en español fue limpiado del campo de entrada.

4. **Flujo completo en Telegram (modo avión):**
   - Abrir un chat en **Telegram** (p. ej. *Mensajes guardados*).
   - Escribir una frase en español, pulsar **"Traducir y generar audio"**, preescuchar y pulsar **Enviar**.
   - Confirmar que se envía correctamente a Telegram como audio reproducible y que el campo de texto se limpia al completarse.

5. **Casos borde y estabilidad (`logcat`):**
   - **Descarte:** generar un audio, pulsar **Descartar (`✕`)** y verificar que el texto escrito sigue en el campo.
   - **Campo de contraseña:** tocar un campo de contraseña y verificar que el botón de voz traducida permanece deshabilitado y no lee ni expone contenido sensible.
   - **Idioma no descargado:** seleccionar temporalmente un idioma destino cuyo paquete ML Kit no esté descargado, intentar generar y verificar que muestra un error claro con opción de abrir la app y sin crashes.
   - **Ocultar teclado durante preescucha:** iniciar **Play** en la preescucha y cerrar/minimizar el teclado; verificar que el audio se detiene inmediatamente.
   - Revisar `adb logcat` confirmando ausencia de crashes o excepciones (`AndroidRuntime:E`, `StoodInputMethodService`, `NeuTtsEngine`).

## Checklist de preparación para merge
- [x] Rama `feature/voz-traducida-envio-teclado` limpia de binarios pesados o archivos temporales no deseados (`git status`).
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito (0 fallos, 0 errores).
- [x] `cd android && ./gradlew lintDebug` finaliza sin errores críticos.
- [x] Prueba real en dispositivo físico `arm64-v8a` (`SM-S938B`, Android 17) superada: selectores inline sincronizados con la app, progreso cancelable, preescucha Play/Stop, descarte, error de idioma no descargado y envío de audio en WhatsApp vía fallback `ACTION_SEND` (selector de chats `ExternalShareAlias`).
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (100 % offline, sin nuevas dependencias externas fuera del stack ni permisos innecesarios).
- [x] `android/README.md` actualizado con la documentación del flujo de voz traducida desde el teclado.

## Evidencia de implementación
- **Validaciones automatizadas (2026-12-26):**
  - `cd android && ./gradlew assembleDebug testDebugUnitTest lintDebug` → `BUILD SUCCESSFUL` (sin errores de compilación, tests unitarios en verde incluyendo `KeyboardAudioSenderTest`, `KeyboardVoiceControllerTest` y la ampliación de `DataStoreSettingsRepositoryTest`, y `lintDebug` sin errores críticos).
- **Validaciones en dispositivo físico `SM-S938B` / Android 17 (`RZCY320GNMK`):**
  - `cd android && ./gradlew installDebug` → instalado correctamente.
  - Apertura del teclado con `Auto → EN`, perfil activo `Paco import`, botón `▶ Audio` habilitado y sin inicializar `NeuTtsEngine` en `onCreate()`.
  - Selectores inline de idioma y perfil desplegados sobre el área QWERTY con altura estable y sincronización en vivo con `HomeViewModel` (`SettingsRepository`).
  - Generación de audio con barra de progreso (`Codificando audio…` + `Cancelar`), mini barra de resultado (`Hello, this is a local Stood test withou…`, `3,3 s`), preescucha Play/Stop (`■`) y descarte (`✕`) conservando el texto.
  - Selección de idioma no descargado (`DE · Alemán`): aviso inline en el panel y error `Falta descargar el idioma (Alemán). Ábrelo en Stood.` con botón `Abrir app`.
  - Hallazgo confirmado sobre `FR · Francés`: existía la carpeta residual `no_backup/com.google.mlkit.translate.models/en_fr` en disco, pero no figuraba en `shared_prefs/com.google.mlkit.internal.xml` (solo `en_es` y `en_ko`); el indicador `!` refleja correctamente el estado real de `RemoteModelManager.getDownloadedModels()`.
  - Prueba real en WhatsApp: audio creado y enviado correctamente; WhatsApp resuelve `ACTION_SEND` (`*/*`) en `com.whatsapp/.contact.ui.picker.ExternalShareAlias` (selector de chats) al no aceptar `audio/mp4` en `commitContent`.
  - `adb logcat -d -s AndroidRuntime:E StoodInputMethodService:* NeuTtsEngine:*` sin crashes ni excepciones.
