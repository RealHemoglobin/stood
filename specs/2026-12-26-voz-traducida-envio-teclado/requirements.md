# Requisitos — Fase 7: Voz traducida y envío directo desde el teclado

## Contexto
Esta especificación corresponde a la **Fase 7** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Tras completar el pipeline local completo en la app principal (Fase 5: `Texto → Traducción ML Kit → Síntesis NeuTTS Mini 1 → .m4a AAC`) y el teclado Android base `StoodInputMethodService` con barra superior y controlador desacoplado (Fase 6), el objetivo de esta fase es conectar la traducción local, la síntesis de voz clonada y el envío directo de audio desde la barra superior del teclado para que el usuario pueda escribir en su idioma dentro de WhatsApp, Telegram u otra app de mensajería y enviar el audio traducido con su propia voz sin salir del chat.

## Alcance
- **Persistencia compartida de par de idiomas en `SettingsRepository`:**
  - Extender `AppSettings`, `AppPreferencesDataSource` y `SettingsRepository` para persistir el idioma origen (`sourceLanguageCode: String?`, `null` = detección automática) y el idioma destino (`targetLanguageCode: String`, por defecto `SupportedLanguage.ENGLISH.code`), compartidos entre la app principal y el IME.
- **Barra superior de acciones de voz (`KeyboardTopBar`) en el teclado:**
  - Sustituir el contenido placeholder de la franja central de `KeyboardTopBar` por controles compactos y accesibles:
    - **Selector rápido de idiomas (`Origen → Destino`):** chip compacto (ej. `Auto → EN` o `ES → EN`) que muestra los códigos ISO activos y al pulsarlo abre un panel inline dentro del teclado.
    - **Selector rápido de perfil de voz activo:** chip compacto con el nombre truncado del perfil activo (propio o voz incluida por defecto) que al pulsarlo abre el panel inline de selección de perfil.
    - **Botón principal "Traducir y generar audio":** habilitado cuando hay texto no vacío en el campo de entrada y el campo no es sensible (contraseña); deshabilitado visualmente cuando el campo está vacío o protegido.
    - **Acceso a la app principal:** botón discreto de ajustes para abrir `MainActivity` si el usuario quiere descargar idiomas o grabar un nuevo perfil.
- **Selectores rápidos inline dentro del teclado (sin salir de la app activa):**
  - Al tocar el chip de idiomas o el chip de perfil de voz, un panel compacto **sustituye temporalmente la rejilla QWERTY** (manteniendo la misma altura aproximada del teclado para evitar saltos bruscos de pantalla) y permite seleccionar en 1 toque:
    - **Panel de idiomas:** selección de idioma origen (`Auto` + los 9 idiomas soportados por `neutts-mini-1`), selección de idioma destino (los 9 idiomas soportados), botón rápido de intercambio (`↔`) cuando el origen no es `Auto`, e indicación visual de si el paquete ML Kit está descargado (sin bloquear la selección, con acceso directo a la app si falta descargar).
    - **Panel de perfil de voz:** lista de perfiles clonados del usuario + voces incluidas (*built-in*), marcando el activo; al elegir uno se persiste en `SettingsRepository` (`setActiveVoiceProfileId`) y se cierra el panel volviendo al QWERTY.
    - Botón claro para cerrar el panel y volver al teclado QWERTY.
- **Ejecución asíncrona del pipeline con carga bajo demanda de `NeuTtsEngine`:**
  - **Arranque instantáneo preservado:** abrir el teclado NO inicializa `NeuTtsEngine` ni carga los pesos nativos (~90 MB). La inicialización se dispara **bajo demanda** la primera vez que el usuario pulsa "Traducir y generar audio" (mostrando estado `Cargando motor de voz…`).
  - **Lectura del texto completo a traducir:** extender `ImeConnection` para leer el texto completo del campo activo (hasta un límite seguro, p. ej. 2 000 caracteres) antes de ejecutar el pipeline, respetando siempre los campos sensibles (contraseñas).
  - **Estados visibles durante la ejecución:** indicador visual de progreso con texto por etapa (`Cargando motor…` → `Traduciendo…` → `Sintetizando voz…` → `Codificando audio…`) y botón **Cancelar** que aborta la corrutina en curso y limpia cualquier archivo temporal generado.
  - **Errores claros y recuperables:** si falta un paquete de idioma ML Kit, el motor de voz no tiene pesos, el campo está vacío o ocurre un error de síntesis/codificación, mostrar un mensaje conciso inline en la barra superior con acción de cierre y, cuando aplique (idioma no descargado / modelo ausente), acceso rápido para abrir la app principal.
- **Mini barra de resultado (preescucha, envío y descarte):**
  - Al finalizar la generación del archivo `.m4a`, mostrar en la zona superior una mini barra de resultado que incluye:
    - Vista resumida del texto traducido (1 línea con elipsis) y duración del audio.
    - Botón **Play / Stop** para preescuchar el `.m4a` localmente usando `AudioFilePlayer` antes de enviarlo (deteniendo la reproducción automáticamente si se cierra el teclado, se descarta o se envía).
    - Botón **Enviar** para entregar el audio a la app activa.
    - Botón **Descartar (`✕`)** para volver al estado normal sin borrar el texto del campo.
- **Envío de audio (`commitContent` primero + fallback `ACTION_SEND`) y limpieza del campo:**
  - **Paso 1 — `InputConnectionCompat.commitContent`:** comprobar si `EditorInfoCompat.getContentMimeTypes(editorInfo)` declara soporte para `audio/mp4` o `audio/*`. Si lo soporta, construir `InputContentInfoCompat` con la URI de `FileProvider` (`audio/mp4`), pasar el flag `INPUT_CONTENT_GRANT_READ_URI_PERMISSION` y llamar a `InputConnectionCompat.commitContent`.
  - **Paso 2 — Fallback `Intent.ACTION_SEND`:** si la app activa no declara soporte de audio en `EditorInfo` o `commitContent` devuelve `false`:
    - Primero intentar lanzar `Intent.ACTION_SEND` con `setPackage(editorInfo.packageName)` (si `packageName` es válido, distinto del propio paquete de Stood y el `PackageManager` resuelve alguna actividad capaz de recibir `audio/mp4`), añadiendo `FLAG_ACTIVITY_NEW_TASK` y `FLAG_GRANT_READ_URI_PERMISSION` para abrir directamente la app activa (p. ej. WhatsApp o Telegram).
    - Si la app activa no resuelve `ACTION_SEND` para `audio/mp4`, abrir el selector estándar del sistema (`Intent.createChooser`) con `FLAG_ACTIVITY_NEW_TASK` y `FLAG_GRANT_READ_URI_PERMISSION`.
  - **Limpieza del campo de texto:** solo cuando el envío se haya lanzado con éxito (`commitContent` devuelva `true` o `startActivity` de `ACTION_SEND` no lance excepción), limpiar el texto del campo de entrada activo mediante `ImeConnection.clearCurrentText()` y reiniciar el estado de la barra de resultado. Si el usuario cancela, descarta o el envío falla, el texto escrito se conserva intacto en el campo.
- **Tests unitarios y documentación:**
  - Tests unitarios con JUnit 5 + MockK cubriendo el controlador de voz del IME (`KeyboardVoiceController`), la estrategia de envío (`commitContent` vs `ACTION_SEND` dirigido vs chooser), la limpieza condicional del campo de texto, los selectores inline y la persistencia del par de idiomas en `SettingsRepository`.
  - Actualización de `android/README.md` documentando el flujo de voz traducida y envío desde el teclado.

## Fuera de alcance
- Liberación automática agresiva de memoria del motor nativo en segundo plano y onboarding guiado paso a paso (Fase 8).
- Internacionalización completa de las cadenas de interfaz a los 8 idiomas objetivo (Fase 9).
- Escritura por deslizamiento (*swipe typing*) y barra de sugerencias de palabras (Fase 10).
- Inyección de audio en llamadas telefónicas o VoIP (excluido por `specs/constitution.md`).
- Envío de texto traducido sin audio (el objetivo de esta fase es el flujo de voz traducida).

## Decisiones
1. **Flujo de confirmación en la barra superior:** Al pulsar "Traducir y generar audio" se muestra progreso con botón **Cancelar**; al finalizar aparece una mini barra de resultado con texto traducido, **Play/Stop** para preescuchar, **Enviar** y **Descartar**, evitando envíos accidentales.
2. **Limpieza del campo de texto tras envío exitoso:** Una vez confirmado el lanzamiento del envío (`commitContent` exitoso o `ACTION_SEND` iniciado sin error), el IME limpia automáticamente el texto del campo para evitar enviar duplicado el texto original; si se cancela, se descarta o falla, el texto permanece intacto.
3. **Selectores inline dentro del teclado:** Los chips de idioma (`Origen → Destino`) y perfil de voz abren un panel inline que sustituye temporalmente la rejilla QWERTY dentro del propio IME y persiste la selección en `SettingsRepository`, sin sacar al usuario de WhatsApp/Telegram.
4. **Carga bajo demanda de `NeuTtsEngine` + envío en cascada:** El motor nativo se inicializa solo al solicitar la primera síntesis desde el teclado. Para enviar, se intenta primero `InputConnectionCompat.commitContent` cuando `EditorInfo` acepta `audio/mp4`/`audio/*`, y en caso contrario se usa `Intent.ACTION_SEND` con `setPackage(editorInfo.packageName)` si resuelve en la app activa, o `Intent.createChooser` como último fallback.
5. **Validación exigida:** `assembleDebug`, `testDebugUnitTest` (JUnit 5 + MockK), `lintDebug` y verificación manual en dispositivo físico `arm64-v8a` probando WhatsApp y Telegram en modo avión.

## Restricciones
- **Privacidad (Local-First):** 100 % offline en traducción (ML Kit), síntesis (`neutts-mini-1`), codificación (`.m4a`) y compartición local vía `FileProvider`. Ningún dato sale a internet ni se guarda historial de textos escritos.
- **Gobernanza del stack (`specs/tech-stack.md`):** Sin nuevas dependencias externas. Se reutilizan `VoiceTranslationPipeline`, `AudioFilePlayer`, `AudioShareHelper`, `FileProvider`, `androidx.core.view.inputmethod.EditorInfoCompat` y `InputConnectionCompat` (incluidos en `androidx.core:core-ktx`).
- **Ciclo de vida y estabilidad del IME:** Detener la reproducción de preescucha y cancelar trabajos en curso si se destruye el servicio (`onDestroy`), evitar fugas de corrutinas o `MediaPlayer`, y no bloquear nunca el hilo principal durante carga del modelo, traducción, síntesis o codificación.
- **Compatibilidad:** `minSdk 26`, `targetSdk 35`, `compileSdk 35`, ABI `arm64-v8a`. Recordar `Intent.FLAG_ACTIVITY_NEW_TASK` obligatorio al lanzar `ACTION_SEND` desde un `Service` (`InputMethodService`).

## Entregables
- Extensión de ajustes compartidos:
  - Actualización de `AppSettings.kt`, `AppPreferencesDataSource.kt`, `SettingsRepository.kt`, `DataStoreSettingsRepository.kt` (y sincronización con `HomeViewModel.kt` si aplica) para persistir `sourceLanguageCode` y `targetLanguageCode`.
- Extensión de la capa IME en `android/app/src/main/java/com/quantizity/stoodKeyboard/ime/`:
  - `ImeConnection.kt`: añadir lectura de texto completo (`readFullText`), limpieza del campo (`clearCurrentText`) y envío `commitAudioContent(...)` vía `InputConnectionCompat.commitContent`.
  - `KeyboardAudioSender.kt`: estrategia desacoplada y testeable de envío de audio (`commitContent` → `ACTION_SEND` dirigido a `packageName` activo → `Intent.createChooser`).
  - `KeyboardVoiceModels.kt`: modelos de estado de voz del teclado (`KeyboardPanelMode`, `KeyboardVoiceUiState`, `VoicePipelineUiStatus`, `AudioSendOutcome`).
  - `KeyboardVoiceController.kt`: controlador desacoplado en Kotlin puro que coordina inicialización bajo demanda de `TtsEngine`, ejecución cancelable de `VoiceTranslationPipeline`, preescucha con `AudioFilePlayer`, envío con `KeyboardAudioSender`, limpieza condicional del texto y persistencia de idioma/perfil en `SettingsRepository`.
  - Actualización de `StoodInputMethodService.kt` para conectar `KeyboardVoiceController`, `EditorInfo` (`packageName` y `contentMimeTypes`), ciclo de vida de preescucha y limpieza en `onDestroy` / `onWindowHidden`.
- Componentes Compose del teclado bajo `ime/ui/`:
  - Actualización de `KeyboardTopBar.kt` con chips de idioma y perfil, botón "Traducir y generar audio", barra de progreso con cancelar, mini barra de resultado (preescucha + enviar + descartar) y banner compacto de error.
  - `KeyboardInlinePanels.kt`: paneles inline de selección de idioma (`Origen → Destino`, `Auto`, intercambio `↔`, estado de descarga) y de selección de perfil de voz (propios + *built-in*).
  - Actualización de `KeyboardView.kt` para alternar limpiamente entre la rejilla QWERTY y los paneles inline manteniendo una altura estable.
- Cadenas de texto en `android/app/src/main/res/values/strings.xml`.
- Tests unitarios (JUnit 5 + MockK) bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/ime/` y actualización de tests de ajustes/preferencias si aplica.
- Documentación actualizada en `android/README.md`.

## Supuestos abiertos
- WhatsApp y Telegram en Android suelen declarar `image/*` o `image/gif` en `EditorInfo.contentMimeTypes` pero no siempre `audio/mp4`; en esos casos el flujo caerá automáticamente al fallback `Intent.ACTION_SEND` dirigido al paquete de la app activa, donde el usuario solo elige el chat destino y pulsa enviar.
- En campos de texto personalizados de algunas apps que no soportan `getExtractedText` o `deleteSurroundingText` más allá del texto visible, `clearCurrentText()` hará el mejor esfuerzo (`setSelection` / `deleteSurroundingText`) sin lanzar excepciones ni bloquear el envío.
