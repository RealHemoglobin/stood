#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
EXTENSION_DIR="${ROOT_DIR}/extension"
SERVER_DIR="${ROOT_DIR}/server"
OUT_DIR="${ROOT_DIR}/dist-release"

VERSION="${1:-}"
if [[ -z "${VERSION}" ]]; then
  VERSION="$(python3 -c 'import json; print(json.load(open("'"${EXTENSION_DIR}"'/public/manifest.json"))["version"])')"
fi

CWS_EXT_ID="${STOOD_DUB_CWS_EXTENSION_ID:-}"
if [[ -n "${CWS_EXT_ID}" ]] && ! [[ "${CWS_EXT_ID}" =~ ^[a-p]{32}$ ]]; then
  echo "Error: STOOD_DUB_CWS_EXTENSION_ID debe tener 32 caracteres entre 'a' y 'p' (recibido: '${CWS_EXT_ID}')." >&2
  exit 2
fi

echo "[Stood Dub Release] Construyendo artefactos v${VERSION} en ${OUT_DIR}..."
rm -rf "${OUT_DIR}"
mkdir -p "${OUT_DIR}"

# 1. Extensión Chromium (.zip listo para Chrome Web Store)
echo "[1/3] Validando y empaquetando extensión Chromium..."
(cd "${EXTENSION_DIR}" && npm run package)
EXT_ZIP="${EXTENSION_DIR}/release/stood-dub-extension-v${VERSION}.zip"
if [[ ! -f "${EXT_ZIP}" ]]; then
  echo "Error: no se encontró el artefacto esperado ${EXT_ZIP}." >&2
  exit 1
fi
cp "${EXT_ZIP}" "${OUT_DIR}/stood-dub-extension-v${VERSION}.zip"

# 2. Preparar copia limpia del servidor (sin .venv, caches, logs ni artefactos temporales)
STAGE_DIR="$(mktemp -d)"
trap 'rm -rf "${STAGE_DIR}"' EXIT

SERVER_PKG_ROOT="${STAGE_DIR}/stood-dub-server-v${VERSION}"
mkdir -p "${SERVER_PKG_ROOT}"

python3 - "${SERVER_DIR}" "${SERVER_PKG_ROOT}" "${CWS_EXT_ID}" <<'PY'
import os
import re
import shutil
import sys
from pathlib import Path

src_dir = Path(sys.argv[1])
dst_dir = Path(sys.argv[2])
cws_id = sys.argv[3].strip()

EXCLUDE_DIRS = {
    ".venv",
    "__pycache__",
    ".pytest_cache",
    ".mypy_cache",
    ".ruff_cache",
    "out",
    "models",
    ".cache",
    "dist",
    "build",
}
EXCLUDE_EXTS = {".pyc", ".pyo", ".log"}

for root, dirs, files in os.walk(src_dir):
    rel_root = Path(root).relative_to(src_dir)
    dirs[:] = sorted(d for d in dirs if d not in EXCLUDE_DIRS and not d.endswith(".egg-info"))
    target_root = dst_dir / rel_root
    target_root.mkdir(parents=True, exist_ok=True)
    for name in sorted(files):
        if name in {".DS_Store", "Thumbs.db"} or Path(name).suffix.lower() in EXCLUDE_EXTS:
            continue
        src_file = Path(root) / name
        dst_file = target_root / name
        shutil.copy2(src_file, dst_file)

# Optionally bake the Chrome Web Store ID into the release packages without touching git files.
if cws_id:
    replacements = [
        (dst_dir / "src" / "stood_dub" / "native_host_register.py", r'DEFAULT_CWS_EXTENSION_ID = ""', f'DEFAULT_CWS_EXTENSION_ID = "{cws_id}"'),
        (dst_dir / "scripts" / "install.sh", r'DEFAULT_CWS_EXTENSION_ID=""', f'DEFAULT_CWS_EXTENSION_ID="{cws_id}"'),
        (dst_dir / "scripts" / "install.ps1", r'\$DefaultCwsExtensionId = ""', f'$DefaultCwsExtensionId = "{cws_id}"'),
    ]
    for path, pattern, repl in replacements:
        if path.is_file():
            content = path.read_text(encoding="utf-8")
            updated = re.sub(pattern, repl, content, count=1)
            path.write_text(updated, encoding="utf-8")
PY

# Asegurar permisos ejecutables en scripts shell del paquete Linux
chmod +x "${SERVER_PKG_ROOT}/scripts/"*.sh

# 3. Empaquetar servidor para Linux (.tar.gz) y Windows (.zip)
echo "[2/3] Empaquetando servidor Linux (.tar.gz)..."
LINUX_TAR="${OUT_DIR}/stood-dub-server-v${VERSION}-linux.tar.gz"
tar -czf "${LINUX_TAR}" -C "${STAGE_DIR}" "stood-dub-server-v${VERSION}"

echo "[3/3] Empaquetando servidor Windows (.zip)..."
WINDOWS_ZIP="${OUT_DIR}/stood-dub-server-v${VERSION}-windows.zip"
python3 - "${STAGE_DIR}/stood-dub-server-v${VERSION}" "${WINDOWS_ZIP}" <<'PY'
import os
import sys
import zipfile
from pathlib import Path

src = Path(sys.argv[1])
dst = Path(sys.argv[2])
folder_name = src.name

with zipfile.ZipFile(dst, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
    for root, dirs, files in os.walk(src):
        dirs.sort()
        for name in sorted(files):
            full = Path(root) / name
            rel = Path(folder_name) / full.relative_to(src)
            zf.write(full, rel.as_posix())
PY

# Generar sumas SHA-256
(
  cd "${OUT_DIR}"
  sha256sum \
    "stood-dub-extension-v${VERSION}.zip" \
    "stood-dub-server-v${VERSION}-linux.tar.gz" \
    "stood-dub-server-v${VERSION}-windows.zip" > SHA256SUMS.txt
)

echo ""
echo "[Stood Dub Release] Artefactos generados correctamente:"
ls -lh "${OUT_DIR}"
