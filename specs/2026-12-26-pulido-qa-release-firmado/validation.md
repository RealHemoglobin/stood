# Validación — Fase 12: Pulido visual, QA y build Release firmado

## Criterios de finalización
- Se han presentado 2–3 propuestas de icono adaptativo al usuario y el icono definitivo (capas `foreground`, `background` y `monochrome` para Android 13+) está integrado y se muestra nítido en el launcher.
- La auditoría de pulido Material 3 y accesibilidad está completada en las 5 pantallas de la app y el teclado IME (contraste claro/oscuro, `contentDescription` localizados, `semantics`, objetivos táctiles `>= 48.dp` y soporte de fuente grande), manteniendo paridad exacta en los 8 idiomas (`LocalizationResourcesTest`).
- La suite de tests unitarios (`testDebugUnitTest`) y la nueva suite de tests instrumentados (`connectedDebugAndroidTest`) pasan íntegramente cubriendo traducción, perfiles/DataStore, localización, navegación/accesibilidad y pipeline de audio.
- El build Release está configurado en versión `1.0.0` (`versionCode = 1`) con R8/ProGuard activo (`isMinifyEnabled = true`, `isShrinkResources = true`), reglas `proguard-rules.pro` verificadas para JNI (`libneutts.so` / `neutts.aar`), ML Kit y DataStore, sin secretos en Git y listo para el firmado/empaquetado final en Android Studio.
- `lintRelease`, `assembleRelease` (APK) y `bundleRelease` (AAB) finalizan con éxito (`BUILD SUCCESSFUL`).
- La instalación limpia del APK/AAB firmado en un teléfono Android real (`arm64-v8a`) funciona **100 % offline** de principio a fin (sin crashes por R8/JNI/ML Kit) y supera el checklist completo de QA.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Tests unitarios JVM (JUnit 5 + MockK + paridad i18n):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con 0 fallos y 0 errores.

2. **Tests instrumentados en dispositivo físico `arm64-v8a`:**
   ```bash
   cd android && ./gradlew connectedDebugAndroidTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` ejecutando la suite de `androidTest` (navegación/accesibilidad, DataStore/perfiles, localización en 8 idiomas + fallback inglés, y codificación/compartición de audio con `MediaCodec`/`MediaMuxer`/`FileProvider`) con 0 fallos.

3. **Lint en variante Release:**
   ```bash
   cd android && ./gradlew lintRelease
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), sin incidencias de `MissingTranslation`, `ExtraTranslation`, `StringFormatInvalid` ni alertas bloqueantes de seguridad/accesibilidad en `android/app/build/reports/lint-results-release.html`.

4. **Compilación Release APK (con R8/ProGuard):**
   ```bash
   cd android && ./gradlew assembleRelease
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` generando el APK release en `android/app/build/outputs/apk/release/` y el archivo de mapeo R8 en `android/app/build/outputs/mapping/release/mapping.txt`.

5. **Compilación Release AAB (con R8/ProGuard):**
   ```bash
   cd android && ./gradlew bundleRelease
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` generando el AAB release en `android/app/build/outputs/bundle/release/`.

6. **Verificación de higiene de secretos:**
   ```bash
   git status --short
   ```
   - Resultado esperado: ningún archivo `.jks`, `.keystore` ni `keystore.properties` rastreado o pendiente de commit.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)

1. **Firmado final e instalación limpia (APK/AAB Release):**
   - Generar el APK/AAB firmado desde **Android Studio** (`Build → Generate Signed App Bundle / APK`) con el keystore propio del desarrollador.
   - Desinstalar cualquier versión debug previa de `com.quantizity.stoodKeyboard` e instalar limpiamente el APK Release firmado en el dispositivo físico.
   - Verificar que el **icono final** se ve correctamente en el launcher (y en modo icono temático monocromo en Android 13+ si está activado).

2. **Onboarding y preparación inicial (verificando R8 + JNI + ML Kit):**
   - Completar el flujo guiado de **Onboarding** paso a paso: permiso de micrófono, activación de **Stood Keyboard** en ajustes del sistema, extracción/verificación del modelo `neutts-mini-1` (`SHA256SUMS`) y grabación del primer perfil de voz.
   - Descargar al menos 2 paquetes de idiomas (p. ej. español e inglés) desde la pantalla **Idiomas**.

3. **Flujo completo 100 % offline en la app (modo avión):**
   - Activar **modo avión** (Wi-Fi y datos móviles apagados).
   - En **Inicio**, escribir una frase, seleccionar `Origen ↔ Destino` con `LanguagePickerSheet`, generar el audio traducido con la voz clonada (confirmando que `libneutts.so` y ML Kit funcionan correctamente bajo R8/ProGuard sin `UnsatisfiedLinkError` ni `ClassNotFoundException`), preescucharlo y compartirlo a WhatsApp o Telegram.
   - En **Perfiles**, probar renombrar, cambiar perfil activo, prueba rápida y eliminación.

4. **Flujo completo 100 % offline en el teclado IME (`Stood Keyboard`):**
   - Abrir WhatsApp, Telegram o una app de notas con **modo avión** activo.
   - Probar escritura normal, mayúsculas, símbolos, acentos por pulsación larga y *swipe typing* con la tira de sugerencias.
   - Escribir una frase en la barra de voz del teclado, traducir y sintetizar con el perfil activo y enviar el audio generado, verificando también la cancelación limpia y el cambio rápido al teclado anterior.

5. **Pulido visual, tema, idiomas y accesibilidad:**
   - Alternar tema **Claro**, **Oscuro** y **Sistema** comprobando contraste y acabados en las 5 pantallas y en el teclado.
   - Aumentar el tamaño de fuente del sistema (al menos un nivel por encima del predeterminado) y comprobar que no hay recortes bloqueantes en navegación, botones principales ni `LanguagePairBar`.
   - Probar con **TalkBack** (o inspección de accesibilidad) que los botones de icono principales (swap, grabar, reproducir, compartir, cerrar, navegación) anuncian descripciones claras en el idioma activo.
   - Verificar cambio de idioma de la app (p. ej. español, inglés, alemán y japonés) y fallback al inglés con un idioma no soportado.

6. **Estabilidad y `logcat`:**
   - Alternar rápidamente entre apps y teclados y revisar `adb logcat` durante las pruebas Release para confirmar ausencia de crashes, fugas evidentes o errores de R8/JNI.

## Checklist de preparación para merge
- [x] Rama `feature/pulido-qa-release-firmado` limpia de archivos temporales y sin credenciales/keystores (`git status`).
- [x] Propuesta de icono aprobada por el usuario e implementada en `mipmap-anydpi-v26` y `drawable` (incluyendo `monochrome`).
- [x] Auditoría de pulido Material 3 y accesibilidad completada y cadenas sincronizadas en los 8 `strings.xml`.
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito (0 fallos).
- [x] `cd android && ./gradlew connectedDebugAndroidTest` finaliza con éxito en dispositivo físico (0 fallos).
- [x] `cd android && ./gradlew lintRelease` finaliza sin errores críticos ni incidencias de traducción.
- [x] `cd android && ./gradlew assembleRelease` finaliza con éxito (`versionCode = 1`, `versionName = "1.0.0"`, R8/ProGuard activo).
- [x] `cd android && ./gradlew bundleRelease` finaliza con éxito (AAB listo para Google Play).
- [x] AAB firmado generado en Android Studio (`android/app/release/app-release.aab`, `mapping.txt`, `native-debug-symbols.zip`) listo para subir a Google Play.
- [x] `android/README.md` actualizado con instrucciones de testing instrumentado y firmado Release en Android Studio.
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md`.

## Evidencia de implementación
- **Icono adaptativo final:** seleccionada la **Propuesta B — Monograma «S» Sonoro** e implementada en `res/drawable/ic_launcher_background.xml`, `res/drawable/ic_launcher_foreground.xml`, `res/drawable/ic_launcher_monochrome.xml`, `res/mipmap-anydpi-v26/ic_launcher.xml`, `res/mipmap-anydpi-v26/ic_launcher_round.xml` y `res/values/colors.xml`.
- **Pulido Material 3 y accesibilidad:** encabezados semánticos (`heading()`) añadidos en `StoodSectionHeader` y en las pantallas principales (`HomeScreen`, `VoiceProfilesScreen`, `LanguagesScreen`, `SettingsScreen`); rol `Role.Button` y áreas táctiles mínimas de `48.dp` aseguradas en `LanguageSelectorControls` y `AudioPreviewCard`; eliminada la lectura duplicada en iconos de `NavigationBarItem`; reglas de privacidad de backup añadidas en `res/xml/backup_rules.xml` y `res/xml/data_extraction_rules.xml`.
- **Build Release `1.0.0` + R8/ProGuard + toolchain JDK 25:** actualizado a Gradle `9.1.0`, AGP `9.0.1` y Kotlin `2.3.0`; `versionCode = 1`, `versionName = "1.0.0"`, `isMinifyEnabled = true`, `isShrinkResources = true`, `android/app/proguard-rules.pro` configurado para JNI (`NeuTtsNativeBridge` / `libs/neutts.aar`), ML Kit, DataStore, corrutinas, `StoodInputMethodService` y `FileProvider`; añadido `android/app/release/` a `.gitignore`.
- **Validaciones automatizadas ejecutadas (con JDK 25):**
  - `cd android && ./gradlew testDebugUnitTest` → **BUILD SUCCESSFUL** (0 fallos).
  - `cd android && ./gradlew lintRelease` → **BUILD SUCCESSFUL** (`0` incidencias de severidad `Error`).
  - `cd android && ./gradlew assembleRelease` → **BUILD SUCCESSFUL**.
  - `cd android && ./gradlew bundleRelease` → **BUILD SUCCESSFUL**.
  - `cd android && ./gradlew connectedDebugAndroidTest` (dispositivo físico `SM-S938B - 17`) → **BUILD SUCCESSFUL** (**7/7 tests superados**).
- **Artefactos firmados en local (ignorados en Git):**
  - `android/app/release/app-release.aab` (`165 MB`)
  - `android/app/release/mapping.txt` (`45 MB`)
  - `android/app/release/native-debug-symbols.zip` (`28 MB`)
- **Estado:** Fase 12 marcada como **completada** para subida a Google Play.
