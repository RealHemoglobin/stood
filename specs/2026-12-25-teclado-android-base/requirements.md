# Requisitos — Fase 6: Teclado Android base (`InputMethodService`)

## Contexto
Esta especificación corresponde a la **Fase 6** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Tras completar la arquitectura base (Fase 1), la síntesis nativa con `neutts-mini-1` (Fase 2), los perfiles de clonación de voz (Fase 3), la traducción local con ML Kit (Fase 4) y el pipeline completo con compartición `.m4a` desde la app (Fase 5), el objetivo de esta fase es construir un teclado del sistema Android (`InputMethodService`) completamente operativo, ligero y fluido para escribir normalmente en cualquier aplicación (especialmente WhatsApp y Telegram), con una arquitectura de composición y barra superior preparada para conectar el pipeline de voz traducida en la Fase 7.

## Alcance
- **Servicio `InputMethodService` registrado en Android (`StoodInputMethodService`):**
  - Declaración del servicio en `AndroidManifest.xml` con permiso `android.permission.BIND_INPUT_METHOD`, filtro `android.view.InputMethod` y metadatos `res/xml/method.xml`.
  - Configuración en `res/xml/method.xml` con `supportsSwitchingToNextInputMethod="true"`, `settingsActivity` apuntando a `MainActivity` y subtipo QWERTY compatible con escritura multilingüe.
  - Integración limpia de **Jetpack Compose** (`ComposeView`) dentro de `InputMethodService` gestionando correctamente `LifecycleOwner`, `ViewModelStoreOwner` y `SavedStateRegistryOwner` en el ciclo de vida del IME (`onCreate`, `onWindowShown`, `onWindowHidden`, `onDestroy`) sin fugas ni crashes al abrir, rotar o cambiar de app.
  - Adaptación automática al tema Material 3 configurado por el usuario en `SettingsRepository` (claro, oscuro o sistema) y respeto a los insets de navegación del sistema (gestos / barra de navegación inferior).
- **Teclado QWERTY completo y ligero:**
  - **Vista alfabética QWERTY con `Ñ`:** 3 filas de letras (`Q–P`, `A–Ñ`, `Z–M`) más fila inferior de controles.
  - **Mayúsculas y Bloq Mayús (`Shift`):**
    - Estado `LOWERCASE` (minúsculas), `SHIFTED` (siguiente letra en mayúscula y retorno automático a minúsculas) y `CAPS_LOCK` (doble toque rápido sobre Shift o pulsación larga para mantener mayúsculas hasta pulsar Shift de nuevo).
    - Autocapitalización opcional al inicio de campo cuando `EditorInfo.inputType` incluya `TYPE_TEXT_FLAG_CAP_SENTENCES` o `TYPE_TEXT_FLAG_CAP_WORDS` y el campo esté vacío.
  - **Acentos básicos por pulsación larga:**
    - Al mantener pulsadas las vocales (`a`, `e`, `i`, `o`, `u`) y `n`/`c`, mostrar un pequeño popup flotante seleccionable con variantes acentuadas básicas (`á, à, ä, â`, `é, è, ë, ê`, `í, ì, ï, î`, `ó, ò, ö, ô`, `ú, ù, ü, û`, `ñ`, `ç`), respetando el estado actual de mayúsculas.
  - **Vistas de números y símbolos:**
    - Tecla `?123` para alternar a la vista de números (`1–0`) y símbolos frecuentes (`@ # € _ & - + ( ) / * " ' : ; ! ? ¿ ¡`).
    - Tecla `=\<` dentro de `?123` para acceder a una segunda página de símbolos extendidos (`~ ` | • √ π ÷ × § ∆ £ ¥ $ ¢ ^ ° = { } \ % © ® ™ ✓ [ ] < >`), con retorno rápido a `?123` o `ABC`.
  - **Teclas funcionales esenciales:**
    - **Borrado (`Backspace`):** borra el carácter anterior (manejando correctamente texto seleccionado y pares sustitutos/emojis); mantener pulsado activa borrado continuo progresivo sin bloquear el hilo principal.
    - **Espacio:** inserta espacio y muestra la etiqueta del teclado (`Stood`).
    - **Enter contextual (`imeAction`):** adapta su icono/etiqueta y acción según `EditorInfo.imeOptions` (`Enviar`, `Buscar`, `Ir`, `Listo`, `Siguiente` o salto de línea `\n` en campos multilínea).
    - **Cambio rápido al teclado anterior:** botón dedicado (icono de globo/teclado) que vuelve al teclado habitual en un toque (`switchToPreviousInputMethod` en API 28+ y `InputMethodManager.switchToLastInputMethod` en API 26–27, con fallback a `showInputMethodPicker()` si el sistema no devuelve teclado previo). Pulsación larga abre directamente el selector de teclados del sistema.
    - Feedback háptico ligero al pulsar teclas (`HapticFeedbackConstants.KEYBOARD_TAP`) sin requerir permisos adicionales.
- **Modo de composición y barra superior preparada para Fase 7:**
  - **Barra superior ligera (`KeyboardTopBar`):** franja compacta reservada encima del teclado QWERTY que muestra el estado de composición actual (marca `Stood`, indicador discreto del texto listo/en composición y acceso rápido a abrir la app principal), diseñada como contenedor intercambiable/extensible para enchufar en Fase 7 el selector de idiomas, perfil de voz y botón *"Traducir y generar audio"*.
  - **Controlador desacoplado (`KeyboardInputController` + `CompositionState`):** capa testeable en Kotlin puro que abstrae las operaciones sobre `InputConnection` (`commitText`, `deleteBackward`, `performEnterAction`, lectura del texto actual del campo o buffer de composición para futura traducción en Fase 7) y gestiona las transiciones de `KeyboardUiState` (`layoutMode`, `shiftState`, `imeAction`, `currentTextSnapshot`).
- **Acceso rápido de estado y activación en `Ajustes`:**
  - Añadir una tarjeta ligera **"Teclado Stood"** en `SettingsScreen` que muestre en tiempo real (actualizada al volver a la pantalla vía `ON_RESUME`) si el teclado está **habilitado** en los ajustes del sistema y si está **seleccionado** como método de entrada activo.
  - Incluir dos botones directos: **"Activar en Ajustes"** (abre `Settings.ACTION_INPUT_METHOD_SETTINGS`) y **"Seleccionar teclado"** (abre `InputMethodManager.showInputMethodPicker()`).
- **Tests unitarios y documentación:**
  - Tests unitarios con JUnit 5 + MockK cubriendo la máquina de estados del teclado (`Shift`/`CapsLock`, cambio entre `ABC` / `?123` / `=\<`, variantes acentuadas), acciones sobre `InputConnection` (`commitText`, borrado con y sin selección, `imeAction`) y helper de detección de estado IME.
  - Actualización de `android/README.md` documentando cómo activar, usar y probar Stood Keyboard.

## Fuera de alcance
- Integración del pipeline de traducción, síntesis de voz clonada y envío de audio (`commitContent` / `ACTION_SEND`) desde la barra superior del teclado (Fase 7).
- Autocorrección ortográfica, diccionario predictivo, barra de sugerencias de palabras, escritura por deslizamiento (*swipe*) o selector completo de emojis.
- Flujo completo de onboarding guiado para nuevos usuarios (Fase 8).
- Internacionalización de cadenas de interfaz a los 8 idiomas objetivo (Fase 9).
- Inicialización automática del motor pesado `neutts-mini-1` al abrir el teclado (en Fase 6 el IME no carga pesos nativos TTS para mantener consumo mínimo de memoria y arranque instantáneo).

## Decisiones
1. **UI del IME en Jetpack Compose (`ComposeView`):** Se utiliza Compose dentro de `InputMethodService` con tema Material 3 coherente con el resto de la app, facilitando el mantenimiento y la incorporación directa de la barra de acciones de voz en Fase 7.
2. **Alcance del QWERTY:** Distribución QWERTY con `Ñ`, Shift/Bloq Mayús, vista `?123` y símbolos extendidos `=\<`, borrado continuo por pulsación larga, popup de acentos básicos en vocales/`n`/`c`, Enter contextual según `imeAction` y cambio rápido al teclado anterior en un toque.
3. **Tarjeta ligera en `Ajustes`:** Se añade una sección de estado y activación rápida del teclado en `SettingsScreen` (habilitado/seleccionado + accesos directos al sistema), reservando el onboarding guiado completo para Fase 8.
4. **Preparación para Fase 7:** Se incluye una `KeyboardTopBar` ligera y un `KeyboardInputController` desacoplado con modelo de estado de composición (`CompositionState`) para conectar traducción y voz en Fase 7 sin rehacer el teclado.
5. **Validación exigida:** `assembleDebug`, `testDebugUnitTest` (JUnit 5 + MockK), `lintDebug` y verificación manual en dispositivo físico `arm64-v8a` escribiendo en WhatsApp y Telegram y cambiando de teclado en un toque.

## Restricciones
- **Privacidad (Local-First):** El teclado nunca registra, persiste en disco ni transmite el texto escrito por el usuario. No se añade permiso `INTERNET` ni telemetría.
- **Gobernanza del stack (`specs/tech-stack.md`):** No se incorporan dependencias externas nuevas. Se usan únicamente las librerías ya presentes en `android/app/build.gradle.kts` (`androidx.compose.*`, `androidx.lifecycle.*`, `androidx.core:core-ktx`, `InputMethodService` del SDK Android).
- **Rendimiento y memoria en el proceso IME:** El teclado debe abrirse de forma instantánea y responder a pulsaciones rápidas sin lags ni bloqueos en el hilo principal. No debe inicializar `NeuTtsEngine` durante la Fase 6.
- **Compatibilidad:** `minSdk 26` (Android 8.0), `targetSdk 35`, `compileSdk 35`, ABI `arm64-v8a`. Compatibilidad explícita en cambio de teclado entre API 26–27 y API 28+.

## Entregables
- Configuración Android del IME:
  - `android/app/src/main/res/xml/method.xml`.
  - Registro de `StoodInputMethodService` en `android/app/src/main/AndroidManifest.xml`.
- Paquete `ime/` bajo `android/app/src/main/java/com/quantizity/stoodKeyboard/ime/`:
  - `KeyboardModels.kt` (`KeyboardLayoutMode`, `ShiftState`, `ImeEnterAction`, `KeySpec`, `CompositionState`, `KeyboardUiState`).
  - `KeyboardLayouts.kt` (definición pura de filas `QWERTY`, `?123`, `=\<` y mapa de acentos por pulsación larga).
  - `KeyboardInputController.kt` (lógica pura y testeable de estado del teclado y traducción a llamadas sobre `InputConnection` vía interfaz fina `ImeConnection` / adaptador Android).
  - `StoodInputMethodService.kt` (servicio `InputMethodService` con soporte de ciclo de vida Compose, cambio rápido al teclado anterior, lectura de tema y gestión de `EditorInfo`).
  - `ImeStatusChecker.kt` (utilidad para comprobar si Stood Keyboard está habilitado/seleccionado en `InputMethodManager` y abrir ajustes/selector).
- Componentes Compose del teclado bajo `ime/ui/`:
  - `KeyboardView.kt` (contenedor raíz con tema Material 3, insets de barra de navegación, `KeyboardTopBar` y rejilla de teclas).
  - `KeyboardTopBar.kt` (franja superior ligera con estado de composición y acceso rápido a la app, lista para extender en Fase 7).
  - `KeyButton.kt` (tecla optimizada para baja latencia táctil, repetición en borrado, popup de acentos por pulsación larga y feedback háptico).
- Actualización de `SettingsScreen.kt` (y `StoodApp.kt` si requiere callbacks/estado) añadiendo la tarjeta de estado y activación del teclado, junto con las cadenas en `res/values/strings.xml`.
- Tests unitarios (JUnit 5 + MockK) bajo `android/app/src/test/java/com/quantizity/stoodKeyboard/ime/`.
- Documentación actualizada en `android/README.md`.

## Supuestos abiertos
- En algunos dispositivos Android (p. ej. ciertos OEMs como Samsung o Xiaomi), `switchToPreviousInputMethod()` puede devolver `false` si solo hay un teclado adicional habilitado o por restricciones del gestor IME del fabricante; en ese caso, abrir automáticamente `InputMethodManager.showInputMethodPicker()` como fallback garantiza que el usuario siempre pueda volver a su teclado habitual sin quedar bloqueado.
- En campos de contraseña (`TYPE_TEXT_VARIATION_PASSWORD` / `TYPE_TEXT_VARIATION_WEB_PASSWORD`), el controlador no expondrá ni reflejará contenido sensible en la barra superior de composición.
