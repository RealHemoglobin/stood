#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
EXTENSION_DIR="${ROOT_DIR}/extension"
SERVER_DIR="${ROOT_DIR}/server"
INSTALLER_DIR="${ROOT_DIR}/installer"
OUT_DIR="${ROOT_DIR}/dist-release"

SKIP_INSTALLER="${STOOD_DUB_SKIP_INSTALLER:-0}"
VERSION=""
for arg in "$@"; do
  case "${arg}" in
    --skip-installer)
      SKIP_INSTALLER="1"
      ;;
    -h|--help)
      echo "Uso: $0 [--skip-installer] [VERSION]"
      exit 0
      ;;
    *)
      if [[ -z "${VERSION}" ]]; then
        VERSION="${arg}"
      else
        echo "Error: argumento inesperado '${arg}'." >&2
        exit 2
      fi
      ;;
  esac
done

if [[ -z "${VERSION}" ]]; then
  VERSION="$(python3 -c 'import json; print(json.load(open("'"${EXTENSION_DIR}"'/public/manifest.json"))["version"])')"
fi

REPO="${STOOD_DUB_REPO:-RealHemoglobin/stood}"
CWS_EXT_ID="${STOOD_DUB_CWS_EXTENSION_ID:-}"
CWS_URL="${STOOD_DUB_CWS_URL:-}"
if [[ -n "${CWS_EXT_ID}" ]] && ! [[ "${CWS_EXT_ID}" =~ ^[a-p]{32}$ ]]; then
  echo "Error: STOOD_DUB_CWS_EXTENSION_ID debe tener 32 caracteres entre 'a' y 'p' (recibido: '${CWS_EXT_ID}')." >&2
  exit 2
fi

GO_BIN=""
if command -v go >/dev/null 2>&1; then
  GO_BIN="$(command -v go)"
elif [[ -x "${HOME}/.local/go/bin/go" ]]; then
  GO_BIN="${HOME}/.local/go/bin/go"
fi

echo "[Stood Dub Release] Construyendo artefactos v${VERSION} en ${OUT_DIR}..."
rm -rf "${OUT_DIR}"
mkdir -p "${OUT_DIR}"

# 1. Extensión Chromium (.zip listo para Chrome Web Store)
echo "[1/4] Validando y empaquetando extensión Chromium..."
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
echo "[2/4] Empaquetando servidor Linux (.tar.gz)..."
LINUX_TAR="${OUT_DIR}/stood-dub-server-v${VERSION}-linux.tar.gz"
tar -czf "${LINUX_TAR}" -C "${STAGE_DIR}" "stood-dub-server-v${VERSION}"

echo "[3/4] Empaquetando servidor Windows (.zip)..."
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

# 4. Compilar instalador gráfico Linux (opcional si Go no está disponible o se omite)
CHECKSUM_FILES=(
  "stood-dub-extension-v${VERSION}.zip"
  "stood-dub-server-v${VERSION}-linux.tar.gz"
  "stood-dub-server-v${VERSION}-windows.zip"
)

INSTALLER_LINUX_BIN="stood-dub-installer-v${VERSION}-linux-amd64"
if [[ "${SKIP_INSTALLER}" == "1" ]]; then
  echo "[4/4] Omitiendo compilación del instalador gráfico Linux (--skip-installer / STOOD_DUB_SKIP_INSTALLER=1)."
elif [[ -z "${GO_BIN}" ]]; then
  echo "[4/4] Go no encontrado en PATH ni en ~/.local/go/bin; omitiendo instalador gráfico Linux."
elif [[ -d "${INSTALLER_DIR}/cmd/stood-dub-installer" ]]; then
  echo "[4/4] Compilando instalador gráfico Linux (${INSTALLER_LINUX_BIN})..."
  LDFLAGS="-s -w"
  LDFLAGS+=" -X github.com/RealHemoglobin/stood/installer/internal/config.AppVersion=${VERSION}"
  LDFLAGS+=" -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultRepo=${REPO}"
  LDFLAGS+=" -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSExtensionID=${CWS_EXT_ID}"
  LDFLAGS+=" -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSURL=${CWS_URL}"
  (
    cd "${INSTALLER_DIR}"
    CGO_ENABLED=1 "${GO_BIN}" build -trimpath -ldflags "${LDFLAGS}" \
      -o "${OUT_DIR}/${INSTALLER_LINUX_BIN}" \
      ./cmd/stood-dub-installer
  )
  chmod +x "${OUT_DIR}/${INSTALLER_LINUX_BIN}"
  CHECKSUM_FILES+=("${INSTALLER_LINUX_BIN}")
else
  echo "[4/4] No se encontró ${INSTALLER_DIR}/cmd/stood-dub-installer; omitiendo instalador gráfico Linux."
fi

# Generar sumas SHA-256
(
  cd "${OUT_DIR}"
  sha256sum "${CHECKSUM_FILES[@]}" > SHA256SUMS.txt
)

echo ""
echo "[Stood Dub Release] Artefactos generados correctamente:"
ls -lh "${OUT_DIR}"
