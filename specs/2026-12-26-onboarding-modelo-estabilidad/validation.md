# Validación — Fase 8: Onboarding, gestión del modelo y estabilidad

## Criterios de finalización
- En una instalación limpia (`onboardingCompleted == false`), la app arranca en el asistente guiado de 5 pasos (**Bienvenida → Modelo y espacio → Micrófono y primer perfil → Idiomas ML Kit → Activar teclado**) sin barra de navegación inferior y permite completar toda la configuración sin documentación externa.
- Los pasos opcionales (primer perfil de voz e idiomas ML Kit) pueden omitirse limpiamente sin bloquear la finalización, y el asistente puede volver a ejecutarse en cualquier momento desde **Ajustes**.
- `NeuTtsModelStorage` comprueba el espacio libre antes de extraer los pesos, valida la integridad con `SHA256SUMS` y repara automáticamente archivos corruptos o incompletos sin dejar `.tmp` residuales.
- `NeuTtsEngine` sincroniza de forma segura `release()` frente a `initialize()` / `synthesize()` / `createVoice()` (liberación diferida si hay una operación JNI en curso), maneja cancelaciones cooperativas limpiamente y se recupera sin crashes ante `OutOfMemoryError`.
- `TtsEngineMemoryManager` libera el motor nativo automáticamente tras 2 minutos de inactividad con app e IME en segundo plano y ante eventos `onTrimMemory` / `onLowMemory`, recargándolo de forma transparente bajo demanda en la siguiente síntesis.
- Los errores de espacio insuficiente, idioma no descargado, fallo de memoria o corrupción del modelo muestran mensajes claros con acciones directas de recuperación (reintentar, ir a idiomas, abrir app o reparar modelo).
- La app y el teclado resisten cambios rápidos de app/teclado y cancelaciones repetidas sin crashes ni ANRs.
- El proyecto compila sin errores, supera todos los tests unitarios (JUnit 5 + MockK) y pasa `lintDebug` sin errores críticos.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` y generación correcta de `android/app/build/outputs/apk/debug/app-debug.apk`.

2. **Tests unitarios (JUnit 5 + MockK):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todas las suites previas (Fases 1–7) más las nuevas suites `NeuTtsModelStorageTest`, `NeuTtsEngineTest`, `TtsEngineMemoryManagerTest`, `OnboardingViewModelTest` y `StoodErrorMapperTest` en verde (0 fallos, 0 errores).

3. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), verificando permisos de micrófono, gestión de recursos y compatibilidad desde `minSdk 26`.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)

1. **Instalación limpia y flujo completo de onboarding:**
   - Limpiar datos de la app o desinstalar e instalar desde cero:
     ```bash
     adb shell pm clear com.quantizity.stoodKeyboard
     cd android && ./gradlew installDebug
     ```
   - Abrir **Stood Keyboard** y recorrer los 5 pasos del asistente:
     - **Paso 1 (Bienvenida):** comprobar claridad del mensaje y avanzar.
     - **Paso 2 (Modelo y espacio):** verificar que comprueba espacio libre, extrae y valida `neutts-mini-1` mediante `SHA256SUMS` mostrando progreso y estado `Listo`.
     - **Paso 3 (Micrófono y primer perfil):** aceptar el permiso de micrófono (`RECORD_AUDIO`), probar la grabación o importación de un perfil (y comprobar en una segunda vuelta que también se puede omitir usando una voz integrada).
     - **Paso 4 (Idiomas ML Kit):** descargar al menos un par de idiomas (p. ej. `ES` y `EN`) y comprobar progreso y estado actualizado (y comprobar la opción de omitir).
     - **Paso 5 (Activar teclado):** pulsar los botones de ajustes/selector de teclado, volver a la app y verificar que el estado se actualiza automáticamente al volver (`ON_RESUME`), pulsar **Empezar a usar Stood** y confirmar que entra en `HomeScreen`.
   - Cerrar y volver a abrir la app: confirmar que ya NO vuelve a mostrar el onboarding automáticamente.
   - Ir a **Ajustes**: probar **Repetir asistente de configuración** y **Verificar archivos del modelo**.

2. **Gestión de memoria en segundo plano y recarga transparente:**
   - Generar un audio en `HomeScreen` o en el teclado para cargar `NeuTtsEngine` en memoria.
   - Enviar la app y el teclado a segundo plano y esperar > 2 minutos (o simular presión de memoria con `adb shell am send-trim-memory com.quantizity.stoodKeyboard RUNNING_LOW` / `COMPLETE`).
   - Verificar en `adb logcat` el mensaje de liberación del motor nativo (`Motor NeuTTS liberado`).
   - Volver a la app o abrir el teclado en WhatsApp/Telegram y generar un nuevo audio: confirmar que el motor se reinicializa de forma transparente bajo demanda y sintetiza correctamente sin errores.

3. **Estrés de cambios rápidos de app/teclado y cancelaciones:**
   - En un chat de WhatsApp o Telegram, iniciar una generación de voz traducida desde el teclado y, durante la síntesis:
     - Probar **Cancelar** repetidamente (3–5 veces seguidas) y volver a generar.
     - Alternar rápidamente entre WhatsApp, Telegram, la app de Stood y el teclado del sistema (cambiando de teclado con el botón de globo/cambio rápido y volviendo).
   - Confirmar ausencia total de bloqueos, ANRs o crashes en `adb logcat`:
     ```bash
     adb logcat -d -s AndroidRuntime:E StoodTtsJni:* StoodInputMethodService:* NeuTtsEngine:*
     ```

4. **Recuperación ante errores:**
   - **Idioma no descargado:** seleccionar un idioma sin paquete ML Kit descargado tanto en `HomeScreen` como en el teclado, intentar generar y comprobar que muestra un mensaje claro con acción directa para ir a Idiomas / abrir la app.
   - **Permiso de micrófono denegado:** denegar temporalmente el permiso de micrófono en el paso 3 del onboarding y confirmar que muestra explicación clara y botón para volver a solicitarlo o abrir los ajustes de la app sin crashes.

## Checklist de preparación para merge
- [x] Rama `feature/onboarding-modelo-estabilidad` limpia de binarios pesados o archivos temporales no deseados (`git status`).
- [x] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [x] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito (0 fallos, 0 errores).
- [x] `cd android && ./gradlew lintDebug` finaliza sin errores críticos.
- [x] Validación manual en dispositivo físico `arm64-v8a` superada (onboarding en instalación limpia, liberación/recarga de memoria, estrés de cambios rápidos app/teclado y recuperación ante errores).
- [x] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (100 % offline salvo descarga opcional de ML Kit, sin nuevas dependencias externas fuera del stack).
- [x] `android/README.md` actualizado con la documentación del onboarding y la gestión de memoria.

## Evidencia de implementación
- **Tests, compilación y lint:** `./gradlew testDebugUnitTest assembleDebug lintDebug --console=plain` → `BUILD SUCCESSFUL` (reporte en `android/app/build/reports/lint-results-debug.html`).
- **Dispositivo físico (`SM-S938B`, `arm64-v8a`, Android 17):**
  - Onboarding completo de 5 pasos verificado en instalación limpia (`pm clear` + `installDebug`), incluyendo corrección de `navigationBarsPadding()` en `OnboardingBottomBar`.
  - Extracción y verificación `SHA256SUMS`: `Modelo listo (se repararon 1 archivos dañados).` en onboarding y `Integridad correcta (13 archivos comprobados).` en Ajustes.
  - Persistencia de `onboardingCompleted` verificada tras `am force-stop` y reapertura desde **Ajustes → Repetir asistente de configuración**.
  - Liberación de memoria confirmada por `adb shell am send-trim-memory com.quantizity.stoodKeyboard RUNNING_LOW`:
    - `I NeuTtsEngine: Motor NeuTTS liberado (onTrimMemory(level=10))`
    - `I StoodTtsJni: Motor NeuTTS liberado.`
  - Prueba manual del usuario (cambios rápidos, cancelaciones y recuperación ante errores) superada correctamente.
