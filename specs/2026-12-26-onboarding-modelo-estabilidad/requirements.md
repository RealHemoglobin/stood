# Requisitos — Fase 8: Onboarding, gestión del modelo y estabilidad

## Contexto
Esta especificación corresponde a la **Fase 8** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Tras completar el flujo de voz traducida y envío directo desde el teclado en la Fase 7, **Stood Keyboard** ya cuenta con toda su funcionalidad núcleo offline (clonación vocal local, traducción ML Kit, pipeline `.m4a` y teclado `InputMethodService`). El objetivo de esta fase es asegurar una primera experiencia clara y guiada para usuarios nuevos, endurecer la gestión de memoria y concurrencia del motor nativo `neutts-mini-1` en uso diario (cambios rápidos de app/teclado, presión de memoria y cancelaciones) y ofrecer mensajes de error accionables y recuperación limpia ante falta de espacio o idiomas no descargados.

## Alcance
- **Flujo de onboarding guiado paso a paso (primer arranque y re-ejecutable desde Ajustes):**
  - Persistir el estado de finalización del onboarding (`onboardingCompleted: Boolean = false`) en `AppSettings` / `AppPreferencesDataSource` / `SettingsRepository`.
  - Mostrar automáticamente el asistente al primer arranque (`onboardingCompleted == false`), con indicador visual de progreso (pasos 1 a 5), botón **Siguiente / Continuar**, opción **Omitir por ahora** en los pasos opcionales y acceso para **re-ejecutar el asistente de configuración** en cualquier momento desde `SettingsScreen`.
  - **Paso 1 — Bienvenida y privacidad:** resumen claro de qué hace Stood Keyboard y garantía 100 % local (el audio y los textos no salen del dispositivo).
  - **Paso 2 — Preparación y verificación del modelo `neutts-mini-1` y espacio libre:**
    - Comprobar espacio libre en almacenamiento interno antes de extraer/verificar los archivos del modelo desde `assets/neutts/` a `filesDir/neutts/`.
    - Extraer los pesos (`neutts-backbone-q8_0.gguf`, `neutts-decoder-q8_0.gguf`, `neutts-voice-encoder-q8_0.gguf`, `neutts-data/`, `japanese/`, `voices/`) con indicador de progreso y verificar la integridad mediante `assets/neutts/SHA256SUMS` (re-extrayendo automáticamente archivos corruptos o incompletos).
    - Mostrar estado claro (`Verificando…`, `Listo`, `Espacio insuficiente` o `Faltan archivos / error`) con botón **Reintentar** en caso de fallo recuperable.
  - **Paso 3 — Permiso de micrófono y primer perfil de voz (opcional/saltable):**
    - Solicitar el permiso `RECORD_AUDIO` de forma guiada con explicación clara (y manejo del caso de permiso denegado o denegado permanentemente con acceso a los ajustes de la app).
    - Permitir crear el primer perfil de voz clonado directamente desde el onboarding (reutilizando la grabación guiada o la importación de audio ya existentes) o saltar este paso para usar temporalmente una de las voces integradas (*built-in*, p. ej. Carmen/Amelia).
  - **Paso 4 — Idiomas de traducción offline ML Kit (opcional/saltable):**
    - Mostrar los idiomas recomendados/principales (p. ej. español e inglés destacados + resto de idiomas soportados) con su estado actual (descargado / pendiente / descargando), tamaño aproximado y botón de descarga directa reutilizando `LanguageModelManager`.
    - Comprobar espacio disponible antes de iniciar descargas y mostrar avisos claros si no hay conexión o se requiere Wi-Fi según la preferencia `allowMobileDataForModels`.
  - **Paso 5 — Activación y selección de Stood Keyboard:**
    - Mostrar estado en tiempo real de `ImeStatusChecker` (habilitado / seleccionado) actualizándose automáticamente al volver de los ajustes del sistema (`ON_RESUME`).
    - Botones directos para abrir los ajustes de teclados del sistema (`ACTION_INPUT_METHOD_SETTINGS`) y mostrar el selector de teclado (`showInputMethodPicker`), más botón final **Empezar a usar Stood** que marca `onboardingCompleted = true` y lleva a `HomeScreen`.
- **Verificación de integridad del modelo y comprobación de almacenamiento (`StorageSpaceChecker` + `NeuTtsModelStorage`):**
  - Introducir un comprobador desacoplado y testeable de espacio libre en disco (`StorageSpaceChecker`, respaldado por `StatFs` en Android) con umbrales claros para:
    - Extracción de `neutts-mini-1` (p. ej. margen mínimo seguro de ~200 MB si faltan los GGUF por extraer).
    - Descarga de paquetes de idioma ML Kit (margen mínimo seguro de ~60 MB).
    - Grabación/creación de perfil de voz y generación/codificación `.m4a` (margen mínimo seguro de ~25 MB).
  - Ampliar `NeuTtsModelStorage` para:
    - Verificar espacio antes de extraer archivos grandes (evitando fallos parciales a mitad de copia y borrando siempre `.tmp` residuales).
    - Leer `SHA256SUMS` y validar los hashes de los archivos extraídos (al menos durante la verificación explícita del onboarding y/o al detectar fallos de carga), re-extrayendo automáticamente cualquier archivo cuyo SHA-256 no coincida.
    - Exponer un resultado explícito de espacio insuficiente (`ModelAssetsResult.InsufficientStorage(requiredBytes, availableBytes)`).
- **Gestión de memoria del motor nativo, prevención de OOM y cancelación limpia:**
  - **Sincronización segura de `release()` y cancelación en `NeuTtsEngine`:**
    - Corregir el acceso concurrente de `release()` frente a `initialize()`, `synthesize()` y `createVoice()`: nunca destruir `nativeHandle` mientras una llamada JNI esté ejecutándose en otro hilo.
    - Si se solicita `release()` mientras una síntesis o creación de voz está en curso, marcar una bandera de **liberación diferida** (`pendingRelease`) y ejecutar `releaseInternal()` de forma segura al salir del bloqueo o al finalizar la llamada nativa.
    - Soportar cancelación cooperativa en `initialize()`, `synthesize()` y `createVoice()`: si la corrutina que solicitó la síntesis se cancela durante la espera del `Mutex` o durante la ejecución nativa, descartar el resultado limpiamente, propagar `CancellationException` sin dejar `TtsEngineState` bloqueado en `Synthesizing` ni corromper el estado interno, y ejecutar la liberación diferida si estaba pendiente.
    - Capturar `OutOfMemoryError` en la carga del modelo, síntesis y creación de voz para liberar recursos nativos inmediatamente y transicionar a un estado `TtsEngineState.Error` recuperable (en lugar de cerrar la app).
  - **Gestor de ciclo de vida y memoria (`TtsEngineMemoryManager`):**
    - Coordinar la vida del motor nativo entre la app principal (`MainActivity`) y el teclado (`StoodInputMethodService`) registrando qué superficies están activas y cuándo ocurrió la última actividad de síntesis/uso.
    - **Liberación por inactividad en segundo plano:** cuando ni la app ni la ventana del teclado estén visibles/activas, programar un temporizador configurable (por defecto **2 minutos**) tras el cual se invoca `ttsEngine.release()` si no hay ninguna síntesis en curso (y cancelar el temporizador si vuelve a haber actividad).
    - **Reacción a presión de memoria del sistema:** conectar `StoodApplication.onTrimMemory(level)` y `onLowMemory()` con `TtsEngineMemoryManager`:
      - Ante presión moderada/alta en segundo plano (`TRIM_MEMORY_UI_HIDDEN` cuando el IME no está visible + niveles `TRIM_MEMORY_BACKGROUND`, `TRIM_MEMORY_MODERATE`, `TRIM_MEMORY_COMPLETE`, `TRIM_MEMORY_RUNNING_LOW`, `TRIM_MEMORY_RUNNING_CRITICAL` u `onLowMemory()`), solicitar la liberación inmediata (o diferida si hay una síntesis en curso) del motor nativo y limpiar archivos `.m4a` temporales antiguos si aplica.
    - **Recarga transparente bajo demanda:** tras cualquier liberación automática o por memoria, el siguiente intento de síntesis (tanto en `HomeViewModel`, `VoiceProfilesViewModel` como en `KeyboardVoiceController`) debe reinicializar `NeuTtsEngine` de forma transparente sin requerir reinicio de la app ni del teclado.
- **Mensajes de error claros y recuperación accionable:**
  - Unificar el mapeo de errores técnicos (`OutOfMemoryError`, `IOException` / `ENOSPC`, `InsufficientStorageException`, `LanguageModelNotDownloadedException`, `TtsEngineState.MissingAssets`, red/Wi-Fi en descargas ML Kit) hacia mensajes claros para el usuario en español con acciones directas de recuperación:
    - Falta de espacio → indicar espacio requerido/disponible y sugerir liberar almacenamiento + botón **Reintentar**.
    - Idioma no descargado → indicar el idioma faltante + botón directo para ir a **Idiomas** (en app) o **Abrir Stood** (desde el IME).
    - Error de memoria / OOM → indicar que se liberó memoria y permitir **Reintentar** (recargando el motor limpiamente).
    - Error de integridad/archivos del modelo → ofrecer **Verificar / reparar modelo** desde Ajustes o el propio aviso.
- **Tests unitarios y documentación:**
  - Tests unitarios con JUnit 5 + MockK cubriendo `OnboardingViewModel`, `NeuTtsModelStorage` (SHA-256 + espacio insuficiente + limpieza de `.tmp`), `NeuTtsEngine` (liberación diferida concurrente, cancelación limpia, recuperación tras `OutOfMemoryError`), `TtsEngineMemoryManager` (temporizador de inactividad, `onTrimMemory`, cancelación al reactivar) y el mapeo de errores recuperables.
  - Actualización de `android/README.md` documentando el onboarding, la verificación del modelo y la política de gestión de memoria.

## Fuera de alcance
- Descarga remota de los pesos de `neutts-mini-1` desde internet o Hugging Face (los pesos se verifican y extraen localmente desde `assets/neutts/`).
- Internacionalización de textos a los 8 idiomas objetivo (Fase 9).
- Escritura por deslizamiento (*swipe typing*) y sugerencias locales (Fase 10).
- Firma Release (APK/AAB) y rediseño visual final/icono definitivo (Fase 11).

## Decisiones
1. **Preparación del modelo en onboarding:** Se realiza verificación y extracción local de los assets `neutts-mini-1` ya empaquetados en el APK, con comprobación previa de espacio libre y validación de integridad vía `SHA256SUMS` (sin descarga remota de pesos).
2. **Estructura del onboarding:** Asistente secuencial de 5 pasos al primer arranque (**Bienvenida → Modelo y espacio → Micrófono y primer perfil de voz [opcional] → Idiomas ML Kit [opcional] → Activar teclado**), persistido con `onboardingCompleted` en `SettingsRepository` y re-ejecutable en cualquier momento desde `SettingsScreen`.
3. **Política de memoria del motor nativo:** Combinación de **liberación automática por inactividad en segundo plano (2 minutos)** cuando ni app ni IME están visibles, **reacción a `onTrimMemory`/`onLowMemory`** del sistema, **cancelación cooperativa y liberación diferida segura bajo `Mutex`** (nunca destruir `nativeHandle` en medio de una llamada JNI), y **prevención/recuperación ante OOM y falta de espacio**.
4. **Reinicio automático bajo demanda:** Cualquier liberación del motor en segundo plano es completamente transparente para el usuario; la siguiente síntesis en app o teclado reinicializa el motor automáticamente.
5. **Validación exigida:** `assembleDebug`, `testDebugUnitTest` (JUnit 5 + MockK), `lintDebug` y pruebas manuales en dispositivo físico `arm64-v8a` (instalación limpia del onboarding, estrés de cambios rápidos app/teclado y recuperación ante errores).

## Restricciones
- **Privacidad (Local-First):** Ningún audio ni texto sale del dispositivo. La única conexión opcional sigue siendo la descarga de paquetes ML Kit iniciada explícitamente por el usuario.
- **Gobernanza del stack (`specs/tech-stack.md`):** Sin nuevas dependencias externas. Se utilizan APIs estándar de Android/JVM (`StatFs`, `MessageDigest("SHA-256")`, `ComponentCallbacks2`, `ActivityResultContracts.RequestPermission`, `Coroutines` y Jetpack Compose Material 3).
- **Estabilidad nativa (JNI):** No invocar `neutts_model_close` / `delete ctx` de forma concurrente con `neutts_synthesize`, `neutts_voice_open` o `neutts_voice_create_ex`. Toda operación nativa sobre `nativeHandle` debe respetar la exclusión mutua.
- **Compatibilidad:** `minSdk 26`, `targetSdk 35`, `compileSdk 35`, ABI `arm64-v8a`. Recordar `ContextCompat.checkSelfPermission` / `ActivityResultContracts.RequestPermission` para `RECORD_AUDIO` y `ComponentCallbacks2` sin usar constantes obsoletas de forma incompatible.

## Entregables
- Persistencia y utilidades de sistema:
  - Actualización de `AppSettings.kt`, `AppPreferencesDataSource.kt`, `SettingsRepository.kt` y `DataStoreSettingsRepository.kt` para añadir `onboardingCompleted: Boolean`.
  - `StorageSpaceChecker.kt` (en `data/storage/` o `domain/storage/`) con implementación Android basada en `StatFs` y excepción tipada `InsufficientStorageException`.
  - Actualización de `NeuTtsModelStorage.kt` con comprobación de espacio libre, lectura/validación de `SHA256SUMS`, reparación automática de archivos corruptos y resultado `ModelAssetsResult.InsufficientStorage`.
- Estabilidad y gestión de memoria del motor nativo:
  - Actualización de `TtsEngine.kt`, `TtsEngineState.kt` y `NeuTtsEngine.kt` para sincronizar `release()` con liberación diferida, soportar cancelación cooperativa segura y capturar `OutOfMemoryError` con recuperación limpia.
  - `TtsEngineMemoryManager.kt` para coordinar estado de visibilidad (app + IME), temporizador de inactividad (2 min) y eventos `onTrimMemory` / `onLowMemory`.
  - Integración en `StoodApplication.kt`, `AppContainer.kt`, `MainActivity.kt` y `StoodInputMethodService.kt` (reportando visibilidad/actividad y reaccionando a `onTrimMemory`/`onLowMemory`).
  - Integración de comprobaciones de espacio y mapeo unificado de errores recuperables (`ErrorMessageMapper.kt` o equivalente) en `HomeViewModel`, `VoiceProfilesViewModel`, `LanguagesViewModel` y `KeyboardVoiceController`.
- Flujo de Onboarding y Ajustes:
  - `OnboardingModels.kt`, `OnboardingViewModel.kt` y `OnboardingScreen.kt` bajo `ui/screens/onboarding/` (5 pasos guiados reutilizando el grabador/importador de voz, `LanguageModelManager` y `ImeStatusChecker`).
  - Integración condicional en `StoodApp.kt` (mostrar onboarding en el primer arranque y ocultar la barra inferior mientras dure el asistente) y botón **"Repetir asistente de configuración"** + acción **"Verificar archivos del modelo"** en `SettingsScreen.kt`.
- Cadenas de texto en `android/app/src/main/res/values/strings.xml`.
- Tests unitarios (JUnit 5 + MockK) bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/`.
- Documentación actualizada en `android/README.md`.

## Supuestos abiertos
- La biblioteca C `libneutts.so` (`neutts_synthesize`) ejecuta la inferencia de forma síncrona sin un callback nativo de interrupción por token; por tanto, la cancelación de una síntesis ya iniciada en JNI se implementa de forma cooperativa en Kotlin (descartando inmediatamente el resultado al terminar el bloque actual, restaurando la UI a `Idle` al instante sin bloquear al usuario y aplicando `pendingRelease` de forma segura al liberar el `Mutex`).
- Los archivos que ya existen en dispositivos actualizados desde Fases 1–7 tendrán `onboardingCompleted = false` tras actualizar a Fase 8; el asistente detectará automáticamente lo que ya está configurado (modelo listo, perfil existente, idiomas descargados, teclado activo) para que pueda completarse en segundos sin rehacer nada.
