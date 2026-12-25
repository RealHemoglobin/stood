# Stood Keyboard (Android)

> 🌐 **Idioma:** Español | [English](README.en.md)

Proyecto Android de **Stood Keyboard** (Fase 1: esqueleto y arquitectura base).

## Requisitos
- JDK 21 (`JAVA_HOME` apuntando a Java 21)
- Android SDK 35 (`ANDROID_HOME` configurado)
- Dispositivo físico Android `arm64-v8a` con depuración USB (`adb`) para validación manual

## Estructura de paquetes
Bajo `app/src/main/java/com/quantizity/stoodKeyboard/`:
- `ui/` — tema Material 3 claro/oscuro, navegación inferior (`NavigationBar`) y las 4 pantallas (`Inicio`, `Perfiles de voz`, `Idiomas`, `Ajustes`).
- `domain/` — modelos de dominio (`ThemeMode`, `AppSettings`, `SupportedLanguage`) e interfaz `SettingsRepository`.
- `data/` — persistencia local con Jetpack DataStore Preferences (`AppPreferencesDataSource`, `DataStoreSettingsRepository`).
- `audio/` — constantes y contratos base PCM 16-bit mono preparados para fases futuras.
- `di/` — inyección manual mediante `AppContainer`.

## Comandos
Ejecutar desde `android/`:

```bash
# Compilar APK debug (arm64-v8a)
./gradlew assembleDebug

# Ejecutar tests unitarios (JUnit 5 + MockK)
./gradlew testDebugUnitTest

# Instalar y lanzar en dispositivo físico conectado
./gradlew installDebug
adb shell am start -n com.quantizity.stoodKeyboard/.MainActivity
```
