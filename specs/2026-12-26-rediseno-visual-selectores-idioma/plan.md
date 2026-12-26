# Plan de Implementación — Fase 11: Rediseño visual de la app y selectores de idioma

## Resumen técnico
Realizar primero una fase de exploración visual presentando 3 propuestas distintas (maquetas HTML interactivas con vista claro/oscuro) para que el usuario elija la dirección definitiva. Con el diseño aprobado, renovar el sistema de tema Material 3 (`ui/theme/`), construir los nuevos componentes reutilizables de selector de idiomas con `ModalBottomSheet` y botón `Origen ↔ Destino` (`ui/components/`), rediseñar de forma coherente las 5 pantallas de la app y sus hojas/diálogos preservando intacta toda la lógica de negocio y ViewModels, sincronizar cualquier cadena nueva en los 8 idiomas, verificar que el teclado IME mantiene buen contraste con la paleta renovada y validar todo con Gradle y dispositivo físico.

---

## Tareas ordenadas

### 1. Exploración y aprobación de 3 propuestas visuales (maquetas HTML interactivas)
- Auditar el estado actual de las 5 pantallas (`HomeScreen`, `VoiceProfilesScreen`, `LanguagesScreen`, `SettingsScreen`, `OnboardingScreen`) y sus modales para identificar los puntos de fricción visual y los controles reales que debe alojar cada pantalla.
- Preparar **3 propuestas visuales diferenciadas** en formato de maquetas HTML interactivas (conmutador claro/oscuro, vista de `Inicio`, vista del `ModalBottomSheet` de idiomas con nombre + código ISO + estado de descarga, y muestra de tarjetas/perfiles/navegación):
  - Propuesta A (p. ej. evolución moderna y limpia de la identidad *teal* con superficies en capas y micro-contraste).
  - Propuesta B (p. ej. estética *audio/studio* de alto contraste con acento cálido/coral o ámbar sobre neutros grafito/marfil).
  - Propuesta C (p. ej. enfoque minimalista editorial / tonal tipo Material You expresivo con jerarquía tipográfica marcada y tarjetas suaves).
- Presentar las 3 propuestas al usuario y esperar su selección (y posibles ajustes de paleta o disposición) antes de iniciar cambios en el código Kotlin.

### 2. Renovar el sistema de diseño Material 3 (`ui/theme/`) y la navegación (`StoodApp.kt`)
- Actualizar `Color.kt`, `Theme.kt`, `Type.kt` (y añadir `Shape.kt` / tokens de diseño si corresponde a la propuesta elegida) implementando la paleta aprobada en modo claro y modo oscuro (`LightColorScheme` / `DarkColorScheme`) incluyendo roles de superficie (`surfaceContainer*`, `outline`, `outlineVariant`, etc.) para lograr jerarquía visual real sin depender de sombras pesadas.
- Actualizar `StoodApp.kt` (barra de navegación inferior, cabecera superior si aplica y transiciones/espaciado de `Scaffold`) alineándola con la estética elegida y asegurando que las etiquetas de las 4 pestañas quepan sin recortes en los 8 idiomas.
- Verificar que la herencia de `StoodTheme` en el teclado IME (`ime/ui/`) conserva legibilidad y contraste óptimos en modo claro y oscuro.

### 3. Crear el componente reutilizable de selector de idiomas (`ModalBottomSheet`) y controles compartidos
- Crear el paquete `android/app/src/main/java/com/quantizity/stoodKeyboard/ui/components/` con componentes reutilizables alineados con el diseño elegido:
  - `LanguagePickerSheet.kt`: `ModalBottomSheet` limpio (lista o cuadrícula según la propuesta aprobada) que muestra cada idioma con su nombre localizado, código ISO (`ES`, `EN`, `FR`, etc.), opción `Auto` cuando aplique, indicador visual de estado de descarga (`Descargado` / `No descargado` / `Descargando`) y estado seleccionado claramente destacado.
  - `LanguageSelectorButton.kt` y `LanguagePairBar.kt`: control compacto de selección de idioma individual y barra `Origen ↔ Destino` con botón de intercambio rápido (swap) deshabilitado o adaptado limpiamente cuando el origen es `Auto`.
  - Componentes auxiliares compartidos (cabeceras de sección, tarjetas estilizadas, badges de estado, selector compacto de perfil de voz) para mantener uniformidad entre pantallas.

### 4. Rediseñar `HomeScreen` y `AudioPreviewCard`
- Reestructurar `HomeScreen.kt` con la nueva jerarquía visual:
  - Sustituir las `LazyRow` de `FilterChip` de idioma origen y destino por `LanguagePairBar` (`Origen ↔ Destino` + `LanguagePickerSheet`), conectando el botón de intercambio (swap) con las acciones del `HomeViewModel` (añadiendo un método auxiliar de swap en `HomeViewModel` si no existe, cubierto con test unitario).
  - Sustituir la `LazyRow` de perfiles de voz por un selector compacto y claro acorde al diseño elegido (p. ej. pill/tarjeta seleccionable con acceso a `ModalBottomSheet` o selector limpio que muestre el perfil activo).
  - Renovar el área de entrada de texto, el botón principal de traducción/síntesis, los estados de progreso/error y `AudioPreviewCard.kt` (reproducción y compartición).

### 5. Rediseñar `VoiceProfilesScreen` y sus hojas/diálogos
- Renovar `VoiceProfilesScreen.kt` con tarjetas limpias para cada perfil (estado activo destacado, acciones claras de seleccionar por defecto, renombrar y eliminar, estado vacío cuidado).
- Actualizar `VoiceQuickTestSection.kt`, `VoiceRecorderSheet.kt` y `VoiceImportDialog.kt`:
  - Eliminar todas las `LazyRow` de `FilterChip` usadas para elegir idioma y sustituirlas por el nuevo `LanguageSelectorButton` + `LanguagePickerSheet`.
  - Pulir la visualización del grabador de voz (indicador de nivel de audio, temporizador, texto guía) y del diálogo de importación.

### 6. Rediseñar `LanguagesScreen`, `QuickTranslationCard`, `SettingsScreen` y `OnboardingScreen`
- **`LanguagesScreen.kt` y `QuickTranslationCard.kt`:**
  - Renovar el resumen de almacenamiento/paquetes descargados y las filas de idiomas (estado, tamaño, progreso, descargar/eliminar).
  - Sustituir el `DropdownMenu` de `QuickTranslationCard.kt` por `LanguagePairBar` + `LanguagePickerSheet` para lograr consistencia total en toda la app.
- **`SettingsScreen.kt`:**
  - Reorganizar las tarjetas de configuración (tema claro/oscuro/sistema, teclado Stood y *swipe typing*, almacenamiento/modelo, repetir onboarding) con jerarquía tipográfica y espaciado cuidados.
- **`OnboardingScreen.kt`:**
  - Aplicar la nueva estética a los pasos guiados (indicador de paso, tarjetas de verificación de permisos, activación de teclado, verificación del modelo `neutts-mini-1` y primer perfil de voz).

### 7. Internacionalización, tests unitarios y documentación
- Sincronizar cualquier nueva cadena UI o `contentDescription` introducida por el rediseño (p. ej. intercambio de idiomas, título de hoja de selección de idioma, estados visuales) en los **8 archivos `strings.xml`** (`values`, `values-es`, `values-fr`, `values-pt-rPT`, `values-de`, `values-zh-rCN`, `values-ko`, `values-ja`).
- Comprobar que no queda ningún `LazyRow` con chips de idiomas ni ningún texto visible hardcodeado en las pantallas de la app.
- Añadir o actualizar tests unitarios JVM si se incorpora alguna acción nueva en ViewModels (p. ej. intercambio `Origen ↔ Destino` en `HomeViewModelTest`) y asegurar que `LocalizationResourcesTest` y toda la suite previa siguen en verde.
- Actualizar `android/README.md` si es necesario reflejar el nuevo sistema visual y el selector de idiomas.

### 8. Validación automatizada y QA en dispositivo físico (`arm64-v8a`)
- Ejecutar `cd android && ./gradlew testDebugUnitTest assembleDebug lintDebug`.
- Instalar en dispositivo físico `arm64-v8a` (`./gradlew installDebug`) y completar la verificación manual de `validation.md` en modo claro y oscuro, en varios idiomas (incluyendo textos largos y CJK) y con flujo completo offline.
