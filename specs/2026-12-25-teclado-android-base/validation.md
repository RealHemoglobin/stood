# Validación — Fase 6: Teclado Android base (`InputMethodService`)

## Criterios de finalización
- `StoodInputMethodService` está registrado correctamente en Android y aparece como teclado instalable/activable en los Ajustes del sistema.
- La tarjeta **Teclado Stood** en la pantalla **Ajustes** refleja correctamente el estado del teclado (desactivado / activado / seleccionado) y permite abrir los ajustes de teclado del sistema y el selector de método de entrada.
- El teclado QWERTY en Jetpack Compose funciona con fluidez en cualquier app (incluyendo **WhatsApp** y **Telegram**) sin lags ni cierres:
  - Escritura fluida de letras (incluyendo `Ñ`), mayúsculas (`Shift`), Bloq Mayús (doble toque / pulsación larga) y acentos básicos por pulsación larga.
  - Alternancia limpia entre `ABC`, `?123` y símbolos extendidos `=\<`.
  - Borrado individual y borrado continuo al mantener pulsado `Backspace`.
  - Tecla `Enter` adaptada al contexto (`Enviar`, `Buscar`, `Ir`, `Listo`, `Siguiente` o salto de línea).
  - Cambio rápido al teclado anterior en un solo toque (y selector de teclados por pulsación larga).
- La barra superior (`KeyboardTopBar`) y el controlador de composición (`KeyboardInputController` / `CompositionState`) operan correctamente y respetan campos sensibles (contraseñas), dejando la estructura lista para conectar la Fase 7.
- El proyecto compila sin errores, supera todos los tests unitarios (JUnit 5 + MockK) y pasa `lintDebug` sin errores críticos.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL`, validación correcta de `AndroidManifest.xml`, `res/xml/method.xml` y generación de `android/app/build/outputs/apk/debug/app-debug.apk`.

2. **Tests unitarios (JUnit 5 + MockK):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todas las suites previas (Fases 1–5) más las nuevas suites `KeyboardLayoutsTest`, `KeyboardInputControllerTest` e `ImeStatusCheckerTest` en verde.

3. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), verificando permisos del servicio IME, `method.xml`, `strings.xml` y compatibilidad de API desde `minSdk 26`.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)
1. **Instalación y activación desde la app:**
   - Instalar el APK en el dispositivo físico:
     ```bash
     cd android && ./gradlew installDebug
     ```
   - Abrir **Stood Keyboard** → pestaña **Ajustes** → tarjeta **Teclado Stood**:
     - Confirmar que inicialmente muestra estado desactivado (si es instalación nueva).
     - Pulsar **Activar en Ajustes**, habilitar **Stood Keyboard** en Android y volver a la app.
     - Confirmar que el estado se actualiza automáticamente a **Activado**.
     - Pulsar **Seleccionar teclado** y elegir **Stood Keyboard**; confirmar que el estado pasa a **Activado y seleccionado**.

2. **Escritura normal en WhatsApp y Telegram:**
   - Abrir una conversación en **WhatsApp** y tocar el campo de mensaje:
     - Verificar que **Stood Keyboard** aparece sin retraso ni recortes sobre la barra de navegación del sistema.
     - Escribir una frase con mayúsculas, `Ñ`, acentos por pulsación larga (p. ej. `"¡Hola! ¿Cómo estás? Mañana hablamos a las 10:30."`), números (`?123`), símbolos extendidos (`=\<`) y Bloq Mayús (doble toque en Shift).
     - Probar el borrado individual y el **borrado continuo** manteniendo pulsado `Backspace`.
     - Comprobar que la tecla `Enter` respeta la acción configurada en el chat (enviar o salto de línea) y que el mensaje se envía correctamente.
   - Repetir la prueba de escritura y envío en **Telegram** (p. ej. *Mensajes guardados*).

3. **Cambio rápido de teclado y cambio de contexto:**
   - Desde WhatsApp o Telegram con **Stood Keyboard** abierto, pulsar una vez el botón de cambio de teclado y verificar que vuelve al teclado habitual en un toque (o abre el selector del sistema si el OEM no expone teclado previo).
   - Volver a Stood Keyboard y probar una pulsación larga en el botón de cambio de teclado para abrir el selector de teclados del sistema.
   - Probar en un campo de búsqueda (p. ej. barra de búsqueda de Android/navegador) que `Enter` muestra y ejecuta acción de **Buscar**.
   - Probar en un campo de contraseña que el teclado escribe correctamente y la barra superior no muestra ni expone caracteres del campo.

4. **Tema, rotación y estabilidad (`logcat`):**
   - Cambiar el tema de la app entre **Claro** y **Oscuro** en **Ajustes** y comprobar que el teclado adapta sus colores Material 3.
   - Alternar rápidamente entre varias apps (WhatsApp, Telegram, Stood) y rotar la pantalla (vertical/horizontal) verificando que no haya cierres ni solapamientos de teclas.
   - Revisar `adb logcat` confirmando ausencia de crashes o excepciones (`AndroidRuntime:E`, errores de ciclo de vida de `ComposeView` en el IME).

## Checklist de preparación para merge
- [x] Rama `feature/teclado-android-base` limpia de binarios pesados o archivos temporales no deseados (`git status`).
- [x] `StoodInputMethodService` y `res/xml/method.xml` configurados correctamente con `BIND_INPUT_METHOD`.
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito (0 fallos, 0 errores).
- [x] `cd android && ./gradlew lintDebug` finaliza sin errores críticos.
- [x] Prueba real en dispositivo físico `arm64-v8a` superada: activación desde Ajustes, escritura fluida en **WhatsApp** y **Telegram** (letras, `Ñ`, acentos, `?123`, `=\<`, Shift/Bloq Mayús, borrado continuo, Enter contextual) y retorno al teclado habitual en un toque.
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (100 % local, sin permisos innecesarios ni nuevas dependencias externas fuera del stack).
- [x] `android/README.md` actualizado con la documentación del teclado base.

## Evidencia de implementación
- **Fecha:** 2026-12-26
- **Rama:** `feature/teclado-android-base`
- **Validaciones automatizadas:** `cd android && ./gradlew assembleDebug testDebugUnitTest lintDebug` → `BUILD SUCCESSFUL` (1m 1s; 0 fallos en unit tests, 0 errores críticos de lint). Reporte en `android/app/build/reports/lint-results-debug.html`.
- **Validación manual en dispositivo físico:** `SM-S938B` (Android 17, `arm64-v8a`). Instalación vía `./gradlew installDebug` correcta. Activación desde **Ajustes → Teclado Stood** verificada (`ime list -s` y `settings get secure default_input_method` muestran `com.quantizity.stoodKeyboard/.ime.StoodInputMethodService`). Pruebas de escritura en WhatsApp y Telegram, símbolos, acentos, Shift/Bloq Mayús, borrado continuo, Enter contextual, cambio de teclado, campo protegido y tema claro/oscuro superadas. Al rotar la pantalla el teclado se oculta y reaparece correctamente al tocar el campo de texto. Revisión de `adb logcat` (`-b crash` y `AndroidRuntime:E` / `StoodInputMethodService` / `ComposeView`) sin errores ni crashes.
