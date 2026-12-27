#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
EXTENSION_DIR="${ROOT_DIR}/extension"
SERVER_DIR="${ROOT_DIR}/server"
ANDROID_NEUTTS_DIR="${ROOT_DIR}/android/app/src/main/assets/neutts"
INSTALLER_DIR="${ROOT_DIR}/installer"
OUT_DIR="${ROOT_DIR}/dist-release"

SKIP_INSTALLER="${STOOD_DUB_SKIP_INSTALLER:-0}"
ALLOW_MISSING_NEUTTS="${STOOD_DUB_ALLOW_MISSING_NEUTTS:-0}"
REPO="${STOOD_DUB_REPO:-RealHemoglobin/stood}"
CWS_EXT_ID="${STOOD_DUB_CWS_EXTENSION_ID:-}"
CWS_URL="${STOOD_DUB_CWS_URL:-}"
NEUTTS_DIR="${STOOD_DUB_NEUTTS_DIR:-}"
VERSION=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-installer)
      SKIP_INSTALLER="1"
      shift
      ;;
    --allow-missing-neutts)
      ALLOW_MISSING_NEUTTS="1"
      shift
      ;;
    --cws-extension-id)
      CWS_EXT_ID="${2:-}"
      shift 2
      ;;
    --cws-url)
      CWS_URL="${2:-}"
      shift 2
      ;;
    --repo)
      REPO="${2:-}"
      shift 2
      ;;
    --neutts-dir)
      NEUTTS_DIR="${2:-}"
      shift 2
      ;;
    -h|--help)
      echo "Uso: $0 [--skip-installer] [--allow-missing-neutts] [--cws-extension-id <ID>] [--cws-url <URL>] [--repo <owner/repo>] [--neutts-dir <dir>] [VERSION]"
      exit 0
      ;;
    *)
      if [[ -z "${VERSION}" ]]; then
        VERSION="$1"
        shift
      else
        echo "Error: argumento inesperado '$1'." >&2
        exit 2
      fi
      ;;
  esac
done

if [[ -z "${VERSION}" ]]; then
  VERSION="$(python3 -c 'import json; print(json.load(open("'"${EXTENSION_DIR}"'/public/manifest.json"))["version"])')"
fi

if [[ -n "${CWS_EXT_ID}" ]] && ! [[ "${CWS_EXT_ID}" =~ ^[a-p]{32}$ ]]; then
  echo "Error: CWS_EXTENSION_ID debe tener 32 caracteres entre 'a' y 'p' (recibido: '${CWS_EXT_ID}')." >&2
  exit 2
fi

GO_BIN=""
if command -v go >/dev/null 2>&1; then
  GO_BIN="$(command -v go)"
elif [[ -x "${HOME}/.local/go/bin/go" ]]; then
  GO_BIN="${HOME}/.local/go/bin/go"
fi

echo "[Stood Dub Release] Construyendo artefactos v${VERSION} en ${OUT_DIR}..."

STAGE_DIR="$(mktemp -d)"
trap 'rm -rf "${STAGE_DIR}"' EXIT

# Preservar el instalador Windows si ya existía en dist-release/
INSTALLER_WIN_BIN="stood-dub-installer-v${VERSION}-windows-amd64.exe"
SAVED_WIN_INSTALLER=""
if [[ -f "${OUT_DIR}/${INSTALLER_WIN_BIN}" ]]; then
  SAVED_WIN_INSTALLER="${STAGE_DIR}/${INSTALLER_WIN_BIN}"
  cp "${OUT_DIR}/${INSTALLER_WIN_BIN}" "${SAVED_WIN_INSTALLER}"
  echo "[Stood Dub Release] Conservando instalador Windows existente: ${INSTALLER_WIN_BIN}"
fi

rm -rf "${OUT_DIR}"
mkdir -p "${OUT_DIR}"

if [[ -n "${SAVED_WIN_INSTALLER}" && -f "${SAVED_WIN_INSTALLER}" ]]; then
  cp "${SAVED_WIN_INSTALLER}" "${OUT_DIR}/${INSTALLER_WIN_BIN}"
fi

# 1. Extensión Chromium (.zip listo para Chrome Web Store)
echo "[1/4] Validando y empaquetando extensión Chromium..."
if [[ ! -x "${EXTENSION_DIR}/node_modules/.bin/tsc" || -f "${EXTENSION_DIR}/node_modules/.bin/tsc.cmd" ]]; then
  echo "[1/4] Instalando dependencias de la extensión para Linux (npm ci)..."
  (cd "${EXTENSION_DIR}" && npm ci)
fi
(cd "${EXTENSION_DIR}" && npm run package)
EXT_ZIP="${EXTENSION_DIR}/release/stood-dub-extension-v${VERSION}.zip"
if [[ ! -f "${EXT_ZIP}" ]]; then
  echo "Error: no se encontró el artefacto esperado ${EXT_ZIP}." >&2
  exit 1
fi
cp "${EXT_ZIP}" "${OUT_DIR}/stood-dub-extension-v${VERSION}.zip"

# 2. Preparar copia limpia del servidor + NeuTTS Mini 1
SERVER_PKG_ROOT="${STAGE_DIR}/stood-dub-server-v${VERSION}"
mkdir -p "${SERVER_PKG_ROOT}"

STOOD_DUB_NEUTTS_DIR="${NEUTTS_DIR}" \
python3 - "${SERVER_DIR}" "${SERVER_PKG_ROOT}" "${CWS_EXT_ID}" "${ANDROID_NEUTTS_DIR}" "${ALLOW_MISSING_NEUTTS}" <<'PY'
import os
import re
import shutil
import sys
from pathlib import Path

src_dir = Path(sys.argv[1])
dst_dir = Path(sys.argv[2])
cws_id = sys.argv[3].strip()
android_neutts_dir = Path(sys.argv[4])
allow_missing_neutts = sys.argv[5].strip() == "1"

NEUTTS_FILES = (
    "neutts-backbone-q8_0.gguf",
    "neutts-decoder-q8_0.gguf",
    "neutts-voice-encoder-q8_0.gguf",
)

EXCLUDE_DIRS = {
    ".venv",
    "benchmarks",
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
    dirs[:] = sorted(
        d
        for d in dirs
        if d not in EXCLUDE_DIRS
        and not d.startswith(".venv")
        and not d.endswith(".egg-info")
    )
    target_root = dst_dir / rel_root
    target_root.mkdir(parents=True, exist_ok=True)
    for name in sorted(files):
        if name in {".DS_Store", "Thumbs.db"} or Path(name).suffix.lower() in EXCLUDE_EXTS:
            continue
        src_file = Path(root) / name
        dst_file = target_root / name
        shutil.copy2(src_file, dst_file)

# Bundle NeuTTS Mini 1 GGUF files so end users never need Hugging Face auth/login.
neutts_candidates = []
env_neutts = os.environ.get("STOOD_DUB_NEUTTS_DIR", "").strip()
if env_neutts:
    neutts_candidates.append(Path(env_neutts))
neutts_candidates.extend([
    src_dir / "models" / "neutts",
    android_neutts_dir,
])
neutts_source = next(
    (cand for cand in neutts_candidates if cand.is_dir() and all((cand / f).is_file() for f in NEUTTS_FILES)),
    None,
)
if neutts_source is not None:
    bundled_dst = dst_dir / "models" / "neutts"
    bundled_dst.mkdir(parents=True, exist_ok=True)
    for fname in NEUTTS_FILES:
        shutil.copy2(neutts_source / fname, bundled_dst / fname)
    print(f"[Stood Dub Release] Empaquetado NeuTTS Mini 1 desde {neutts_source}")
elif allow_missing_neutts:
    print("[Stood Dub Release] AVISO: NeuTTS Mini 1 no encontrado localmente (--allow-missing-neutts).", file=sys.stderr)
else:
    raise SystemExit(
        "Error: no se encontraron los 3 archivos GGUF de NeuTTS Mini 1 "
        "(neutts-backbone-q8_0.gguf, neutts-decoder-q8_0.gguf, neutts-voice-encoder-q8_0.gguf) "
        "en STOOD_DUB_NEUTTS_DIR, server/models/neutts/ ni android/app/src/main/assets/neutts/."
    )

# Optionally bake the Chrome Web Store ID into the release packages without touching git files.
if cws_id:
    replacements = [
        (dst_dir / "src" / "stood_dub" / "native_host_register.py", r'DEFAULT_CWS_EXTENSION_ID = "[^"]*"', f'DEFAULT_CWS_EXTENSION_ID = "{cws_id}"'),
        (dst_dir / "scripts" / "install.sh", r'DEFAULT_CWS_EXTENSION_ID="[^"]*"', f'DEFAULT_CWS_EXTENSION_ID="{cws_id}"'),
        (dst_dir / "scripts" / "install.ps1", r'\$DefaultCwsExtensionId = "[^"]*"', f'$DefaultCwsExtensionId = "{cws_id}"'),
    ]
    for path, pattern, repl in replacements:
        if path.is_file():
            content = path.read_text(encoding="utf-8")
            updated = re.sub(pattern, repl, content, count=1)
            path.write_text(updated, encoding="utf-8")
PY

chmod +x "${SERVER_PKG_ROOT}/scripts/"*.sh

echo "[2/4] Empaquetando servidor Linux (.tar.gz) y Windows (.zip)..."
LINUX_TAR="${OUT_DIR}/stood-dub-server-v${VERSION}-linux.tar.gz"
tar -czf "${LINUX_TAR}" -C "${STAGE_DIR}" "stood-dub-server-v${VERSION}"

WINDOWS_ZIP="${OUT_DIR}/stood-dub-server-v${VERSION}-windows.zip"
python3 - "${STAGE_DIR}/stood-dub-server-v${VERSION}" "${WINDOWS_ZIP}" <<'PY'
import os
import sys
import zipfile
from pathlib import Path

src = Path(sys.argv[1])
dst = Path(sys.argv[2])
folder_name = src.name

with zipfile.ZipFile(dst, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
    for root, dirs, files in os.walk(src):
        dirs.sort()
        for name in sorted(files):
            full = Path(root) / name
            rel = Path(folder_name) / full.relative_to(src)
            zf.write(full, rel.as_posix())
PY

# 3. Compilar instaladores gráficos (Linux nativo + cross-compile Windows si mingw-w64 está instalado)
INSTALLER_LINUX_BIN="stood-dub-installer-v${VERSION}-linux-amd64"
if [[ "${SKIP_INSTALLER}" == "1" ]]; then
  echo "[3/4] Omitiendo compilación de instaladores gráficos (--skip-installer / STOOD_DUB_SKIP_INSTALLER=1)."
elif [[ -z "${GO_BIN}" ]]; then
  echo "[3/4] Go no encontrado en PATH ni en ~/.local/go/bin; omitiendo instaladores gráficos."
elif [[ -d "${INSTALLER_DIR}/cmd/stood-dub-installer" ]]; then
  COMMON_LDFLAGS="-s -w"
  COMMON_LDFLAGS+=" -X github.com/RealHemoglobin/stood/installer/internal/config.AppVersion=${VERSION}"
  COMMON_LDFLAGS+=" -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultRepo=${REPO}"
  if [[ -n "${CWS_EXT_ID}" ]]; then
    COMMON_LDFLAGS+=" -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSExtensionID=${CWS_EXT_ID}"
  fi
  if [[ -n "${CWS_URL}" ]]; then
    COMMON_LDFLAGS+=" -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSURL=${CWS_URL}"
  fi

  echo "[3/4] Validando y compilando instalador gráfico Linux (${INSTALLER_LINUX_BIN})..."
  (
    cd "${INSTALLER_DIR}"
    CGO_ENABLED=1 "${GO_BIN}" vet ./...
    CGO_ENABLED=1 "${GO_BIN}" test ./internal/...
    CGO_ENABLED=1 "${GO_BIN}" build -trimpath -ldflags "${COMMON_LDFLAGS}" \
      -o "${OUT_DIR}/${INSTALLER_LINUX_BIN}" \
      ./cmd/stood-dub-installer
  )
  chmod +x "${OUT_DIR}/${INSTALLER_LINUX_BIN}"

  if command -v x86_64-w64-mingw32-gcc >/dev/null 2>&1; then
    echo "[3/4] Cross-compilando instalador gráfico Windows (${INSTALLER_WIN_BIN}) con mingw-w64..."
    (
      cd "${INSTALLER_DIR}"
      GOOS=windows GOARCH=amd64 CGO_ENABLED=1 CC=x86_64-w64-mingw32-gcc \
        "${GO_BIN}" build -trimpath -ldflags "-H=windowsgui ${COMMON_LDFLAGS}" \
        -o "${OUT_DIR}/${INSTALLER_WIN_BIN}" \
        ./cmd/stood-dub-installer
    )
  else
    echo "[3/4] AVISO: x86_64-w64-mingw32-gcc no encontrado; se omite cross-compile de ${INSTALLER_WIN_BIN}."
    echo "      Para compilar también el .exe desde Linux instala: sudo apt install -y mingw-w64"
  fi
else
  echo "[3/4] No se encontró ${INSTALLER_DIR}/cmd/stood-dub-installer; omitiendo instaladores gráficos."
fi

# 4. Generar SHA256SUMS.txt unificado (mismo orden que build-release.ps1)
echo "[4/4] Generando SHA256SUMS.txt..."
ORDERED_CANDIDATES=(
  "${INSTALLER_WIN_BIN}"
  "${INSTALLER_LINUX_BIN}"
  "stood-dub-extension-v${VERSION}.zip"
  "stood-dub-server-v${VERSION}-linux.tar.gz"
  "stood-dub-server-v${VERSION}-windows.zip"
)

CHECKSUM_FILES=()
for name in "${ORDERED_CANDIDATES[@]}"; do
  if [[ -f "${OUT_DIR}/${name}" ]]; then
    CHECKSUM_FILES+=("${name}")
  fi
done

(
  cd "${OUT_DIR}"
  sha256sum "${CHECKSUM_FILES[@]}" > SHA256SUMS.txt
)

echo ""
echo "[Stood Dub Release] Artefactos generados correctamente:"
ls -lh "${OUT_DIR}"
echo ""
echo "SHA256SUMS.txt:"
cat "${OUT_DIR}/SHA256SUMS.txt"
