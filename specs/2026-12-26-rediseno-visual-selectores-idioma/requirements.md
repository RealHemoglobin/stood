# Requisitos — Fase 11: Rediseño visual de la app y selectores de idioma

## Contexto
Esta especificación corresponde a la **Fase 11** del **Bloque A — Producto 1: Stood Keyboard (Android)** definida en `specs/roadmap.md`.

Tras completar toda la funcionalidad principal de **Stood Keyboard** —síntesis local con `neutts-mini-1` (Fase 2), perfiles de clonación de voz (Fase 3), traducción offline con ML Kit (Fase 4), pipeline completo y compartición (Fase 5), teclado Android con voz traducida (Fases 6–7), onboarding y gestión de memoria (Fase 8), internacionalización en 8 idiomas (Fase 9) y *swipe typing* local (Fase 10)— la aplicación necesita dar un salto de calidad visual y de usabilidad. Actualmente la interfaz resulta demasiado básica y utiliza filas horizontales de chips con scroll (`LazyRow` + `FilterChip`) para elegir idiomas, lo que obliga a desplazarse lateralmente y dificulta comparar opciones o ver qué paquetes están descargados.

El objetivo de esta fase es explorar y acordar con el usuario una dirección visual moderna, cuidada e intuitiva, sustituir todas las listas horizontales de idiomas por selectores cómodos basados en `ModalBottomSheet`, y aplicar el nuevo sistema de diseño en toda la app sin alterar el comportamiento ni romper los tests existentes.

## Alcance
- **Exploración previa de propuestas de diseño (puerta de decisión antes de codificar):**
  - Diseñar y presentar **3 propuestas visuales distintas** mediante maquetas HTML interactivas (con alternancia entre modo claro y modo oscuro, y vista representativa de `Inicio`, el nuevo selector de idiomas en bottom sheet y el sistema de componentes/tarjetas).
  - Esperar la elección (y posibles ajustes) del usuario antes de implementar el tema y las pantallas en Jetpack Compose.
- **Nuevo sistema visual en Jetpack Compose (`ui/theme/` y componentes compartidos `ui/components/`):**
  - Renovar `Color.kt`, `Theme.kt`, `Type.kt` (y añadir `Shape.kt` o tokens de espaciado/elevación si aplica según la propuesta elegida) con soporte completo para **modo claro y modo oscuro** respetando `ThemeMode` (`SYSTEM`, `LIGHT`, `DARK`).
  - Definir jerarquía tipográfica clara, superficies con contraste equilibrado, tarjetas y estados visuales coherentes (activo, descargado, pendiente, cargando, error, vacío) y barra de navegación inferior (`StoodApp.kt`) alineada con la identidad elegida.
  - Crear componentes reutilizables compartidos en `ui/components/` (p. ej. selector compacto de idioma, `LanguagePickerSheet`, barra `Origen ↔ Destino`, tarjetas de sección, badges de estado) para garantizar consistencia entre todas las pantallas.
- **Sustitución completa de las listas horizontales de idiomas con scroll:**
  - Reemplazar todas las filas horizontales de `FilterChip` usadas para seleccionar idiomas por un **selector compacto** que abre un **`ModalBottomSheet`** limpio (lista o cuadrícula según la propuesta elegida) mostrando para cada idioma: nombre localizado, código ISO (p. ej. `ES`, `EN`, `FR`), opción `Auto` cuando corresponda e indicador claro de estado de descarga offline.
  - En **`HomeScreen.kt`**: sustituir las filas horizontales de idioma origen y destino por una barra/control compacto **`Origen ↔ Destino`** con **botón rápido de intercambio (swap)** que intercambia origen y destino en un toque (cuando el origen no es `Auto`), abriendo el `ModalBottomSheet` al pulsar cada extremo. Renovar también el selector de perfil de voz activo para integrarlo limpiamente en la nueva jerarquía (evitando scroll horizontal incómodo cuando proceda).
  - Sustituir igualmente los selectores de idioma en:
    - `VoiceRecorderSheet.kt` (idioma de referencia de la grabación).
    - `VoiceImportDialog.kt` (idioma de referencia del audio importado).
    - `VoiceQuickTestSection.kt` (idioma de prueba rápida y selección de muestra).
    - `QuickTranslationCard.kt` en `LanguagesScreen.kt` (unificar con el mismo `ModalBottomSheet` y botón de intercambio en lugar de `DropdownMenu` aislado).
- **Rediseño integral de las 5 pantallas de la app y sus hojas/diálogos:**
  - **`HomeScreen.kt` y `AudioPreviewCard.kt`:** foco claro en el flujo principal (`Texto → Traducción → Voz clonada → Escuchar/Compartir`), controles accesibles, feedback visual cuidado durante la síntesis/traducción y tarjeta de preescucha/compartición renovada.
  - **`VoiceProfilesScreen.kt`, `VoiceRecorderSheet.kt`, `VoiceImportDialog.kt` y `VoiceQuickTestSection.kt`:** tarjetas de perfiles más legibles (perfil activo destacado, acciones claras de renombrar/seleccionar/eliminar), grabador con indicador de nivel y guía vocal más pulidos y diálogo de importación coherente.
  - **`LanguagesScreen.kt` y `QuickTranslationCard.kt`:** resumen visual de espacio ocupado y paquetes descargados, lista de idiomas con acciones claras (descargar, progreso, eliminar) y tarjeta de traducción rápida integrada con el nuevo selector.
  - **`SettingsScreen.kt`:** agrupación visual clara por secciones (apariencia, teclado Stood, modelo y almacenamiento, onboarding/ayuda) con controles limpios y consistentes.
  - **`OnboardingScreen.kt`:** pasos guiados más acogedores y claros visualmente, con indicador de progreso, tarjetas de estado de permisos/teclado/modelo y primer perfil de voz.
- **Teclado IME (`ime/ui/`):**
  - Mantener intacta la estructura, layout QWERTY, barra de voz, tira de sugerencias y comportamiento del teclado IME, limitando cualquier impacto a la herencia natural de la paleta Material 3 de `StoodTheme` (verificando que el contraste en modo claro y oscuro siga siendo óptimo).
- **Internacionalización y preservación funcional:**
  - Mantener soporte completo en los **8 idiomas** (`en`, `es`, `fr`, `pt-rPT`, `de`, `zh-rCN`, `ko`, `ja`), añadiendo en los 8 `strings.xml` cualquier nueva etiqueta o `contentDescription` (p. ej. botón de intercambio de idiomas, título del selector de idioma) con paridad exacta verificada por `LocalizationResourcesTest`.
  - Comprobar que los textos largos (`de`, `fr`, `pt-rPT`) y escrituras CJK (`zh-rCN`, `ko`, `ja`) no se recorten ni desborden en el nuevo diseño.
  - Preservar íntegramente toda la lógica de negocio, ViewModels, casos de uso, persistencia DataStore, pipeline offline y tests unitarios existentes.

## Fuera de alcance
- Rediseño estructural del teclado IME (`KeyboardView`, `KeyboardTopBar`, `KeyboardInlinePanels`, `KeyboardSuggestionStrip`).
- Cambios en la lógica de traducción (ML Kit), motor nativo `neutts-mini-1`, clonación de voz, *swipe typing* o arquitectura de datos.
- Diseño del icono final de la app (launcher icon), configuración de firma Release (APK/AAB) y suite de tests instrumentados de release (corresponden a la **Fase 12**).
- Incorporación de nuevas librerías de terceros o dependencias externas no aprobadas en `specs/tech-stack.md`.

## Decisiones
1. **Alcance de pantallas:** Se rediseñan las 5 pantallas principales de la app (`Inicio`, `Perfiles`, `Idiomas`, `Ajustes`, `Onboarding`) junto con sus hojas y diálogos (`AudioPreviewCard`, `VoiceRecorderSheet`, `VoiceImportDialog`, `VoiceQuickTestSection`, `QuickTranslationCard`). El teclado IME queda intacto salvo la herencia de la paleta Material 3 definida en `StoodTheme`.
2. **Selector de idiomas:** Se sustituyen todas las filas horizontales con scroll por un selector compacto (con botón rápido de intercambio `Origen ↔ Destino` en `Inicio` y en traducción rápida) que abre un `ModalBottomSheet` con lista/cuadrícula limpia mostrando nombre localizado, código ISO y estado de descarga.
3. **Exploración visual previa:** Antes de modificar código Kotlin, se generan y presentan **3 propuestas visuales distintas** en formato de maquetas HTML interactivas con vista en modo claro y modo oscuro para que el usuario elija su favorita (o combine matices).
4. **Criterios de validación:** `testDebugUnitTest`, `assembleDebug`, `lintDebug` y comprobación manual en dispositivo físico `arm64-v8a` cubriendo modo claro/oscuro, varios de los 8 idiomas y flujo completo offline.

## Restricciones
- **Privacidad (Local-First):** Toda la UI y sus assets siguen siendo 100 % locales; no se cargan fuentes remotas, iconos externos ni recursos de red en la app Android.
- **Gobernanza del stack (`specs/tech-stack.md`):** Implementación exclusiva con Kotlin y Jetpack Compose Material 3 ya presentes en el proyecto (sin añadir dependencias nuevas sin aprobación previa).
- **Compatibilidad e i18n:** `minSdk 26`, `targetSdk 35`, ABI `arm64-v8a`, y paridad estricta de claves y placeholders en los 8 `strings.xml` (`LocalizationResourcesTest`).
- **Accesibilidad y ergonomía:** Contraste suficiente en modo claro y oscuro, áreas táctiles cómodas (`>= 48.dp`), `contentDescription` localizados en botones de icono (como swap o cerrar) y manejo seguro de `maxLines` / `TextOverflow.Ellipsis` en los 8 idiomas.

## Entregables
- Maquetas interactivas HTML con las **3 propuestas visuales** (modo claro y oscuro) presentadas al usuario y decisión registrada antes de implementar.
- Sistema visual renovado en `android/app/src/main/java/com/quantizity/stoodKeyboard/ui/theme/` (`Color.kt`, `Theme.kt`, `Type.kt` y `Shape.kt`/tokens si aplica).
- Componentes reutilizables en `android/app/src/main/java/com/quantizity/stoodKeyboard/ui/components/` (incluyendo `LanguagePickerSheet.kt`, selector compacto de idioma, barra `Origen ↔ Destino` con intercambio, y tarjetas/elementos comunes).
- Pantallas y modales rediseñados:
  - `ui/navigation/StoodApp.kt`
  - `ui/screens/home/HomeScreen.kt` y `AudioPreviewCard.kt`
  - `ui/screens/profiles/VoiceProfilesScreen.kt`, `VoiceRecorderSheet.kt`, `VoiceImportDialog.kt` y `VoiceQuickTestSection.kt`
  - `ui/screens/languages/LanguagesScreen.kt` y `QuickTranslationCard.kt`
  - `ui/screens/settings/SettingsScreen.kt`
  - `ui/screens/onboarding/OnboardingScreen.kt`
- Nuevas cadenas localizadas (si se introducen) sincronizadas en los **8 archivos `strings.xml`**.
- Verificación de contraste del teclado IME bajo la nueva paleta `StoodTheme` (modo claro y oscuro) sin cambios estructurales en el IME.
- Documentación actualizada (`android/README.md` si cambia la descripción de pantallas/selectores) y validación completa en verde.

## Supuestos abiertos
- La elección concreta de paleta, estilo de tarjetas, densidad y disposición interna del `ModalBottomSheet` (lista detallada vs. cuadrícula compacta) quedará fijada en la Tarea 1 del plan cuando el usuario seleccione su propuesta favorita entre las 3 maquetas interactivas.
