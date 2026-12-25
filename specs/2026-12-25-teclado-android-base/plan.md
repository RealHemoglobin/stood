# Plan de Implementación — Fase 6: Teclado Android base (`InputMethodService`)

## Enfoque técnico
- **Arquitectura IME desacoplada y testeable en JVM:** Toda la lógica de estado del teclado (`KeyboardLayoutMode`, `ShiftState`, autocapitalización, manejo de `EditorInfo.imeOptions`, variantes acentuadas y despacho de acciones de entrada) vive en clases Kotlin puras dentro de `ime/` (`KeyboardModels.kt`, `KeyboardLayouts.kt`, `KeyboardInputController.kt`), interactuando con `InputConnection` a través de una interfaz ligera (`ImeConnection`) implementada por `AndroidImeConnection`. Esto permite probar exhaustivamente el comportamiento del teclado con JUnit 5 + MockK sin depender de Robolectric ni de un emulador.
- **Jetpack Compose seguro en `InputMethodService`:** `StoodInputMethodService` implementa `LifecycleOwner`, `ViewModelStoreOwner` y `SavedStateRegistryOwner` (o encapsula un host de ciclo de vida dedicado) y registra los propietarios en `window.window?.decorView` antes de inflar `ComposeView`. De esta forma, `ComposeView` funciona de forma estable con Material 3, observa `SettingsRepository.settings` para el tema claro/oscuro y evita fugas de memoria o excepciones de recomposición al ocultarse/mostrarse el teclado.
- **Teclado responsivo sin latencia táctil:** Las teclas usan `pointerInput` / `detectTapGestures` (o gestos de bajo nivel con acción inmediata al pulsar/soltar) para minimizar latencia: las teclas de carácter confirman al levantar o pulsar limpiamente, **Backspace** ejecuta un borrado inmediato al tocar y activa un bucle coroutine repetitivo tras ~400 ms mientras se mantiene pulsado, y las teclas con acentos abren un overlay/popup compacto tras pulsación larga permitiendo elegir la variante.
- **Preparación limpia para Fase 7:** `KeyboardTopBar` ocupa una franja superior dedicada de altura compacta (~40–44 dp) con estado ligero de composición y acceso rápido a la app. `KeyboardInputController` mantiene un `CompositionState` actualizado con una instantánea segura del texto en curso (ocultando campos sensibles/contraseñas), dejando el contrato listo para que Fase 7 inyecte el selector de idiomas, perfil y pipeline de voz traducida.
- **Sin inicialización prematura de TTS:** `StoodInputMethodService` accede únicamente a `SettingsRepository` para el tema y no invoca `TtsEngine.initialize()`, preservando la memoria del proceso cuando el usuario solo escribe texto normal.

## Tareas numeradas

1. **Declarar el servicio IME y metadatos en Android**
   - Crear `android/app/src/main/res/xml/method.xml` configurando `android:settingsActivity="com.quantizity.stoodKeyboard.MainActivity"`, `android:supportsSwitchingToNextInputMethod="true"` y los subtipos base QWERTY (`es` / `en`).
   - Registrar `com.quantizity.stoodKeyboard.ime.StoodInputMethodService` en `android/app/src/main/AndroidManifest.xml` con `android:permission="android.permission.BIND_INPUT_METHOD"`, `android:exported="true"`, `<intent-filter>` de `android.view.InputMethod` y `<meta-data android:name="android.view.im" android:resource="@xml/method" />`.
   - Añadir las cadenas visibles del teclado y de la tarjeta de Ajustes en `android/app/src/main/res/values/strings.xml`.

2. **Definir modelos, distribuciones QWERTY/símbolos y mapa de acentos**
   - Crear `ime/KeyboardModels.kt`:
     - `KeyboardLayoutMode` (`ALPHABET`, `SYMBOLS_PRIMARY`, `SYMBOLS_SECONDARY`).
     - `ShiftState` (`LOWERCASE`, `SHIFTED`, `CAPS_LOCK`).
     - `ImeEnterAction` (`NEWLINE`, `SEND`, `SEARCH`, `GO`, `DONE`, `NEXT`).
     - `KeySpec` (jerarquía sellada: `CharacterKey(label, longPressVariants)`, `ShiftKey`, `BackspaceKey`, `LayoutSwitchKey(target, label)`, `LanguageSwitchKey`, `SpaceKey`, `EnterKey`).
     - `CompositionState(textPreview: String, characterCount: Int, isSensitiveField: Boolean, isReadyForVoice: Boolean)`.
     - `KeyboardUiState(layoutMode, shiftState, enterAction, compositionState, activePopupKey)`.
   - Crear `ime/KeyboardLayouts.kt` con las 4 filas exactas para:
     - `ALPHABET` (QWERTY con `Ñ`, acentos básicos en `a, e, i, o, u, n, c`, Shift, Backspace, `?123`, cambio de teclado, espacio, punto/coma y Enter).
     - `SYMBOLS_PRIMARY` (`1–0`, símbolos frecuentes, `=\<`, Backspace, `ABC`, cambio de teclado, espacio y Enter).
     - `SYMBOLS_SECONDARY` (símbolos extendidos, `?123`, Backspace, `ABC`, cambio de teclado, espacio y Enter).

3. **Implementar `KeyboardInputController` e interfaz `ImeConnection`**
   - Crear `ime/ImeConnection.kt` con interfaz pura `ImeConnection` (`commitText`, `deleteSelectedOrBackward`, `performEnter`, `readCurrentTextSnapshot`) y su implementación real `AndroidImeConnection(private val inputConnectionProvider: () -> InputConnection?)`:
     - En `deleteSelectedOrBackward`: si `getSelectedText(0)` no está vacío, reemplaza la selección con `""`; si no, borra correctamente el carácter o par sustituto/code point anterior (`deleteSurroundingTextInCodePoints(1, 0)` con respaldo a `deleteSurroundingText(1, 0)`).
     - En `performEnter(action)`: si `action == NEWLINE`, inserta `"\n"`; en caso contrario invoca `performEditorAction(actionId)` y, si devuelve `false`, envía `KeyEvent.KEYCODE_ENTER`.
     - En `readCurrentTextSnapshot`: combina `getTextBeforeCursor` + `getTextAfterCursor` (con límite seguro de caracteres) para actualizar `CompositionState` sin leer ni exponer texto si el campo es sensible (`isSensitiveField`).
   - Crear `ime/KeyboardInputController.kt`:
     - Exponer `StateFlow<KeyboardUiState>`.
     - Gestionar `onStartInput(imeOptions, inputType, isMultiline)` para resolver `ImeEnterAction`, detectar campos de contraseña/sensibles y aplicar autocapitalización inicial cuando proceda.
     - Gestionar `onCharacterPressed(char)` (aplicando mayúsculas si `SHIFTED`/`CAPS_LOCK` y volviendo de `SHIFTED` a `LOWERCASE`), `onShiftPressed(nowMs)` (doble toque rápido <= 350 ms activa `CAPS_LOCK`), `onShiftLongPressed()` (`CAPS_LOCK`), `onBackspacePressed()`, `onSpacePressed()`, `onEnterPressed()`, `onLayoutSwitchPressed(target)` y `onFinishInput()`.
     - Actualizar `CompositionState` tras cada operación de edición.

4. **Construir la UI del teclado en Jetpack Compose (`ime/ui/`)**
   - Crear `ime/ui/KeyboardTopBar.kt`:
     - Barra superior compacta (~42 dp) con branding discreto `Stood`, indicador del estado de composición (p. ej. contador de caracteres cuando hay texto no sensible listo para componer, o texto neutro en campos sensibles/vacíos) y botón de acceso rápido para abrir la app principal (`MainActivity`), estructurada con slots claros para incorporar el selector de idiomas y botón de voz en Fase 7.
   - Crear `ime/ui/KeyButton.kt`:
     - Tecla estilizada con colores Material 3 (`surfaceContainerHigh` / `surfaceContainerHighest` / `primaryContainer` para Enter o Shift activo), esquinas redondeadas limpias y tamaño táctil cómodo.
     - Soporte de feedback háptico ligero (`HapticFeedbackConstants.KEYBOARD_TAP`).
     - Soporte de borrado continuo en `Backspace` (borrado inicial + repetición periódica tras retardo inicial mientras el dedo permanece pulsado, cancelando limpiamente al soltar).
     - Soporte de pulsación larga en teclas con variantes (`a, e, i, o, u, n, c`) mostrando una fila flotante de caracteres acentuados seleccionables.
   - Crear `ime/ui/KeyboardView.kt`:
     - Composable raíz que envuelve `KeyboardTopBar` y las 4 filas del teclado dentro de `StoodTheme` (respetando `ThemeMode` del usuario), aplicando padding inferior seguro para la barra de navegación del sistema (`navigationBarsPadding()` o insets de ventana) y ancho completo sin desbordamientos en pantallas estrechas o rotación horizontal.

5. **Implementar `StoodInputMethodService`**
   - Crear `ime/StoodInputMethodService.kt`:
     - Integrar `LifecycleRegistry`, `ViewModelStore` y `SavedStateRegistryController` asociados al `decorView` de la ventana del IME, moviendo el ciclo de vida a `CREATED` en `onCreate`, `RESUMED` en `onWindowShown`, `STARTED` en `onWindowHidden` y `DESTROYED` en `onDestroy`.
     - Crear `ComposeView` en `onCreateInputView()` conectado al `KeyboardInputController`, observando `SettingsRepository.settings` desde `(application as StoodApplication).container.settingsRepository` en un `CoroutineScope` ligado al servicio.
     - Implementar `onStartInputView(info, restarting)`, `onUpdateSelection(...)` (refrescando `CompositionState` si el usuario mueve el cursor o pega texto) y `onFinishInputView(finishingInput)`.
     - Implementar cambio rápido al teclado anterior:
       - En API 28+: `switchToPreviousInputMethod()`, y si devuelve `false`, `InputMethodManager.showInputMethodPicker()`.
       - En API 26–27: `InputMethodManager.switchToLastInputMethod(window.window?.attributes?.token)`, con fallback a `showInputMethodPicker()`.
       - Pulsación larga en el botón de cambio de teclado: abrir directamente `showInputMethodPicker()`.
     - Implementar acción de abrir la app principal desde `KeyboardTopBar` con `FLAG_ACTIVITY_NEW_TASK`.

6. **Añadir tarjeta de estado y activación del teclado en `Ajustes`**
   - Crear `ime/ImeStatusChecker.kt` con funciones puras/inyectables para comprobar:
     - `isKeyboardEnabled`: si el componente `StoodInputMethodService` aparece en `InputMethodManager.enabledInputMethodList`.
     - `isKeyboardSelected`: si `Settings.Secure.DEFAULT_INPUT_METHOD` coincide con el ID del servicio de Stood.
     - Helpers `openInputMethodSettings(context)` y `showInputMethodPicker(context)`.
   - Actualizar `ui/screens/settings/SettingsScreen.kt` (y `StoodApp.kt` si aplica) para añadir la tarjeta **"Teclado Stood"** encima o junto a Tema/Privacidad:
     - Mostrar estado claro (`Activado y seleccionado`, `Activado (no seleccionado)` o `Desactivado`) refrescado automáticamente al volver a la actividad (`Lifecycle.Event.ON_RESUME`).
     - Botones **"Activar en Ajustes"** y **"Seleccionar teclado"**.

7. **Escribir tests unitarios (JUnit 5 + MockK)**
   - `KeyboardLayoutsTest`: validar integridad de filas `ALPHABET`, `SYMBOLS_PRIMARY` y `SYMBOLS_SECONDARY` (presencia de `Ñ`, teclas funcionales obligatorias y variantes acentuadas en vocales).
   - `KeyboardInputControllerTest`:
     - Inserción de caracteres en minúscula, `SHIFTED` (vuelve a minúscula tras 1 letra) y `CAPS_LOCK` (doble toque o pulsación larga, se mantiene hasta pulsar Shift de nuevo).
     - Autocapitalización al iniciar campo vacío según `inputType` y no autocapitalización en campos sin flag o con texto existente.
     - Cambio de vistas `ALPHABET` ↔ `SYMBOLS_PRIMARY` ↔ `SYMBOLS_SECONDARY` y retorno a `ALPHABET`.
     - Resolución de `ImeEnterAction` (`SEND`, `SEARCH`, `GO`, `DONE`, `NEXT`, `NEWLINE` en campos multilínea) y delegación correcta en `ImeConnection`.
     - Actualización de `CompositionState` al escribir/borrar y ocultación de vista previa en campos sensibles (contraseñas).
   - `ImeStatusCheckerTest`: verificación de parsing/comparación de IDs de servicio IME para `isKeyboardEnabled` e `isKeyboardSelected`.

8. **Actualizar documentación y ejecutar validación completa**
   - Actualizar `android/README.md` documentando la arquitectura del `InputMethodService`, activación del teclado y uso básico.
   - Ejecutar `assembleDebug`, `testDebugUnitTest` y `lintDebug`.
   - Realizar la validación manual en dispositivo físico `arm64-v8a` (activación desde Ajustes, escritura en WhatsApp y Telegram, símbolos/acentos/borrado continuo y retorno al teclado habitual en un toque) y registrar evidencia en `validation.md`.
