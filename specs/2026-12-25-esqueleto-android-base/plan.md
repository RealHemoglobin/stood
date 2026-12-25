# Plan de Implementación — Fase 1: Esqueleto Android y arquitectura base

## Enfoque técnico
- Proyecto Android autocontenido en `android/` con Gradle Kotlin DSL y Version Catalog (`android/gradle/libs.versions.toml`).
- Módulo único `:app` con arquitectura limpia por capas (`ui` → `domain` ← `data`, más `audio` para contratos de audio) e inyección de dependencias manual mediante `AppContainer` expuesto desde `StoodApplication`.
- UI 100 % Jetpack Compose Material 3 (soporte de tema claro/oscuro) con `NavigationBar` inferior para las 4 secciones principales (`Inicio`, `Perfiles de voz`, `Idiomas`, `Ajustes`).
- Persistencia local con `Jetpack DataStore (Preferences)` conectada de extremo a extremo desde la pantalla de `Ajustes` (por ejemplo, preferencia de modo de tema: Sistema / Claro / Oscuro) para dejar validado el flujo reactivo `UI -> ViewModel -> Repository -> DataStore`.
- Tests unitarios configurados con JUnit 5 (`useJUnitPlatform()`) y MockK.

## Tareas numeradas

1. **Configurar `.gitignore` del repositorio y esqueleto Gradle en `android/`**
   - Crear `.gitignore` en la raíz del repositorio cubriendo ficheros generados de Gradle/Android (`.gradle/`, `build/`, `local.properties`, `*.apk`, `*.aab`, `*.jks`, `*.keystore`, `.idea/`, etc.) sin interferir con `specs/`.
   - Inicializar la estructura base en `android/`: `settings.gradle.kts`, `build.gradle.kts` raíz, `gradle.properties`, `gradle/libs.versions.toml` y Gradle Wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/`).
   - Configurar versiones estables compatibles con JDK 21 y `compileSdk 35` / `targetSdk 35` / `minSdk 26` (AGP, Kotlin, Compose BOM, Navigation Compose, Lifecycle ViewModel Compose, DataStore Preferences, JUnit 5, MockK, Coroutines Test).

2. **Configurar módulo `:app`, manifiesto y recursos base**
   - Crear `android/app/build.gradle.kts` con:
     - `namespace = "com.quantizity.stoodKeyboard"`
     - `applicationId = "com.quantizity.stoodKeyboard"`
     - `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`
     - `ndk { abiFilters += listOf("arm64-v8a") }`
     - `compose = true`, `testOptions { unitTests.all { it.useJUnitPlatform() } }`
   - Crear `AndroidManifest.xml` con `StoodApplication`, `MainActivity` (`exported = true`, launcher intent) y sin permisos innecesarios en esta fase.
   - Añadir recursos mínimos en `res/` (`strings.xml` en español, `themes.xml`, icono adaptativo placeholder).

3. **Crear capa `domain/` y contratos base de `audio/`**
   - En `domain/model/`: definir modelos iniciales (`ThemeMode`, `AppSettings`, `SupportedLanguage` con los 9 idiomas de `neutts-mini-1`: `en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`).
   - En `domain/repository/`: definir la interfaz `SettingsRepository` (`settings: Flow<AppSettings>`, `setThemeMode(mode: ThemeMode)`).
   - En `audio/`: definir contratos base vacíos/mínimos (p. ej. `AudioConfig` con constantes PCM 16-bit mono) preparados para las Fases 2, 3 y 5 sin añadir lógica ni dependencias externas.

4. **Implementar capa `data/` (DataStore Preferences) e inyección manual (`AppContainer`)**
   - En `data/preferences/`: crear `AppPreferencesDataSource` respaldado por `androidx.datastore.preferences.core.Preferences` y `preferencesDataStore(name = "stood_settings")`.
   - En `data/repository/`: implementar `DataStoreSettingsRepository` cumpliendo `SettingsRepository`.
   - En `di/AppContainer.kt` y `StoodApplication.kt`: construir `DefaultAppContainer(context)` proporcionando `settingsRepository` (y preparado para futuros motores TTS/traducción/audio).

5. **Implementar tema Material 3, navegación inferior y las 4 pantallas base en `ui/`**
   - En `ui/theme/`: definir paleta Material 3 (modo claro y oscuro), tipografía y `StoodTheme(themeMode: ThemeMode, ...)`.
   - En `ui/navigation/`: definir las rutas tipadas/selladas (`Home`, `VoiceProfiles`, `Languages`, `Settings`), el grafo `StoodNavHost` y el contenedor `StoodApp` con `Scaffold` + `NavigationBar` inferior de 4 destinos.
   - En `ui/screens/`:
     - `home/HomeScreen.kt`: tarjeta de estado inicial de Stood Keyboard y resumen de próximos módulos (motor de voz, perfiles, idiomas).
     - `profiles/VoiceProfilesScreen.kt`: estado vacío claro y preparado para gestión de perfiles de voz (Fase 3).
     - `languages/LanguagesScreen.kt`: listado informativo de los 9 idiomas soportados por `neutts-mini-1`, preparado para descargas ML Kit (Fase 4).
     - `settings/SettingsScreen.kt` + `SettingsViewModel.kt`: selector funcional de tema (`Sistema`, `Claro`, `Oscuro`) persistido en DataStore y reflejado en vivo en toda la app.
   - Conectar `MainActivity` observando `AppSettings` desde `AppContainer` para aplicar `StoodTheme` dinámicamente.

6. **Escribir tests unitarios base (JUnit 5 + MockK)**
   - Test de `DataStoreSettingsRepository` (usando `PreferenceDataStoreFactory` en directorio temporal `@TempDir` y `kotlinx-coroutines-test`) verificando valores por defecto y persistencia de `ThemeMode`.
   - Test de `SettingsViewModel` (usando MockK y `StandardTestDispatcher`) verificando la emisión del estado inicial y la invocación de `setThemeMode`.
   - Test del catálogo de idiomas soportados (`SupportedLanguage`) asegurando la presencia de los 9 códigos definidos en `specs/tech-stack.md`.

7. **Documentación local y validación completa**
   - Añadir un `android/README.md` conciso con los requisitos (JDK 21, Android SDK 35) y los comandos de compilación, tests e instalación en dispositivo vía `adb`.
   - Ejecutar compilación (`./gradlew assembleDebug`), tests unitarios (`./gradlew testDebugUnitTest`) y verificación de arranque en dispositivo físico `arm64-v8a` siguiendo `validation.md`.
   - Registrar la evidencia de ejecución en `validation.md`.
