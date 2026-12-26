# Requisitos — Fase 12: Pulido visual, QA y build Release firmado

## Contexto
Esta especificación corresponde a la **Fase 12** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Tras completar toda la arquitectura, el motor nativo offline `neutts-mini-1`, los perfiles de voz, la traducción local con ML Kit, el teclado IME con envío de voz traducida, el onboarding, la internacionalización en 8 idiomas, el *swipe typing* local y el rediseño visual *Teal Estratificado* (Fases 1 a 11), la Fase 12 cierra el **Producto 1** dejándolo con icono definitivo, pulido de tema y accesibilidad, cobertura de tests unitarios e instrumentados, optimización R8/ProGuard y listo para su firmado y empaquetado final (APK y AAB) con el keystore del desarrollador y verificación completa en dispositivo físico.

## Alcance
- **Icono final de la app (Adaptive Icon):**
  - Presentar **2–3 propuestas visuales rápidas** de icono (maqueta HTML/SVG mostrando vistas circular, *squircle*, cuadrado redondeado y versión monocromo de Android 13+) alineadas con la paleta *Teal Estratificado* de la Fase 11 para que el usuario elija la definitiva antes de aplicarla.
  - Implementar el icono adaptativo vectorial definitivo (`res/mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml`, `res/drawable/ic_launcher_foreground.xml`, capa de fondo y capa `monochrome` para Android 13+) respetando la zona segura de `66/108 dp` y manteniendo nitidez en todas las máscaras del launcher.
- **Pulido visual Material 3 y auditoría de accesibilidad:**
  - Revisar detalles finales de contraste, espaciado y legibilidad en **modo claro y modo oscuro** en las 5 pantallas de la app (`Inicio`, `Perfiles`, `Idiomas`, `Ajustes`, `Onboarding`), sus hojas/diálogos y el teclado IME (`ime/ui/`).
  - Auditar y corregir la accesibilidad en Compose e IME: `contentDescription` localizados en todos los iconos interactivos e indicadores relevantes, `semantics` adecuados (encabezados, estados seleccionados, roles y etiquetas combinadas), áreas táctiles mínimas (`>= 48.dp`), legibilidad con escalado de fuente del sistema y compatibilidad con lectores de pantalla (TalkBack).
  - Sincronizar en los **8 archivos `strings.xml`** (`en`, `es`, `fr`, `pt-rPT`, `de`, `zh-rCN`, `ko`, `ja`) cualquier nueva etiqueta de accesibilidad añadida, preservando la paridad exacta verificada por `LocalizationResourcesTest`.
- **Suite de tests unitarios e instrumentados (`androidTest`):**
  - Incorporar en `android/gradle/libs.versions.toml` y `android/app/build.gradle.kts` las dependencias de **AndroidX Test y Compose UI Test** ya aprobadas en `specs/tech-stack.md` (`androidx.test.ext:junit`, `androidx.test:runner`, `androidx.compose.ui:ui-test-junit4`, `androidx.compose.ui:ui-test-manifest`) y configurar `testInstrumentationRunner`.
  - Crear una suite de tests instrumentados en `android/app/src/androidTest/` que verifique en dispositivo/emulador:
    - Arranque de la app, navegación entre pantallas principales, cambio de tema y presencia de descripciones de accesibilidad clave.
    - Persistencia real en **DataStore** y CRUD de **perfiles de voz** en almacenamiento privado.
    - **Localización** en los 8 idiomas soportados y *fallback* automático al inglés.
    - **Pipeline de audio** real en dispositivo (codificación AAC/M4A con `MediaCodec`/`MediaMuxer` y generación de URI compartible vía `FileProvider`).
  - Revisar y completar huecos en la suite de tests unitarios JVM (`testDebugUnitTest`) para cubrir traducción, perfiles, localización y pipeline de audio sin regresiones.
- **Configuración de build Release (`1.0.0`), R8/ProGuard y preparación de firma:**
  - Fijar `versionCode = 1` y `versionName = "1.0.0"` en `android/app/build.gradle.kts`.
  - Activar optimización Release (`isMinifyEnabled = true` y `isShrinkResources = true`) y definir reglas completas en `android/app/proguard-rules.pro` protegiendo el puente JNI (`libneutts.so` y `libs/neutts.aar`), Google ML Kit (Translation y Language ID), Jetpack DataStore, corrutinas, Compose, `InputMethodService` y `FileProvider`.
  - Dejar el proyecto limpio y preparado para que el desarrollador realice el **firmado y empaquetado final (APK y AAB) desde Android Studio** usando su propio fichero de firma (`Build → Generate Signed App Bundle / APK`), manteniendo además soporte opcional de firma por Gradle mediante `android/keystore.properties` (ignorado en `.gitignore`, con plantilla `android/keystore.properties.example`) o variables de entorno sin bloquear `assembleDebug`, `assembleRelease` ni `bundleRelease` cuando no exista dicho archivo local.
  - Revisar `AndroidManifest.xml`, reglas de backup/extracción de datos, permisos mínimos y configuración de `lintRelease` para que el build Release esté listo para distribución real o Google Play.
- **Documentación y checklist de QA de cierre del Producto 1:**
  - Actualizar `android/README.md` documentando la ejecución de tests instrumentados, la configuración R8/ProGuard y los pasos de firmado y empaquetado Release desde Android Studio (APK y AAB).
  - Completar la verificación de instalación limpia del APK/AAB firmado en dispositivo físico en modo 100 % offline siguiendo el checklist de QA de `validation.md`.

## Fuera de alcance
- Guardar el fichero keystore (`.jks` / `.keystore`) o contraseñas de firma en el repositorio Git.
- Publicación automática o configuración de Google Play Console (la subida a tienda queda a decisión del desarrollador tras el empaquetado firmado en Android Studio).
- Cualquier trabajo del Producto 2 (**Stood Dub**, Fases 13 a 18).
- Nuevas funcionalidades de producto ajenas al pulido visual, accesibilidad, testing y preparación Release.

## Decisiones
1. **Icono final:** Se diseñará un icono adaptativo vectorial (`foreground`, `background` y `monochrome` para Android 13+) alineado con la paleta *Teal Estratificado*, presentando **2–3 propuestas rápidas** al usuario antes de aplicar los recursos definitivos.
2. **Versión y R8/ProGuard:** El build Release usará `versionCode = 1`, `versionName = "1.0.0"`, `isMinifyEnabled = true` y `isShrinkResources = true`, con reglas `keep` explícitas y validadas para JNI (`libneutts.so` / `neutts.aar`), ML Kit, DataStore, `InputMethodService` y `FileProvider`.
3. **Firma Release:** El desarrollador dispone de su propio fichero de firma y realizará el firmado y empaquetado final (APK y AAB) desde **Android Studio**. El repositorio queda completamente preparado para ese flujo (y opcionalmente admite `android/keystore.properties` ignorado en Git para uso local en CLI sin requerirlo para compilar).
4. **Tests instrumentados (`androidTest`):** Se añaden dependencias de AndroidX Test / Compose UI Test (ya contempladas en `specs/tech-stack.md`) para cubrir navegación/accesibilidad, perfiles/DataStore, localización y pipeline de audio en dispositivo, complementando los huecos detectados en los tests unitarios JVM.
5. **Criterios de cierre:** `testDebugUnitTest`, `lintRelease`, `connectedDebugAndroidTest`, `assembleRelease` (APK), `bundleRelease` (AAB) e instalación limpia del APK/AAB firmado en dispositivo físico superando el checklist completo de QA 100 % offline.

## Restricciones
- **Privacidad (Local-First — `specs/constitution.md`):** Ningún dato de voz ni traducción sale del dispositivo; el build Release debe funcionar de extremo a extremo en modo avión.
- **Gobernanza del stack (`specs/tech-stack.md`):** Solo se añaden dependencias de testing instrumentado (`AndroidX Test` / `Compose UI Test`) ya previstas explícitamente en `specs/tech-stack.md` (sección "Calidad, Testing y Firma"). No se introducen librerías de producción externas no aprobadas.
- **Compatibilidad:** `minSdk 26`, `targetSdk 35`, ABI `arm64-v8a`, y paridad estricta en los 8 idiomas (`LocalizationResourcesTest`).
- **Seguridad de credenciales:** `.gitignore` debe proteger cualquier archivo de keystore (`*.jks`, `*.keystore`, `keystore.properties`) para evitar fugas accidentales.

## Entregables
- Maqueta HTML/SVG con **2–3 propuestas de icono adaptativo** y recursos finales aplicados en `android/app/src/main/res/mipmap-anydpi-v26/` y `res/drawable/`.
- Mejoras de pulido Material 3 y accesibilidad en `ui/`, `ime/ui/` y en los 8 `strings.xml` cuando se añadan descripciones de accesibilidad.
- Configuración de dependencias `androidTest` en `android/gradle/libs.versions.toml` y `android/app/build.gradle.kts`, y nueva suite de tests instrumentados en `android/app/src/androidTest/java/com/quantizity/stoodKeyboard/`.
- Tests unitarios JVM ampliados/verificados en `android/app/src/test/`.
- `android/app/build.gradle.kts` actualizado (`versionCode = 1`, `versionName = "1.0.0"`, R8/ProGuard activo, soporte limpio para firmado en Android Studio y `keystore.properties` opcional), `android/app/proguard-rules.pro` completo, `.gitignore` verificado y plantilla `android/keystore.properties.example`.
- `android/README.md` actualizado con la guía de testing instrumentado y firmado Release en Android Studio.
- Evidencia completa de validaciones automatizadas y QA en dispositivo físico registrada en `validation.md`.

## Supuestos abiertos
- La elección definitiva entre las 2–3 propuestas de icono adaptativo se cerrará con el usuario en la Tarea 1 del plan antes de escribir los XML de recursos.
- El firmado y empaquetado final con el keystore privado del desarrollador se ejecutará desde Android Studio durante la fase de QA en dispositivo físico (Tarea 7), mientras que la validación automatizada por CLI comprobará que `assembleRelease` y `bundleRelease` compilan, aplican R8/ProGuard y superan `lintRelease` sin errores.
