# Requisitos — Fase 10: Escritura por deslizamiento (*swipe typing*) y sugerencias locales

## Contexto
Esta especificación corresponde a la **Fase 10** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Tras completar el teclado base QWERTY (Fase 6), la barra de voz traducida (Fase 7), el onboarding y estabilidad (Fase 8) y la internacionalización completa de la interfaz (Fase 9), **Stood Keyboard** necesita ofrecer una experiencia de escritura fluida equivalente a un teclado moderno sin comprometer su principio **100 % local y offline**. El objetivo de esta fase es incorporar escritura por deslizamiento (*swipe typing*) con reconocimiento geométrico local sobre la rejilla QWERTY y una tira compacta de sugerencias de palabras en los idiomas principales, empezando por **español (`es`)** e **inglés (`en`)** con una arquitectura extensible al resto de idiomas.

## Alcance
- **Diccionario compacto local (`assets/dictionaries/`):**
  - Incorporar listas compactas de palabras frecuentes ordenadas por frecuencia en `android/app/src/main/assets/dictionaries/` para **español (`es.txt` o formato compacto equivalente)** e **inglés (`en.txt`)**, sin red ni APIs externas.
  - Diseñar un `LocalDictionaryRepository` extensible por código de idioma (`es`, `en`, y preparado para añadir `fr`, `de`, `pt`, etc. simplemente añadiendo ficheros en `assets/dictionaries/`) con carga asíncrona/perezosa en segundo plano y caché en memoria ligera para no bloquear el hilo principal del IME.
  - Soportar normalización de diacríticos (`á→a`, `é→e`, `í→i`, `ó→o`, `ú→u`, `ü→u`) conservando `ñ` como tecla propia del layout QWERTY de Stood Keyboard, y devolviendo la forma canónica acentuada del diccionario (p. ej. deslizar `c-a-n-c-i-o-n` propone `canción`).
  - Selección automática del diccionario activo:
    - Si el usuario seleccionó un idioma origen explícito en el teclado (`voiceUiState.sourceLanguage`) y existe diccionario para ese idioma (`es` o `en`), se usa ese diccionario.
    - Si el idioma origen está en modo automático (`null` / Auto) o no tiene diccionario aún, se recurre al idioma del locale del sistema si es `es` o `en`, con fallback a `en`.
- **Captura de trazo táctil (*gesture input*) y estela visual ligera:**
  - Capturar trazos continuos con `pointerInput` sobre la zona alfabética del teclado (`KeyboardLayoutMode.ALPHABET`) cuando el *swipe typing* esté habilitado en Ajustes y el campo activo no sea sensible (contraseñas).
  - Registrar la geometría real (centros normalizados `[0..1, 0..1]` y bounds) de las teclas alfabéticas de la rejilla QWERTY (`onGloballyPositioned`) para que el reconocimiento se adapte automáticamente al ancho de pantalla y a la orientación.
  - Distinguir de forma precisa entre:
    - **Toque normal (*tap*):** desplazamiento inferior al umbral de arrastre (`touchSlop` / fracción de tecla) → inserta la letra de inmediato sin latencia adicional.
    - **Pulsación larga (*long press*):** dedo quieto sobre una tecla con variantes acentuadas durante el tiempo de pulsación larga → abre el popup de acentos sin interferencias.
    - **Deslizamiento (*swipe*):** el dedo supera el umbral de arrastre cruzando teclas → activa la captura del trazo, cancela el toque/popup y dibuja una estela visual ligera (`Canvas`) con grosor y transparencia suavizados que se desvanece al levantar el dedo.
  - No interferir con teclas especiales (`Shift`, `Backspace`, `Space`, `Enter`, cambio de layout `?123`, cambio de idioma) ni con los modos de símbolos (`SYMBOLS_PRIMARY`, `SYMBOLS_SECONDARY`).
- **Motor geométrico ligero de *gesture typing* y autocompletado por prefijo:**
  - Implementar un motor puro en Kotlin (sin dependencias Android, 100 % testeable en JVM) que:
    - Remuestree el trazo táctil a un número fijo de puntos equidistantes (p. ej. 32 puntos) y normalice coordenadas.
    - Filtre rápidamente candidatos del diccionario usando la tecla inicial y final (con tolerancia a teclas vecinas inmediatas para absorber imprecisiones táctiles).
    - Calcule una puntuación combinada basada en distancia geométrica punto a punto frente a la ruta ideal de cada palabra (forma + posición absoluta en la rejilla QWERTY) y ponderación por frecuencia en el diccionario.
    - Devuelva los mejores candidatos (p. ej. top 3–5) ordenados por puntuación en **menos de 100 ms** en CPU móvil estándar.
  - Soportar también sugerencias por prefijo al teclear letra a letra una palabra normal (buscando palabras del diccionario que comiencen por el prefijo actual normalizado), manteniendo el mismo formato de candidatos.
  - Respetar el estado de mayúsculas (`ShiftState.SHIFTED` → capitalizar la palabra; `ShiftState.CAPS_LOCK` → todo en mayúsculas).
- **Tira compacta de sugerencias y ergonomía de escritura:**
  - Añadir una tira compacta de sugerencias (`KeyboardSuggestionStrip`) ubicada entre `KeyboardTopBar` (barra de voz) y la rejilla de teclas, visible cuando existan sugerencias activas (tras un *swipe* o mientras se escribe una palabra) y oculta en campos sensibles (`isSensitiveField == true`).
  - Comportamiento tras soltar un trazo (*swipe*):
    - **Auto-inserción inmediata** del candidato #1 (mejor puntuación).
    - **Auto-espacio inteligente:** si el carácter inmediatamente anterior al cursor es alfanumérico o puntuación de cierre (no es espacio, salto de línea ni inicio de campo), insertar un espacio automático antes de la palabra deslizada.
    - **Reemplazo en 1 toque:** pulsar cualquier otro candidato de la tira reemplaza limpiamente la palabra recién deslizada (o la palabra en composición al teclear letra a letra) por el candidato elegido.
    - **Borrado rápido de palabra deslizada:** si el usuario pulsa `Backspace` inmediatamente después de una palabra insertada por *swipe* (antes de escribir otro carácter o mover el cursor), se borra la palabra deslizada completa (junto con el auto-espacio previo si se insertó automáticamente) en un solo toque; el siguiente `Backspace` continúa borrando carácter a carácter normalmente.
    - Al teclear puntuación (`.`, `,`, `!`, `?`, etc.) justo después de una palabra deslizada, no dejar espacios huérfanos indeseados.
- **Configuración en Ajustes e internacionalización:**
  - Añadir una preferencia persistida `swipeTypingEnabled: Boolean` (activada por defecto: `true`) en `AppSettings` / `AppPreferencesDataSource` (Jetpack DataStore).
  - Exponer un interruptor (toggle) en `SettingsScreen` dentro de la sección de teclado/escritura para activar o desactivar la escritura por deslizamiento.
  - Localizar todas las cadenas nuevas (título/descripción del toggle y `contentDescription` accesibles de la tira de sugerencias) en los **8 archivos `strings.xml`** existentes (`en`, `es`, `fr`, `pt-rPT`, `de`, `zh-rCN`, `ko`, `ja`) manteniendo la paridad exacta exigida por `LocalizationResourcesTest`.
- **Tests y documentación:**
  - Tests unitarios JVM cubriendo el diccionario local, la normalización/diacríticos, el motor geométrico de *swipe* (precisión en palabras frecuentes en `es` y `en` + benchmark de latencia `< 100 ms`), la lógica de auto-espacio, reemplazo en 1 toque y borrado de palabra deslizada en `KeyboardInputController`, y la preferencia `swipeTypingEnabled`.
  - Actualizar `android/README.md` documentando el *swipe typing*, los diccionarios locales (`es`, `en`) y el ajuste en Configuración.

## Fuera de alcance
- Diccionarios de idiomas adicionales (`fr`, `de`, `pt`, `it`) o entrada fonética CJK (`zh`, `ja`, `ko`) en esta fase (quedan soportados por diseño extensible en futuras iteraciones).
- Aprendizaje dinámico de palabras del usuario / diccionario personal persistente o predicción de la siguiente palabra basada en n-gramas / modelos neuronales.
- Autocorrección agresiva al pulsar espacio tras escritura letra a letra (al teclear letra a letra solo se muestran sugerencias tocables en la tira, sin sobreescribir automáticamente lo que el usuario teclea).
- Descarga de diccionarios desde internet o cualquier servicio cloud.
- Pulido visual global, icono final de la app y firma Release (Fase 11).

## Decisiones
1. **Idiomas iniciales y selección de diccionario:** Diccionarios locales embebidos en `assets/dictionaries/` para **español (`es`)** e **inglés (`en`)**, con interfaz extensible por código de idioma. El diccionario activo sigue automáticamente el idioma origen seleccionado en el teclado (y cuando está en Auto, usa el locale del sistema si es `es`/`en`, con fallback a `en`).
2. **Ubicación y activación de la tira de sugerencias:** Tira compacta dedicada entre la barra superior de voz (`KeyboardTopBar`) y la rejilla de teclas, visible cuando haya candidatos de *swipe* o mientras el usuario teclea una palabra, ocultándose en campos sensibles o cuando no hay sugerencias. Al soltar un *swipe* se auto-inserta el mejor candidato y se puede cambiar en 1 toque.
3. **Ergonomía y configuración:** Auto-espacio inteligente antes de la palabra deslizada, borrado de la palabra deslizada completa si se pulsa `Backspace` inmediatamente después, y toggle `swipeTypingEnabled` (activado por defecto) en `SettingsScreen` persistido con DataStore.
4. **Arquitectura del motor de reconocimiento:** Motor geométrico 100 % en Kotlin puro (sin JNI ni dependencias externas adicionales) basado en remuestreo uniforme de trayectorias + distancia geométrica normalizada + ponderación por frecuencia + filtrado por extremos con vecindario de teclas.
5. **Validación exigida:** `testDebugUnitTest` (incluyendo pruebas del motor geométrico, diccionario y benchmark de latencia `< 100 ms` en JVM), `assembleDebug`, `lintDebug` y prueba manual en dispositivo físico `arm64-v8a` en modo avión.

## Restricciones
- **Privacidad (Local-First):** 100 % offline; nunca se envían trazos ni texto fuera del dispositivo; en campos de contraseña/sensibles (`isSensitiveField`) se desactiva tanto el *swipe* como la tira de sugerencias.
- **Gobernanza del stack (`specs/tech-stack.md`):** Sin nuevas dependencias externas ni librerías de terceros; se implementa con Kotlin estándar, Jetpack Compose (`pointerInput`, `Canvas`) y Jetpack DataStore ya aprobados en `specs/tech-stack.md`.
- **Rendimiento y memoria:** Reconocimiento de *swipe* `< 100 ms`, tamaño compacto de diccionarios en APK (unos pocos cientos de KB en total para `es` + `en`, ~15 000–25 000 palabras por idioma), carga en `Dispatchers.Default`/`IO` sin bloquear `onCreateInputView` ni degradar la latencia del toque normal.
- **Compatibilidad e i18n:** `minSdk 26`, `targetSdk 35`, ABI `arm64-v8a`, y paridad exacta de claves en los 8 `strings.xml` verificada por `LocalizationResourcesTest`.

## Entregables
- Diccionarios locales en `android/app/src/main/assets/dictionaries/` (`es.txt` y `en.txt` ordenados por frecuencia, con licencia libre/permisiva documentada).
- Paquete `ime/swipe/` (o equivalente dentro de `ime/`):
  - `SwipeModels.kt` (`SwipePoint`, `KeyGeometry`, `KeyboardGeometry`, `SwipeCandidate`, `SuggestionSource`).
  - `DictionaryWord.kt` y `LocalDictionaryRepository.kt` (carga perezosa, normalización de acentos, índice por letra inicial y búsqueda por prefijo).
  - `SwipeGestureDecoder.kt` (remuestreo de trazo, rutas ideales sobre la rejilla QWERTY, filtrado por teclas inicial/final y vecinas, scoring geométrico + frecuencia).
- Integración en el controlador y conexión del IME:
  - Ampliación de `ImeConnection` / `AndroidImeConnection` (lectura de carácter previo al cursor y reemplazo/borrado atómico de rango de palabra con `beginBatchEdit`/`endBatchEdit`).
  - Actualización de `KeyboardModels.kt` y `KeyboardInputController.kt` (estado de sugerencias, estado de última palabra deslizada para reemplazo en 1 toque y borrado atómico con `Backspace`, auto-espacio inteligente, sugerencias por prefijo al teclear).
- Interfaz del teclado:
  - `KeyboardSuggestionStrip.kt` (tira compacta de sugerencias con selección en 1 toque y elipsis segura).
  - `SwipeOverlay.kt` / integración de `pointerInput` + estela visual en `KeyboardView.kt` y `KeyButton.kt` respetando tap y long-press de acentos.
  - Conexión en `StoodInputMethodService.kt` (resolución de idioma de diccionario activo y observancia de `swipeTypingEnabled`).
- Ajustes e i18n:
  - Preferencia `swipeTypingEnabled` en `AppSettings.kt`, `AppPreferencesDataSource.kt`, `SettingsRepository` y toggle en `SettingsScreen.kt` / `SettingsViewModel.kt`.
  - Nuevas cadenas localizadas en los 8 `strings.xml`.
- Tests unitarios en `android/app/src/test/java/com/quantizity/stoodKeyboard/ime/` y actualización de `android/README.md`.

## Supuestos abiertos
- Los diccionarios iniciales (`es` y `en`) se construirán a partir de listas de frecuencias de uso libre (p. ej. fuentes open-source/Creative Commons compatibles o vocabulario de frecuencia estándar sin restricciones privativas), manteniendo un tamaño compacto (~15 000–25 000 palabras por idioma) para equilibrar cobertura de escritura cotidiana y tiempo de reconocimiento `< 100 ms`.
- Cuando el usuario cambia el idioma origen en el teclado a un idioma que aún no tiene diccionario local (p. ej. `fr`, `de`, `ja`), el diccionario de *swipe* recurrirá al idioma del sistema si es `es`/`en` o a `en` por defecto hasta que se añadan diccionarios adicionales.
