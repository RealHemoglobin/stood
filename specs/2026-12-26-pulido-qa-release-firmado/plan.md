# Plan de Implementación — Fase 12: Pulido visual, QA y build Release firmado

## Resumen técnico
Comenzar presentando 2–3 propuestas rápidas del icono adaptativo vectorial alineado con la paleta *Teal Estratificado* para obtener la aprobación del usuario. A continuación, integrar el icono definitivo (incluyendo capa monocromo para Android 13+), ejecutar una auditoría de pulido Material 3 y accesibilidad en toda la app y el teclado IME, incorporar la suite de tests instrumentados (`androidTest`) junto con el refuerzo de tests unitarios, configurar el build Release `1.0.0` con R8/ProGuard y reglas `keep` verificadas dejando listo el firmado/empaquetado desde Android Studio, y cerrar con todas las validaciones automatizadas y el checklist de QA 100 % offline en dispositivo físico.

---

## Tareas ordenadas

### 1. Propuestas y aplicación del icono final de la app (Adaptive Icon)
- Diseñar **3 propuestas visuales diferenciadas** de icono adaptativo en un archivo HTML/SVG interactivo (previsualizando máscara circular, *squircle*, cuadrado redondeado, fondo claro/oscuro y versión monocromo Android 13+) alineadas con la identidad *Teal Estratificado* de Stood Keyboard (voz + traducción/teclado).
- Presentar las propuestas al usuario y esperar su selección (y posibles ajustes) antes de modificar los recursos del proyecto.
- Implementar el icono definitivo en `android/app/src/main/res/`:
  - `drawable/ic_launcher_foreground.xml` (respetando la zona segura de `66/108 dp` sobre viewport `108x108`).
  - `drawable/ic_launcher_background.xml` (o color de fondo en `values/colors.xml`).
  - `drawable/ic_launcher_monochrome.xml` para iconos temáticos de Android 13+.
  - `mipmap-anydpi-v26/ic_launcher.xml` y `ic_launcher_round.xml` referenciando las tres capas (`background`, `foreground`, `monochrome`).

### 2. Pulido visual Material 3 y auditoría de accesibilidad
- Auditar las 5 pantallas de la app (`HomeScreen`, `VoiceProfilesScreen`, `LanguagesScreen`, `SettingsScreen`, `OnboardingScreen`), sus componentes compartidos (`ui/components/`), modales y el teclado IME (`ime/ui/`) en **modo claro y modo oscuro**:
  - Verificar contraste de texto, botones, badges, bordes y controles deshabilitados.
  - Verificar tamaños mínimos de objetivos táctiles (`>= 48.dp`) en botones e iconos interactivos.
  - Revisar `contentDescription` en todos los `Icon` / `IconButton` (usando `null` únicamente en iconos puramente decorativos acompañados de texto y cadenas localizadas en el resto) y añadir `semantics` (p. ej. `heading()`, `stateDescription`, `contentDescription` combinados en tarjetas o barras de progreso) donde mejore la navegación con TalkBack.
  - Verificar el comportamiento con tamaños de fuente grandes del sistema (evitando recortes críticos o solapamientos en cabeceras, barra inferior y `LanguagePairBar`).
- Sincronizar cualquier nueva cadena de accesibilidad en los **8 archivos `strings.xml`** y comprobar que `LocalizationResourcesTest` sigue pasando.

### 3. Configurar AndroidX Test / Compose UI Test y crear la suite de tests instrumentados (`androidTest`)
- Añadir en `android/gradle/libs.versions.toml` y `android/app/build.gradle.kts` las dependencias de testing instrumentado contempladas en `specs/tech-stack.md`:
  - `androidx.test.ext:junit`, `androidx.test:runner`, `androidx.compose.ui:ui-test-junit4` (`androidTestImplementation`) y `androidx.compose.ui:ui-test-manifest` (`debugImplementation`).
  - Configurar `testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"` en `defaultConfig`.
- Crear tests instrumentados en `android/app/src/androidTest/java/com/quantizity/stoodKeyboard/`:
  - `AppNavigationAndAccessibilityTest.kt`: arranque de la app, navegación entre pestañas (`Inicio`, `Perfiles`, `Idiomas`, `Ajustes`), apertura de `LanguagePickerSheet` y verificación de etiquetas/semántica de accesibilidad.
  - `DataStoreAndVoiceProfileInstrumentedTest.kt`: persistencia real con `DataStoreSettingsRepository` y ciclo de vida CRUD de `LocalVoiceProfileRepository` en el almacenamiento privado del dispositivo.
  - `LocalizationInstrumentedTest.kt`: resolución real de recursos `strings.xml` en los 8 idiomas soportados (`en`, `es`, `fr`, `pt-PT`, `de`, `zh-CN`, `ko`, `ja`) y *fallback* a inglés para un locale no soportado (p. ej. `it`).
  - `AudioPipelineInstrumentedTest.kt`: codificación real de PCM sintetizado a `.m4a` (AAC) mediante `MediaCodec`/`MediaMuxer` y generación de URI compartible vía `FileProvider` sin errores en dispositivo.
- Revisar la suite de tests unitarios JVM (`android/app/src/test/`) y añadir tests donde exista algún hueco relevante en traducción, perfiles, localización o pipeline de audio.

### 4. Configurar build Release (`1.0.0`), R8/ProGuard y preparación de firma para Android Studio
- Actualizar `android/app/build.gradle.kts`:
  - Establecer `versionCode = 1` y `versionName = "1.0.0"`.
  - Activar en `buildTypes.release`: `isMinifyEnabled = true` y `isShrinkResources = true`.
  - Configurar `signingConfigs` de forma segura y opcional: si existe `android/keystore.properties` (o variables de entorno `STOOD_KEYSTORE_*`), cargar la configuración de firma Release; si no existe, dejar `release` compilable para verificación CLI y listo para el flujo oficial de **Android Studio (`Build → Generate Signed App Bundle / APK`)** con el fichero de firma del desarrollador.
- Escribir `android/app/proguard-rules.pro` con reglas `keep` explícitas y justificadas para:
  - El puente JNI de `libneutts.so` y clases/métodos nativos de `libs/neutts.aar` (`-keepclasseswithmembernames` para `native` methods y clases invocadas desde C++).
  - Google ML Kit (`com.google.mlkit.**`) y sus modelos/interfaces de traducción e identificación de idioma.
  - Jetpack DataStore, Kotlin Coroutines, `StoodInputMethodService` y `FileProvider`.
  - Conservación de `SourceFile`/`LineNumberTable` útiles para diagnóstico de crashes en release sin comprometer la optimización.
- Revisar `.gitignore` (asegurando que `*.jks`, `*.keystore` y `android/keystore.properties` nunca se versionen) y crear `android/keystore.properties.example` como referencia opcional.
- Auditar `AndroidManifest.xml`, `locales_config.xml`, permisos y reglas de backup/extracción de datos para distribución Release / Google Play.

### 5. Documentación de Release y QA (`android/README.md`)
- Actualizar `android/README.md` con:
  - Versión `1.0.0` y requisitos de build Release con R8/ProGuard.
  - Guía clara para ejecutar `testDebugUnitTest`, `connectedDebugAndroidTest` y `lintRelease`.
  - Instrucciones paso a paso para firmar y empaquetar el APK y AAB definitivos desde **Android Studio** con el keystore del desarrollador (y la alternativa opcional vía `keystore.properties`).

### 6. Validaciones automatizadas completas (Debug + Release + Instrumentados)
- Ejecutar en `android/`:
  - `./gradlew testDebugUnitTest`
  - `./gradlew lintRelease`
  - `./gradlew connectedDebugAndroidTest` (en dispositivo físico `arm64-v8a` conectado)
  - `./gradlew assembleRelease` (verificando generación de APK optimizado con R8/ProGuard)
  - `./gradlew bundleRelease` (verificando generación de AAB optimizado con R8/ProGuard)
- Corregir cualquier advertencia bloqueante de `lintRelease`, regla faltante de ProGuard/R8 o fallo en tests instrumentados hasta que todas las tareas pasen en verde.

### 7. Firmado final en Android Studio e instalación limpia + QA en dispositivo físico
- Coordinar con el usuario el firmado y empaquetado final (APK y AAB) desde Android Studio con su keystore propio (o verificación de instalación limpia del APK release firmado en el dispositivo físico `arm64-v8a`).
- Ejecutar y registrar en `validation.md` el checklist completo de QA 100 % offline en dispositivo físico:
  - Instalación limpia (desinstalando versión previa) y verificación del icono final en el launcher (incluyendo icono temático si está activo).
  - Onboarding completo, creación de perfil de voz, descarga de idiomas y activación de modo avión.
  - Pipeline completo en app (traducción + síntesis clonada con R8/JNI activo + preescucha + compartición) y desde **Stood Keyboard** (escritura normal, *swipe typing*, envío de voz traducida en WhatsApp/Telegram).
  - Verificación de modo claro/oscuro, accesibilidad y ausencia de crashes en `logcat` (confirmando que R8 no ha eliminado ningún símbolo JNI o ML Kit).
