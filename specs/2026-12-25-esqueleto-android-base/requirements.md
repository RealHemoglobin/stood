# Requisitos — Fase 1: Esqueleto Android y arquitectura base

## Contexto
Esta especificación corresponde a la **Fase 1** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

El objetivo es crear la estructura limpia y modular del proyecto Android para **Stood Keyboard**, lista para incorporar en fases posteriores el motor nativo de síntesis/clonación de voz (`neutts-mini-1`), la traducción local con ML Kit, el pipeline de audio y el servicio de teclado (`InputMethodService`), cumpliendo los principios de `specs/constitution.md` y la gobernanza de `specs/tech-stack.md`.

## Alcance
- Crear el proyecto Android dentro de la subcarpeta `android/` del repositorio.
- Configurar Gradle con Kotlin DSL, Version Catalog (`android/gradle/libs.versions.toml`), `minSdk 26`, `targetSdk 35`, `compileSdk 35` y filtro ABI `arm64-v8a`.
- Definir `applicationId` y `namespace` como `com.quantizity.stoodKeyboard`.
- Establecer el módulo único `:app` con una estructura de paquetes limpia y separada por capas:
  - `ui/` (tema Material 3 claro/oscuro, navegación y pantallas base).
  - `domain/` (modelos de dominio base y contratos/interfaces iniciales de repositorios y preferencias).
  - `data/` (implementación de persistencia local de ajustes mediante Jetpack DataStore Preferences y proveedor de dependencias `AppContainer`).
  - `audio/` (paquete base con contratos/abstracciones mínimas preparadas para grabación, reproducción y codificación en fases posteriores).
- Implementar la navegación base con **Jetpack Navigation Compose** y una barra de navegación inferior (`NavigationBar` de Material 3) con las 4 pantallas base:
  1. **Inicio** (`Home`): pantalla principal de bienvenida y resumen de estado (perfil activo, idiomas seleccionados, estado de configuración).
  2. **Perfiles de voz** (`VoiceProfiles`): pantalla base preparada para gestionar muestras y perfiles de voz en la Fase 3.
  3. **Idiomas** (`Languages`): pantalla base preparada para la gestión de paquetes de idiomas en la Fase 4.
  4. **Ajustes** (`Settings`): pantalla funcional mínima conectada a **Jetpack DataStore Preferences** (por ejemplo, selección de tema de la app: Sistema / Claro / Oscuro, o preferencia base persistida localmente para demostrar el flujo completo UI → ViewModel → DataStore).
- Configurar `.gitignore` en la raíz del repositorio (y/o en `android/`) cubriendo artefactos de Android/Gradle, cachés locales, `local.properties` y ficheros sensibles (keystores).
- Configurar el entorno de tests unitarios con **JUnit 5** y **MockK**, incluyendo tests base que validen la persistencia/repositorio de ajustes y el estado inicial de la navegación/ViewModel.

## Fuera de alcance
- Integración nativa C/C++ (NDK/CMake/JNI) y compilación de `libneutts.so` (Fase 2).
- Descarga o carga de pesos de `neutts-mini-1` (Fases 2 y 8).
- Grabación real de micrófono (`AudioRecord`) o importación de archivos de voz (Fase 3).
- Integración de Google ML Kit On-Device Translation (Fase 4).
- Codificación de audio (`MediaCodec`/`MediaMuxer`) y compartición con `FileProvider` (Fase 5).
- Implementación del teclado del sistema `InputMethodService` (Fases 6 y 7).
- Flujo de onboarding guiado y firma Release con keystore (Fases 8 y 9).
- Cualquier archivo de implementación del Producto 2 (`server/`, `extension/`).
- Frameworks de inyección de dependencias externos no listados en `specs/tech-stack.md` (como Hilt o Koin).

## Decisiones
1. **Ubicación en monorepo:** El proyecto Android se ubica en `android/` para mantener la raíz del repositorio ordenada y preparada para los directorios futuros del Bloque B (`server/` y `extension/`).
2. **Identificador de la aplicación:** `applicationId` y `namespace` fijados en `com.quantizity.stoodKeyboard`.
3. **Estructura Gradle y DI:** Módulo único `:app` con separación estricta por paquetes (`ui`, `domain`, `data`, `audio`), dependencias gestionadas en `android/gradle/libs.versions.toml` e inyección de dependencias manual mediante `AppContainer` instanciado en la clase `Application`.
4. **Patrón de navegación:** Barra de navegación inferior (`NavigationBar` Material 3) gestionada con Jetpack Navigation Compose para moverse entre Inicio, Perfiles de voz, Idiomas y Ajustes sin reconstruir innecesariamente el estado de pestañas.
5. **Validación de arranque en Fase 1:** Se verificará compilación + tests unitarios automáticos con JUnit 5 y arranque real en un dispositivo físico Android `arm64-v8a` conectado vía `adb`.

## Restricciones
- **Privacidad (Local-First):** Sin permisos de red innecesarios en esta fase ni telemetría/analytics; todos los datos de preferencias residen en el almacenamiento privado de la app (`DataStore`).
- **Gobernanza del stack (`specs/tech-stack.md`):** Solo usar tecnologías aprobadas (Kotlin, Jetpack Compose Material 3, Navigation Compose, Lifecycle/ViewModel Compose, Jetpack DataStore Preferences, Gradle Kotlin DSL, JUnit 5, MockK). No introducir librerías externas fuera del stack sin aprobación previa.
- **Compatibilidad de hardware:** `minSdk 26`, `targetSdk 35`, `compileSdk 35`, ABI objetivo `arm64-v8a` (`ndk.abiFilters += "arm64-v8a"`).
- **Entorno local:** Compatible con JDK 21 y Android SDK configurado en `ANDROID_HOME`.

## Entregables
- Proyecto Android compilable en `android/` con Gradle Wrapper (`gradlew` / `gradlew.bat`), `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml` y módulo `:app`.
- `.gitignore` actualizado en el repositorio para Android/Gradle/IDE/keystores.
- Estructura de paquetes bajo `android/app/src/main/java/com/quantizity/stoodKeyboard/`:
  - `StoodApplication.kt` y `di/AppContainer.kt`
  - `ui/` (`theme/`, `navigation/`, `screens/home/`, `screens/profiles/`, `screens/languages/`, `screens/settings/`)
  - `domain/` (`model/`, `repository/`)
  - `data/` (`preferences/`, `repository/`)
  - `audio/` (contratos base preparados para futuras fases)
- Suite inicial de tests unitarios (JUnit 5 + MockK) bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/`.
- Documentación breve de comandos de build y prueba en `android/README.md` (o sección correspondiente) si facilita la reproducibilidad local.

## Supuestos abiertos
Ninguno. Todas las decisiones de alcance, estructura, paquete base, navegación y validación quedaron definidas con el usuario.
