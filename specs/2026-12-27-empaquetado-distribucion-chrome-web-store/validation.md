# Validación — Fase 19: Empaquetado, distribución en 1 clic (GitHub Releases) y validación para Chrome Web Store

## Criterios de finalización
- `extension/public/manifest.json` y `extension/package.json` están en versión `1.0.0`, cumplen íntegramente Manifest V3 y pasan la auditoría de permisos mínimos sin advertencias ni permisos amplios innecesarios.
- `npm run package` genera `extension/release/stood-dub-extension-v1.0.0.zip` limpio, con `manifest.json` en la raíz, sin ficheros de desarrollo y con todos los assets referenciados presentes.
- El popup muestra el enlace directo **"Descargar servidor local"** apuntando a `https://github.com/RealHemoglobin/stood/releases/latest` (tanto en el estado sin servidor/offline como accesible desde Ajustes) sin requerir permisos adicionales.
- `native_host_register.py`, `install.sh` e `install.ps1` soportan el placeholder configurable de ID fijo de Chrome Web Store (`DEFAULT_CWS_EXTENSION_ID` / `STOOD_DUB_CWS_EXTENSION_ID`) y permiten coexistir con IDs de desarrollo unpacked.
- `scripts/build-release.sh` genera correctamente los 3 artefactos de distribución (`stood-dub-extension-v1.0.0.zip`, `stood-dub-server-v1.0.0-linux.tar.gz`, `stood-dub-server-v1.0.0-windows.zip`) más `SHA256SUMS.txt`, y `.github/workflows/release.yml` es sintácticamente válido y está listo para ejecutarse al crear etiquetas `v*`.
- `specs/chrome-web-store-assets/` contiene la ficha bilingüe ES/EN, las justificaciones de permisos para CWS, la política de privacidad (junto a `docs/privacy-stood-dub.md`) y los activos gráficos con dimensiones exactas (`128x128`, `440x280`, `1280x800`).
- Todas las validaciones automatizadas en `server/` y `extension/` pasan al 100 % sin regresiones y la carga manual del `.zip` de producción en Chromium en Linux queda verificada sin errores ni advertencias de consola o Manifest V3.

## Validaciones automatizadas requeridas

1. **Suite completa de tests en `server/` (`pytest`):**
   ```bash
   cd server && uv run pytest -v
   ```
   - Resultado esperado: 100 % de tests en verde (los 62 tests previos + los nuevos tests de `STOOD_DUB_CWS_EXTENSION_ID` en `test_native_host_register.py`).

2. **Validación sintáctica y de permisos de todos los scripts shell:**
   ```bash
   bash -n server/scripts/*.sh scripts/*.sh && ls -l server/scripts/*.sh scripts/*.sh
   ```
   - Resultado esperado: código de salida `0` y permisos `+x` en todos los `.sh`.

3. **Validación completa y empaquetado de producción de la extensión (`extension/`):**
   ```bash
   cd extension && npm run typecheck && npm run test && npm run package
   ```
   - Resultado esperado: código de salida `0`, 0 errores TypeScript, 100 % de tests Vitest en verde, auditoría MV3 superada y generación de `extension/release/stood-dub-extension-v1.0.0.zip`.

4. **Construcción completa de artefactos de GitHub Release (`scripts/build-release.sh`):**
   ```bash
   ./scripts/build-release.sh && ls -lh dist-release/ && (cd dist-release && sha256sum -c SHA256SUMS.txt)
   ```
   - Resultado esperado: código de salida `0`, presencia de `stood-dub-extension-v1.0.0.zip`, `stood-dub-server-v1.0.0-linux.tar.gz`, `stood-dub-server-v1.0.0-windows.zip` y `SHA256SUMS.txt` verificado OK.

5. **Inspección de contenido del `.zip` de la extensión y paquetes del servidor:**
   ```bash
   python3 -m zipfile -l dist-release/stood-dub-extension-v1.0.0.zip
   tar -tzf dist-release/stood-dub-server-v1.0.0-linux.tar.gz | head -n 40
   ```
   - Resultado esperado: `manifest.json` en la raíz del `.zip` de la extensión, sin `.map` ni archivos de test; paquetes del servidor sin `.venv`, `__pycache__` ni `.pytest_cache`.

6. **Verificación de dimensiones de activos gráficos para Chrome Web Store:**
   ```bash
   python3 -c '
   import struct, glob
   for p in sorted(glob.glob("specs/chrome-web-store-assets/**/*.png", recursive=True)):
       with open(p, "rb") as f:
           sig = f.read(24)
           w, h = struct.unpack(">II", sig[16:24])
           print(f"{p}: {w}x{h}")
   '
   ```
   - Resultado esperado: `icon-128x128.png` (`128x128`), `promo-small-440x280-*.png` (`440x280`), `screenshots/*.png` (`1280x800`).

7. **Validación sintáctica del workflow de GitHub Actions y higiene de Git:**
   ```bash
   python3 -c 'import yaml; yaml.safe_load(open(".github/workflows/release.yml"))' 2>/dev/null || echo "Verificar YAML"
   git status --short
   ```
   - Resultado esperado: `.github/workflows/release.yml` válido y ningún artefacto de `extension/release/` ni `dist-release/` rastreado por Git.

## Validaciones manuales requeridas

1. **Prueba manual del `.zip` de producción en navegador Chromium en Linux (Chrome / Chromium):**
   - Descomprimir `dist-release/stood-dub-extension-v1.0.0.zip` en una carpeta temporal y cargarla desde `chrome://extensions` (Modo desarrollador → *Cargar descomprimida*).
   - Verificar en `chrome://extensions` que la extensión muestra nombre **Stood Dub**, versión **1.0.0**, icono correcto y **cero advertencias ni errores** en el panel de errores de la extensión.
   - Abrir el popup con el servidor detenido y comprobar:
     - Que aparece el enlace **"Descargar servidor local"** y al pulsarlo abre `https://github.com/RealHemoglobin/stood/releases/latest` en una nueva pestaña.
     - Que el enlace también es accesible desde la sección de Ajustes junto a la versión `1.0.0`.
   - Verificar en consola del Service Worker y del popup que no hay errores no capturados ni warnings de Manifest V3 al iniciar servidor, activar doblaje en un vídeo y detenerlo.

2. **Checklist de validación manual adicional (Brave, Edge y Windows):**
   - **Brave / Edge (Linux o Windows):** cargar el contenido del `.zip` de producción y verificar ausencia de errores de consola/MV3, captura de audio y control del servidor vía Native Messaging.
   - **Paquete Windows (`stood-dub-server-v1.0.0-windows.zip`):** descomprimir en una máquina Windows 10/11 limpia, ejecutar `install.bat` con doble clic y comprobar instalación, servicio oculto y registro Native Messaging.
   - **Subida de borrador a Chrome Web Store:** subir `stood-dub-extension-v1.0.0.zip` al Chrome Web Store Developer Dashboard, copiar el ID de 32 caracteres asignado, configurarlo en `DEFAULT_CWS_EXTENSION_ID` / variable `STOOD_DUB_CWS_EXTENSION_ID` del repositorio y publicar el tag `v1.0.0` para lanzar `.github/workflows/release.yml`.

3. **Revisión de documentación y activos de tienda:**
   - Revisar `specs/chrome-web-store-assets/chrome-web-store-listing.md`, `permission-justifications.md`, `docs/privacy-stood-dub.md` y los tiles/capturas PNG comprobando coherencia visual y textual en ES y EN.

## Checklist de preparación para merge
- [ ] Rama `feature/empaquetado-distribucion-chrome-web-store` limpia de artefactos temporales (`git status` sin `dist-release/` ni `extension/release/`).
- [ ] `cd server && uv run pytest -v` pasa al 100 %.
- [ ] `bash -n server/scripts/*.sh scripts/*.sh` finaliza con código `0` y todos los `.sh` tienen permiso `+x`.
- [ ] `cd extension && npm run typecheck && npm run test && npm run package` pasa al 100 % sin advertencias.
- [ ] `./scripts/build-release.sh` genera los 3 artefactos y `sha256sum -c SHA256SUMS.txt` pasa OK.
- [ ] Activos de `specs/chrome-web-store-assets/` verificados (dimensiones PNG exactas + ficha ES/EN + justificaciones + política de privacidad).
- [ ] Prueba manual del `.zip` de producción en Chromium Linux completada sin errores ni advertencias MV3.
- [ ] `README.md`, `README.en.md`, `extension/README.md` y `server/README.md` actualizados.

## Evidencias de implementación
- **Tests servidor (`cd server && uv run pytest -v`):** **65 passed** en 35.52 s (incluyendo los 3 nuevos tests de `STOOD_DUB_CWS_EXTENSION_ID` en `test_native_host_register.py`).
- **Sintaxis y permisos de scripts shell (`bash -n server/scripts/*.sh scripts/*.sh`):** código de salida `0`; todos los scripts (`scripts/build-release.sh`, `server/scripts/install.sh`, `register-native-host.sh`, `start.sh`, `stop.sh`, `uninstall.sh`) tienen permiso `+x`.
- **Extensión (`cd extension && npm run typecheck && npm run test && npm run package`):**
  - `tsc --noEmit`: 0 errores.
  - `vitest run`: **9 archivos, 50 tests passed** (incluyendo `tests/manifest-audit.test.ts` y test de `SERVER_RELEASES_URL`).
  - Auditoría MV3: `[OK] Manifest V3 audit passed: Stood Dub v1.0.0 (16 files in dist/)`.
  - Paquete generado: `extension/release/stood-dub-extension-v1.0.0.zip` (`45.5 KB`, 19 entradas con `manifest.json` en raíz, sin `.map` ni tests).
- **Release unificado (`./scripts/build-release.sh`):**
  - `stood-dub-extension-v1.0.0.zip` (`46K`)
  - `stood-dub-server-v1.0.0-linux.tar.gz` (`123K`) — sin `.venv`, `__pycache__` ni caches.
  - `stood-dub-server-v1.0.0-windows.zip` (`143K`)
  - `SHA256SUMS.txt`: los 3 artefactos verificados `OK` con `sha256sum -c`.
- **Activos gráficos Chrome Web Store (`scripts/generate-cws-assets.py`):**
  - `specs/chrome-web-store-assets/icon-128x128.png`: `128x128`
  - `specs/chrome-web-store-assets/promo-small-440x280-es.png`: `440x280`
  - `specs/chrome-web-store-assets/promo-small-440x280-en.png`: `440x280`
  - `specs/chrome-web-store-assets/screenshots/screenshot-{1-popup,2-sync,3-privacy}-1280x800.png`: `1280x800`
- **Workflow GitHub Actions (`.github/workflows/release.yml`):** YAML validado (`YAML OK` con `yaml.safe_load`).
- **Higiene Git (`git status --short`):** sin artefactos de `dist-release/` ni `extension/release/` rastreados.
- **No verificado en esta sesión (requiere entorno interactivo/manual del usuario):** carga manual del `.zip` descomprimido en Chromium Linux (`chrome://extensions`), pruebas manuales en Brave/Edge/Windows y subida del borrador al Chrome Web Store Developer Dashboard.
