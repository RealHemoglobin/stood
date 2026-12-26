# Plan de Implementación — Fase 19: Empaquetado, distribución en 1 clic (GitHub Releases) y validación para Chrome Web Store

## Resumen técnico
La Fase 19 prepara Stood Dub para publicación y distribución pública en cuatro bloques independientes pero coordinados:
1. **Extensión lista para Chrome Web Store (`extension/`):** subir a versión `1.0.0`, auditar permisos y campos MV3, añadir el enlace **"Descargar servidor local"** hacia GitHub Releases en el popup y crear el script de auditoría y empaquetado `.zip` de producción (`npm run package`).
2. **Instaladores con soporte de ID fijo de CWS (`server/`):** añadir un placeholder centralizado y configurable (`DEFAULT_CWS_EXTENSION_ID` / `STOOD_DUB_CWS_EXTENSION_ID`) en `native_host_register.py`, `install.sh` e `install.ps1` para que, en cuanto se rellene el ID asignado por Chrome Web Store, el instalador registre automáticamente el Native Messaging Host en 1 clic sin pedir parámetros al usuario.
3. **Empaquetado unificado y GitHub Releases (`scripts/` + `.github/workflows/release.yml`):** crear `scripts/build-release.sh` y el workflow `release.yml` para validar el repositorio y publicar el `.zip` de la extensión, los paquetes Linux (`.tar.gz`) y Windows (`.zip`) del servidor y `SHA256SUMS.txt`.
4. **Activos de Chrome Web Store, documentación y validación (`specs/chrome-web-store-assets/` + READMEs):** redactar la ficha bilingüe ES/EN, las justificaciones de permisos y la política de privacidad, generar los tiles y capturas base (`440x280` y `1280x800`), actualizar los READMEs y ejecutar la validación automatizada + prueba manual del `.zip` en Chromium Linux.

---

## Tareas ordenadas

### 1. Auditar `manifest.json` y actualizar versión a `1.0.0` en `extension/`
- Revisar `extension/public/manifest.json`:
  - Actualizar `"version"` a `"1.0.0"`.
  - Añadir `"minimum_chrome_version": "109"` (versión mínima que soporta `chrome.offscreen` en Manifest V3) y `"homepage_url": "https://github.com/RealHemoglobin/stood"`.
  - Confirmar que `"description"` es clara, precisa y tiene <= 132 caracteres (límite de Chrome Web Store).
  - Confirmar que `"permissions"` contiene estrictamente `["tabCapture", "offscreen", "storage", "activeTab", "scripting", "nativeMessaging"]` y `"host_permissions"` únicamente `["http://127.0.0.1/*", "http://localhost/*"]`.
  - Verificar que todos los iconos (`16`, `32`, `48`, `128`) existen y tienen las dimensiones exactas.
- Actualizar `"version": "1.0.0"` en `extension/package.json` (y sincronizar `package-lock.json` si procede).

### 2. Añadir enlace directo "Descargar servidor local" en el popup de la extensión
- Definir constante `SERVER_RELEASES_URL = "https://github.com/RealHemoglobin/stood/releases/latest"` en `extension/src/shared/config.ts`.
- Actualizar `extension/popup.html`, `extension/src/popup/popup.ts` y `extension/src/popup/popup.css`:
  - En el banner offline / estado sin servidor o sin Native Messaging Host: mostrar un enlace/botón claro **"Descargar servidor local"** apuntando a `SERVER_RELEASES_URL` (`target="_blank" rel="noopener noreferrer"`).
  - En la sección **Ajustes** del popup: incluir también un acceso discreto **"Descargar / actualizar servidor local"** y versión actual de la extensión (`chrome.runtime.getManifest().version`) para facilitar soporte.
  - Mantener la accesibilidad (`aria-label`, contraste claro/oscuro) y no requerir ningún permiso adicional en `manifest.json`.

### 3. Crear script de auditoría MV3 y empaquetado `.zip` de producción (`extension/scripts/package-extension.mjs`)
- Implementar `extension/scripts/package-extension.mjs` (Node.js ESM sin dependencias externas):
  - Validar `extension/dist/manifest.json`:
    - `manifest_version === 3`, `name`, `version` semver, `description.length <= 132`.
    - Comprobar que cada icono, `background.service_worker`, `action.default_popup` y scripts esperados (`video-sync.content.js`, `offscreen.html`) existen físicamente dentro de `extension/dist/`.
    - Verificar ausencia de permisos prohibidos o amplios (`<all_urls>`, `http://*/*`, `https://*/*`, `tabs`, `webRequest`) y ausencia de archivos de desarrollo (`*.map`, `*.test.*`, `.DS_Store`, `node_modules`).
  - Modo `--audit-only` para ejecutar únicamente la auditoría MV3.
  - Modo empaquetado (por defecto): crear `extension/release/stood-dub-extension-v<version>.zip` con `manifest.json` en la raíz del `.zip` (usando `zip` o `python3 -m zipfile` como fallback portable) y verificar el listado de entradas y el tamaño final.
- Añadir scripts en `extension/package.json`:
  - `"audit:manifest": "node scripts/package-extension.mjs --audit-only"`
  - `"package": "npm run typecheck && npm run test && npm run build && node scripts/package-extension.mjs"`
- Añadir `extension/release/` y `dist-release/` a `.gitignore`.

### 4. Soportar ID fijo de Chrome Web Store configurable en `server/` e instaladores
- En `server/src/stood_dub/native_host_register.py`:
  - Definir `DEFAULT_CWS_EXTENSION_ID = ""` (con comentario claro indicando dónde pegar el ID de 32 caracteres tras crear el borrador en Chrome Web Store) y función auxiliar `get_default_cws_extension_id()` que lee `os.environ.get("STOOD_DUB_CWS_EXTENSION_ID", DEFAULT_CWS_EXTENSION_ID)`.
  - Al registrar el host, si el usuario no pasa `--extension-id` pero hay un ID CWS válido configurado (o si se pasa `--include-default-cws`, activado por defecto cuando no es vacío), incluirlo automáticamente en `allowed_origins` junto con cualquier ID adicional pasado por `--extension-id`.
  - Mantener la validación estricta `^[a-p]{32}$` y el comportamiento no bloqueante cuando el placeholder está vacío.
- En `server/scripts/install.sh` y `server/scripts/install.ps1`:
  - Definir la constante configurable `STOOD_DUB_CWS_EXTENSION_ID` (con valor vacío por defecto o heredado del entorno) y pasarla automáticamente al registro del Native Messaging Host cuando contenga un ID válido, manteniendo `--extension-id` / `-ExtensionId` para añadir IDs extra de desarrollo.
  - Actualizar el mensaje de aviso cuando el ID aún es placeholder para indicar tanto el uso con `register-native-host` como la futura configuración automática con CWS.

### 5. Crear script local de release (`scripts/build-release.sh`) y workflow GitHub Actions (`.github/workflows/release.yml`)
- Crear `scripts/build-release.sh` (`chmod +x`):
  - Lee la versión desde `extension/public/manifest.json` (o argumento opcional).
  - Ejecuta la construcción y empaquetado de la extensión (`cd extension && npm run package`) y copia `stood-dub-extension-v<version>.zip` a `dist-release/`.
  - Empaqueta el servidor limpio (`server/` excluyendo `.venv`, `__pycache__`, `.pytest_cache`, `*.pyc`, `.mypy_cache`, `.ruff_cache`, logs y archivos temporales) en:
    - `dist-release/stood-dub-server-v<version>-linux.tar.gz` (preservando permisos `+x` de `server/scripts/*.sh`).
    - `dist-release/stood-dub-server-v<version>-windows.zip` (con `install.bat`, `install.ps1` y scripts de soporte listos para doble clic).
  - Genera `dist-release/SHA256SUMS.txt` con los hashes de los 3 artefactos.
- Crear `.github/workflows/release.yml`:
  - Disparadores: `push` de tags `v*` y `workflow_dispatch` (con opción de no publicar si se ejecuta como dry-run).
  - Job de verificación + empaquetado en `ubuntu-latest`:
    - Instala Python 3.12 + `uv`, ejecuta `cd server && uv sync --dev && uv run pytest -v` y `bash -n server/scripts/*.sh scripts/*.sh`.
    - Instala Node.js 22, ejecuta `cd extension && npm ci && npm run typecheck && npm run test && npm run build`.
    - Ejecuta `./scripts/build-release.sh` (soportando opcionalmente `vars.STOOD_DUB_CWS_EXTENSION_ID` como variable de repositorio GitHub para inyectar el ID de CWS en los paquetes de release sin tocar código).
    - Publica la GitHub Release con `softprops/action-gh-release` (o `gh release create`) adjuntando los 3 artefactos y `SHA256SUMS.txt`, con notas de instalación en 1 clic para Windows y Linux.

### 6. Preparar activos de publicación y política de privacidad para Chrome Web Store
- Crear `docs/privacy-stood-dub.md` (enlazable directamente por URL pública en GitHub desde el formulario de Chrome Web Store) y `specs/chrome-web-store-assets/PRIVACY_POLICY.md` (copia sincronizada o referencia directa) en español e inglés, detallando:
  - Procesamiento 100 % local en CPU (`127.0.0.1` / `localhost`).
  - Uso exclusivo de `chrome.storage.local` para preferencias de idioma/volumen/sincronización.
  - Cero telemetría, cero analítica, cero transmisión de audio o datos a terceros.
  - Datos de contacto y repositorio público.
- Crear `specs/chrome-web-store-assets/chrome-web-store-listing.md`:
  - Textos listos para copiar y pegar en Chrome Web Store en **español** e **inglés**: nombre, resumen corto (<= 132 chars), descripción completa, categoría recomendada (*Accessibility* / *Productivity*), idioma, sitio web y notas para revisores de Google (cómo probar la extensión junto al servidor local).
- Crear `specs/chrome-web-store-assets/permission-justifications.md`:
  - Justificación individual y concisa para el formulario "Privacy practices" de CWS:
    - Propósito único (*Single purpose*).
    - `tabCapture`, `offscreen`, `storage`, `activeTab`, `scripting`, `nativeMessaging`, `host_permissions` (`127.0.0.1` / `localhost`) y declaración de no uso de código remoto.
- Generar los activos gráficos de Chrome Web Store en `specs/chrome-web-store-assets/` mediante un script reproducible (`scripts/generate-cws-assets.py`, usando solo utilidades ya disponibles o Python stdlib / Pillow si ya está en el entorno, sin añadir dependencias al proyecto):
  - `icon-128x128.png` (copia verificada de `extension/public/icons/icon-128.png`).
  - `promo-small-440x280-es.png` y `promo-small-440x280-en.png` (`440x280` PNG, 24-bit sin transparencia alfa si CWS lo exige).
  - `screenshots/screenshot-1-popup-1280x800.png`, `screenshots/screenshot-2-sync-1280x800.png`, `screenshots/screenshot-3-privacy-1280x800.png` (`1280x800` PNG sin alfa, coherentes con la estética Teal/Oscuro de Stood).

### 7. Añadir y actualizar tests automatizados (`extension/tests/` y `server/tests/`)
- En `extension/tests/`:
  - Test unitario verificando `SERVER_RELEASES_URL`, la versión `1.0.0` y la función/lógica de auditoría de `manifest.json` (detecta permisos inválidos, descripciones > 132 chars o archivos faltantes).
  - Actualizar/ampliar tests de configuración/popup si es necesario para cubrir el enlace de descarga.
- En `server/tests/test_native_host_register.py`:
  - Añadir tests para `STOOD_DUB_CWS_EXTENSION_ID` / `DEFAULT_CWS_EXTENSION_ID`:
    - Cuando hay un ID CWS configurado, el registro funciona sin pasar `--extension-id` explícito.
    - Cuando se combina con un `--extension-id` adicional (unpacked), ambos figuran en `allowed_origins` sin duplicados.
    - Cuando el placeholder está vacío y no se pasa `--extension-id`, falla limpiamente con mensaje orientativo.

### 8. Actualizar documentación (`README.md`, `README.en.md`, `extension/README.md`, `server/README.md`)
- Actualizar `README.md` y `README.en.md`:
  - Enlace directo a GitHub Releases para instalación en 1 clic del servidor local y enlace a la política de privacidad de Stood Dub (`docs/privacy-stood-dub.md`).
  - Estado del Producto 2 listo para Chrome Web Store.
- Actualizar `extension/README.md`:
  - Comando `npm run package` y `npm run audit:manifest`, estructura del `.zip` de producción, activos en `specs/chrome-web-store-assets/` y pasos para publicar en Chrome Web Store y fijar el ID asignado en los instaladores.
- Actualizar `server/README.md`:
  - Instalación desde paquete de GitHub Releases (`stood-dub-server-v1.0.0-linux.tar.gz` / `windows.zip`) y configuración de `STOOD_DUB_CWS_EXTENSION_ID`.

### 9. Validación completa y registro de evidencias
- Ejecutar toda la suite automatizada descrita en `validation.md` (`pytest`, `vitest`, `typecheck`, `npm run package`, `scripts/build-release.sh`, `bash -n`, inspección del `.zip` y de las dimensiones de los PNG de `specs/chrome-web-store-assets/`).
- Realizar la prueba manual cargando el contenido del `.zip` de producción descomprimido en navegador Chromium en Linux, comprobando ausencia de errores/advertencias en `chrome://extensions`, funcionamiento del enlace **"Descargar servidor local"** y flujo completo de doblaje.
- Documentar resultados y evidencias en `specs/2026-12-27-empaquetado-distribucion-chrome-web-store/validation.md`.
