# Plan de Implementación — Fase 4: Traducción local on-device (ML Kit)

## Enfoque técnico
- **Dependencias ML Kit limpias y sin extras innecesarios:** Se añaden `com.google.mlkit:translate` y `com.google.mlkit:language-id` en el catálogo de versiones de Gradle, y se registra `Language Identification` en `specs/tech-stack.md` (y `specs/tech-stack.en.md`). Para integrar `com.google.android.gms.tasks.Task<T>` con Kotlin Coroutines sin añadir `kotlinx-coroutines-play-services`, se usa una pequeña utilidad `awaitTask()` con `suspendCancellableCoroutine`.
- **Arquitectura testeable mediante interfaces y adaptadores:** `MlKitLanguageModelManager` y `MlKitTranslationService` delegan las llamadas al SDK de ML Kit a través de interfaces ligeras (`MlKitRemoteModelGateway`, `MlKitTranslatorFactory`, `MlKitLanguageIdentifierClient`) para poder probar toda la lógica de negocio, estados de descarga, validación offline y manejo de errores en JVM con JUnit 5 + MockK sin depender de Google Play Services en los tests unitarios.
- **Traducción estrictamente offline tras descarga:** `MlKitTranslationService.translate(...)` comprueba previamente que el/los paquetes requeridos están descargados en `LanguageModelManager` y **no** dispara descargas automáticas al traducir; así se garantiza que la traducción funcione en modo avión y falle con un error tipado accionable si falta algún idioma.
- **Espacio ocupado real + estimado:** Un calculador de almacenamiento (`ModelStorageCalculator`) inspecciona el directorio de modelos ML Kit en `noBackupFilesDir` / `filesDir` para medir el espacio total ocupado en disco y combina ese dato con la estimación de ~30 MB por paquete de idioma.
- **UI autocontenida en `Idiomas`:** `LanguagesScreen` evoluciona para gestionar los 9 paquetes (estado, progreso, descarga con control Wi-Fi/datos móviles, borrado con confirmación y espacio ocupado) e incluye una tarjeta de **Prueba rápida de traducción** (autodetección o selección manual, intercambio de idiomas, resultado y latencia en `ms`), manteniendo `HomeScreen` intacta hasta la Fase 5.

## Tareas numeradas

1. **Actualizar documentación del stack y añadir dependencias ML Kit en Gradle**
   - Actualizar `specs/tech-stack.md` y `specs/tech-stack.en.md` en la sección *Inferencia Nativa e IA On-Device* para documentar `Google ML Kit Language Identification` (`com.google.mlkit:language-id`, 100 % offline) junto a `Google ML Kit On-Device Translation`.
   - Añadir en `android/gradle/libs.versions.toml` las versiones y artefactos `mlkit-translate` (`com.google.mlkit:translate`) y `mlkit-language-id` (`com.google.mlkit:language-id`).
   - Declarar ambas dependencias en `android/app/build.gradle.kts` y verificar que `assembleDebug` resuelve correctamente en `arm64-v8a`.

2. **Definir contratos de dominio de traducción y gestión de paquetes de idiomas**
   - Crear en `domain/translation/`:
     - `LanguagePackStatus.kt`: enum `NOT_DOWNLOADED`, `DOWNLOADING`, `DOWNLOADED`.
     - `LanguagePackInfo.kt`: `data class(language: SupportedLanguage, status: LanguagePackStatus, estimatedSizeMb: Int = 30)`.
     - `TranslationResult.kt`: `data class(translatedText: String, sourceLanguage: SupportedLanguage, targetLanguage: SupportedLanguage, wasAutoDetected: Boolean, translationTimeMs: Long)`.
     - `TranslationException.kt` (sealed class con casos `ModelsNotDownloaded(val missingLanguages: Set<SupportedLanguage>)`, `LanguageNotDetected`, `UnsupportedDetectedLanguage(val languageTag: String)`, `EmptyText`, `TranslationFailed(override val message: String, override val cause: Throwable? = null)`).
     - `LanguageModelManager.kt`: interfaz con `languagePacks: StateFlow<List<LanguagePackInfo>>`, `totalStorageBytes: StateFlow<Long>`, `suspend fun refreshDownloadedModels()`, `suspend fun downloadModel(language: SupportedLanguage, requireWifi: Boolean): Result<Unit>`, `suspend fun deleteModel(language: SupportedLanguage): Result<Unit>`, `suspend fun getDownloadedLanguages(): Set<SupportedLanguage>`.
     - `TranslationService.kt`: interfaz con `suspend fun detectLanguage(text: String): Result<SupportedLanguage>` y `suspend fun translate(text: String, sourceLanguage: SupportedLanguage?, targetLanguage: SupportedLanguage): Result<TranslationResult>` y `fun close()`.

3. **Implementar adaptadores ML Kit (`MlKitLanguageModelManager` y `MlKitTranslationService`)**
   - Crear en `data/translation/`:
     - `MlKitTaskExtensions.kt`: función suspendida `Task<T>.awaitTask(): T` usando `suspendCancellableCoroutine`.
     - `MlKitLanguageMapper.kt`: mapeo exhaustivo `SupportedLanguage.toMlKitCode(): String` y `fromMlKitCode(code: String): SupportedLanguage?` (incluyendo normalización de etiquetas BCP-47 como `zh-Hans` / `pt-PT` / `es-ES` → `zh` / `pt` / `es`).
     - `MlKitLanguageModelManager.kt`:
       - Envolver `RemoteModelManager.getInstance()` detrás de un gateway testeable (`MlKitRemoteModelGateway`).
       - Mantener `StateFlow<List<LanguagePackInfo>>` con los 9 idiomas, marcando descargas en curso por idioma (evitando descargas duplicadas simultáneas del mismo idioma).
       - Construir `DownloadConditions` respetando `requireWifi` (`requireWifi()` cuando `allowMobileDataForModels == false`).
       - Calcular el espacio ocupado en disco inspeccionando el directorio de modelos ML Kit (`noBackupFilesDir` / `filesDir`) y actualizando `totalStorageBytes` tras cada refresco, descarga o borrado.
     - `MlKitTranslationService.kt`:
       - Envolver `LanguageIdentification.getClient()` y `Translation.getClient(options)` detrás de interfaces testeables.
       - Implementar `detectLanguage(text)`: recortar texto, rechazar vacío, invocar ML Kit Language ID en `Dispatchers.Default`, mapear código BCP-47 a `SupportedLanguage` y devolver `LanguageNotDetected` (si `"und"`) o `UnsupportedDetectedLanguage` si queda fuera de los 9 idiomas.
       - Implementar `translate(text, sourceLanguage, targetLanguage)`:
         - Resolver idioma origen (manual o vía `detectLanguage`).
         - Si origen == destino, devolver inmediatamente el texto original con `translationTimeMs = 0L` (o medición real).
         - Verificar con `languageModelManager.getDownloadedLanguages()` que el idioma origen y el destino están descargados; si falta alguno, devolver `Result.failure(TranslationException.ModelsNotDownloaded(missing))`.
         - Obtener/cachear el `Translator` para el par `(source, target)` protegido por `Mutex`, ejecutar `translate(text)` y medir `translationTimeMs` con `SystemClock.elapsedRealtime()` / `measureTimeMillis`.
         - Exponer `close()` para cerrar todos los `Translator` cacheados y el `LanguageIdentifier`.

4. **Persistir preferencia de red en DataStore y registrar servicios en `AppContainer`**
   - Añadir `allowMobileDataForModels: Boolean = false` a `domain/model/AppSettings.kt`.
   - Actualizar `AppPreferencesDataSource`, `SettingsRepository` y `DataStoreSettingsRepository` con `setAllowMobileDataForModels(allow: Boolean)`.
   - Registrar `languageModelManager` y `translationService` en `di/AppContainer.kt` (`DefaultAppContainer`).

5. **Implementar `LanguagesViewModel` y la UI completa de `LanguagesScreen`**
   - Crear `ui/screens/languages/LanguagesViewModel.kt` con `StateFlow<LanguagesUiState>`:
     - Observar `languageModelManager.languagePacks`, `languageModelManager.totalStorageBytes` y `settingsRepository.settings` (`allowMobileDataForModels`).
     - Ejecutar `refreshDownloadedModels()` al inicializar y ante acción de reintentar.
     - Acciones de gestión de paquetes: `downloadLanguage(language)`, `deleteLanguage(language)`, `setAllowMobileData(allow)`, gestión de mensajes de error/feedback por descarga o borrado.
     - Estado y acciones de **Prueba rápida de traducción**:
       - `sourceLanguage: SupportedLanguage?` (`null` = "Detectar automáticamente").
       - `targetLanguage: SupportedLanguage` (por defecto `EN`, o `ES` si origen es `EN`).
       - `inputText: String`, `translatedText: String?`, `detectedSourceLanguage: SupportedLanguage?`, `translationTimeMs: Long?`, `isTranslating: Boolean`, `translationError: String?`.
       - Acciones `onInputTextChange`, `onSourceLanguageSelect`, `onTargetLanguageSelect`, `onSwapLanguages`, `onTranslateClick`, `onClearTranslation`.
   - Actualizar `ui/screens/languages/LanguagesScreen.kt` (y dividir en subcomponentes limpios en el mismo paquete si conviene, ej. `QuickTranslationCard.kt`) con Material 3:
     - Tarjeta resumen superior: paquetes descargados (`X / 9`), espacio ocupado en MB y switch **"Permitir descarga con datos móviles"** (con subtítulo explicativo de que por defecto solo descarga por Wi-Fi).
     - Sección **"Prueba rápida de traducción"**: chips/dropdowns de origen (`Detectar` + 9 idiomas) y destino (9 idiomas), botón de intercambio, campo de texto, botón **Traducir** con indicador de carga, resultado con idioma detectado y latencia en `ms`, y aviso claro si faltan paquetes por descargar.
     - Lista de los 9 idiomas con nombre en español y nativo, badge de código (`ES`, `EN`, ...), tamaño estimado (`~30 MB`), estado visual (`Descargado` / `Descargando...` / `No descargado`), botón **Descargar** o **Eliminar** (con `AlertDialog` de confirmación) y `LinearProgressIndicator` / `CircularProgressIndicator` durante la descarga.
   - Conectar `LanguagesViewModel` en `ui/navigation/StoodApp.kt` y mover todas las cadenas visibles a `android/app/src/main/res/values/strings.xml`.

6. **Escribir tests unitarios (JUnit 5 + MockK)**
   - `MlKitLanguageMapperTest`: verificar mapeo exacto de los 9 idiomas de `SupportedLanguage` y normalización de etiquetas BCP-47 con región/script (`es-ES`, `pt-BR`, `zh-Hans`, códigos no soportados).
   - `MlKitLanguageModelManagerTest`: probar refresco de modelos descargados, transición de estados (`NOT_DOWNLOADED` → `DOWNLOADING` → `DOWNLOADED`), propagación de `requireWifi`, prevención de descargas duplicadas, borrado de modelos y cálculo de espacio.
   - `MlKitTranslationServiceTest`: probar traducción con idioma origen manual, traducción con autodetección (`sourceLanguage = null`), atajo cuando origen == destino, fallo `ModelsNotDownloaded` con el conjunto exacto de idiomas faltantes, fallo `LanguageNotDetected` (`"und"`), fallo `UnsupportedDetectedLanguage` y reutilización/cierre de traductores.
   - `DataStoreSettingsRepositoryTest` (o test equivalente existente): verificar persistencia de `allowMobileDataForModels`.
   - `LanguagesViewModelTest`: probar descarga/eliminación de paquetes, cambio de preferencia Wi-Fi/datos móviles, intercambio de idiomas y flujo de prueba rápida de traducción (éxito con latencia, autodetección y error por modelo faltante).

7. **Actualizar documentación y ejecutar validación completa**
   - Actualizar `android/README.md` con una sección sobre traducción local con ML Kit (descarga inicial de paquetes de idiomas y funcionamiento 100 % offline posterior).
   - Ejecutar `assembleDebug`, `testDebugUnitTest` y `lintDebug`.
   - Realizar la validación manual en dispositivo físico `arm64-v8a` en **modo avión** según `validation.md` y registrar la evidencia en `validation.md`.
