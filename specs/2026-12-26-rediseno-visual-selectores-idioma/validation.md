# Validación — Fase 11: Rediseño visual de la app y selectores de idioma

## Criterios de finalización
- Se han presentado 3 propuestas visuales interactivas (claro/oscuro) y se ha implementado fielmente la propuesta seleccionada por el usuario.
- No queda ninguna lista horizontal con scroll de chips (`LazyRow` / `horizontalScroll` de `FilterChip`) para seleccionar idiomas en las pantallas ni en los modales de la app (`HomeScreen`, `VoiceRecorderSheet`, `VoiceImportDialog`, `VoiceQuickTestSection`, `QuickTranslationCard`).
- Todos los selectores de idioma usan el nuevo componente compacto + `ModalBottomSheet` mostrando nombre localizado, código ISO y estado de descarga, con botón rápido de intercambio `Origen ↔ Destino` operativo en `Inicio` (y en traducción rápida).
- Las 5 pantallas principales (`Inicio`, `Perfiles`, `Idiomas`, `Ajustes`, `Onboarding`) y sus hojas/diálogos comparten un sistema visual coherente, moderno y cuidado en **modo claro** y **modo oscuro**.
- El teclado IME mantiene intacta su funcionalidad y conserva buena legibilidad/contraste heredando la paleta Material 3 renovada en modo claro y oscuro.
- Todas las cadenas nuevas están localizadas en los **8 idiomas** (`en`, `es`, `fr`, `pt-rPT`, `de`, `zh-rCN`, `ko`, `ja`) sin textos hardcodeados ni recortes visuales en idiomas largos o CJK.
- Toda la lógica de negocio y la suite de tests unitarios siguen pasando sin regresiones, y el build compila y supera `lintDebug` sin errores críticos.

## Validaciones automatizadas requeridas
Ejecutar desde `android/` con `ANDROID_HOME` y JDK 21 activos:

1. **Tests unitarios (JUnit 5 + MockK + paridad i18n):**
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` con 0 fallos y 0 errores, incluyendo `LocalizationResourcesTest` (paridad exacta de claves y placeholders en los 8 `strings.xml`) y cualquier test añadido para helpers de UI/ViewModel (p. ej. swap de idiomas).

2. **Compilación de APK debug (`arm64-v8a`):**
   ```bash
   cd android && ./gradlew assembleDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` generando `android/app/build/outputs/apk/debug/app-debug.apk`.

3. **Verificación de lint:**
   ```bash
   cd android && ./gradlew lintDebug
   ```
   - Resultado esperado: `BUILD SUCCESSFUL` sin errores críticos (`Error`), sin incidencias de `MissingTranslation`, `ExtraTranslation`, `StringFormatInvalid` ni problemas bloqueantes en `android/app/build/reports/lint-results-debug.html`.

4. **Comprobación estática de eliminación de listas horizontales de idiomas:**
   - Verificar mediante búsqueda en `android/app/src/main/java/com/quantizity/stoodKeyboard/ui/` que no persisten filas horizontales de `FilterChip` para selección de idiomas.

## Validaciones manuales requeridas (dispositivo físico `arm64-v8a`)

1. **Instalación y recorrido visual en modo claro y modo oscuro:**
   ```bash
   cd android && ./gradlew installDebug
   ```
   - Alternar en **Ajustes** entre tema **Claro**, **Oscuro** y **Sistema**.
   - Revisar las 5 pantallas (`Inicio`, `Perfiles`, `Idiomas`, `Ajustes`, `Onboarding` desde "Repetir onboarding") comprobando jerarquía visual, contraste, alineación, espaciado y ausencia de solapamientos.

2. **Selectores de idioma (`ModalBottomSheet`) y botón `Origen ↔ Destino`:**
   - En **Inicio**: abrir el selector de idioma origen y el de destino; verificar que el `ModalBottomSheet` muestra todos los idiomas con nombre, código ISO y estado de descarga sin scroll horizontal incómodo.
   - Probar el botón de intercambio `Origen ↔ Destino` con origen explícito (intercambia correctamente) y con origen en `Auto` (comportamiento seguro/deshabilitado).
   - Abrir **Grabar perfil** (`VoiceRecorderSheet`), **Importar audio** (`VoiceImportDialog`), **Prueba rápida** (`VoiceQuickTestSection`) y **Traducción rápida** (`LanguagesScreen`): comprobar que todos usan el nuevo selector de idioma de forma fluida y coherente.

3. **Ajuste visual en varios idiomas (i18n):**
   - Cambiar el idioma de la app (desde ajustes de Android 13+ o idioma del sistema) al menos a **español**, **inglés**, un idioma de textos largos (**alemán** o **francés**) y un idioma CJK (**japonés** o **chino simplificado**).
   - Comprobar que la barra de navegación inferior, la barra `Origen ↔ Destino`, los botones principales y el `ModalBottomSheet` no sufren truncados feos ni desbordamientos.

4. **Flujo funcional completo offline y verificación de contraste del teclado IME:**
   - Activar **modo avión**, escribir una frase en **Inicio**, seleccionar idiomas con el nuevo selector, elegir perfil de voz, sintetizar y preescuchar/compartir el audio generado.
   - Abrir **Stood Keyboard** en una app de mensajería (WhatsApp, Telegram o Notas) tanto en tema claro como en tema oscuro y verificar que el teclado mantiene su funcionamiento normal y un contraste correcto con la paleta renovada.

## Checklist de preparación para merge
- [ ] Rama `feature/rediseno-visual-selectores-idioma` limpia de archivos temporales no deseados (`git status`).
- [ ] Propuesta visual aprobada por el usuario e implementada fielmente en toda la app.
- [ ] `cd android && ./gradlew testDebugUnitTest` finaliza con éxito (0 fallos, `LocalizationResourcesTest` en verde).
- [ ] `cd android && ./gradlew assembleDebug` finaliza con éxito.
- [ ] `cd android && ./gradlew lintDebug` finaliza sin errores críticos ni incidencias de traducción.
- [ ] Validación manual en dispositivo físico `arm64-v8a` superada (claro/oscuro, selectores `ModalBottomSheet` + swap, varios de los 8 idiomas, flujo offline y contraste del teclado IME).
- [ ] Cumplimiento verificado de `specs/constitution.md` y `specs/tech-stack.md` (100 % local, sin nuevas dependencias externas).
- [ ] `android/README.md` revisado/actualizado si procede.

## Evidencia de implementación
- **Propuesta aprobada:** Propuesta A — Teal Estratificado (`design-proposals.html`).
- **Validaciones automatizadas:** `testDebugUnitTest`, `assembleDebug` y `lintDebug` en verde (`BUILD SUCCESSFUL`), 0 apariciones de `LazyRow` / `FilterChip` / `DropdownMenu` en `ui/`, y 0 incidencias de `MissingTranslation`, `ExtraTranslation` o `StringFormatInvalid`.
- **Verificación en dispositivo real (`SM-S938B`, `arm64-v8a`):**
  - APK instalado con `./gradlew installDebug` (`BUILD SUCCESSFUL`).
  - Capturas revisadas de `Inicio`, `ModalBottomSheet` de selección de idioma, `Perfiles`, `Idiomas` y `Ajustes` tanto en **modo oscuro** como en **modo claro** (ajustando la elevación de `StoodCard` en oscuro, quitando el borde doble en `QuickTranslationCard`, limpiando el `drawStopIndicator` de la barra de progreso en `Idiomas` y centrando los botones de `KeyboardStatusCard` en `Ajustes`).
  - El ajuste de tema del dispositivo se restauró a **Sistema** tras la comprobación en modo claro.
