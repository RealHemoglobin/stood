# Validación — Fase 1: Esqueleto Android y arquitectura base

## Criterios de finalización
- El proyecto Android reside en `android/`, usa Gradle Kotlin DSL con `libs.versions.toml` y tiene configurado `applicationId` / `namespace` igual a `com.quantizity.stoodKeyboard`, `minSdk 26`, `targetSdk 35` y ABI `arm64-v8a`.
- Existe la estructura limpia de paquetes (`ui`, `domain`, `data`, `audio`, `di`) con inyección manual (`AppContainer`) y persistencia real mediante Jetpack DataStore Preferences.
- No se ha introducido ninguna dependencia fuera de `specs/tech-stack.md`.
- La app muestra una barra de navegación inferior Material 3 funcional con las 4 pantallas (`Inicio`, `Perfiles de voz`, `Idiomas`, `Ajustes`).
- El proyecto compila sin errores, pasa todos los tests unitarios JUnit 5 y arranca correctamente en un dispositivo físico Android `arm64-v8a`.

## Validaciones automatizadas requeridas
Ejecutar desde el directorio `android/` (con `ANDROID_HOME` apuntando al Android SDK y JDK 21 activo):

1. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` y generación de `android/app/build/outputs/apk/debug/app-debug.apk`.

2. **Tests unitarios (JUnit 5 + MockK):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todos los tests de `DataStoreSettingsRepository`, `SettingsViewModel` y `SupportedLanguage` en verde.

3. **Verificación de lint básico (opcional pero recomendada):**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: sin errores críticos (`Error`) en configuración de manifiesto, SDK o recursos.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)
1. **Detección del dispositivo y arquitectura:**
   ```bash
   adb devices
   adb shell getprop ro.product.cpu.abi
   ```
   - Confirmar dispositivo autorizado y ABI `arm64-v8a`.

2. **Instalación y arranque limpio:**
   ```bash
   cd android && ./gradlew installDebug
   adb shell am start -n com.quantizity.stoodKeyboard/.MainActivity
   ```
   - Verificar que la app abre sin crashes (`adb logcat` sin excepciones fatales del proceso `com.quantizity.stoodKeyboard`).

3. **Comprobación funcional en pantalla:**
   - Navegar entre las 4 pestañas de la barra inferior: **Inicio**, **Perfiles de voz**, **Idiomas** y **Ajustes**.
   - En **Ajustes**, cambiar el tema entre **Claro**, **Oscuro** y **Sistema** y verificar que la UI responde inmediatamente.
   - Cerrar completamente la app (force-stop o desde recientes) y volver a abrirla comprobando que la preferencia de tema persiste correctamente desde DataStore.

## Checklist de preparación para merge
- [x] Rama `feature/esqueleto-android-base` actualizada y sin archivos temporales o locales sin ignorar (`git status` limpio salvo los cambios previstos).
- [x] `.gitignore` excluye `local.properties`, `build/`, `.gradle/`, `.idea/` y archivos de keystore.
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito.
- [x] Arranque, navegación por las 4 pantallas y persistencia de ajustes verificados en dispositivo físico `arm64-v8a`.
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (sin dependencias no aprobadas).

## Evidencia de implementación
- **Salida de `./gradlew assembleDebug`:** `BUILD SUCCESSFUL` — generado `android/app/build/outputs/apk/debug/app-debug.apk` (11 MB).
- **Salida de `./gradlew testDebugUnitTest`:** `BUILD SUCCESSFUL` (6 tests, 0 fallos, 0 errores, 0 omitidos):
  - `DataStoreSettingsRepositoryTest`: 2/2 OK
  - `SupportedLanguageTest`: 2/2 OK
  - `SettingsViewModelTest`: 2/2 OK
- **Salida de `./gradlew lintDebug`:** `BUILD SUCCESSFUL` (sin errores críticos; reporte en `android/app/build/reports/lint-results-debug.html`).
- **Verificación en dispositivo físico `arm64-v8a` (`adb`):** OK en `SM-S938B` (`RZCY320GNMK`, ABI `arm64-v8a`, Android 17):
  - `./gradlew installDebug`: `BUILD SUCCESSFUL` (`Installed on 1 device`).
  - Arranque en frío (`am start -W`): `Status: ok`, `TotalTime: 455 ms`, sin excepciones fatales en `adb logcat`.
  - Navegación verificada con `uiautomator dump` en las 4 pestañas (`Inicio`, `Perfiles de voz`, `Idiomas`, `Ajustes`).
  - Persistencia de DataStore verificada: cambio de tema a **Oscuro**, `am force-stop`, relanzamiento en frío (`TotalTime: 336 ms`) y comprobación de que **Oscuro** sigue seleccionado (`checked="true"`). Restaurado a **Sistema** tras la prueba.
