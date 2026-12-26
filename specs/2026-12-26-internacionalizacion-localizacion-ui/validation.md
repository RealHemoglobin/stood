# Validación — Fase 9: Internacionalización (i18n) y localización de la interfaz

## Criterios de finalización
- `res/values/strings.xml` está completamente en inglés (`en`) y actúa como *fallback* automático cuando el dispositivo utiliza un idioma no soportado (p. ej. italiano).
- Existen recursos completos y validados (`strings.xml`) para los 7 idiomas adicionales: `es`, `fr`, `pt-rPT`, `de`, `zh-rCN`, `ko` y `ja`, con paridad exacta de claves y placeholders frente al recurso base en inglés.
- `res/xml/locales_config.xml` declara los 8 idiomas y está registrado en `AndroidManifest.xml`, permitiendo elegir el idioma de Stood Keyboard desde los ajustes por app de Android 13+ y desde el acceso directo en `SettingsScreen`.
- No quedan textos visibles al usuario hardcodeados en español en pantallas Compose, `StoodErrorMapper`, `SupportedLanguage`, `ViewModel`s ni en el teclado IME (`KeyboardTopBar`, `KeyboardInlinePanels`, `KeyboardVoiceController`, `KeyboardAudioSender`).
- La barra de navegación inferior, los botones de acción y la barra superior/paneles del teclado se muestran sin solapamientos ni cortes en textos largos (`de`, `fr`, `pt-PT`) y escrituras CJK (`zh-CN`, `ko`, `ja`).
- El proyecto compila sin errores, supera todos los tests unitarios (incluido `LocalizationResourcesTest`) y pasa `lintDebug` sin errores críticos ni advertencias de `MissingTranslation` / `ExtraTranslation` / `StringFormatInvalid`.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Tests unitarios (JUnit 5 + MockK + paridad de localización):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todas las suites previas y el nuevo `LocalizationResourcesTest` en verde (0 fallos, 0 errores), verificando paridad de claves, placeholders y coherencia con `locales_config.xml`.

2. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` y generación correcta de `android/app/build/outputs/apk/debug/app-debug.apk` sin errores de compilación de recursos AAPT2.

3. **Verificación de lint (incluyendo checks de traducción y formato de strings):**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), y sin incidencias de `MissingTranslation`, `ExtraTranslation`, `StringFormatCount`, `StringFormatMatches` ni `StringFormatInvalid` en el reporte `android/app/build/reports/lint-results-debug.html`.

4. **Comprobación rápida de ausencia de `displayNameEs` en capa UI/IME/Errores:**
   ```bash
   grep -rn "displayNameEs" android/app/src/main/java/com/quantizity/stoodKeyboard/ui/ android/app/src/main/java/com/quantizity/stoodKeyboard/ime/ android/app/src/main/java/com/quantizity/stoodKeyboard/domain/error/ || true
   ```
   - Resultado esperado: salida vacía (0 coincidencias en UI, IME y mapeo de errores).

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)

1. **Instalación y comprobación del selector de idioma por app (Android 13+):**
   ```bash
   cd android && ./gradlew installDebug
   ```
   - Abrir **Stood Keyboard → Ajustes** y comprobar que aparece la opción de idioma de la app en Android 13+.
   - Pulsar la opción y confirmar que abre el selector de idioma por app del sistema mostrando los 8 idiomas configurados (`English`, `Español`, `Français`, `Português (Portugal)`, `Deutsch`, `中文 (中国)`, `한국어`, `日本語`).

2. **Revisión visual y funcional en idiomas representativos:**
   Probar el cambio de idioma en:
   - **Inglés (`en`)** y **Español (`es`)**: recorrer Inicio, Perfiles de voz, Idiomas, Ajustes, Asistente de configuración (desde Ajustes) y el teclado en WhatsApp/Telegram; provocar un error controlado (p. ej. idioma no descargado o texto vacío) para confirmar que el mensaje de error y los nombres de idiomas se muestran en el idioma activo.
   - **Alemán (`de`)** (textos largos): verificar que la barra de navegación inferior, las tarjetas de Inicio/Ajustes, el onboarding y la barra superior + paneles inline del teclado no se solapan ni se cortan.
   - **Japonés (`ja`) o Chino simplificado (`zh-CN`)** (escritura CJK): verificar legibilidad, alineación y ausencia de truncamientos anómalos tanto en la app como en el teclado IME.

3. **Verificación de fallback a inglés con idioma no soportado:**
   - Cambiar el idioma del dispositivo a un idioma no soportado por la interfaz (p. ej. **Italiano (`it`)**) manteniendo el idioma de la app en "Predeterminado del sistema".
   - Abrir **Stood Keyboard** y el teclado IME: confirmar que toda la interfaz, los nombres de idiomas y los mensajes de error recurren automáticamente al **inglés**.

## Checklist de preparación para merge
- [x] Rama `feature/internacionalizacion-localizacion-ui` limpia de archivos temporales no deseados (`git status`).
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito (incluido `LocalizationResourcesTest`).
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew lintDebug` finaliza sin errores críticos ni fallos de formato/traducción.
- [x] Revisión manual en dispositivo físico `arm64-v8a` superada (`en`, `es`, `de`, `ja` e `it` como fallback a inglés).
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (100 % offline, sin nuevas dependencias externas).
- [x] `android/README.md` actualizado con los idiomas soportados y la configuración por app.

## Evidencia de implementación
- **Comprobación `displayNameEs` en UI / IME / Errores:** `CLEAN: 0 matches`.
- **Tests unitarios (`./gradlew testDebugUnitTest`):** `BUILD SUCCESSFUL` (113 tests ejecutados, incluido `LocalizationResourcesTest` con paridad exacta de claves, valores no vacíos, placeholders coincidentes y los 8 locales en `locales_config.xml`).
- **Build (`./gradlew assembleDebug`):** `BUILD SUCCESSFUL` (`app-debug.apk` generado).
- **Lint (`./gradlew lintDebug`):** `BUILD SUCCESSFUL` con 0 errores y 0 incidencias de `MissingTranslation`, `ExtraTranslation`, `StringFormatCount`, `StringFormatMatches` ni `StringFormatInvalid` (se añadió `formatted="false"` a `languages_subtitle`).
- **Dispositivo físico (`SM-S938B`, Android 17 / API 37, `arm64-v8a`):**
  - `installDebug`: instalado correctamente.
  - Verificación vía `adb shell cmd locale set-app-locales com.quantizity.stoodKeyboard --locales <tag>` y capturas de pantalla:
    - `es` (predeterminado del sistema): textos, chips de idioma y barra inferior (`Inicio`, `Perfiles`, `Idiomas`, `Ajustes`) correctos.
    - `en`: interfaz completa en inglés (`Home`, `Voices`, `Languages`, `Settings`).
    - `de`: textos largos sin recortes ni solapamientos en Inicio y Ajustes (`Einstellungen`, `Stood Tastatur`, tarjeta `App-Sprache` con `Sprache ändern`, barra inferior `Start / Stimmen / Sprachen / Einstellungen`).
    - `ja`: escritura CJK legible y alineada sin truncamientos (`ホーム`, `音声`, `言語`, `設定`).
    - `it` (no soportado): fallback automático a **inglés**.
  - Locale de la app restablecido al predeterminado del sistema (`[]`) tras las pruebas.
  - Revisión manual interactiva (teclado IME y selector nativo desde Ajustes → Idioma de la aplicación) confirmada por el usuario.
