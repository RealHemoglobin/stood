# Roadmap de Desarrollo — Stood

> 🌐 **Idioma:** Español | [English](roadmap.en.md)

El desarrollo se divide en **dos productos secuenciales**, organizados en fases pequeñas, completas, medibles y revisables. No se iniciará el Producto 2 hasta que el Producto 1 esté terminado, probado y listo para instalar en un teléfono Android real.

---

## Bloque A — Producto 1: Stood Keyboard (Android)

### ✅ Fase 1: Esqueleto Android y arquitectura base *(Completada)*
**Objetivo:** Crear la estructura limpia del proyecto Android lista para desarrollo modular y pruebas en `arm64-v8a`.
- **Entregables:**
  - [x] Proyecto Android (Kotlin + Jetpack Compose Material 3 + Gradle Kotlin DSL, `minSdk 26`, `targetSdk 35`, ABI `arm64-v8a`).
  - [x] Estructura de paquetes (UI, dominio, audio, persistencia con DataStore) y `.gitignore`.
  - [x] Navegación base de la app (pantalla principal, perfiles de voz, idiomas y ajustes).
- **Criterios de verificación:**
  - [x] El proyecto compila sin errores, pasa los tests unitarios base y arranca correctamente en un dispositivo o emulador `arm64-v8a`.

### ✅ Fase 2: Integración nativa de NeuTTS Mini 1 (NDK/JNI) *(Completada)*
**Objetivo:** Compilar e integrar `libneutts.so` y lograr síntesis de voz 100 % offline en CPU.
- **Entregables:**
  - [x] Compilación e integración de `libneutts.so` vía Android NDK/CMake y puente JNI hacia Kotlin.
  - [x] Carga local de los pesos cuantizados de `neutts-mini-1` en memoria.
  - [x] Pantalla mínima de prueba ("Texto → Sintetizar y reproducir") con medición de latencia.
- **Criterios de verificación:**
  - [x] Al pulsar el botón de prueba en modo avión (sin internet), la app genera y reproduce audio audible a partir de texto en CPU y muestra el tiempo de síntesis.

### ✅ Fase 3: Grabación de voz, perfiles y clonación local *(Completada)*
**Objetivo:** Permitir al usuario grabar o importar su propia voz y usarla como referencia local para sintetizar texto.
- **Entregables:**
  - [x] Grabador de audio (`AudioRecord` PCM 16-bit) con indicador de nivel y texto guía de 5–15 s.
  - [x] Importación de un archivo de audio existente como referencia vocal.
  - [x] Gestión de perfiles de voz (crear, renombrar, seleccionar por defecto, eliminar) en almacenamiento privado de la app.
  - [x] Prueba rápida de voz clonada en los idiomas soportados.
- **Criterios de verificación:**
  - [x] El usuario graba su voz en menos de 1 minuto, la guarda como perfil y escucha frases sintetizadas en español e inglés con su timbre vocal.

### ✅ Fase 4: Traducción local on-device (ML Kit) *(Completada)*
**Objetivo:** Traducir texto entre los 9 idiomas soportados por `neutts-mini-1` de forma 100 % offline.
- **Entregables:**
  - [x] Integración de Google ML Kit On-Device Translation.
  - [x] Pantalla de gestión de idiomas: ver estado, descargar y eliminar paquetes de idiomas con indicador de progreso y espacio ocupado.
  - [x] Servicio de traducción local con detección/selección de idioma origen y destino.
- **Criterios de verificación:**
  - [x] Con los paquetes descargados y el dispositivo en modo avión, traducir frases entre español, inglés y un tercer idioma devuelve traducciones correctas en menos de 1 segundo.

### ✅ Fase 5: Pipeline completo en app y compartición de audio *(Completada)*
**Objetivo:** Encadenar `Texto → Traducción → Voz clonada → Archivo ligero compartible` desde la app principal.
- **Entregables:**
  - [x] Integración del flujo completo (texto en idioma A → traducción a idioma B → síntesis con el perfil de voz activo).
  - [x] Codificación del audio resultante a formato ligero compatible con mensajería (`.m4a` AAC o `.ogg` Opus mediante `MediaCodec`/`MediaMuxer`).
  - [x] Reproductor de vista previa y compartición mediante `FileProvider` + `Intent.ACTION_SEND`.
- **Criterios de verificación:**
  - [x] Escribir en español en la app, generar el audio traducido con la voz clonada y enviarlo correctamente a WhatsApp y Telegram como audio reproducible.

### ✅ Fase 6: Teclado Android base (`InputMethodService`) *(Completada)*
**Objetivo:** Implementar el teclado instalable de Android operativo para escritura normal en cualquier app.
- **Entregables:**
  - [x] Servicio `InputMethodService` registrado en el sistema Android.
  - [x] Teclado QWERTY ligero (letras, mayúsculas, números/símbolos básicos, borrado, espacio, enter y botón de cambio rápido al teclado anterior).
  - [x] Modo de composición de texto listo para conectarse a la barra de acciones de voz.
- **Criterios de verificación:**
  - [x] Activar Stood Keyboard en los ajustes de Android, escribir mensajes en WhatsApp y Telegram sin lags ni cierres y volver al teclado habitual en un toque.

### ✅ Fase 7: Voz traducida y envío directo desde el teclado *(Completada)*
**Objetivo:** Integrar traducción, síntesis clonada y envío de audio directamente en la barra superior del teclado.
- **Entregables:**
  - [x] Barra superior en el teclado con selector rápido de idioma origen → destino, perfil de voz activo y botón "Traducir y generar audio".
  - [x] Ejecución asíncrona del pipeline con indicador visual de progreso y botón de cancelar/preescuchar.
  - [x] Envío del audio: intento mediante `InputConnection.commitContent` en apps compatibles y fallback directo vía `Intent.ACTION_SEND` hacia la app activa.
- **Criterios de verificación:**
  - [x] Desde una conversación en WhatsApp y Telegram, escribir una frase en español en Stood Keyboard, pulsar el botón de voz traducida y enviar el audio con la voz clonada sin fricción. *(En WhatsApp Android, `ACTION_SEND` abre su selector de chats `ExternalShareAlias` porque no declara soporte de audio en `commitContent`.)*

### ✅ Fase 8: Onboarding, gestión del modelo y estabilidad *(Completada)*
**Objetivo:** Garantizar una primera experiencia clara y un comportamiento robusto en uso diario.
- **Entregables:**
  - [x] Flujo de onboarding guiado: permisos de micrófono, activación del teclado en ajustes, verificación/extracción inicial de `neutts-mini-1` (`SHA256SUMS` + espacio libre) y creación del primer perfil de voz.
  - [x] Gestión de memoria del motor nativo (liberación en segundo plano tras 2 min o `onTrimMemory`/`onLowMemory`, prevención de OOM y cancelación limpia de síntesis en curso).
  - [x] Mensajes de error claros y recuperación ante falta de espacio o idioma no descargado.
- **Criterios de verificación:**
  - [x] Un usuario nuevo puede completar la configuración inicial paso a paso sin consultar documentación externa, y la app resiste cambios rápidos de app/teclado sin crashes.

### ✅ Fase 9: Internacionalización (i18n) y localización de la interfaz *(Completada)*
**Objetivo:** Traducir toda la interfaz de Stood Keyboard (app, onboarding y teclado) a los 8 idiomas objetivo, usando **inglés** como idioma por defecto si el del dispositivo no está disponible.
- **Entregables:**
  - [x] Recurso base en inglés (`res/values/strings.xml`) como *fallback* por defecto para cualquier idioma no soportado.
  - [x] Recursos localizados (`strings.xml`) para: español (`es`), francés (`fr`), portugués de Portugal (`pt-rPT`), alemán (`de`), chino mandarín (`zh-rCN`), coreano (`ko`) y japonés (`ja`).
  - [x] Configuración de idiomas por app (`res/xml/locales_config.xml`) compatible con el selector de idioma de Android 13+ y comprobación de que ningún texto visible queda *hardcodeado* en código.
  - [x] Revisión de ajuste visual en textos largos (alemán, francés, portugués) y escrituras CJK (`zh-rCN`, `ko`, `ja`), incluyendo la barra de navegación inferior y el teclado.
- **Criterios de verificación:**
  - [x] Al cambiar el idioma del dispositivo a cualquiera de los 8 idiomas soportados, toda la app y el teclado se muestran correctamente en ese idioma; con un idioma no soportado (p. ej. italiano), la app recurre automáticamente al inglés.

### ✅ Fase 10: Escritura por deslizamiento (*swipe typing*) y sugerencias locales *(Completada)*
**Objetivo:** Permitir escribir deslizando el dedo entre letras con reconocimiento 100 % local y barra de sugerencias de palabras en los idiomas principales.
- **Entregables:**
  - [x] Diccionario compacto local (lista de palabras ordenadas por frecuencia en almacenamiento/assets, empezando por español e inglés y extensible al resto de idiomas soportados) sin red ni APIs externas.
  - [x] Captura de trazo táctil (`pointerInput`) sobre la rejilla QWERTY con estela visual ligera (*gesture trail*) que no interfiera con el toque normal ni con la pulsación larga de acentos.
  - [x] Motor geométrico ligero de *gesture typing* (comparación del trazo normalizado frente a las rutas ideales de palabras en el diccionario) con candidatos ordenados por puntuación y frecuencia.
  - [x] Tira de sugerencias rápidas en la barra superior para insertar o cambiar el candidato seleccionado en un toque.
- **Criterios de verificación:**
  - [x] Deslizar el dedo sobre el teclado para formar palabras frecuentes en español e inglés propone e inserta la palabra correcta en menos de 100 ms, en modo avión y sin degradar la latencia del toque normal. *(Verificado en JVM: `avg=3,38 ms`, `max=6,90 ms` sobre 20 000 palabras, y en dispositivo real `SM_S938B`.)*

### ✅ Fase 11: Rediseño visual de la app y selectores de idioma *(Completada)*
**Objetivo:** Renovar por completo el diseño visual de la app (ahora demasiado simple) para darle un aspecto moderno, cuidado e intuitivo, sustituyendo las listas horizontales con scroll de idiomas por selectores cómodos, manteniendo intacta toda la funcionalidad existente.
- **Entregables:**
  - [x] Exploración y presentación de varias propuestas de diseño (p. ej. 2–3 direcciones visuales / maquetas interactivas) para que el usuario elija su favorita antes de implementar. *(Aprobada Propuesta A — Teal Estratificado.)*
  - [x] Sustitución de las filas de chips de idiomas con scroll horizontal por un selector más claro e intuitivo (p. ej. dropdown/bottom sheet/cuadrícula con nombre, código y estado de descarga). *(`LanguagePairBar` + `LanguagePickerSheet` `ModalBottomSheet`.)*
  - [x] Rediseño del sistema visual (tipografía, paleta, espaciado, jerarquía, tarjetas y estados) en las pantallas principales (`Inicio`, `Perfiles`, `Idiomas`, `Ajustes` y `Onboarding`) manteniendo el soporte claro/oscuro y los 8 idiomas.
  - [x] Preservación total del comportamiento, la lógica de negocio y todos los tests unitarios existentes.
- **Criterios de verificación:**
  - [x] El diseño elegido está implementado en toda la app sin listas horizontales de idiomas con scroll incómodo, con estética cuidada en modo claro y oscuro, textos bien ajustados en los 8 idiomas y toda la funcionalidad operativa y verificada en dispositivo físico. *(Verificado en dispositivo real `SM_S938B` en modo claro y oscuro, `testDebugUnitTest`, `assembleDebug` y `lintDebug` en verde.)*

### ✅ Fase 12: Pulido visual, QA y build Release firmado *(Completada)*
**Objetivo:** Dejar Stood Keyboard terminado, probado y firmado para instalación en teléfonos reales o publicación en Google Play.
- **Entregables:**
  - [x] Icono final de la app, pulido de tema Material 3 (modo claro/oscuro) y revisión de accesibilidad.
  - [x] Suite de tests unitarios e instrumentados cubriendo traducción, perfiles, localización y pipeline de audio.
  - [x] Configuración de firma Release (APK y AAB) con el keystore existente del desarrollador y checklist de QA en dispositivo físico.
- **Criterios de verificación:**
  - [x] Build Release `1.0.0` (R8/ProGuard) validado y **AAB firmado** generado en Android Studio (`android/app/release/app-release.aab`, `mapping.txt`, `native-debug-symbols.zip`) listo para Google Play. *(Actualizado a Gradle 9.1.0 + AGP 9.0.1 + Kotlin 2.3.0 con soporte JDK 25; `testDebugUnitTest`, `lintRelease`, `assembleRelease`, `bundleRelease` y `connectedDebugAndroidTest` 7/7 en `SM-S938B - 17` en verde.)*

---

## Bloque B — Producto 2: Stood Dub (Extensión Chromium + Servidor Local PC)

### ✅ Fase 13: Pipeline local de doblaje en CPU (CLI/Offline) *(Completada)*
**Objetivo:** Validar la calidad y latencia del pipeline completo de doblaje en CPU antes de construir el servidor en red.
- **Entregables:**
  - [x] Proyecto Python gestionado con `uv` (`server/`, Python 3.12, sin PyTorch ni CUDA).
  - [x] Pipeline modular en CPU: `PyAV` → Silero VAD ONNX (`silero_vad_v6.onnx`) → extracción automática de muestra de voz del locutor (5–10 s) → `faster-whisper` (`int8`) → traducción local (`CTranslate2` + `ct2fast-opus-mt-*` + `sentencepiece`) → `neutts-mini-1` (TTS clonado).
  - [x] Script CLI (`stood-dub`) que procesa archivos de audio/vídeo y reporta tiempos por etapa (consola y `--report-json`).
- **Criterios de verificación:**
  - [x] Al procesar un clip en inglés (`jo.wav`, 13,06 s) en CPU estándar en modo 100 % offline (`HF_HUB_OFFLINE=1`), genera audio doblado en español manteniendo el timbre del locutor original y con latencia total por segmento medida de **2,301 s de media** (`seg 0 = 1,118 s`, `seg 1 = 3,484 s`). *(21/21 tests `pytest` en verde; pruebas manuales validadas por el usuario.)*

### ✅ Fase 14: Servidor local FastAPI + WebSocket en streaming *(Completada)*
**Objetivo:** Exponer el pipeline local como un servicio de baja latencia listo para recibir audio en vivo desde el navegador.
- **Entregables:**
  - [x] Servidor FastAPI + Uvicorn escuchando en `127.0.0.1` con endpoints REST (estado, modelos disponibles, configuración) y WebSocket bidireccional de audio.
  - [x] Procesamiento en streaming por chunks con cola asíncrona, control de sesiones múltiples/cancelación y limpieza de memoria al desconectar.
  - [x] Cliente de prueba automatizado que simula un stream de audio continuo y mide latencia y estabilidad.
- **Criterios de verificación:**
  - [x] El servidor mantiene una sesión de streaming continuo durante al menos 10 minutos sin fugas de memoria ni cortes en la cola de audio. *(Soak de 600,53 s completado: 88 segmentos, latencia media `0,517 s`, `p95 = 0,600 s`, `0` errores, `0` descartes de cola, RSS `627,8 → 633,0 MiB` (`+5,3 MiB`); `36/36` tests `pytest` en verde.)*

### ✅ Fase 15: Extensión Chromium MVP (captura y sustitución de audio) *(Completada)*
**Objetivo:** Conectar navegadores Chromium (Chrome, Brave, Edge) con el servidor local para doblar cualquier pestaña con vídeo.
- **Entregables:**
  - [x] Extensión Manifest V3 (TypeScript + Vite).
  - [x] Captura de audio de la pestaña activa (`chrome.tabCapture` + Offscreen Document + Web Audio API), silenciado del audio original (con opción de volumen de fondo / ducking) y reproducción continua del audio doblado recibido por WebSocket.
  - [x] Popup de control: estado de conexión con el servidor local, selector de idioma origen (auto/manual) y destino, volumen original y botón Activar/Desactivar.
- **Criterios de verificación:**
  - [x] Abrir un vídeo en YouTube/Twitch en Chrome/Brave/Edge, activar la extensión y escuchar el doblaje continuo con la voz clonada del locutor. *(19/19 tests Vitest en verde, 36/36 tests `pytest` en verde, 9 idiomas verificados en Hugging Face con pivote vía `en` y validación manual completada por el usuario.)*

### ✅ Fase 16: Sincronización de vídeo mediante buffer de retardo y modo directos *(Completada)*
**Objetivo:** Reducir el desfase visual-sonoro mediante buffer de vídeo cuando el reproductor lo permita, manteniendo fallback fiable para directos.
- **Entregables:**
  - [x] Content Script que detecta elementos `<video>` e implementa buffer/retardo controlado de reproducción para alinear imagen y audio doblado en vídeos VOD compatibles.
  - [x] Detección automática de directos o reproductores incompatibles con cambio transparente a "modo sin buffer" (retardo natural de ~2–4 s).
  - [x] Controles en el popup para alternar modo sincronizado/directo y ajustar manualmente el offset (en ms).
- **Criterios de verificación:**
  - [x] En vídeos VOD compatibles la imagen se sincroniza aceptablemente con la voz doblada; en directos o reproductores no bufferizables el vídeo no se bloquea y el audio sigue fluyendo con el retardo natural. *(39/39 tests Vitest en verde, 36/36 tests `pytest` en verde, build MV3 + `video-sync.content.js` IIFE y validación manual completada por el usuario.)*

### ✅ Fase 17: Instaladores Windows/Linux, servicio ligero y documentación GitHub (Servidor Local) *(Completada)*
**Objetivo:** Facilitar que cualquier usuario en Windows o Linux pueda instalar el servidor local sin abrir terminales manualmente, con bajo consumo de RAM en reposo.
- **Entregables:**
  - [x] Scripts de instalación y arranque en 1 paso para **Windows** (`.bat`/PowerShell) y **Linux** (`bash`), incluyendo comprobación de requisitos (`stood-dub-models`) y descarga automática de modelos.
  - [x] Registro opcional/automático como **servicio de usuario en segundo plano sin ventana de consola** (`systemd --user` en Linux y tarea programada / arranque oculto en Windows).
  - [x] **Carga bajo demanda y liberación en reposo** de los modelos de IA en el servidor (`STOOD_DUB_IDLE_UNLOAD_SECONDS=300`, `POST /models/unload`) para minimizar el consumo de RAM cuando no hay sesiones de doblaje activas.
  - [x] `README.md`, `README.en.md` y `server/README.md` completos en GitHub: requisitos de CPU/RAM, guía paso a paso (Windows y Linux), gestión del servicio, cómo conectar la extensión y solución de problemas frecuentes.
- **Criterios de verificación:**
  - [x] Instalación limpia desde cero en Linux y scripts Windows preparados siguiendo únicamente las instrucciones del `README.md`, con el servidor corriendo en segundo plano sin terminal abierta y con bajo consumo de memoria en reposo. *(47/47 tests `pytest` en verde, `39/39` tests Vitest en verde, `bash -n` OK, `systemd --user` verificado en Linux con `58,79 MiB` RSS en reposo y `POST /models/unload` `200`/`409`. Iconos y cabecera de `extension/` unificados con el icono de la app Android de Stood. Prueba manual en Windows pendiente para otro momento.)*

### ✅ Fase 18: Arranque y parada del servidor desde la extensión (Native Messaging Host) *(Completada)*
**Objetivo:** Permitir al usuario iniciar y detener `stood-dub-server` directamente desde el popup de la extensión sin recurrir al terminal ni a comandos del sistema.
- **Entregables:**
  - [x] Pequeño **Native Messaging Host** en Python (registrado automáticamente por los instaladores de Windows y Linux para Chrome, Brave y Edge) capaz de consultar estado, arrancar y detener el servidor/servicio local.
  - [x] Permiso mínimo `"nativeMessaging"` en `manifest.json` y comunicación tipada en la extensión.
  - [x] Botones de **Iniciar servidor** / **Detener servidor** en el popup (con opción de arranque automático al pulsar *Activar doblaje* si el servidor está parado).
- **Criterios de verificación:**
  - [x] Con el servidor detenido, el usuario abre el popup, pulsa iniciar (o activa el doblaje) y el servidor arranca automáticamente; al pulsar detener, el proceso termina y libera memoria por completo. *(62/62 tests `pytest` en verde, 46/46 tests Vitest en verde, `bash -n` OK, `npm run build` OK y validado manualmente en navegador Chromium en Linux. Prueba manual en Windows pendiente para más adelante.)*

### ✅ Fase 19: Empaquetado, distribución en 1 clic (GitHub Releases) y validación para Chrome Web Store *(Completada)*
**Objetivo:** Dejar la extensión lista para publicarse en el catálogo oficial de extensiones de navegadores Chromium y facilitar la descarga/registro del servidor local en 1 clic.
- **Entregables:**
  - [x] Iconos, capturas promocionales, descripción clara y política de privacidad (procesamiento 100 % local).
  - [x] Auditoría de permisos mínimos en `manifest.json` y eliminación de advertencias de Manifest V3.
  - [x] Paquete `.zip` de producción generado por script de build (`npm run package` / `scripts/build-release.sh`).
  - [x] Distribución en GitHub Releases (`.github/workflows/release.yml`, `SHA256SUMS.txt` e instaladores con `DEFAULT_CWS_EXTENSION_ID` / `STOOD_DUB_CWS_EXTENSION_ID` configurable) y enlace directo **"Descargar servidor local"** en el popup de la extensión.
- **Criterios de verificación:**
  - [x] El `.zip` final se genera limpio (`manifest.json` en raíz, sin `.map` ni tests) y supera la suite automatizada. *(65/65 tests `pytest` en verde, 50/50 tests Vitest en verde, `tsc --noEmit` OK, auditoría MV3 OK, `bash -n` OK, `SHA256SUMS.txt` OK, activos PNG verificados y YAML de `release.yml` válido. Pruebas manuales en Chromium/Brave/Edge/Windows y subida a CWS pendientes del usuario.)*

### ✅ Fase 20: Instalador gráfico multiplataforma en Go + Fyne (detección, instalación y actualización) *(Completada)*
**Objetivo:** Crear un instalador ejecutable nativo, ligero y autocontenido en **Go + Fyne** (sin JRE ni dependencia de WebView) que unifique la instalación/actualización del servidor local, el registro de Native Messaging y el guiado de instalación de la extensión en Chrome, Brave, Edge y Chromium.
- **Entregables:**
  - [x] Nuevo módulo `installer/` en Go + Fyne con UI gráfica simplificada en una sola ventana (estética clara/oscura coherente con Stood Dub, sin scroll vertical inicial): estado del servidor, ruta de instalación editable (`Cambiar…`), selector de modelo de transcripción (`Rápido` / `Equilibrado` / `Alta calidad`), barra de progreso y logs ocultos salvo con `--debug`.
  - [x] Detección automática de navegadores instalados (**Chrome, Brave, Edge**, y **Chromium** en Linux) y detección en solo lectura de si la extensión ya está instalada (escaneo de perfiles `Extensions/<CWS_ID>/`).
  - [x] Por cada navegador detectado: botón **Web Store** para abrir directamente la ficha de Chrome Web Store cuando no está instalada, o botón **Registrar** para registrar Native Messaging cuando la extensión ya está instalada y el servidor está listo (sin modo `.zip`/desarrollador ni campo manual de Extension ID en la UI).
  - [x] Detección del servidor local (`No instalado` / `Instalado vX.Y.Z` / `Actualización disponible`) consultando GitHub Releases (`releases/latest`) o `--local-release-dir` y verificación de integridad mediante `SHA256SUMS.txt`.
  - [x] Instalación y actualización en sitio de `stood-dub-server` reutilizando `install.sh` / `install.ps1` (preservando `.venv`, modelos descargados y configuración) y ejecución de `register-native-host` por navegador.
  - [x] Tests unitarios en Go (`go test -v -race`) para configuración, localización ES/EN, detección de navegadores/extensión, comparación de versiones semver, verificación SHA-256, extracción segura y orquestación de comandos.
- **Criterios de verificación:**
  - [x] Si la extensión ya está instalada desde Chrome Web Store, el instalador la detecta y ofrece únicamente instalar/actualizar el servidor y registrar el host nativo con un clic.
  - [x] Si no está instalada, muestra el estado por navegador y permite abrir la ficha en Chrome, Brave o Edge con un clic.
  - [x] Al detectar una versión más nueva en GitHub Releases, actualiza el servidor preservando modelos y preferencias. *(Go `1.24.11`, `go vet ./...` OK, `go test -v -race` 100 % PASS, binario Linux `installer/bin/stood-dub-installer` compilado (`31M`), comprobación `GOOS=windows GOARCH=amd64` OK en paquetes headless y UI simplificada validada visualmente en Linux por el usuario. Prueba manual en Windows prevista en Fase 21.)*

### ✅ Fase 21: Compilación automatizada del instalador (CI/CD), distribución pública y validación E2E *(Completada)*
**Objetivo:** Automatizar la compilación y publicación del instalador Go + Fyne para Windows y Linux en GitHub Releases, cerrar el flujo de distribución pública y validar extremo a extremo los escenarios de instalación y actualización.
- **Entregables:**
  - [x] Actualización de `.github/workflows/release.yml` (y script local de build) para compilar binarios nativos de `installer/` en **Linux (`x86_64`)** y **Windows (`x86_64` `.exe`)**, adjuntándolos a cada GitHub Release junto con `SHA256SUMS.txt`.
  - [x] Definición y documentación de la estrategia de publicación pública (repositorio público o repositorio espejo público solo para Releases + URL pública de política de privacidad).
  - [x] Actualización del popup de la extensión (enlace directo a la descarga del instalador en Releases) y documentación de usuario (`README.md`, `README.en.md`, `installer/README.md`).
- **Criterios de verificación:**
  - [x] El workflow de GitHub Actions genera y adjunta los instaladores ejecutables de Windows y Linux con sumas SHA-256 verificadas.
  - [x] Validación E2E documentada en Linux y checklist para Windows cubriendo: instalación limpia desde cero, flujo CWS primero (extensión ya instalada → solo servidor), actualización desde una versión previa conservando modelos, y detección/apertura de Chrome, Brave y Edge.

---

### Exploración y evolución — Perfiles de Alta Calidad en GPU (Servidor Adaptativo)

> Las siguientes fases extienden **Stood Dub** manteniendo la extensión intacta en su flujo principal y el perfil ligero de CPU como opción base, añadiendo detección de hardware en el servidor para ofrecer modelos *open-source* de mayor calidad en GPU (descargables sin tokens ni permisos especiales), aceptando mayor latencia (10–20 s) compensada mediante sincronización de vídeo.

### ✅ Fase 22: Investigación, benchmark y selección de modelos Open-Source de Alta Calidad (GPU, sin tokens) *(Completada)*
**Objetivo:** Evaluar modelos *open-source* descargables de forma anónima (sin `HF_TOKEN`, sin formularios ni licencias cerradas) para transcripción (STT), traducción por IA y TTS con clonación de voz en GPU, validando su salto de calidad y definiendo los perfiles de hardware antes de integrarlos en el servidor.
- **Entregables:**
  - [x] Matriz comparativa y pruebas de concepto reproducibles (`server/benchmarks/`) evaluando calidad de audio, fidelidad de clonación vocal, naturalidad de traducción, consumo de VRAM/RAM, peso en disco, licencia permisiva (MIT / Apache 2.0) y descarga 100 % anónima para:
    - **STT en GPU:** `mobiuslabsgmbh/faster-whisper-large-v3-turbo` (`int8_float16`) y `Systran/faster-whisper-large-v3` (`int8_float16`).
    - **Traducción por IA local:** `Qwen/Qwen3-4B-GGUF`, `Qwen/Qwen3-8B-GGUF` y `Qwen/Qwen2.5-7B-Instruct-GGUF` (`Q4_K_M`, `llama-cpp-python` CUDA), evaluando contexto de frases previas.
    - **TTS con clonación de voz *zero-shot* en GPU:** `Qwen/Qwen3-TTS-12Hz-0.6B-Base`, `Qwen/Qwen3-TTS-12Hz-1.7B-Base` y `ResembleAI/chatterbox` (Multilingual V3).
  - [x] Definición de perfiles de servidor por capacidad de hardware (`cpu-fast`, `gpu-balanced` `6–8 GB VRAM` y `gpu-quality` `≥ 12 GB VRAM`) y estrategia de aceleración (NVIDIA CUDA validado + análisis Vulkan/ROCm) en `docs/gpu-models-benchmark.md`.
  - [x] Actualización aprobada de `specs/tech-stack.md` y `specs/tech-stack.en.md` con los runtimes y modelos seleccionados (`Qwen3` / `Qwen3-TTS` aprobados tras escucha A/B; `cpu-fast` intacto).
- **Criterios de verificación:**
  - [x] Informe de benchmark con comparativa A/B (perfil CPU actual vs. candidatos GPU), tiempos por etapa dentro del presupuesto objetivo (≤ 10–20 s de latencia total), consumo medido de VRAM y comprobación de descarga limpia sin credenciales ni tokens de Hugging Face. *(8/8 repos `HTTP 200` / `gated=False` sin `HF_TOKEN`; `cd server && uv run pytest -v`: `67 passed in 1.92s`; escucha A/B aprobada por el usuario.)*

### ✅ Fase 23: Detección automática de hardware y arquitectura multi-perfil del servidor (`server/`) *(Completada)*
**Objetivo:** Añadir detección automática de hardware al servidor local y desacoplar los motores de STT, traducción y TTS en backends intercambiables, manteniendo intacto el perfil ligero de CPU antes de incorporar los motores GPU.
- **Entregables:**
  - [x] Módulo de detección de hardware (`CPU`, `RAM`, `GPU` y `VRAM` disponible) capaz de clasificar el equipo y proponer un perfil recomendado (`cpu-fast`, `gpu-balanced`, `gpu-quality`) con sus requisitos y latencia estimada (`server/src/stood_dub/hardware.py` + CLI `stood-dub-hardware --json`).
  - [x] Refactorización modular de `server/` mediante interfaces de motor (`STTBackend`, `TranslatorBackend`, `TTSBackend`) y registro de perfiles (`backends.py`, `profiles.py`), migrando el perfil actual **CPU Ligero** de forma 100 % retrocompatible por defecto.
  - [x] Ampliación retrocompatible de los endpoints REST existentes (`/health`, `/models`, nuevo `GET /capabilities`) para anunciar el hardware detectado, el perfil activo y la latencia esperada sin alterar el protocolo actual con la extensión.
- **Criterios de verificación:**
  - [x] El servidor detecta el hardware correctamente, clasifica el perfil recomendado y ejecuta el perfil **CPU Ligero** a través de la nueva arquitectura modular sin regresiones en la suite `pytest` ni dependencias pesadas adicionales. *(`cd server && uv run pytest -v`: `77 passed in 1.05s`; `stood-dub-hardware --json` detecta RTX 4090 `24564 MiB` → `gpu-quality`; `GET /health`, `/models` y `/capabilities` verificados en vivo; validación real en Windows aplazada al final de todo el desarrollo.)*

### ✅ Fase 24: Backends de Alta Calidad en GPU, gestión de VRAM y descarga anónima (`server/`) *(Completada)*
**Objetivo:** Implementar los motores de STT, traducción contextual por IA y TTS clonado en GPU seleccionados en la Fase 22 sobre la arquitectura multi-perfil, con control estricto de VRAM y descargas sin tokens.
- **Entregables:**
  - [x] Implementación de los backends de **Alta Calidad en GPU** seleccionados en la Fase 22 (STT GPU `gpu_stt.py`, traducción con IA contextual `gpu_translator.py` y TTS clonado *zero-shot* `gpu_tts.py`) integrados en el registro de perfiles (`gpu-balanced` / `gpu-quality`) con gestión de VRAM (`vram.py`), modo *low-VRAM* (`auto`/`on`/`off`) y límite `max_new_tokens` para evitar generaciones desbocadas.
  - [x] Descarga 100 % anónima y verificación de modelos GPU en `stood-dub-models --profile` (`token=False`, sin `HF_TOKEN`), con gestión estricta de memoria GPU y liberación automática de VRAM en reposo (*idle unload* y `POST /models/unload`).
  - [x] Pruebas automatizadas (`test_gpu_backends.py`, `test_vram_and_low_vram.py` y ampliaciones con mocks para CI sin GPU) y validación real en RTX 4090 para `gpu-balanced` y `gpu-quality`.
- **Criterios de verificación:**
  - [x] El servidor arranca y procesa streaming en perfiles **GPU Balanced** y **GPU Quality** con buen rendimiento en RTX 4090, sin afectar al perfil **CPU Ligero**. *(`cd server && uv run pytest -v`: `88 passed`; `stood-dub-models --profile gpu-balanced|gpu-quality --check --json` con `HF_TOKEN` unset OK; E2E real validado por el usuario en RTX 4090 con ambos perfiles.)*

### ✅ Fase 25: Instalación diferenciada por hardware en el instalador gráfico y scripts (`installer/` y `server/scripts/`) *(Completada)*
**Objetivo:** Permitir que el usuario elija durante la instalación del servidor entre la instalación simple/rápida (CPU) o la potente (GPU Alta Calidad) guiado por la detección automática de su equipo, sin modificar la extensión.
- **Entregables:**
  - [x] Integración de la detección de hardware en el instalador gráfico Go + Fyne (`installer/`) y en los scripts `install.sh` / `install.ps1`, mostrando el hardware detectado (CPU, RAM, GPU/VRAM) y sugiriendo automáticamente el perfil óptimo con opción de cambio manual.
  - [x] Instalación condicional de dependencias de Python en `.venv` (extras diferenciados CPU ligero sin PyTorch vs. GPU con runtimes de aceleración) para que los equipos modestos conserven una instalación pequeña y rápida.
  - [x] Indicación clara en el instalador del espacio en disco necesario, descarga sin tokens de los modelos del perfil elegido y soporte de cambio de perfil o actualización en sitio sin romper la configuración existente.
- **Criterios de verificación:**
  - [x] En un equipo sin GPU dedicada, el instalador recomienda e instala el perfil **CPU Ligero** sin descargar runtimes de GPU; en un equipo con GPU compatible, propone el perfil **Alta Calidad GPU**, instala sus dependencias y modelos (STT/traducción GPU anónimos + `NeuTTS Mini 1` en CPU) y deja el servidor listo para conectar con la extensión existente. *(Validado por el usuario en Linux y Windows; `go vet`, `go test -v -race ./...`, `bash -n` y `uv run pytest -v` (`87 passed`) en verde. Incluye toggle de tema claro/oscuro, logs legibles en ambos temas y eliminación de `gpu_tts.py`/`qwen-tts`.)*

### ✅ Fase 26: Sincronización de vídeo VOD de largo retardo (10–20 s) en la extensión (`extension/src/sync/`) *(Completada)*
**Objetivo:** Adaptar de forma transparente la sincronización de vídeo VOD de la extensión para tolerar retardos de 10–20 s cuando el servidor opere en perfil Alta Calidad, manteniendo intacto el comportamiento actual en perfil CPU.
- **Entregables:**
  - [x] Ajuste mínimo y retrocompatible en `extension/src/sync/` (manteniendo la UI y compatibilidad intactas con el servidor CPU) para leer la latencia/perfil anunciados por el servidor y escalar automáticamente `AdaptiveDelayEstimator` y el control de retardo VOD a ventanas de 10–20 s.
  - [x] Gestión segura de *seek*, pausa/reanudación y límites de memoria en la pestaña durante retardos largos en reproductores VOD (YouTube, Vimeo y `<video>` estándar).
  - [x] Tests unitarios en Vitest cubriendo la estimación y sincronización en rangos de 10–20 s y la retrocompatibilidad con 2–4 s.
- **Criterios de verificación:**
  - [x] Con el servidor en perfil **Alta Calidad GPU** (retardo 10–20 s), un vídeo VOD mantiene imagen y voz doblada sincronizadas sin desbordar la memoria de la pestaña; con el servidor en perfil **CPU Ligero**, el comportamiento previo (2–4 s) se mantiene sin cambios. *(Validado por el usuario en YouTube con perfil `gpu-quality`; `npm run typecheck`, `npm run test` (`63 passed`), `npm run build` y `npm run audit:manifest` en verde. Incluye control de volumen de salida `dubVolume` en popup y `offscreen.ts`.)*

### ✅ Fase 27: Estudio de viabilidad y sincronización en directos (Twitch / YouTube Live) *(Completada)*
**Objetivo:** Investigar la viabilidad técnica real de sincronizar vídeo y audio doblado en retransmisiones en directo (especialmente Twitch y YouTube Live) con retardos de 10–20 s e implementar la solución viable o un fallback claro documentado.
- **Entregables:**
  - [x] **Estudio de viabilidad y pruebas de concepto (Twitch, YouTube Live, HLS/LL-HLS):** análisis técnico comparando buffer de vídeo comprimido en navegador (`WebCodecs` / `MediaRecorder` frente al límite actual de `5 s` con `ImageBitmap` sin comprimir de la Fase 16), control de retardo/DVR del reproductor cuando exista y limitaciones de DRM/CORS o directos sin DVR como Twitch, midiendo consumo de RAM y estabilidad.
  - [x] Implementación del mecanismo de sincronización para directos si el estudio confirma una solución estable y acotada en memoria, o definición de fallback claro y documentación de límites por plataforma.
- **Criterios de verificación:**
  - [x] Documento de viabilidad con mediciones de RAM/estabilidad y validación práctica en Twitch y YouTube Live verificando la solución implementada o las restricciones técnicas confirmadas. *(Validado por el usuario en directos; informe en `docs/live-sync-feasibility.md`, `npm run typecheck`, `npm run test` (`71 passed`), `npm run build` y `npm run audit:manifest` (`v1.0.1`) en verde. Incluye subida de versión a `1.0.1` y corrección de purga de blobs compartidos de `huggingface_hub >= 1.x` en `server/scripts/uninstall.{sh,ps1}`.)*

---

### Evolución post-publicación — Stood Keyboard (Android)

### ✅ Fase 28: Mejoras de UX en producción — Nombre del audio compartido y altura fija de sugerencias (Android) *(Completada)*
**Objetivo:** Corregir dos fricciones detectadas en el uso real de Stood Keyboard en producción: mejorar el nombre visible del archivo de audio enviado a apps de mensajería y fijar la altura de la barra de sugerencias del teclado para eliminar saltos visuales al teclear.
- **Entregables:**
  - [x] **Nombre amigable del archivo de audio compartido (`SharedAudioStorage` y flujo de compartición en app/teclado):** sustituir el formato técnico actual (`stood_<idioma>_<timestamp>.m4a`) por un nombre legible generado a partir del inicio del texto (saneado de caracteres especiales, longitud acotada, soporte Unicode/ASCII seguro y *fallback* limpio si no hay texto válido, evitando colisiones en disco sin exponer *timestamps* raros al destinatario; evaluar también si alguna app de mensajería admite metadatos de `DISPLAY_NAME` más limpios).
  - [x] **Barra de sugerencias con altura fija (`KeyboardSuggestionStrip` y contenedor del IME):** reservar de forma constante el espacio vertical de la tira de sugerencias mientras el teclado está visible (con estado vacío limpio cuando no hay candidatos o el campo es sensible) para que la altura del teclado no cambie dinámicamente ni provoque saltos de pantalla en la app donde se escribe.
  - [x] **Tests unitarios y preparación de actualización:** tests cubriendo la generación/saneado de nombres de archivo y la estabilidad de la tira de sugerencias, además de incremento de versión (`versionCode` / `versionName`) listo para publicar la actualización en Google Play.
- **Criterios de verificación:**
  - [x] Al compartir un audio desde la app o el teclado en WhatsApp/Telegram, el archivo muestra un nombre natural basado en el inicio del texto (sin `stood` ni *timestamp* técnico).
  - [x] Al escribir o borrar texto con Stood Keyboard en distintas apps, la zona de recomendaciones mantiene siempre la misma altura y el contenido de la pantalla no salta ni se desplaza.
  - [x] `testDebugUnitTest`, `lintRelease` y validación manual en dispositivo físico pasan sin regresiones. *(Validado por el usuario; incluye ampliación del texto guía de grabación en los 9 idiomas con caja autoajustable, comprobación de red/Wi-Fi, reinicio al habilitar datos móviles y botón de cancelación en descargas de idiomas. `versionCode = 3`, `versionName = "1.0.1"`.)*
