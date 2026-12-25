# Requisitos — Fase 5: Pipeline completo en app y compartición de audio

## Contexto
Esta especificación corresponde a la **Fase 5** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Sobre el esqueleto Android base (Fase 1), el motor nativo `neutts-mini-1` en CPU (Fase 2), la grabación y gestión de perfiles de voz clonada (Fase 3) y la traducción local offline con Google ML Kit (Fase 4), el objetivo de esta fase es encadenar el flujo completo `Texto → Traducción → Voz clonada → Archivo ligero compartible (.m4a)` desde la pantalla principal (`Inicio`), permitiendo preescuchar el audio resultante y compartirlo directamente en apps de mensajería como WhatsApp y Telegram.

## Alcance
- **Pipeline completo local (`VoiceTranslationPipeline`):**
  - Orquestar de forma secuencial, asíncrona y cancelable las tres etapas locales:
    1. **Traducción:** invocar `TranslationService.translate(...)` con idioma origen manual o **detección automática** (`sourceLanguage = null`) hacia el idioma destino. Si el idioma origen efectivo coincide con el idioma destino, omitir la traducción y sintetizar directamente el texto original.
    2. **Síntesis con voz clonada:** invocar `TtsEngine.synthesize(...)` sobre el texto final en el idioma destino utilizando el `VoiceProfile` activo (perfil clonado del usuario o voz integrada de respaldo).
    3. **Codificación a `.m4a`:** codificar el buffer PCM 16-bit mono generado a un archivo ligero `.m4a` (AAC-LC) listo para compartir.
  - Reportar el progreso por etapa (`TRANSLATING`, `SYNTHESIZING`, `ENCODING`) para dar feedback claro en la UI y permitir cancelar una generación en curso de forma limpia.
  - Devolver un resultado estructurado (`GeneratedVoiceAudio`) con texto original, texto traducido, idioma origen efectivo (e indicador de autodetección), idioma destino, archivo `.m4a` generado, duración en `ms`, tamaño en bytes y desglose de latencias (`translationTimeMs`, `synthesisTimeMs`, `encodingTimeMs`).
  - Validar precondiciones antes de ejecutar: texto no vacío, motor TTS en estado `Ready` y modelos de idioma descargados (propagando `TranslationException` con mensajes accionables cuando falte un paquete o no pueda detectarse el idioma).
- **Codificación de audio ligero `.m4a` (AAC-LC):**
  - Completar el contrato `AudioEncoder` (ya reservado en `audio/AudioConfig.kt`) e implementar `AndroidAacAudioEncoder` sobre `MediaCodec` + `MediaMuxer` sin dependencias externas adicionales.
  - Codificar PCM 16-bit mono (a la frecuencia de muestreo devuelta por `SynthesisResult`, por defecto `24_000 Hz`) en formato **AAC-LC** (`audio/mp4a-latm`, perfil `AACObjectLC`, ~64 kbps mono) encapsulado en contenedor **MPEG-4** (`MUXER_OUTPUT_MPEG_4`, extensión `.m4a`), garantizando compatibilidad total desde `minSdk 26` con WhatsApp, Telegram y reproductores estándar de Android.
  - Liberar siempre los recursos nativos (`MediaCodec`, `MediaMuxer`) en bloques `finally`, incluso ante cancelación o error, eliminando archivos parciales corruptos si falla la codificación.
- **Almacenamiento temporal y limpieza automática (`SharedAudioStorage`):**
  - Guardar los archivos `.m4a` generados en `context.cacheDir/shared_audio/` con nombres descriptivos y únicos (p. ej. `stood_<targetLang>_<timestamp>.m4a`).
  - Aplicar una política de limpieza automática al generar nuevos archivos (conservando los **últimos 5 archivos recientes** y eliminando excedentes o archivos con más de 24 h) para que apps externas como WhatsApp o Telegram puedan leer el `content://` URI sin fallos mientras se completa el envío, evitando acumular archivos residuales en disco.
- **Compartición mediante `FileProvider` + `Intent.ACTION_SEND`:**
  - Registrar `androidx.core.content.FileProvider` en `AndroidManifest.xml` (`authorities="${applicationId}.fileprovider"`, `exported="false"`, `grantUriPermissions="true"`) y añadir `res/xml/file_paths.xml` exponiendo `<cache-path name="shared_audio" path="shared_audio/" />`.
  - Implementar un helper de compartición (`AudioShareLauncher` / `AudioShareIntentFactory`) que obtenga el `Uri` vía `FileProvider.getUriForFile(...)`, configure `Intent(Intent.ACTION_SEND)` con tipo `audio/mp4`, `Intent.EXTRA_STREAM`, `ClipData.newRawUri(...)` y `Intent.FLAG_GRANT_READ_URI_PERMISSION`, y abra el selector del sistema (`Intent.createChooser`).
- **Reproductor de vista previa del archivo `.m4a`:**
  - Implementar un reproductor ligero de archivos locales (`AudioFilePlayer` / `AndroidAudioFilePlayer` sobre `MediaPlayer`) con `StateFlow` de estado (`isPlaying`, `positionMs`, `durationMs`) para reproducir, pausar y detener el propio archivo `.m4a` generado.
  - Preescuchar el `.m4a` final garantiza al usuario que el audio codificado suena correctamente antes de compartirlo.
- **Renovación completa de la pantalla `Inicio` (`HomeScreen` + `HomeViewModel`):**
  - Convertir `Inicio` en el flujo principal del pipeline completo:
    - Estado del motor TTS (indicador de carga o botón de reintento si hay error).
    - Selectores de idioma: **Idioma origen** (`Detectar automáticamente` + los 9 idiomas soportados), botón de **Intercambiar** (activo cuando el origen es manual) e **Idioma destino** (los 9 idiomas soportados).
    - Selector rápido del **perfil de voz activo** (perfiles clonados del usuario + voces integradas), sincronizado con `SettingsRepository`.
    - Campo de texto de entrada y botón principal **"Traducir y generar audio"** (mostrando **"Generar audio"** cuando origen == destino), con indicador de progreso por etapa y botón **Cancelar**.
    - Tarjeta de **Resultado y vista previa** una vez generado el audio:
      - Texto traducido (y etiqueta de idioma detectado si se usó autodetección).
      - Controles de reproducción (reproducir/pausar, barra de progreso interactiva o visual, tiempo actual / duración total).
      - Resumen técnico compacto (tamaño en KB y tiempos de traducción, síntesis y codificación).
      - Botón principal **"Compartir audio"** (`Intent.ACTION_SEND`).
    - Mensajes de error claros y accionables (p. ej. si falta descargar un paquete de idioma, indicando qué idioma descargar en la pestaña **Idiomas**).
- **Tests unitarios y documentación:**
  - Añadir tests unitarios (JUnit 5 + MockK) cubriendo `VoiceTranslationPipeline`, `SharedAudioStorage`, construcción de metadatos/parámetros de codificación AAC y `HomeViewModel` (pipeline completo, atajo mismo idioma, cancelación, errores de modelo faltante/codificación, vista previa y disparo de compartición).
  - Actualizar `android/README.md` documentando el pipeline completo, la codificación `.m4a` (AAC-LC) y la compartición mediante `FileProvider`.

## Fuera de alcance
- Codificación `.ogg` (Opus) o selector de formato en Ajustes (se usa exclusivamente `.m4a` AAC-LC en Fase 5 por compatibilidad universal desde `minSdk 26`).
- Historial persistente en UI de audios generados anteriormente.
- Implementación del teclado Android `InputMethodService` y envío mediante `InputConnection.commitContent` (Fases 6 y 7).
- Flujo de onboarding guiado y gestión avanzada de memoria en segundo plano (Fase 8).
- Internacionalización de cadenas de interfaz a los 8 idiomas objetivo (Fase 9).

## Decisiones
1. **Formato de salida único `.m4a` (AAC-LC):** Se utiliza `MediaCodec` + `MediaMuxer` generando `.m4a` (`audio/mp4`, AAC-LC mono) como formato único en Fase 5, asegurando compatibilidad nativa desde `minSdk 26` y reproducción fiable en WhatsApp y Telegram sin restricciones de API.
2. **Flujo principal unificado en `Inicio`:** `HomeScreen` pasa a ser el pipeline completo (`Origen [Auto/Manual] → Destino`, perfil de voz activo, texto traducido, reproductor de vista previa y botón **Compartir audio**). Cuando idioma origen y destino coinciden, sintetiza directamente sin traducir.
3. **Caché compartida con limpieza automática:** Los `.m4a` se almacenan en `cacheDir/shared_audio/` expuestos mediante `FileProvider`, conservando automáticamente los últimos 5 archivos recientes (y purgando los más antiguos / > 24 h) para no romper envíos en curso hacia WhatsApp o Telegram ni llenar el dispositivo.
4. **Criterio de validación:** `assembleDebug`, `testDebugUnitTest` (JUnit 5 + MockK), `lintDebug` y verificación manual en dispositivo físico `arm64-v8a` ejecutando el pipeline completo en **modo avión** y comprobando el envío real del `.m4a` a **WhatsApp** y **Telegram** como audio reproducible.

## Restricciones
- **Privacidad (Local-First):** Todo el pipeline (detección de idioma, traducción, síntesis con voz clonada y codificación `.m4a`) se ejecuta 100 % on-device y debe funcionar con el dispositivo en **modo avión**. La compartición solo ocurre cuando el usuario pulsa explícitamente **Compartir audio** y elige una app en el selector del sistema.
- **Gobernanza del stack (`specs/tech-stack.md`):** No se incorporan dependencias externas nuevas. Se utilizan exclusivamente las APIs estándar de Android (`MediaCodec`, `MediaMuxer`, `MediaPlayer`, `Intent.ACTION_SEND`) y `androidx.core.content.FileProvider` (ya incluido en `androidx.core:core-ktx`).
- **Hilos y estabilidad:** La traducción, síntesis y codificación nunca se ejecutan en el hilo principal (`Dispatchers.Default` / `Dispatchers.IO`). Cualquier cambio de texto o nueva generación detiene la reproducción activa y libera recursos correctamente.
- **Compatibilidad:** `minSdk 26`, `targetSdk 35`, `compileSdk 35`, ABI `arm64-v8a`.

## Entregables
- Contratos y modelos del pipeline en `domain/pipeline/`:
  - `PipelineStage.kt` (`TRANSLATING`, `SYNTHESIZING`, `ENCODING`).
  - `GeneratedVoiceAudio.kt` (metadatos del resultado generado y archivo `.m4a`).
  - `VoiceTranslationPipeline.kt` (caso de uso / orquestador testeable).
- Codificación, almacenamiento y reproducción de archivos en `audio/`:
  - Actualización de `AudioEncoder` en `audio/AudioConfig.kt` (`suspend fun encodePcmToM4a(pcm16: ShortArray, sampleRateHz: Int, outputFile: File): Result<EncodedAudio>`).
  - `AndroidAacAudioEncoder.kt` (codificador `MediaCodec` + `MediaMuxer` a `.m4a` AAC-LC).
  - `SharedAudioStorage.kt` (gestión de `cacheDir/shared_audio/` y limpieza automática).
  - `AudioFilePlayer.kt` / `AndroidAudioFilePlayer.kt` (reproductor de vista previa del `.m4a` con progreso `positionMs` / `durationMs`).
  - `AudioShareHelper.kt` (creación de `Uri` con `FileProvider` e `Intent.ACTION_SEND` con `FLAG_GRANT_READ_URI_PERMISSION`).
- Configuración Android para `FileProvider`:
  - `android/app/src/main/res/xml/file_paths.xml`.
  - Registro de `FileProvider` en `android/app/src/main/AndroidManifest.xml`.
- Registro de dependencias en `di/AppContainer.kt`.
- Renovación de `ui/screens/home/`:
  - `HomeViewModel.kt` (estado del pipeline, selectores de idioma/perfil, progreso por etapa, cancelación, vista previa y evento de compartición).
  - `HomeScreen.kt` (y subcomponentes limpios como `AudioPreviewCard.kt` si mejora la claridad).
  - Actualización de `ui/navigation/StoodApp.kt` y `android/app/src/main/res/values/strings.xml`.
- Tests unitarios (JUnit 5 + MockK) bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/`.
- Documentación actualizada en `android/README.md`.

## Supuestos abiertos
- En WhatsApp y Telegram en Android, compartir un archivo `.m4a` (`audio/mp4`) vía `Intent.ACTION_SEND` lo entrega como archivo/mensaje de audio reproducible dentro del chat; la apariencia exacta (burbuja de audio vs nota de voz) depende del cliente receptor y ambos formatos son válidos siempre que el audio sea reproducible sin errores.
- Algunos codecs hardware AAC en Android pueden requerir frecuencias estándar (p. ej. `24_000 Hz`, `22_050 Hz` o `44_100 Hz`); `neutts-mini-1` genera PCM a `24_000 Hz`, que forma parte de las frecuencias estándar de MPEG-4 AAC, pero el codificador deberá propagar un error limpio si el dispositivo rechazase la configuración.
