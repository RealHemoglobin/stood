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
- [ ] Rama `feature/esqueleto-android-base` actualizada y sin archivos temporales o locales sin ignorar (`git status` limpio salvo los cambios previstos).
- [ ] `.gitignore` excluye `local.properties`, `build/`, `.gradle/`, `.idea/` y archivos de keystore.
- [ ] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [ ] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito.
- [ ] Arranque, navegación por las 4 pantallas y persistencia de ajustes verificados en dispositivo físico `arm64-v8a`.
- [ ] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (sin dependencias no aprobadas).

## Evidencia de implementación
*(A completar durante la ejecución de `/feature-implement`)*

- **Salida de `./gradlew assembleDebug`:** pendiente
- **Salida de `./gradlew testDebugUnitTest`:** pendiente
- **Verificación en dispositivo físico `arm64-v8a` (`adb`):** pendiente
