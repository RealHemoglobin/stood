# Plan de Implementación — Fase 9: Internacionalización (i18n) y localización de la interfaz

## Resumen técnico
Establecer inglés (`res/values/strings.xml`) como idioma base por defecto, añadir las 7 traducciones restantes (`es`, `fr`, `pt-rPT`, `de`, `zh-rCN`, `ko`, `ja`) y `res/xml/locales_config.xml`, introducir `UiText` para eliminar todo texto visible hardcodeado en `StoodErrorMapper`, `SupportedLanguage`, `ViewModel`s e IME manteniendo los tests en JVM pura, ajustar el layout para textos largos y CJK, y proteger la paridad de traducciones con un test unitario automático.

---

## Tareas ordenadas

### 1. Introducir `UiText` y localización de `SupportedLanguage` sin dependencia de `Context`
- Crear `UiText.kt` (p. ej. en `ui/common/` o `domain/model/` sin importar `android.content.Context` en la definición, o con `resId: Int` + `args: List<Any>` y soporte anidado de `UiText` como argumento para poder componer listas de nombres de idiomas).
- Crear helpers de resolución en la capa Android/Compose (`UiText.asString(context: Context)` y `@Composable fun UiText.asString(): String`).
- Añadir recursos `lang_name_en`, `lang_name_es`, `lang_name_fr`, `lang_name_de`, `lang_name_pt`, `lang_name_it`, `lang_name_zh`, `lang_name_ja`, `lang_name_ko` y un helper `SupportedLanguage.displayNameRes(): Int` (o `UiText`) para reemplazar todos los usos visibles de `displayNameEs`.

### 2. Refactorizar `StoodErrorMapper`, `ViewModel`s e IME para eliminar literales hardcodeados
- Actualizar `UserFacingError` y `StoodErrorMapper.kt` para devolver `UiText` (referenciando claves `error_*` en `strings.xml`) en lugar de cadenas literales en español.
- Auditar y migrar todos los literales visibles en:
  - `HomeViewModel.kt` (incluyendo `DEFAULT_SAMPLE_TEXT` y mensajes de error/estado).
  - `LanguagesViewModel.kt` (mensajes de éxito/error de descarga, eliminación y traducción).
  - `VoiceProfilesViewModel.kt` (errores de grabación, importación, validación y guardado).
  - `OnboardingViewModel.kt` (errores de archivos faltantes y descarga de idiomas).
  - `SettingsViewModel.kt` (si emite mensajes visibles).
  - `KeyboardVoiceController.kt` y `KeyboardAudioSender.kt` (errores de envío, motor no listo, idioma faltante y audio no disponible).
- Auditar las pantallas Compose (`HomeScreen`, `AudioPreviewCard`, `VoiceProfilesScreen`, `VoiceRecorderSheet`, `VoiceImportDialog`, `VoiceQuickTestSection`, `LanguagesScreen`, `QuickTranslationCard`, `OnboardingScreen`, `SettingsScreen`, `StoodApp`) y vistas del IME (`KeyboardTopBar`, `KeyboardInlinePanels`, `KeyboardView`, `KeyButton`) para:
  - Reemplazar todo uso de `displayNameEs` por el nombre localizado (`stringResource(language.displayNameRes())`).
  - Extraer cualquier literal visible o `contentDescription` restante a `strings.xml`.
  - Mantener intactos los logs (`Log.*`) y las frases guía/prueba en su idioma propio de `VoiceProfileSamples.kt`.

### 3. Configurar `locales_config.xml`, `AndroidManifest.xml` y acceso directo en Ajustes
- Crear `android/app/src/main/res/xml/locales_config.xml` con los 8 locales: `en`, `es`, `fr`, `pt-PT`, `de`, `zh-CN`, `ko`, `ja`.
- Añadir `android:localeConfig="@xml/locales_config"` en la etiqueta `<application>` de `android/app/src/main/AndroidManifest.xml`.
- Añadir en `SettingsScreen.kt` (dentro de Apariencia o sección dedicada de Idioma, visible cuando `Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU`) un botón/fila **Idioma de la aplicación** que lance `Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))` con fallback seguro a `ACTION_APPLICATION_DETAILS_SETTINGS`.

### 4. Migrar `res/values/strings.xml` a inglés y crear los 7 archivos `strings.xml` localizados
- Consolidar todas las claves nuevas y existentes en `res/values-es/strings.xml` (español) y traducir de forma limpia y natural `res/values/strings.xml` a **inglés (`en`)** como recurso base por defecto.
- Crear los 6 archivos localizados restantes asegurando terminología consistente, placeholders posicionales intactos y escapado XML válido:
  - `res/values-fr/strings.xml` (francés)
  - `res/values-pt-rPT/strings.xml` (portugués europeo — Portugal)
  - `res/values-de/strings.xml` (alemán)
  - `res/values-zh-rCN/strings.xml` (chino mandarín simplificado)
  - `res/values-ko/strings.xml` (coreano)
  - `res/values-ja/strings.xml` (japonés)
- Verificar etiquetas cortas específicas para la barra de navegación inferior (`nav_home`, `nav_profiles`, `nav_languages`, `nav_settings`) y los botones compactos del teclado (`ime_voice_generate_short`, `ime_voice_send`, `ime_voice_cancel`, etc.).

### 5. Revisar y ajustar el diseño visual para textos largos y CJK
- Revisar `StoodApp.kt` (`NavigationBarItem`): asegurar `maxLines = 1`, `overflow = TextOverflow.Ellipsis` y espaciado adecuado para que textos largos en `de`/`fr`/`pt-PT` y caracteres CJK en `zh-CN`/`ko`/`ja` no se recorten ni desborden.
- Revisar `KeyboardTopBar.kt` y `KeyboardInlinePanels.kt`: asegurar `maxLines = 1` + `TextOverflow.Ellipsis` en chips de idioma, perfil de voz, estado de progreso y mensajes de error, y botones con ancho flexible sin romper la altura fija del IME.
- Revisar filas de botones en `OnboardingScreen.kt`, `VoiceProfilesScreen.kt`, `LanguagesScreen.kt`, `AudioPreviewCard.kt` y `SettingsScreen.kt` para tolerar textos más largos (~30–40 % más largos en alemán/francés) sin solapamientos ni cortes verticales.

### 6. Tests unitarios de paridad de localización y actualización de suites existentes
- Crear `LocalizationResourcesTest.kt` bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/`:
  - Parsear con `DocumentBuilderFactory` los 8 archivos `strings.xml` y `res/xml/locales_config.xml`.
  - Verificar que todos los idiomas tienen exactamente el mismo conjunto de claves `name` que `values/strings.xml` (0 faltantes, 0 sobrantes).
  - Verificar que ninguna cadena es vacía o solo espacios.
  - Verificar que los placeholders de formato (`%1$s`, `%2$d`, etc.) coinciden en cantidad y tipo entre `values/strings.xml` y cada traducción.
  - Verificar que los 8 locales declarados en `locales_config.xml` corresponden exactamente a la matriz de recursos del proyecto.
- Actualizar los tests unitarios existentes afectados por el cambio a `UiText` (`StoodErrorMapperTest`, `HomeViewModelTest`, `LanguagesViewModelTest`, `VoiceProfilesViewModelTest`, `OnboardingViewModelTest`, `KeyboardVoiceControllerTest`).

### 7. Documentación y verificación final
- Actualizar `android/README.md` documentando los 8 idiomas de interfaz soportados, el fallback automático a inglés y la configuración de idioma por app en Android 13+.
- Ejecutar `./gradlew testDebugUnitTest assembleDebug lintDebug` y completar la validación manual en dispositivo físico `arm64-v8a` siguiendo `validation.md`.
