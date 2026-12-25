# Requisitos — Fase 4: Traducción local on-device (ML Kit)

## Contexto
Esta especificación corresponde a la **Fase 4** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Sobre la arquitectura base de Fase 1 (`android/`, módulo `:app`, `com.quantizity.stoodKeyboard`, ABI `arm64-v8a`), el motor nativo `neutts-mini-1` de Fase 2 y la gestión de perfiles de voz de Fase 3, el objetivo de esta fase es incorporar traducción de texto **100 % offline** entre los 9 idiomas soportados (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`), junto con detección automática de idioma origen y una pantalla completa de gestión de paquetes de idiomas.

## Alcance
- **Integración de Google ML Kit On-Device Translation y Language ID:**
  - Incorporar `com.google.mlkit:translate` (traducción 100 % offline) y `com.google.mlkit:language-id` (detección local de idioma origen, ~1 MB empaquetado offline) en `android/gradle/libs.versions.toml` y `android/app/build.gradle.kts`.
  - Actualizar `specs/tech-stack.md` (y `specs/tech-stack.en.md`) registrando explícitamente `Google ML Kit Language Identification` (`com.google.mlkit:language-id`) según la regla de gobernanza del stack.
  - Mapear los 9 valores de `SupportedLanguage` (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`) a los códigos `TranslateLanguage` de ML Kit sin dependencias de red en tiempo de inferencia.
- **Gestión de paquetes de idiomas (descarga, eliminación, progreso y espacio ocupado):**
  - Implementar un gestor de modelos (`LanguageModelManager` / `MlKitLanguageModelManager`) sobre `RemoteModelManager` de ML Kit que permita:
    - Consultar en tiempo real qué paquetes de los 9 idiomas están descargados, descargándose o pendientes.
    - Descargar un paquete de idioma individual con indicador visual de progreso (indeterminado/activo por idioma), manejo de cancelación/error y refresco automático del estado al finalizar.
    - Eliminar un paquete descargado con confirmación en UI, actualizando estado y espacio ocupado.
    - Mostrar el espacio ocupado: tamaño estimado por paquete (~30 MB por idioma) y resumen del espacio total ocupado en disco por los paquetes descargados (midiendo el directorio local de modelos ML Kit si es accesible y usando estimación consistente como respaldo).
  - Control de red para descargas:
    - Por defecto, las descargas de paquetes requieren **Wi-Fi** (`DownloadConditions.Builder().requireWifi().build()`).
    - Añadir preferencia persistida en Jetpack DataStore (`allowMobileDataForModels: Boolean = false`) controlada mediante un interruptor **"Permitir descarga con datos móviles"** accesible desde la pantalla **Idiomas** (y sincronizado en **Ajustes** si se expone allí).
- **Servicio de traducción local con detección y selección de idioma origen/destino:**
  - Definir contrato de dominio `TranslationService` (e implementación `MlKitTranslationService`) con:
    - `detectLanguage(text: String): Result<SupportedLanguage?>` usando ML Kit Language ID (100 % offline), manejando texto vacío, resultado indeterminado (`"und"`) o idioma fuera de los 9 soportados con mensajes claros.
    - `translate(text: String, sourceLanguage: SupportedLanguage?, targetLanguage: SupportedLanguage): Result<TranslationResult>`:
      - Si `sourceLanguage == null`, detecta primero el idioma origen localmente; si no puede determinarlo con certeza o no está entre los 9 soportados, devuelve un error accionable pidiendo selección manual.
      - Si idioma origen y destino coinciden, devuelve el texto original sin invocar traducción innecesaria (con latencia medida `0 ms` o mínima).
      - Valida que los modelos necesarios estén descargados antes de traducir (sin iniciar descargas silenciosas en segundo plano ni requerir red durante la traducción); si falta algún paquete, devuelve un error tipado indicando exactamente qué idioma(s) faltan por descargar.
      - Devuelve `TranslationResult(translatedText, detectedSourceLanguage, targetLanguage, translationTimeMs)` y libera/gestiona de forma segura el ciclo de vida de las instancias `Translator` (caché controlada por par de idiomas con cierre en limpieza).
- **Pantalla completa de `Idiomas` (`LanguagesScreen` + `LanguagesViewModel`):**
  - Reemplazar la lista estática actual de `LanguagesScreen` por una pantalla interactiva respaldada por `LanguagesViewModel`:
    - Resumen superior de almacenamiento (número de paquetes descargados, espacio ocupado y conmutador **"Permitir descarga con datos móviles"**).
    - Lista de los 9 idiomas soportados con estado (`Descargado`, `Descargando...`, `No descargado`), tamaño estimado (~30 MB) y botón de acción (`Descargar` / indicador de carga / `Eliminar` con diálogo de confirmación).
    - Sección de **"Prueba rápida de traducción"** integrada en la propia pestaña `Idiomas` (sin modificar el flujo de `Inicio`, reservado para el pipeline completo de Fase 5):
      - Selector de idioma origen con opción **"Detectar automáticamente"** + los 9 idiomas soportados.
      - Selector de idioma destino (los 9 idiomas soportados) y botón para intercambiar origen/destino cuando el origen es manual.
      - Campo de texto de entrada, botón **"Traducir"**, texto traducido resultante, idioma detectado (si se usó autodetección) y tiempo de traducción en milisegundos (`ms`).
      - Mensajes claros si falta descargar alguno de los idiomas seleccionados o si la detección no pudo determinar el idioma.
- **Tests unitarios y documentación:**
  - Añadir tests unitarios (JUnit 5 + MockK) cubriendo el mapeo de idiomas, `MlKitTranslationService` (traducción normal, autodetección exitosa, autodetección fallida/no soportada, mismo idioma origen/destino, modelo no descargado), `MlKitLanguageModelManager` (listado, descarga con condiciones Wi-Fi/datos móviles, borrado y cálculo de espacio), `SettingsRepository` (`allowMobileDataForModels`) y `LanguagesViewModel`.
  - Actualizar `android/README.md` (y `specs/tech-stack.md` / `specs/tech-stack.en.md`) documentando ML Kit Translation + Language ID y el comportamiento offline tras la descarga de paquetes.

## Fuera de alcance
- Encadenar traducción + síntesis con voz clonada + codificación `.m4a`/`.ogg` y compartición vía `FileProvider` / `Intent.ACTION_SEND` en la pantalla `Inicio` (Fase 5).
- Integración de traducción en el teclado Android `InputMethodService` (Fases 6 y 7).
- Descarga automática de paquetes durante el onboarding guiado (Fase 8).
- Internacionalización de cadenas de interfaz a los 8 idiomas objetivo (Fase 9).
- Soporte para idiomas fuera de los 9 soportados por `neutts-mini-1`.

## Decisiones
1. **Detección automática de idioma origen:** Se incluye `com.google.mlkit:language-id` (100 % offline, ~1 MB) junto a `com.google.mlkit:translate`, actualizando `specs/tech-stack.md` (y `specs/tech-stack.en.md`) para reflejar la incorporación aprobada. El usuario puede elegir **"Detectar automáticamente"** o seleccionar manualmente el idioma origen.
2. **Ubicación de la prueba interactiva de traducción:** Se añade una sección de **"Prueba rápida de traducción"** dentro de la pestaña `Idiomas` (con selector origen/destino, texto de prueba y latencia en `ms`), manteniendo la pantalla `Inicio` sin cambios hasta el pipeline completo de Fase 5.
3. **Condiciones de descarga y espacio ocupado:** Las descargas de modelos ML Kit exigen Wi-Fi por defecto, con un interruptor **"Permitir descarga con datos móviles"** persistido en Jetpack DataStore (`allowMobileDataForModels`). Se muestra el tamaño estimado (~30 MB por idioma) y el espacio total ocupado en disco.
4. **Criterio de validación:** Compilación `assembleDebug`, tests unitarios `testDebugUnitTest` (JUnit 5 + MockK), `lintDebug` y verificación manual en dispositivo físico `arm64-v8a` en **modo avión** (descarga y borrado de paquetes, traducción `< 1 s` entre español, inglés y un tercer idioma).

## Restricciones
- **Privacidad (Local-First):**
  - El texto introducido por el usuario nunca se envía a servidores externos: tanto `com.google.mlkit:language-id` como `com.google.mlkit:translate` ejecutan la inferencia 100 % on-device.
  - La conectividad de red (permisos `INTERNET` / `ACCESS_NETWORK_STATE` incorporados por el SDK de ML Kit) se utiliza exclusivamente para descargar paquetes de idiomas cuando el usuario pulsa **Descargar** de forma explícita. Una vez descargados los paquetes, toda traducción y detección debe funcionar con el dispositivo en **modo avión**.
- **Gobernanza del stack (`specs/tech-stack.md`):** Utilizar únicamente `com.google.mlkit:translate`, `com.google.mlkit:language-id` y las librerías ya presentes en el proyecto (sin añadir `kotlinx-coroutines-play-services`; envolver `Task<T>` mediante `suspendCancellableCoroutine`).
- **Rendimiento y ciclo de vida:**
  - Las operaciones de traducción y detección deben ejecutarse fuera del hilo principal y completarse en **< 1 segundo** para frases típicas una vez descargados los modelos.
  - Cerrar/liberar correctamente los clientes `Translator` y `LanguageIdentifier` para evitar fugas de memoria nativa.
- **Compatibilidad:** `minSdk 26`, `targetSdk 35`, `compileSdk 35`, ABI `arm64-v8a`.

## Entregables
- Actualización de `specs/tech-stack.md` y `specs/tech-stack.en.md` añadiendo `Google ML Kit Language Identification` (`com.google.mlkit:language-id`).
- Dependencias `mlkit-translate` y `mlkit-language-id` en `android/gradle/libs.versions.toml` y `android/app/build.gradle.kts`.
- Capa de dominio de traducción en `domain/translation/`:
  - `LanguagePackStatus.kt` (`NOT_DOWNLOADED`, `DOWNLOADING`, `DOWNLOADED`) y `LanguagePackInfo.kt`.
  - `TranslationResult.kt` y `TranslationError.kt` (errores tipados: `ModelsNotDownloaded`, `LanguageNotDetected`, `UnsupportedDetectedLanguage`, `TranslationFailed`).
  - `LanguageModelManager.kt` y `TranslationService.kt`.
- Capa de datos ML Kit en `data/translation/`:
  - `MlKitTaskExtensions.kt` (adaptador `Task<T>.await()` con `suspendCancellableCoroutine`).
  - `MlKitLanguageMapper.kt` (mapeo bidireccional `SupportedLanguage` ↔ códigos ML Kit).
  - `MlKitLanguageModelManager.kt` (gestión de modelos, descarga con `DownloadConditions`, borrado y cálculo de espacio ocupado).
  - `MlKitTranslationService.kt` (autodetección con `LanguageIdentifier`, validación offline de modelos descargados y traducción con `Translator` cacheado por par).
- Persistencia de preferencia de red:
  - `allowMobileDataForModels: Boolean = false` en `AppSettings`, `AppPreferencesDataSource`, `SettingsRepository` y `DataStoreSettingsRepository`.
  - Registro de `languageModelManager` y `translationService` en `di/AppContainer.kt`.
- UI completa en `ui/screens/languages/`:
  - `LanguagesViewModel.kt` (`StateFlow<LanguagesUiState>`).
  - `LanguagesScreen.kt` (resumen de almacenamiento, switch de datos móviles, lista interactiva de los 9 idiomas con descarga/progreso/eliminación y sección **Prueba rápida de traducción**).
  - Actualización de `ui/navigation/StoodApp.kt` y `android/app/src/main/res/values/strings.xml`.
- Tests unitarios (JUnit 5 + MockK) bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/`.
- Documentación actualizada en `android/README.md`.

## Supuestos abiertos
- En ML Kit On-Device Translation, el tamaño exacto por idioma no está expuesto por la API pública de `RemoteModelManager` (~30 MB por modelo); el cálculo de espacio total en disco leerá el directorio interno de modelos ML Kit si es accesible dentro del sandbox de la app y mostrará la estimación (~30 MB × paquetes descargados) como referencia o respaldo si el fabricante/versión almacena los modelos fuera de esa ruta.
- Al ser `en` el idioma pivote interno de ML Kit, traducir entre dos idiomas distintos del inglés (p. ej. `es` → `fr`) requiere tener descargados ambos modelos (`es` y `fr`); si ML Kit descarga o gestiona el modelo `en` internamente, el listado de `RemoteModelManager` reflejará su estado real.
