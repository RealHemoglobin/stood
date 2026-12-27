#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
BIN="${SERVER_DIR}/.venv/bin/stood-dub-register-host"
PYTHON_BIN="${SERVER_DIR}/.venv/bin/python"

if [[ -x "${BIN}" ]]; then
  exec "${BIN}" "$@"
elif [[ -x "${PYTHON_BIN}" ]]; then
  exec "${PYTHON_BIN}" -m stood_dub.native_host_register "$@"
elif command -v uv >/dev/null 2>&1; then
  cd "${SERVER_DIR}"
  exec uv run --no-sync stood-dub-register-host "$@"
else
  echo "Error: no se encontró el entorno virtual en ${SERVER_DIR}/.venv." >&2
  echo "Ejecuta primero ./server/scripts/install.sh." >&2
  exit 1
fi
