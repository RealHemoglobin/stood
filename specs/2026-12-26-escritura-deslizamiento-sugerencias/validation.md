# Validación — Fase 10: Escritura por deslizamiento (*swipe typing*) y sugerencias locales

## Criterios de finalización
- Existen diccionarios compactos locales en `android/app/src/main/assets/dictionaries/` para español (`es`) e inglés (`en`) sin dependencia de red, cargados de forma perezosa y extensible a otros idiomas.
- El diccionario activo se selecciona automáticamente según el idioma origen del teclado (o el locale del sistema cuando está en Auto, con fallback a inglés).
- Deslizar el dedo sobre la rejilla QWERTY alfabética muestra una estela visual ligera, reconoce palabras frecuentes en español e inglés en **menos de 100 ms**, auto-inserta el mejor candidato con auto-espacio inteligente y ofrece candidatos alternativos en la tira de sugerencias.
- Pulsar un candidato en la tira de sugerencias reemplaza en 1 toque la palabra deslizada (o el prefijo tecleado); pulsar `Backspace` inmediatamente después de un *swipe* borra la palabra deslizada completa (y el auto-espacio previo si se insertó).
- El toque normal letra a letra y la pulsación larga para acentos (`á`, `é`, `ñ`, etc.) mantienen su respuesta inmediata y no sufren interferencias del detector de gestos.
- En campos sensibles (contraseñas) se desactivan tanto el *swipe* como la tira de sugerencias.
- Existe un interruptor en **Ajustes** (`swipeTypingEnabled`, activado por defecto) que persiste con DataStore y permite desactivar/activar el *swipe typing* inmediatamente, con textos localizados en los 8 idiomas (`LocalizationResourcesTest` en verde).
- El proyecto compila sin errores, supera todos los tests unitarios (incluido el benchmark `< 100 ms`) y pasa `lintDebug` sin errores críticos.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Tests unitarios (JUnit 5 + MockK + motor de swipe + paridad i18n):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todas las suites previas y las nuevas (`LocalDictionaryTest`, `SwipeGestureDecoderTest`, `KeyboardInputControllerTest`, `LocalizationResourcesTest`) en verde (0 fallos, 0 errores), verificando:
     - Reconocimiento preciso en palabras frecuentes en español e inglés (incluyendo acentos y `ñ`).
     - Latencia de decodificación `< 100 ms` por gesto en JVM.
     - Auto-espacio inteligente, reemplazo en 1 toque, borrado atómico con `Backspace` y bloqueo en campos sensibles.
     - Paridad exacta de claves y placeholders en los 8 `strings.xml`.

2. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` y generación correcta de `android/app/build/outputs/apk/debug/app-debug.apk` incluyendo los assets `dictionaries/es.txt` y `dictionaries/en.txt`.

3. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), y sin incidencias de `MissingTranslation`, `ExtraTranslation`, `StringFormatInvalid` ni warnings bloqueantes en el reporte `android/app/build/reports/lint-results-debug.html`.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`, modo avión)

1. **Instalación y activación en modo avión:**
   ```bash
   cd android && ./gradlew installDebug
   ```
   - Activar **modo avión** en el dispositivo físico.
   - Abrir una conversación en WhatsApp, Telegram o una app de notas con **Stood Keyboard** activo.

2. **Escritura por deslizamiento (*swipe*) en español e inglés:**
   - Con idioma origen en **Español** (o Auto con sistema en español): deslizar frases cotidianas (p. ej. *"hola gracias mañana nos vemos"*, *"canción"*, *"teléfono"*).
     - Verificar que la estela visual sigue el dedo con fluidez y desaparece al soltar.
     - Verificar que la palabra se inserta de forma instantánea (`< 100 ms` percibido) con auto-espacio entre palabras.
     - Verificar que la tira de sugerencias aparece debajo de la barra de voz y permite cambiar al segundo candidato en 1 toque reemplazando la palabra anterior.
     - Verificar que pulsar `Backspace` justo después de deslizar borra la palabra completa (y su espacio previo) en un toque.
   - Cambiar el idioma origen del teclado a **Inglés** y deslizar frases cotidianas (p. ej. *"hello thanks see you tomorrow"*, *"voice message"*).
     - Verificar que cambia automáticamente al diccionario inglés y propone/inserta palabras inglesas correctas.

3. **Compatibilidad con toque normal, acentos, mayúsculas y campos sensibles:**
   - Teclear rápidamente letra a letra: confirmar que no hay lag ni disparos falsos de *swipe*, y que aparecen sugerencias por prefijo en la tira tocables en 1 toque.
   - Mantener pulsada `a`, `e`, `o`, `u`, `n`: confirmar que el popup de acentos abre con normalidad y permite elegir variantes (`á`, `é`, `ñ`, etc.).
   - Activar `Shift` (una vez) y deslizar una palabra: confirmar que se capitaliza la primera letra y `Shift` vuelve a minúsculas.
   - Enfocar un campo de contraseña: confirmar que no se muestra la tira de sugerencias ni se activa el *swipe*.

4. **Integración con el pipeline de voz y ajuste en Configuración:**
   - Escribir una frase en español usando *swipe typing* y pulsar el botón de voz traducida en la barra superior: confirmar que traduce y genera el audio clonado correctamente en modo avión.
   - Ir a **Stood Keyboard → Ajustes**, desactivar el toggle de **Escritura por deslizamiento**, volver al teclado y comprobar que deslizar ya no dibuja estela ni dispara *swipe*; volver a activarlo y verificar que se reactiva de inmediato (y que el ajuste persiste tras cerrar/reabrir la app).

## Checklist de preparación para merge
- [x] Rama `feature/escritura-deslizamiento-sugerencias` limpia de archivos temporales no deseados (`git status`).
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito (incluyendo precisión y latencia `< 100 ms` del motor de *swipe* y `LocalizationResourcesTest`).
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew lintDebug` finaliza sin errores críticos ni incidencias de traducción.
- [x] Validación manual en dispositivo físico `arm64-v8a` en modo avión superada (español, inglés, sugerencias, borrado de palabra, tap/acentos, campo de contraseña y toggle en Ajustes).
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (100 % offline, sin nuevas dependencias externas).
- [x] `android/README.md` actualizado con la documentación de *swipe typing* y diccionarios locales.

## Evidencia de implementación
- **Automatizada:**
  - `cd android && ./gradlew testDebugUnitTest assembleDebug lintDebug` → `BUILD SUCCESSFUL in 6s` (0 errores, 0 fallos, 0 incidencias de traducción en Lint).
  - `SwipeGestureDecoderTest` benchmark (ES, 20 000 palabras): **`avg=3,38 ms`, `max=6,90 ms`** por gesto (muy por debajo del objetivo `< 100 ms`).
  - `assets/dictionaries/` empaquetado en `app-debug.apk`: `es.txt` (167 572 B, 20 000 palabras), `en.txt` (153 690 B, 20 000 palabras), `LICENSE.md` (672 B).
- **Dispositivo físico (`SM_S938B`, `RZCY320GNMK`):**
  - Instalación limpia (`adb install -r`) con `StoodInputMethodService` activo y seleccionado.
  - **Ajustes:** tarjeta **Escritura por deslizamiento** visible bajo **Teclado Stood**, activada por defecto (`checked=true`).
  - **Swipe real (`h→o→l→a`):** auto-insertó ` hola` con auto-espacio inteligente y mostró la tira `hola | hilda | hoja | honda`.
  - **Reemplazo en 1 toque:** pulsar `hilda` reemplazó `hola` → `hilda` manteniendo el espacio previo.
  - **Borrado atómico:** un toque en `Backspace` tras el *swipe* borró ` hola` completo en un solo paso y ocultó la tira.
  - **Pipeline de voz traducida desde el teclado:** botón `Audio` tradujo, sintetizó y codificó correctamente (`3,1 s`, `"Hola, esta es una prueba local de Hol..."`) sin errores en `logcat`.
  - **Validación manual completada por el usuario:** OK en dispositivo físico (modo avión, acentos, `Shift`, contraseñas y persistencia del toggle en Ajustes).
