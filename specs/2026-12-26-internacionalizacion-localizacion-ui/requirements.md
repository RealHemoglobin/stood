# Requisitos — Fase 9: Internacionalización (i18n) y localización de la interfaz

## Contexto
Esta especificación corresponde a la **Fase 9** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Tras completar el onboarding, la gestión de memoria y la estabilidad en la Fase 8, toda la interfaz de **Stood Keyboard** (app principal, onboarding, ajustes y teclado IME) está actualmente en español (`res/values/strings.xml`) y conserva textos visibles *hardcodeados* en código Kotlin (mensajes de error en `StoodErrorMapper`, nombres de idiomas en `SupportedLanguage.displayNameEs` y avisos en varios `ViewModel` y controladores del IME). El objetivo de esta fase es internacionalizar completamente la aplicación y localizarla a los **8 idiomas objetivo**, estableciendo **inglés (`en`)** como recurso base por defecto para cualquier idioma de dispositivo no soportado.

## Alcance
- **Recurso base en inglés y recursos localizados en los 8 idiomas objetivo:**
  - Migrar `android/app/src/main/res/values/strings.xml` a **inglés (`en`)** como idioma base (*fallback* por defecto para cualquier idioma no soportado, p. ej. italiano).
  - Crear los recursos localizados completos (`strings.xml`) con paridad exacta de claves y placeholders (`%1$s`, `%1$d`, etc.) en:
    - `res/values-es/strings.xml` — Español (`es`)
    - `res/values-fr/strings.xml` — Francés (`fr`)
    - `res/values-pt-rPT/strings.xml` — Portugués de Portugal (`pt-PT`)
    - `res/values-de/strings.xml` — Alemán (`de`)
    - `res/values-zh-rCN/strings.xml` — Chino mandarín simplificado (`zh-CN`)
    - `res/values-ko/strings.xml` — Coreano (`ko`)
    - `res/values-ja/strings.xml` — Japonés (`ja`)
  - Conservar el nombre de marca **`Stood`** / **`Stood Keyboard`** y los identificadores técnicos (`neutts-mini-1`, `SHA-256`, `.m4a`, `.mtv`, `ML Kit`, `CPU`) sin traducciones artificiales.
- **Configuración de idiomas por app (Android 13+) y acceso directo desde Ajustes:**
  - Añadir `android/app/src/main/res/xml/locales_config.xml` declarando los 8 locales soportados (`en`, `es`, `fr`, `pt-PT`, `de`, `zh-CN`, `ko`, `ja`) y enlazarlo mediante `android:localeConfig="@xml/locales_config"` en `AndroidManifest.xml`.
  - Añadir en `SettingsScreen` una opción de **Idioma de la aplicación** visible en Android 13+ (`Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU`) que abre directamente los ajustes de idioma por app del sistema (`Settings.ACTION_APP_LOCALE_SETTINGS` con el paquete de la app, con fallback seguro a `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` si la actividad no existe en una ROM personalizada).
- **Eliminación de textos visibles hardcodeados en código Kotlin:**
  - Introducir un modelo ligero de texto localizable sin dependencia de `Context` (p. ej. `UiText` con variantes `StringResource(resId, args)` / `DynamicString(value)` o catálogo tipado de mensajes resolubles en capa UI/Service) para mantener los `ViewModel`, `StoodErrorMapper` y `KeyboardVoiceController` testeables en JVM pura.
  - Localizar los nombres de los 9 idiomas de `SupportedLanguage` mediante recursos `strings.xml` (p. ej. `lang_name_en`, `lang_name_es`, `lang_name_fr`, `lang_name_de`, `lang_name_pt`, `lang_name_it`, `lang_name_zh`, `lang_name_ja`, `lang_name_ko`), eliminando la dependencia directa de `displayNameEs` en pantallas, selectores, chips, paneles del teclado y mensajes de error.
  - Refactorizar `StoodErrorMapper` y los errores/avisos orientados al usuario en `HomeViewModel`, `LanguagesViewModel`, `VoiceProfilesViewModel`, `OnboardingViewModel`, `SettingsViewModel`, `KeyboardVoiceController` y `KeyboardAudioSender` para que emitan recursos/modelos localizables en lugar de literales en español.
  - Revisar y extraer a `strings.xml` cualquier otro texto visible o `contentDescription` hardcodeado en pantallas Compose (`HomeScreen`, `AudioPreviewCard`, `VoiceProfilesScreen`, `VoiceRecorderSheet`, `VoiceImportDialog`, `VoiceQuickTestSection`, `LanguagesScreen`, `QuickTranslationCard`, `OnboardingScreen`, `SettingsScreen`, `StoodApp`) y vistas del teclado (`KeyboardTopBar`, `KeyboardInlinePanels`, `KeyboardView`, `KeyButton`).
  - Mantener intactos los logs técnicos (`Log.d`/`Log.i`/`Log.w`/`Log.e`), mensajes internos de excepciones de depuración y las frases de lectura/prueba en su propio idioma de `VoiceProfileSamples.kt`.
- **Revisión de ajuste visual para textos largos y escrituras CJK:**
  - Auditar y ajustar componentes sensibles a desbordamiento o truncamiento en textos largos (`de`, `fr`, `pt-PT`) y CJK (`zh-CN`, `ko`, `ja`):
    - Barra de navegación inferior (`NavigationBarItem` en `StoodApp.kt`): `maxLines = 1`, `softWrap = false`, `overflow = TextOverflow.Ellipsis` y etiquetas concisas por idioma.
    - Barra superior del teclado (`KeyboardTopBar.kt`) y paneles inline (`KeyboardInlinePanels.kt`): chips de idioma/voz, botón de generar/enviar/cancelar y mensajes de estado/error con `maxLines` y elipsis adecuados para evitar roturas de altura del IME.
    - Botones de acción en fila (p. ej. `OnboardingBottomBar`, `VoiceProfilesScreen`, `LanguagesScreen`, `AudioPreviewCard`, `SettingsScreen`): evitar recortes verticales o saltos de línea no deseados.
- **Tests unitarios y documentación:**
  - Añadir un test unitario JVM automatizado de integridad de localización (`LocalizationResourcesTest`) que parsee los 8 archivos `strings.xml` y verifique:
    - Paridad completa de claves (ninguna clave faltante ni huérfana frente a `values/strings.xml`).
    - Paridad de especificadores de formato (`%1$s`, `%2$d`, etc.) entre la cadena base en inglés y cada traducción.
    - Ausencia de cadenas vacías y consistencia con `locales_config.xml`.
  - Actualizar las pruebas unitarias afectadas (`StoodErrorMapperTest`, `HomeViewModelTest`, `LanguagesViewModelTest`, `VoiceProfilesViewModelTest`, `OnboardingViewModelTest`, `KeyboardVoiceControllerTest`) al nuevo modelo `UiText`/tipado.
  - Actualizar `android/README.md` documentando los 8 idiomas soportados, el fallback a inglés y la configuración de idioma por app en Android 13+.

## Fuera de alcance
- Selector de idioma integrado dentro de la app para Android 8–12 (en versiones anteriores a Android 13 la app sigue el idioma global del sistema).
- Añadir nuevos subtipos/distribuciones de teclado en `res/xml/method.xml` (se mantienen los subtipos existentes `es` y `en`; layouts específicos por idioma o escritura CJK quedan fuera de esta fase).
- Escritura por deslizamiento (*swipe typing*) y sugerencias locales (Fase 10).
- Icono final de la app, rediseño de tema Material 3 y build Release firmado (Fase 11).
- Traducción de los logs técnicos internos o de las frases de muestra de `VoiceProfileSamples.kt` (que ya están en cada uno de los 9 idiomas de síntesis).

## Decisiones
1. **Idioma por defecto (*fallback*):** Inglés (`res/values/strings.xml`). Cualquier idioma del sistema fuera de los 8 soportados (p. ej. italiano) caerá automáticamente en inglés.
2. **Cambio de idioma desde Ajustes:** Se configura `res/xml/locales_config.xml` para el selector de idioma por app de Android 13+ y se añade un acceso directo en `SettingsScreen` (visible en Android 13+) que abre el selector del sistema (`Settings.ACTION_APP_LOCALE_SETTINGS`).
3. **Eliminación de textos hardcodeados:** Se localizan todos los textos visibles al usuario (`strings.xml`, `StoodErrorMapper`, nombres de `SupportedLanguage`, `ViewModel`s e IME), manteniendo intactos los logs técnicos y las frases en su idioma propio de `VoiceProfileSamples`.
4. **Arquitectura de localización en dominio/ViewModel:** Se utiliza un modelo `UiText` (o tipos sellados + `resId`/argumentos) desacoplado de `Context` para que `StoodErrorMapper`, los `ViewModel` y `KeyboardVoiceController` sigan siendo 100 % testeables en JVM pura y los textos se resuelvan en la capa UI/Service.
5. **Validación exigida:** `assembleDebug`, `testDebugUnitTest` (incluyendo test automático de paridad de claves y placeholders entre los 8 `strings.xml`), `lintDebug` y revisión manual en dispositivo cambiando idioma (`en`, `es`, `de`, `ja`/`zh-CN` e `it` como verificación de fallback).

## Restricciones
- **Privacidad (Local-First):** Ningún texto ni recurso de localización depende de red.
- **Gobernanza del stack (`specs/tech-stack.md`):** Sin nuevas dependencias externas (se utilizan recursos estándar de Android, `locales_config.xml` y APIs del SDK).
- **Compatibilidad:** `minSdk 26`, `targetSdk 35`, `compileSdk 35`, ABI `arm64-v8a`. La apertura de `ACTION_APP_LOCALE_SETTINGS` debe protegerse con comprobación de API >= 33 (`Build.VERSION_CODES.TIRAMISU`) y fallback seguro.
- **Calidad lingüística y XML:** Escapar correctamente apóstrofos (`\'`) y entidades XML (`&amp;`, `&lt;`, `&gt;`), respetar la variante europea en portugués (`pt-rPT`, evitando brasileñismos) y mantener los placeholders posicionales (`%1$s`, `%2$d`) intactos.

## Entregables
- Recursos de localización:
  - `android/app/src/main/res/values/strings.xml` (inglés, base por defecto).
  - `android/app/src/main/res/values-es/strings.xml` (español).
  - `android/app/src/main/res/values-fr/strings.xml` (francés).
  - `android/app/src/main/res/values-pt-rPT/strings.xml` (portugués de Portugal).
  - `android/app/src/main/res/values-de/strings.xml` (alemán).
  - `android/app/src/main/res/values-zh-rCN/strings.xml` (chino mandarín simplificado).
  - `android/app/src/main/res/values-ko/strings.xml` (coreano).
  - `android/app/src/main/res/values-ja/strings.xml` (japonés).
  - `android/app/src/main/res/xml/locales_config.xml` y referencia `android:localeConfig` en `AndroidManifest.xml`.
- Refactorización de código para cero textos visibles hardcodeados:
  - `UiText.kt` (y helpers de resolución para Compose y `Context`/`Resources`) + extensión de localización para `SupportedLanguage`.
  - Refactorización de `StoodErrorMapper.kt` (`UserFacingError` con `UiText`), `HomeViewModel`, `LanguagesViewModel`, `VoiceProfilesViewModel`, `OnboardingViewModel`, `SettingsViewModel`, `KeyboardVoiceController` y `KeyboardAudioSender`.
  - Actualización de pantallas Compose y vistas del IME para resolver `UiText` y nombres localizados de `SupportedLanguage`, además de los ajustes de layout para textos largos y CJK.
  - Acceso directo a idioma de la app en `SettingsScreen.kt` (Android 13+).
- Tests unitarios:
  - `LocalizationResourcesTest.kt` (paridad de claves, placeholders, valores no vacíos y coherencia con `locales_config.xml`).
  - Tests unitarios actualizados para `StoodErrorMapper`, `ViewModel`s y `KeyboardVoiceController`.
- Documentación actualizada en `android/README.md`.

## Supuestos abiertos
- En Android 8–12 (API 26–32), donde el sistema no ofrece selector de idioma por app, la aplicación reflejará automáticamente el idioma configurado a nivel de sistema (y el botón de idioma por app en `SettingsScreen` solo se mostrará en Android 13+).
- Las muestras de texto de `HomeViewModel.DEFAULT_SAMPLE_TEXT` (si se siguen mostrando como valor inicial o de prueba) se resolverán mediante recurso localizado en el idioma activo de la interfaz o el idioma de síntesis seleccionado.
