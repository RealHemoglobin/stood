# Plan de Implementación — Fase 10: Escritura por deslizamiento (*swipe typing*) y sugerencias locales

## Resumen técnico
Añadir diccionarios compactos locales (`es` y `en`) en `assets/dictionaries/`, implementar un motor geométrico puro en Kotlin para decodificar trazos sobre la rejilla QWERTY (con tolerancia a teclas vecinas, diacríticos y frecuencia) junto a sugerencias por prefijo, integrar la captura táctil con estela visual ligera en `KeyboardView` sin interferir con el tap ni con el long-press de acentos, añadir una tira compacta de sugerencias con auto-inserción, auto-espacio inteligente, reemplazo en 1 toque y borrado atómico con `Backspace`, y exponer el toggle `swipeTypingEnabled` en Ajustes con soporte en los 8 idiomas de la interfaz.

---

## Tareas ordenadas

### 1. Preparar los diccionarios locales compactos (`es` y `en`) y el repositorio extensible
- Generar e incorporar `android/app/src/main/assets/dictionaries/es.txt` y `android/app/src/main/assets/dictionaries/en.txt` con palabras frecuentes en minúsculas ordenadas por frecuencia (una palabra por línea, ~15 000–25 000 entradas por idioma, conservando tildes/diacríticos y `ñ` en español).
- Crear en `android/app/src/main/java/com/quantizity/stoodKeyboard/ime/swipe/`:
  - `TextNormalizer.kt`: normalización rápida de caracteres para matching (`áàäâ→a`, `éèëê→e`, `íìïî→i`, `óòöô→o`, `úùüû→u`, preservando `ñ` como tecla independiente en el layout QWERTY de Stood Keyboard).
  - `LocalDictionary.kt` y `LocalDictionaryRepository.kt`: carga perezosa desde `AssetManager` (o `InputStream` para tests JVM) en `Dispatchers.IO`, caché por código de idioma (`es`, `en`, extensible), pre-indexado por par `(primeraLetra, últimaLetra)` y prefijos para búsquedas en pocos milisegundos.
  - Resolver de idioma de diccionario (`DictionaryLanguageResolver.kt`): `sourceLanguage` si existe diccionario → `Locale.getDefault()` si es `es`/`en` → fallback `en`.

### 2. Implementar el motor geométrico de *swipe typing* y sugerencias por prefijo
- Crear `SwipeModels.kt` con `SwipePoint(x, y)`, `KeyBounds(label, centerX, centerY, left, top, right, bottom)`, `KeyboardGeometry` (mapa de teclas alfabéticas + vecinos adyacentes por proximidad), `WordSuggestion(word, score, source)` y `SuggestionSource (SWIPE, TYPING_PREFIX)`.
- Crear `SwipeGestureDecoder.kt` (Kotlin puro, sin dependencia de Android):
  - Remuestreo del trazo táctil del usuario a `N` puntos equidistantes (p. ej. `N = 32`) normalizados en coordenadas relativas a la rejilla QWERTY.
  - Pre-cálculo o caché ligera de las trayectorias ideales remuestreadas de palabras candidatas sobre la geometría activa.
  - Filtrado rápido por tecla inicial y final (incluyendo vecinos inmediatos en la rejilla para tolerar imprecisiones en el inicio/fin del trazo) y rango de longitud compatible con el recorrido.
  - Puntuación combinada: distancia geométrica media (posición absoluta + forma centrada/escalada) combinada con bonificación suave por rango de frecuencia en el diccionario y afinidad de longitud.
  - Devolver los top `K` candidatos (p. ej. 3–5) sin duplicados y en `< 100 ms`.
- Implementar `PrefixSuggestionEngine.kt` (o método en `LocalDictionary`) para devolver hasta 3–5 sugerencias de autocompletado por prefijo al teclear letra a letra (normalizando tildes al comparar y ofreciendo la forma canónica acentuada).

### 3. Ampliar `ImeConnection` y `KeyboardInputController` con ergonomía de *swipe* y sugerencias
- Ampliar `ImeConnection` y `AndroidImeConnection` con:
  - `readTextBeforeCursor(maxChars: Int): String` para inspeccionar el carácter previo al cursor (auto-espacio inteligente) y la palabra actual en escritura letra a letra.
  - `replaceCharsBeforeCursor(deleteCount: Int, replacement: String)` ejecutado dentro de `beginBatchEdit()` / `endBatchEdit()` para reemplazar una palabra en 1 toque o borrar una palabra deslizada de forma atómica.
- Actualizar `KeyboardModels.kt` añadiendo en `KeyboardUiState`:
  - `suggestions: List<WordSuggestion> = emptyList()`
  - `swipeTypingEnabled: Boolean = true`
  - Metadatos internos del último gesto insertado (`LastSwipeCommit(word, insertedLeadingSpace, totalInsertedLength)`) para controlar reemplazo en 1 toque y borrado atómico.
- Actualizar `KeyboardInputController.kt`:
  - `onSwipeCompleted(candidates: List<WordSuggestion>)`:
    - Si `isSensitiveField` o `candidates.isEmpty()`, no hace nada.
    - Aplica el `ShiftState` actual (`SHIFTED` → capitaliza y vuelve a `LOWERCASE`; `CAPS_LOCK` → mayúsculas) a todos los candidatos.
    - Determina si hace falta auto-espacio previo mirando el carácter inmediatamente anterior al cursor.
    - Inserta el candidato #1 de forma atómica, guarda `LastSwipeCommit` y publica la lista de candidatos en `uiState.suggestions`.
  - `onSuggestionSelected(suggestion: WordSuggestion)`:
    - Si proviene de un *swipe* reciente (`LastSwipeCommit` activo), reemplaza la palabra recién deslizada manteniendo el auto-espacio previo si existía y actualiza `LastSwipeCommit` (permitiendo cambiar varias veces de candidato o borrarla luego).
    - Si proviene de escritura letra a letra (`TYPING_PREFIX`), reemplaza el prefijo actual por la palabra elegida + espacio opcional y limpia las sugerencias.
  - `onBackspacePressed()`:
    - Si `LastSwipeCommit` está activo (no se escribió nada más ni se movió el cursor), borra de una sola vez `totalInsertedLength` caracteres (palabra deslizada + auto-espacio previo si se añadió) y limpia `LastSwipeCommit` y las sugerencias.
    - En cualquier otro caso mantiene el borrado carácter a carácter normal y recalcula sugerencias por prefijo.
  - `onCharacterPressed(rawLabel)`:
    - Limpia `LastSwipeCommit`; si se teclea puntuación de cierre (`.`, `,`, `;`, `:`, `!`, `?`) tras una palabra deslizada, conserva un espaciado natural.
    - Si se teclea una letra en campo no sensible, calcula sugerencias por prefijo sobre la palabra activa; si se pulsa espacio/enter/cambio de selección, limpia sugerencias.

### 4. Implementar la captura táctil de *swipe*, estela visual y tira de sugerencias en Compose
- Crear `KeyboardSuggestionStrip.kt` en `ime/ui/`:
  - Barra compacta (~36–38.dp) renderizada entre `KeyboardTopBar` y las teclas solo cuando `suggestions.isNotEmpty()` y `!compositionState.isSensitiveField`.
  - Muestra hasta 3–4 chips/botones distribuidos limpiamente con el candidato principal destacado, `maxLines = 1`, `TextOverflow.Ellipsis` y feedback háptico ligero al pulsar.
- Integrar captura de trazo y estela visual en `KeyboardView.kt` (y ajustes mínimos en `KeyButton.kt` si hace falta):
  - Medir y actualizar los `KeyBounds` de las teclas alfabéticas con `onGloballyPositioned` relativos al contenedor de la rejilla de letras (filas 0–2 en `KeyboardLayoutMode.ALPHABET`).
  - Añadir un `pointerInput` a nivel de la rejilla alfabética (activo solo en `KeyboardLayoutMode.ALPHABET`, con `swipeTypingEnabled == true`, `!isSensitiveField` y `activePopupKey == null`):
    - Al bajar el dedo (`awaitFirstDown`), registrar el punto inicial y la tecla bajo el dedo.
    - Si el dedo permanece dentro del umbral de toque sin moverse: dejar que el `tap` normal o el `longPress` de acentos funcione exactamente igual que antes, sin añadir retraso al toque rápido.
    - Cuando el desplazamiento acumulado supera el umbral de *swipe* (p. ej. `> touchSlop` o `> 0.45 * anchoDeTecla`) y sale hacia otra posición/tecla, iniciar el modo trazo, consumir los eventos de movimiento, ir acumulando `SwipePoint` y dibujar la estela ligera en un `Canvas` superpuesto (`Stroke` con degradado/anchura decreciente y `StrokeCap.Round`).
    - Al soltar (`up`), lanzar la decodificación asíncrona (en `Dispatchers.Default` o inmediata si es `< 15 ms`), desvanecer/limpiar la estela y entregar los candidatos a `controller.onSwipeCompleted(...)`.
- Conectar `StoodInputMethodService.kt` y `AppContainer.kt`:
  - Instanciar `LocalDictionaryRepository` y `SwipeGestureDecoder` en `AppContainer` (o de forma compartida para el servicio IME).
  - Observar `settingsFlow` (`swipeTypingEnabled`) y `voiceController.uiState` (`sourceLanguage`) para mantener precargado el diccionario activo en segundo plano.

### 5. Añadir preferencia `swipeTypingEnabled` en Ajustes y localizar cadenas en los 8 idiomas
- Añadir `val swipeTypingEnabled: Boolean = true` en `AppSettings.kt`, persistirla con `booleanPreferencesKey("swipe_typing_enabled")` en `AppPreferencesDataSource.kt` y exponer `setSwipeTypingEnabled(enabled: Boolean)` en `SettingsRepository` / `SettingsViewModel`.
- Añadir el interruptor (Switch) en `SettingsScreen.kt` (p. ej. en la sección de Teclado / Escritura).
- Añadir las claves de recursos necesarias (título y subtítulo del ajuste, `contentDescription` de la tira de sugerencias) en los **8 archivos `strings.xml`**: `values`, `values-es`, `values-fr`, `values-pt-rPT`, `values-de`, `values-zh-rCN`, `values-ko`, `values-ja`.

### 6. Tests unitarios, benchmark de latencia y actualización de documentación
- Crear tests unitarios JVM en `android/app/src/test/java/com/quantizity/stoodKeyboard/ime/`:
  - `LocalDictionaryTest.kt`: carga de `es.txt` y `en.txt` reales desde `src/main/assets/dictionaries/`, normalización de acentos, preservación de `ñ`, búsquedas por prefijo y resolución de idioma activo.
  - `SwipeGestureDecoderTest.kt`: simulación de trazos (rectos y con ruido táctil realista) sobre la geometría QWERTY estándar para palabras frecuentes en español (`hola`, `gracias`, `mañana`, `canción`, `teléfono`, `buenos`, `tiempo`) e inglés (`hello`, `thanks`, `keyboard`, `voice`, `translate`, `message`, `world`), verificando precisión (top-1 / top-3) y **latencia `< 100 ms` por gesto** (media y percentil alto).
  - Ampliar `KeyboardInputControllerTest.kt`: auto-inserción tras *swipe*, auto-espacio inteligente (inicio de campo, tras espacio, tras palabra), reemplazo en 1 toque, borrado atómico de palabra deslizada con `Backspace`, respeto de `ShiftState`, desactivación en campos sensibles y sugerencias por prefijo al teclear.
  - Actualizar tests de `AppPreferencesDataSource` / `SettingsViewModel` para `swipeTypingEnabled` y ejecutar `LocalizationResourcesTest` para confirmar paridad en los 8 idiomas.
- Actualizar `android/README.md` documentando la escritura por deslizamiento (*swipe typing*), los diccionarios locales (`es`, `en`) y el interruptor en Ajustes.

### 7. Validación completa y QA en dispositivo físico
- Ejecutar `cd android && ./gradlew testDebugUnitTest assembleDebug lintDebug`.
- Instalar en dispositivo físico `arm64-v8a` (`./gradlew installDebug`) y completar todas las comprobaciones manuales en modo avión definidas en `validation.md`.
