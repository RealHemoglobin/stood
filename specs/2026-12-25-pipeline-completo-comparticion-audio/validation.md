# Validación — Fase 5: Pipeline completo en app y compartición de audio

## Criterios de finalización
- La pantalla **Inicio** encadena de principio a fin el flujo `Texto (idioma origen manual o autodetectado) → Traducción local (ML Kit) → Síntesis con voz clonada (NeuTTS Mini 1) → Archivo .m4a (AAC-LC)` de forma 100 % offline.
- El codificador `MediaCodec` + `MediaMuxer` genera archivos `.m4a` válidos y ligeros en `cacheDir/shared_audio/`, aplicando limpieza automática para no acumular archivos obsoletos ni romper comparticiones activas.
- El usuario puede preescuchar el `.m4a` generado desde la propia pantalla **Inicio** (reproducir/pausar, ver progreso y duración, ver texto traducido y métricas de latencia/tamaño) y cancelar una generación en curso limpiamente.
- El botón **Compartir audio** expone el `.m4a` mediante `FileProvider` (`FLAG_GRANT_READ_URI_PERMISSION`) y `Intent.ACTION_SEND` (`audio/mp4`), permitiendo enviarlo correctamente a **WhatsApp** y **Telegram** como audio reproducible.
- Cuando falta un paquete de idioma o no se detecta el idioma, la app no se bloquea y muestra un mensaje accionable con acceso a la pestaña **Idiomas**.
- El proyecto compila sin errores, supera todos los tests unitarios (JUnit 5 + MockK) y `lintDebug` sin errores críticos.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL`, validación correcta de `AndroidManifest.xml`, `res/xml/file_paths.xml` y generación de `android/app/build/outputs/apk/debug/app-debug.apk`.

2. **Tests unitarios (JUnit 5 + MockK):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todos los tests de Fases 1–4 más los nuevos tests de `SharedAudioStorage`, `AacAudioEncodingUtils`, `VoiceTranslationPipeline` y `HomeViewModel` en verde.

3. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), verificando `FileProvider`, recursos `strings.xml` y uso correcto de APIs Android (`minSdk 26`).

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)
1. **Instalación y preparación:**
   - Instalar el APK en el dispositivo físico:
     ```bash
     cd android && ./gradlew installDebug
     ```
   - Asegurar que están descargados al menos los paquetes de idioma **español (`es`)** e **inglés (`en`)** en la pestaña **Idiomas**, y que existe un perfil de voz clonada del usuario (o crear/seleccionar uno en **Perfiles**).

2. **Pipeline completo 100 % offline en modo avión:**
   - Activar **Modo avión** (sin Wi-Fi ni datos móviles).
   - En la pestaña **Inicio**:
     - Seleccionar origen **Español (`es`)** (o **Detectar automáticamente**) y destino **Inglés (`en`)**, con el perfil de voz clonada activo.
     - Escribir una frase en español (p. ej. `"Hola, llego en diez minutos, te mando este mensaje con mi voz traducida"`).
     - Pulsar **Traducir y generar audio** y verificar que se muestran las etapas de progreso (`Traduciendo…` → `Sintetizando voz…` → `Codificando…`).
     - Comprobar que aparece la tarjeta de resultado con el texto traducido en inglés, tamaño del `.m4a` en KB y tiempos de ejecución.
     - Pulsar **Reproducir** en la vista previa y confirmar que el audio suena con el timbre de la voz clonada, la barra de progreso avanza y la pausa/reanudación funciona sin errores.

3. **Atajo sin traducción, cancelación y manejo de errores offline:**
   - Seleccionar **Español → Español** (`es → es`), generar audio y confirmar que omite la traducción y genera el `.m4a` directamente.
   - Iniciar una generación y pulsar **Cancelar** a mitad del proceso; confirmar que se detiene limpiamente sin crashes ni archivos rotos en pantalla.
   - Seleccionar un idioma destino cuyo paquete no esté descargado (p. ej. `ja` o `ko`), pulsar **Traducir y generar audio** y verificar que muestra el mensaje claro de paquete faltante y el botón **Ir a Idiomas** navega correctamente.

4. **Compartición real en WhatsApp y Telegram:**
   - Desactivar **Modo avión** (restaurar conectividad para que WhatsApp y Telegram puedan enviar el mensaje).
   - Con el audio `.m4a` recién generado en **Inicio**, pulsar **Compartir audio** y comprobar que se abre el selector del sistema Android.
   - Seleccionar **WhatsApp** y enviar el audio a un chat propio o de pruebas: confirmar que se adjunta sin error de permisos y es **reproducible** dentro de WhatsApp.
   - Repetir el envío hacia **Telegram** (p. ej. *Mensajes guardados*): confirmar que se adjunta sin error de permisos y es **reproducible** dentro de Telegram.

5. **Limpieza de caché y estabilidad (`logcat`):**
   - Generar más de 5 audios consecutivos y verificar (p. ej. mediante `adb shell run-as com.quantizity.stoodKeyboard ls -la cache/shared_audio`) que se mantiene el límite de archivos recientes sin crecer indefinidamente.
   - Revisar `adb logcat` confirmando ausencia de excepciones o crashes (`AndroidRuntime:E`, fugas de `MediaCodec`/`MediaPlayer`) al cambiar de pestaña o rotar la pantalla.

## Checklist de preparación para merge
- [x] Rama `feature/pipeline-completo-comparticion-audio` limpia de binarios pesados o archivos temporales no deseados (`git status`).
- [x] `FileProvider` y `res/xml/file_paths.xml` configurados correctamente sin exponer directorios innecesarios.
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito (0 fallos, 0 errores).
- [x] `cd android && ./gradlew lintDebug` finaliza sin errores críticos.
- [x] Prueba real en dispositivo físico `arm64-v8a` superada: generación en **modo avión**, vista previa `.m4a` reproducible y envío correcto a **WhatsApp** y **Telegram**.
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (100 % local, sin nuevas dependencias externas fuera del stack).
- [x] `android/README.md` actualizado con la documentación del pipeline completo y compartición `.m4a`.

## Evidencia de implementación
- **Fecha:** 2026-12-25
- **Rama:** `feature/pipeline-completo-comparticion-audio`
- **Validaciones automatizadas:**
  - `cd android && ./gradlew assembleDebug testDebugUnitTest lintDebug` → `BUILD SUCCESSFUL` (código de salida `0`).
  - Nuevas suites unitarias (JUnit 5 + MockK): `SharedAudioStorageTest`, `AacAudioEncodingUtilsTest`, `VoiceTranslationPipelineTest` y `HomeViewModelTest` actualizado.
- **Validación manual en dispositivo físico:**
  - **Dispositivo:** Samsung Galaxy `SM-S938B` (`RZCY320GNMK`, Android 17, `arm64-v8a`).
  - **Resultado confirmado por usuario:** todas las pruebas completadas con éxito (pipeline completo en modo avión, vista previa `.m4a` reproducible con play/pausa, atajo mismo idioma, cancelación, aviso de paquete faltante con **Ir a Idiomas** y compartición real reproducible en **WhatsApp** y **Telegram**).
  - **Caché `cache/shared_audio` (`adb shell run-as`):** 5 archivos `.m4a` retenidos (~30–31 KB cada uno, verificando la política automática de retención `maxRetainedFiles = 5`):
    - `stood_es_1798238727474.m4a` (30541 B)
    - `stood_es_1798238746391.m4a` (30541 B)
    - `stood_es_1798238747444.m4a` (30541 B)
    - `stood_ko_1798238708971.m4a` (31179 B)
    - `stood_ko_1798238777858.m4a` (31179 B)
  - **`logcat` (`AndroidRuntime:E`):** sin errores ni crashes.
