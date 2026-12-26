# Plan de Implementación — Fase 8: Onboarding, gestión del modelo y estabilidad

## Resumen técnico
Añadir un asistente de onboarding guiado de 5 pasos (persistido en `SettingsRepository` y re-ejecutable desde Ajustes), reforzar `NeuTtsModelStorage` con verificación de espacio libre (`StatFs`) e integridad `SHA256SUMS`, blindar `NeuTtsEngine` contra condiciones de carrera en `release()`, cancelaciones en vuelo y `OutOfMemoryError`, e introducir `TtsEngineMemoryManager` para liberar el motor nativo tras 2 minutos de inactividad en segundo plano o ante `onTrimMemory`/`onLowMemory`, con recarga transparente bajo demanda.

---

## Tareas ordenadas

### 1. Extender `AppSettings` y `SettingsRepository` con `onboardingCompleted`
- Añadir `onboardingCompleted: Boolean = false` a `AppSettings`.
- Actualizar `AppPreferencesDataSource`, `SettingsRepository` y `DataStoreSettingsRepository` con `setOnboardingCompleted(completed: Boolean)`.
- Añadir pruebas unitarias en `DataStoreSettingsRepositoryTest` para la lectura y persistencia de `onboardingCompleted`.

### 2. Implementar `StorageSpaceChecker` y reforzar `NeuTtsModelStorage` (espacio + `SHA256SUMS`)
- Crear `StorageSpaceChecker` (interfaz en `domain/storage/` + implementación `AndroidStorageSpaceChecker` basada en `StatFs` en `data/storage/`) y la excepción `InsufficientStorageException(requiredBytes: Long, availableBytes: Long)`.
- Ampliar `ModelAssetsResult` en `NeuTtsModelStorage.kt` con `InsufficientStorage(requiredBytes: Long, availableBytes: Long)`.
- Actualizar `NeuTtsModelStorage`:
  - Recibir `StorageSpaceChecker` inyectable (con valor por defecto basado en `baseFilesDir`).
  - Antes de extraer los GGUF faltantes, verificar que hay espacio libre suficiente (p. ej. ≥ 200 MB) y retornar `ModelAssetsResult.InsufficientStorage` si no alcanza, limpiando cualquier `.tmp` si ocurre `IOException`.
  - Implementar `verifyIntegrity(): ModelIntegrityResult` leyendo `assets/neutts/SHA256SUMS` y comprobando los hashes SHA-256 de los archivos extraídos en `filesDir/neutts/` (re-extrayendo automáticamente archivos dañados o incompletos si hay espacio suficiente).
  - Exponer `ensureAssets(verifyChecksums: Boolean = false)` y un método `repairModelAssets()` reutilizable desde Onboarding y Ajustes.

### 3. Endurecer `NeuTtsEngine`: sincronización de `release()`, cancelación limpia y prevención de OOM
- Actualizar `TtsEngineState` para reflejar claramente errores de espacio insuficiente (`InsufficientStorage` o `Error` con categoría tipada `TtsErrorKind`: `INSUFFICIENT_STORAGE`, `OUT_OF_MEMORY`, `CORRUPTED_MODEL`, `GENERIC`).
- Refactorizar `NeuTtsEngine`:
  - Usar estado atómico (`AtomicBoolean` para `pendingRelease` e `isBusy`) junto al `Mutex` existente para que `release()` **nunca** destruya `nativeHandle` en paralelo a una llamada JNI activa:
    - Si `mutex.tryLock()` tiene éxito, liberar inmediatamente `nativeHandle` bajo el lock y pasar a `TtsEngineState.Uninitialized`.
    - Si el `Mutex` está ocupado por `initialize()`, `synthesize()` o `createVoice()`, marcar `pendingRelease = true` para que al terminar el bloque `try/finally` se libere `nativeHandle` de forma segura.
  - En `initialize()`, `synthesize()` y `createVoice()`:
    - Comprobar `ensureActive()` antes de entrar a JNI y al salir de JNI.
    - Si la corrutina se cancela (`CancellationException`), restaurar `_state` a `TtsEngineState.Ready` (o `Uninitialized` si se ejecuta `pendingRelease`) y repropagar `CancellationException`.
    - Capturar `OutOfMemoryError` explícitamente, liberar `nativeHandle` inmediatamente para recuperar RAM y emitir un estado/resultado de error recuperable (`TtsErrorKind.OUT_OF_MEMORY`).
  - Garantizar que `initialize()` limpia `pendingRelease = false` al empezar una nueva carga explícita.

### 4. Crear `TtsEngineMemoryManager` e integrarlo en `StoodApplication`, `MainActivity` y `StoodInputMethodService`
- Crear `TtsEngineMemoryManager` (inyectando `TtsEngine`, `SharedAudioStorage` opcional para limpieza de temporales antiguos, `CoroutineScope` e `idleTimeoutMs = 120_000L`):
  - Trackear dos fuentes de visibilidad/actividad independientes: `setAppForeground(inForeground: Boolean)` y `setImeVisible(visible: Boolean)`, más `notifyEngineActivity()`.
  - Cuando **ambas** (`appInForeground == false && imeVisible == false`), programar un `Job` de espera de `idleTimeoutMs` (2 minutos) que invoque `ttsEngine.release()` si sigue inactivo.
  - Si cualquiera de las dos superficies vuelve a estar visible o se llama a `notifyEngineActivity()`, cancelar el temporizador pendiente.
  - Exponer `onTrimMemory(level: Int)` y `onLowMemory()`:
    - Ante niveles críticos/bajos (`TRIM_MEMORY_RUNNING_LOW`, `TRIM_MEMORY_RUNNING_CRITICAL`, `TRIM_MEMORY_COMPLETE`, `TRIM_MEMORY_MODERATE`, `TRIM_MEMORY_BACKGROUND`, u `onLowMemory()`), o `TRIM_MEMORY_UI_HIDDEN` cuando el IME no está visible, cancelar el temporizador y llamar a `ttsEngine.release()` (respetando la liberación diferida si hay síntesis en curso).
- Registrar `TtsEngineMemoryManager` en `AppContainer` y conectarlo en:
  - `StoodApplication`: sobrescribir `onTrimMemory(level)` y `onLowMemory()` delegando a `container.ttsEngineMemoryManager`.
  - `MainActivity`: reportar `setAppForeground(true)` en `onStart()` y `setAppForeground(false)` en `onStop()`.
  - `StoodInputMethodService`: reportar `setImeVisible(true)` en `onWindowShown()` y `setImeVisible(false)` en `onWindowHidden()` / `onDestroy()`, además de `onTrimMemory`/`onLowMemory` si llegan al servicio.
- Verificar que `HomeViewModel`, `VoiceProfilesViewModel` y `KeyboardVoiceController` reinicializan `ttsEngine` bajo demanda automáticamente si `ttsEngine.state.value is TtsEngineState.Uninitialized` tras una liberación en segundo plano.

### 5. Unificar validaciones de espacio y mensajes de error recuperables
- Crear un mapeador centralizado (`StoodErrorMapper.kt` o equivalente) que traduzca excepciones y estados (`InsufficientStorageException`, `OutOfMemoryError`, `LanguageModelNotDownloadedException`, `TtsEngineState.MissingAssets`, `IOException` por disco lleno, errores de red/Wi-Fi en ML Kit) en errores amigables con acción sugerida (`Retry`, `OpenLanguages`, `OpenApp`, `RepairModel`).
- Comprobar espacio disponible con `StorageSpaceChecker` antes de:
  - Descargar un idioma en `LanguagesViewModel` (≥ 60 MB).
  - Grabar/guardar un perfil de voz en `VoiceProfilesViewModel` (≥ 25 MB).
  - Generar/codificar audio `.m4a` en `HomeViewModel` y `KeyboardVoiceController` (≥ 25 MB).
- Mostrar banners/mensajes de error claros y recuperables en `HomeScreen`, `LanguagesScreen`, `VoiceProfilesScreen` y `KeyboardTopBar`.

### 6. Implementar el flujo de Onboarding guiado (5 pasos) e integrarlo en `StoodApp` y `SettingsScreen`
- Crear `OnboardingModels.kt` y `OnboardingViewModel.kt` bajo `ui/screens/onboarding/`:
  - Estado con `currentStep` (`WELCOME`, `MODEL_CHECK`, `VOICE_PROFILE`, `LANGUAGES`, `KEYBOARD_SETUP`), estado de verificación del modelo (`Idle`, `Checking`, `Ready`, `InsufficientStorage`, `Error`), estado del permiso de micrófono y perfiles existentes, lista de idiomas recomendados/soportados con progreso de descarga, y estado `ImeStatus` del teclado.
  - Acciones: `nextStep()`, `previousStep()`, `skipCurrentStep()`, `verifyAndPrepareModel()`, `onMicrophonePermissionResult(granted: Boolean)`, `downloadLanguage(language)`, `refreshImeStatus(status)`, `completeOnboarding()`.
- Crear `OnboardingScreen.kt` (Material 3):
  - Indicador de progreso superior (`Paso X de 5`) y diseño limpio adaptable a pantallas pequeñas con scroll.
  - Paso 1 (Bienvenida): propuesta de valor y privacidad 100 % local.
  - Paso 2 (Modelo y espacio): ejecución automática al entrar (o bajo botón), verificación de espacio libre + extracción/integridad `SHA256SUMS`, con reintento ante error.
  - Paso 3 (Micrófono y primer perfil): solicitud de `RECORD_AUDIO` con `rememberLauncherForActivityResult`, estado de permiso denegado con acceso a Ajustes de la app, creación rápida del primer perfil (reutilizando `VoiceRecorderSheet` / `VoiceImportDialog`) u opción **Usar voz incluida por ahora**.
  - Paso 4 (Idiomas ML Kit): descarga en 1 toque de idiomas recomendados (`ES`, `EN` + resto) con indicador de espacio y opción **Omitir por ahora**.
  - Paso 5 (Activar teclado): tarjetas interactivas con `ImeStatusChecker` (estado en vivo al volver de Ajustes con `ON_RESUME`), botones **Activar teclado** y **Seleccionar teclado**, y botón final **Empezar a usar Stood**.
- Actualizar `StoodApp.kt` para:
  - Mostrar `OnboardingScreen` a pantalla completa (sin `NavigationBar` inferior) cuando `!settings.onboardingCompleted` o cuando el usuario pulse **Repetir asistente de configuración** desde `SettingsScreen`.
  - Mantener la navegación habitual en cuanto `onboardingCompleted == true`.
- Actualizar `SettingsScreen.kt` añadiendo una tarjeta de **Configuración y mantenimiento** con:
  - Botón **Repetir asistente de configuración** (abre el onboarding).
  - Botón **Verificar archivos del modelo** (ejecuta comprobación de integridad `SHA256SUMS` y reparación si hace falta, mostrando el resultado inline).
- Añadir todas las cadenas necesarias en `android/app/src/main/res/values/strings.xml`.

### 7. Tests unitarios (JUnit 5 + MockK)
- Crear/actualizar tests bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/`:
  - `NeuTtsModelStorageTest`: verificación de `SHA256SUMS` válida, detección y re-extracción de archivo corrupto, detección de espacio insuficiente y limpieza de archivos `.tmp`.
  - `NeuTtsEngineTest`: liberación concurrente diferida mientras `synthesize` está en curso, cancelación cooperativa en vuelo sin bloquear el estado, recuperación tras `OutOfMemoryError` y recarga transparente en el siguiente `initialize()`.
  - `TtsEngineMemoryManagerTest`: temporizador de 2 minutos al pasar a segundo plano, cancelación del temporizador si vuelve app o IME, liberación inmediata ante `onTrimMemory`/`onLowMemory`.
  - `OnboardingViewModelTest`: navegación entre los 5 pasos, verificación del modelo, pasos opcionales saltables, persistencia de `onboardingCompleted = true` al finalizar.
  - `StoodErrorMapperTest`: mapeo de espacio insuficiente, OOM, idioma no descargado y archivos faltantes.
  - Actualizar tests existentes de `DataStoreSettingsRepositoryTest`, `HomeViewModelTest`, `VoiceProfilesViewModelTest`, `LanguagesViewModelTest` y `KeyboardVoiceControllerTest` según las nuevas dependencias inyectadas.

### 8. Documentación y verificación final
- Actualizar `android/README.md` documentando el asistente de onboarding, la verificación de integridad `SHA256SUMS`, la política de liberación de memoria del motor nativo y la recuperación ante errores.
- Ejecutar las validaciones automatizadas (`assembleDebug`, `testDebugUnitTest`, `lintDebug`) y completar la validación manual en dispositivo físico `arm64-v8a` siguiendo `validation.md`.
