# Validación — Fase 4: Traducción local on-device (ML Kit)

## Criterios de finalización
- Google ML Kit On-Device Translation (`com.google.mlkit:translate`) y Language Identification (`com.google.mlkit:language-id`) están integrados y documentados en `specs/tech-stack.md` (y `specs/tech-stack.en.md`).
- La pantalla **Idiomas** muestra el estado real de los 9 idiomas soportados (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`), permite descargar y eliminar paquetes con indicador visual de progreso, muestra el espacio ocupado (~30 MB por paquete + total en disco) y respeta el ajuste **"Permitir descarga con datos móviles"** (Wi-Fi por defecto, persistido en DataStore).
- El servicio de traducción local soporta tanto selección manual de idioma origen/destino como **detección automática de idioma origen** 100 % offline, validando que los paquetes necesarios estén descargados y devolviendo mensajes claros cuando falte alguno o no se reconozca el idioma.
- Con los paquetes descargados y el dispositivo en **modo avión (sin internet)**, la **Prueba rápida de traducción** en la pestaña **Idiomas** traduce frases correctamente entre **español (`es`)**, **inglés (`en`)** y un **tercer idioma** (p. ej. francés `fr`, alemán `de` o italiano `it`) en **menos de 1 segundo (`< 1000 ms`)**.
- El proyecto compila sin errores, supera todos los tests unitarios (JUnit 5 + MockK) y `lintDebug` sin errores críticos.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL`, resolución correcta de `com.google.mlkit:translate` y `com.google.mlkit:language-id`, y generación de `android/app/build/outputs/apk/debug/app-debug.apk`.

2. **Tests unitarios (JUnit 5 + MockK):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con todos los tests de Fases 1–3 más los nuevos tests de `MlKitLanguageMapper`, `MlKitLanguageModelManager`, `MlKitTranslationService`, `SettingsRepository` (`allowMobileDataForModels`) y `LanguagesViewModel` en verde.

3. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), verificando recursos `strings.xml`, uso de APIs Android y configuración del manifest.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)
1. **Instalación y estado inicial de paquetes:**
   - Instalar el APK en el dispositivo físico:
     ```bash
     cd android && ./gradlew installDebug
     ```
   - Abrir la pestaña **Idiomas** y comprobar que se listan los 9 idiomas soportados con su estado inicial, tamaño estimado y el interruptor **"Permitir descarga con datos móviles"** desactivado por defecto.

2. **Descarga y eliminación de paquetes (con conexión Wi-Fi):**
   - Con Wi-Fi activo, descargar al menos **español (`es`)**, **inglés (`en`)** y un **tercer idioma** (p. ej. **francés (`fr`)** o **alemán (`de`)**).
   - Verificar que durante cada descarga se muestra el indicador de progreso y, al terminar, el estado pasa a **Descargado** y aumenta el contador/espacio ocupado.
   - Probar el borrado de un paquete adicional (p. ej. italiano `it`) tras descargarlo y confirmar que pide confirmación, se elimina correctamente y vuelve a estado **No descargado**.
   - Activar/desactivar el interruptor **"Permitir descarga con datos móviles"**, cerrar y reabrir la app, y confirmar que el ajuste persiste.

3. **Traducción 100 % offline en modo avión (`< 1 segundo`):**
   - Activar **Modo avión** (Wi-Fi y datos móviles desactivados).
   - En la sección **Prueba rápida de traducción** de la pestaña **Idiomas**:
     - Traducir una frase en **español → inglés** (p. ej. `"Hola, llego en diez minutos a la estación"`). Verificar traducción correcta y tiempo `< 1000 ms`.
     - Traducir una frase en **inglés → tercer idioma** (p. ej. `en → fr` o `en → de`). Verificar traducción correcta y tiempo `< 1000 ms`.
     - Traducir una frase en **español → tercer idioma** (p. ej. `es → fr` o `es → de`). Verificar traducción correcta y tiempo `< 1000 ms`.
   - Seleccionar **"Detectar automáticamente"** como idioma origen, escribir una frase en español y otra en inglés, y confirmar que detecta correctamente el idioma origen y traduce en `< 1000 ms` estando en modo avión.

4. **Manejo de errores offline (paquete no descargado):**
   - Manteniendo **Modo avión**, seleccionar como destino un idioma cuyo paquete **no** esté descargado (p. ej. `ja` o `ko`) y pulsar **Traducir**.
   - Comprobar que la app **no** se bloquea ni lanza excepción, y muestra un mensaje claro indicando qué paquete de idioma falta por descargar.

5. **Verificación de estabilidad y ausencia de regresiones:**
   - Comprobar en `adb logcat` que no hay excepciones ni crashes al rotar pantalla, cambiar de pestaña (`Inicio` / `Perfiles` / `Idiomas` / `Ajustes`) o realizar varias traducciones consecutivas.
   - Confirmar que la síntesis de voz en `Inicio` y `Perfiles` sigue funcionando sin cambios en modo avión.

## Checklist de preparación para merge
- [ ] Rama `feature/traduccion-local-mlkit` limpia de binarios pesados (`git status` no incluye `.aar`, `.so`, `.gguf` ni archivos temporales).
- [ ] `specs/tech-stack.md` y `specs/tech-stack.en.md` actualizados con `com.google.mlkit:language-id`.
- [ ] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [ ] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito.
- [ ] `cd android && ./gradlew lintDebug` finaliza sin errores críticos.
- [ ] Prueba real en dispositivo físico `arm64-v8a` superada: descarga/eliminación de paquetes, persistencia de preferencia Wi-Fi/datos y traducción `< 1 s` en **modo avión** entre español, inglés y un tercer idioma (manual y con autodetección).
- [ ] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (inferencia 100 % local, sin envío de texto del usuario a servidores externos).
- [ ] `android/README.md` actualizado con la documentación de traducción local ML Kit.

## Evidencia de implementación
*(Completar durante la implementación de la Fase 4 con los resultados de `assembleDebug`, `testDebugUnitTest`, `lintDebug` y las latencias medidas en dispositivo físico en modo avión.)*
