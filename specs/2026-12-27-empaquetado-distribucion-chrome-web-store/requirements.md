# Requisitos — Fase 19: Empaquetado, distribución en 1 clic (GitHub Releases) y validación para Chrome Web Store

## Contexto
Esta especificación corresponde a la **Fase 19** (última fase del **Bloque B — Producto 2: Stood Dub**) definida en `specs/roadmap.md`.

Tras completar el pipeline local en CPU (Fase 13), el servidor FastAPI + WebSocket (Fase 14), la extensión Chromium MVP (Fase 15), la sincronización de vídeo con buffer y modo directos (Fase 16), los instaladores ligeros en segundo plano (Fase 17) y el control de arranque/parada vía Native Messaging Host (Fase 18), Stood Dub ya es funcional de extremo a extremo. La Fase 19 cierra el producto preparándolo para su **publicación en Chrome Web Store** y para su **distribución pública en 1 clic vía GitHub Releases**: auditoría de permisos y Manifest V3, versión `1.0.0`, script de empaquetado `.zip` de producción, paquetes e instaladores de servidor con ID configurable de Chrome Web Store, enlace directo **"Descargar servidor local"** en el popup, workflow de GitHub Actions para releases y activos completos de tienda (ficha ES/EN, justificación de permisos, política de privacidad y tiles/capturas promocionales).

## Alcance
- **Versión `1.0.0`, auditoría de permisos y conformidad Manifest V3 (`extension/`):**
  - Actualizar la versión de la extensión a `1.0.0` en `extension/public/manifest.json` y `extension/package.json` (alineando también `extension/package-lock.json` si procede y `homepage_url` apuntando al repositorio `https://github.com/RealHemoglobin/stood`).
  - Auditar cada permiso de `extension/public/manifest.json` (`tabCapture`, `offscreen`, `storage`, `activeTab`, `scripting`, `nativeMessaging`) y `host_permissions` (`http://127.0.0.1/*`, `http://localhost/*`) verificando que no sobra ninguno, que no existen permisos amplios (`<all_urls>`, `tabs`, `webRequest`), que todos los campos requeridos por Chrome Web Store están presentes y sin advertencias de Manifest V3 (`minimum_chrome_version` si aplica para `offscreen`, iconos `16/32/48/128`, `description` concisa <= 132 caracteres).
  - Script automatizado de auditoría MV3 y empaquetado `.zip` de producción (`npm run package` / `extension/scripts/package-extension.mjs`):
    - Ejecuta `npm run typecheck`, `npm run test` y `npm run build`.
    - Valida `extension/dist/manifest.json` y comprueba la ausencia de archivos indeseados (sourcemaps, tests, `.DS_Store`, ficheros de desarrollo) y que todos los assets referenciados en el manifiesto existen en `dist/`.
    - Genera `extension/release/stood-dub-extension-v<version>.zip` listo para subir directamente al panel de Chrome Web Store (y verifica la integridad del `.zip`).
- **Enlace directo "Descargar servidor local" en el popup (`extension/`):**
  - Constante centralizada de URL de descarga (`https://github.com/RealHemoglobin/stood/releases/latest`) en `extension/src/shared/config.ts` (o módulo de constantes).
  - Añadir botón/enlace claro **"Descargar servidor local"** en el popup (`extension/popup.html`, `popup.ts`, `popup.css`):
    - Visible de forma destacada en el banner cuando el servidor local no está detectado o el Native Messaging Host no está instalado.
    - Accesible también en la sección de **Ajustes / Ayuda** del popup para usuarios que quieran actualizar o reinstalar el servidor.
    - Abre la URL en una nueva pestaña de forma segura (`chrome.tabs.create` o enlace `target="_blank" rel="noopener noreferrer"` sin requerir permisos nuevos).
- **ID fijo de Chrome Web Store configurable en instaladores y registro Native Host (`server/`):**
  - Centralizar un placeholder/constante configurable para el ID oficial de Chrome Web Store (p. ej. `DEFAULT_CWS_EXTENSION_ID = ""` en `server/src/stood_dub/native_host_register.py` y variable de entorno `STOOD_DUB_CWS_EXTENSION_ID` + constante `CWS_EXTENSION_ID` en `install.sh` / `install.ps1`), listo para rellenar con un único cambio en cuanto se cree el borrador en Chrome Web Store y Google asigne el ID definitivo de 32 caracteres (`[a-p]{32}`).
  - Cuando `DEFAULT_CWS_EXTENSION_ID` / `STOOD_DUB_CWS_EXTENSION_ID` tenga un ID válido de 32 caracteres, los instaladores (`install.sh` / `install.ps1`) y `stood-dub-register-host` lo registran automáticamente en `allowed_origins` sin que el usuario tenga que pasar `--extension-id`, manteniendo intacto el soporte de `--extension-id` y `--merge` para coexistir con instalaciones en modo desarrollador (*unpacked*).
  - Mientras siga vacío (placeholder), los instaladores mantienen el comportamiento no bloqueante de Fase 18 con aviso claro y comando listo para copiar.
- **Empaquetado del servidor y distribución en 1 clic vía GitHub Releases (`scripts/` y `.github/workflows/release.yml`):**
  - Script de empaquetado local de artefactos de release (`scripts/build-release.sh` o equivalente multi-artefacto) capaz de generar en `dist-release/` (ignorado en `.gitignore`):
    - `stood-dub-extension-v<version>.zip` (paquete de producción Chrome Web Store).
    - `stood-dub-server-v<version>-linux.tar.gz` (paquete limpio de `server/` sin `.venv`, caches ni archivos temporales, con `install.sh` ejecutable en la raíz o ruta clara).
    - `stood-dub-server-v<version>-windows.zip` (paquete limpio de `server/` con `install.bat`, `install.ps1` y scripts de soporte).
    - `SHA256SUMS.txt` con las sumas de verificación de todos los artefactos generados.
  - Workflow de GitHub Actions `.github/workflows/release.yml`:
    - Se dispara al publicar etiquetas `v*` (p. ej. `v1.0.0`) y manualmente vía `workflow_dispatch`.
    - Ejecuta la suite de validación (`pytest`, `npm run typecheck`, `npm run test`, `npm run build`, auditoría MV3 y `bash -n`).
    - Construye los artefactos (`.zip` de la extensión, paquetes Linux y Windows del servidor y `SHA256SUMS.txt`) y los adjunta automáticamente a la GitHub Release con notas claras de instalación en 1 clic.
- **Activos y documentación para Chrome Web Store (`specs/chrome-web-store-assets/` y READMEs):**
  - Crear la carpeta `specs/chrome-web-store-assets/` (en paralelo a `specs/play-store-assets/`) con:
    - `chrome-web-store-listing.md`: ficha completa en **español e inglés** (nombre, resumen corto <= 132 caracteres, descripción detallada, categoría, etiquetas y notas de revisión para el equipo de Google).
    - `permission-justifications.md`: justificación individual y lista para pegar en el formulario de Chrome Web Store de cada permiso (`tabCapture`, `offscreen`, `storage`, `activeTab`, `scripting`, `nativeMessaging`, `host_permissions` locales y explicación de propósito único).
    - `PRIVACY_POLICY.md` (y copia/enlace público en `docs/privacy-stood-dub.md` o raíz enlazable por URL pública de GitHub): política de privacidad clara en español e inglés declarando procesamiento 100 % local, ausencia de telemetría/analítica y no envío de audio a servidores externos.
    - Script reproducible (usando Python + `Pillow` o herramienta sin dependencias pesadas fuera del entorno de desarrollo — verificando primero qué hay disponible en el sistema/entorno para respetar `tech-stack.md`) que genera en `specs/chrome-web-store-assets/` los activos gráficos exigidos por Chrome Web Store:
      - Icono `128x128` PNG (verificado desde `extension/public/icons/icon-128.png`).
      - Tile promocional pequeño `440x280` PNG (`promo-small-440x280-es.png` y `promo-small-440x280-en.png`).
      - Capturas promocionales base `1280x800` PNG (`screenshot-1-popup-1280x800.png`, `screenshot-2-sync-1280x800.png`, `screenshot-3-privacy-1280x800.png`) en `specs/chrome-web-store-assets/screenshots/`.
  - Actualizar `README.md`, `README.en.md`, `extension/README.md` y `server/README.md` con:
    - Sección de instalación en 1 clic desde GitHub Releases y enlace a la política de privacidad.
    - Guía de empaquetado (`npm run package`, `scripts/build-release.sh`) y pasos para fijar el ID de Chrome Web Store tras crear el borrador en el CWS Developer Dashboard.

## Fuera de alcance
- Creación de la cuenta de desarrollador de Chrome Web Store, pago de la tasa de registro o subida manual al panel web de Google (requiere credenciales del usuario).
- Firma de binarios con certificados comerciales (Authenticode / notarización macOS) o instaladores `.msi`/`.exe` compilados.
- Soporte de macOS o navegadores no Chromium (Firefox/Safari).
- Cambios en el pipeline de IA (`faster-whisper`, `CTranslate2`, `neutts-mini-1`) o en la app Android (Bloque A ya cerrado en Fase 12).

## Decisiones
1. **Versión y gestión del ID de Chrome Web Store:** La extensión se publica con versión `1.0.0`. El ID fijo de Chrome Web Store se gestiona mediante un placeholder configurable centralizado (`DEFAULT_CWS_EXTENSION_ID` / `STOOD_DUB_CWS_EXTENSION_ID` y constante en los scripts instaladores) listo para actualizar con un único valor tras crear el borrador en CWS, manteniendo compatibilidad total con `--extension-id` para desarrollo unpacked.
2. **Distribución en GitHub Releases y enlace en el popup:** Se incluyen tanto scripts locales de empaquetado (`.zip` de extensión + paquetes de servidor Linux `.tar.gz` y Windows `.zip` + `SHA256SUMS.txt`) como un workflow de GitHub Actions (`.github/workflows/release.yml` activado por tags `v*` y `workflow_dispatch`). El popup incluye el enlace directo **"Descargar servidor local"** apuntando a `https://github.com/RealHemoglobin/stood/releases/latest`.
3. **Activos de Chrome Web Store:** Se generan en `specs/chrome-web-store-assets/` la ficha bilingüe ES/EN, las justificaciones de permisos para CWS, la política de privacidad en Markdown (enlazable públicamente en GitHub) y los tiles/capturas base (`440x280` y `1280x800`) mediante script reproducible.
4. **Alcance de validación:** Suite automatizada completa (`pytest`, `vitest`, `typecheck`, `npm run build`, auditoría MV3, empaquetado `.zip` y `bash -n`) + carga manual del `.zip` de producción en navegador Chromium en Linux + checklist manual para Brave/Edge/Windows.

## Restricciones
- **Privacidad y seguridad (Local-First — `specs/constitution.md`):** Ningún audio ni dato personal sale del equipo. La política de privacidad, la ficha de tienda y el código deben ser 100 % coherentes (cero telemetría, cero endpoints remotos salvo el enlace manual voluntario a GitHub Releases cuando el usuario hace clic en descargar).
- **Gobernanza del stack (`specs/tech-stack.md`):** No se añaden dependencias de runtime nuevas ni en `server/pyproject.toml` ni en `extension/package.json`. Los scripts de empaquetado/auditoría utilizan Node.js estándar (`fs`, `path`, `child_process`), utilidades estándar de sistema (`zip`/`tar`/`sha256sum` o `zipfile` de Python stdlib) y, para generar los assets gráficos de tienda en `specs/chrome-web-store-assets/`, utilidades de desarrollo sin introducir dependencias en los productos entregados.
- **Conformidad Chrome Web Store MV3:** Sin código remoto, sin `eval`, sin permisos innecesarios, y el `.zip` de producción debe tener `manifest.json` en la raíz del archivo comprimido.
- **Higiene del repositorio:** Los artefactos de build/release generados localmente (`extension/release/`, `dist-release/`) deben estar excluidos en `.gitignore` para no ensuciar commits.

## Entregables
- En `extension/`:
  - `extension/public/manifest.json` y `extension/package.json` actualizados a versión `1.0.0` y auditados para MV3 / Chrome Web Store.
  - `extension/scripts/package-extension.mjs` + scripts `audit:manifest` y `package` en `extension/package.json`.
  - Enlace **"Descargar servidor local"** (`https://github.com/RealHemoglobin/stood/releases/latest`) integrado en `extension/popup.html`, `extension/src/popup/popup.ts`, `extension/src/popup/popup.css` y `extension/src/shared/config.ts`.
  - Tests nuevos/actualizados en `extension/tests/` validando la constante de release, la auditoría de manifiesto MV3 y el comportamiento del enlace.
- En `server/`:
  - Soporte de `DEFAULT_CWS_EXTENSION_ID` / `STOOD_DUB_CWS_EXTENSION_ID` en `server/src/stood_dub/native_host_register.py`, `server/scripts/install.sh` y `server/scripts/install.ps1`.
  - Tests en `server/tests/test_native_host_register.py` cubriendo el registro automático con ID CWS configurado y la coexistencia con IDs unpacked.
- En raíz / CI:
  - `scripts/build-release.sh`: genera el `.zip` de la extensión, los paquetes Linux (`.tar.gz`) y Windows (`.zip`) del servidor y `SHA256SUMS.txt` en `dist-release/`.
  - `.github/workflows/release.yml`: CI de validación + generación y publicación automática en GitHub Releases al crear tags `v*`.
  - `.gitignore` actualizado con `extension/release/` y `dist-release/`.
- En `specs/chrome-web-store-assets/`:
  - `chrome-web-store-listing.md` (ES/EN).
  - `permission-justifications.md`.
  - `PRIVACY_POLICY.md` (y documento público enlazable en `docs/privacy-stood-dub.md`).
  - `promo-small-440x280-es.png`, `promo-small-440x280-en.png`, `icon-128x128.png` y `screenshots/` (`1280x800`) + script generador reproducible.
- Documentación actualizada: `README.md`, `README.en.md`, `extension/README.md`, `server/README.md`.
- Evidencia de validación registrada en `specs/2026-12-27-empaquetado-distribucion-chrome-web-store/validation.md`.

## Supuestos abiertos
- El ID definitivo de Chrome Web Store (`32` caracteres `a-p`) lo asignará Google al subir el primer `.zip` como borrador en el Chrome Web Store Developer Dashboard; una vez obtenido, el desarrollador solo tendrá que colocarlo en la constante `DEFAULT_CWS_EXTENSION_ID` / instaladores y publicar el tag `v1.0.0` para activar el registro automático en 1 clic sin argumentos.
- Las pruebas manuales en Brave, Edge y Windows se documentan como checklist en `validation.md` para ejecutarlas en el entorno correspondiente, completando la prueba manual en navegador Chromium en Linux durante esta fase.
