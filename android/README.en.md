# Stood Keyboard (Android)

> 🌐 **Language:** [Español](README.md) | English

Android project for **Stood Keyboard** (Phase 1: base skeleton and architecture).

## Requirements
- JDK 21 (`JAVA_HOME` pointing to Java 21)
- Android SDK 35 (`ANDROID_HOME` configured)
- Physical `arm64-v8a` Android device with USB debugging (`adb`) for manual verification

## Package Structure
Under `app/src/main/java/com/quantizity/stoodKeyboard/`:
- `ui/` — Material 3 light/dark theme, bottom navigation (`NavigationBar`), and the 4 base screens (`Home`, `Voice Profiles`, `Languages`, `Settings`).
- `domain/` — domain models (`ThemeMode`, `AppSettings`, `SupportedLanguage`) and `SettingsRepository` interface.
- `data/` — local persistence with Jetpack DataStore Preferences (`AppPreferencesDataSource`, `DataStoreSettingsRepository`).
- `audio/` — PCM 16-bit mono constants and minimal base contracts prepared for later phases.
- `di/` — manual dependency injection via `AppContainer`.

## Commands
Run from `android/`:

```bash
# Build debug APK (arm64-v8a)
./gradlew assembleDebug

# Run unit tests (JUnit 5 + MockK)
./gradlew testDebugUnitTest

# Install and launch on a connected physical device
./gradlew installDebug
adb shell am start -n com.quantizity.stoodKeyboard/.MainActivity
```
