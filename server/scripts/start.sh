#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
STATE_DIR="${XDG_STATE_HOME:-$HOME/.local/state}/stood-dub"
PID_FILE="${STATE_DIR}/server.pid"
LOG_FILE="${STATE_DIR}/server.log"
UNIT_FILE="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/stood-dub.service"

PORT="${STOOD_DUB_PORT:-8765}"
PROFILE="${STOOD_DUB_PROFILE:-cpu-fast}"
LOW_VRAM="${STOOD_DUB_LOW_VRAM:-auto}"
WHISPER_MODEL="${STOOD_DUB_WHISPER_MODEL:-small}"
IDLE_UNLOAD_SECONDS="${STOOD_DUB_IDLE_UNLOAD_SECONDS:-300}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --port)
      PORT="${2:?Falta valor para --port}"
      shift 2
      ;;
    --profile)
      PROFILE="${2:?Falta valor para --profile}"
      shift 2
      ;;
    --low-vram)
      LOW_VRAM="${2:?Falta valor para --low-vram}"
      shift 2
      ;;
    --whisper-model)
      WHISPER_MODEL="${2:?Falta valor para --whisper-model}"
      shift 2
      ;;
    --idle-unload-seconds)
      IDLE_UNLOAD_SECONDS="${2:?Falta valor para --idle-unload-seconds}"
      shift 2
      ;;
    --help|-h)
      echo "Uso: ./server/scripts/start.sh [--port 8765] [--profile cpu-fast] [--low-vram auto] [--whisper-model small] [--idle-unload-seconds 300]"
      exit 0
      ;;
    *)
      echo "Error: opción desconocida '$1'." >&2
      exit 2
      ;;
  esac
done

systemd_user_available() {
  command -v systemctl >/dev/null 2>&1 && systemctl --user show-environment >/dev/null 2>&1
}

check_health() {
  local url="http://127.0.0.1:${PORT}/health"
  if command -v curl >/dev/null 2>&1; then
    curl -fsS --max-time 2 "${url}" 2>/dev/null || return 1
  elif command -v wget >/dev/null 2>&1; then
    wget -qO- --timeout=2 "${url}" 2>/dev/null || return 1
  else
    return 1
  fi
}

wait_for_health() {
  local retries=20
  local i
  for ((i = 1; i <= retries; i++)); do
    if body="$(check_health)"; then
      echo "[Stood Dub] Servidor activo en http://127.0.0.1:${PORT}"
      echo "            ${body}"
      return 0
    fi
    sleep 0.5
  done
  echo "[Stood Dub] Aviso: /health no respondió en http://127.0.0.1:${PORT}/health" >&2
  return 1
}

if [[ -f "${UNIT_FILE}" ]] && systemd_user_available; then
  echo "[Stood Dub] Iniciando servicio systemd --user (stood-dub.service)..."
  systemctl --user start stood-dub.service
  wait_for_health || true
  exit 0
fi

mkdir -p "${STATE_DIR}"

if [[ -f "${PID_FILE}" ]]; then
  OLD_PID="$(cat "${PID_FILE}" 2>/dev/null || true)"
  if [[ -n "${OLD_PID}" ]] && kill -0 "${OLD_PID}" 2>/dev/null; then
    echo "[Stood Dub] El servidor ya está en ejecución (PID ${OLD_PID})."
    wait_for_health || true
    exit 0
  fi
  rm -f "${PID_FILE}"
fi

BIN="${SERVER_DIR}/.venv/bin/stood-dub-server"
if [[ ! -x "${BIN}" ]]; then
  echo "Error: no se encontró ${BIN}. Ejecuta primero ./server/scripts/install.sh." >&2
  exit 1
fi

echo "[Stood Dub] Arrancando servidor en segundo plano (perfil: ${PROFILE}, log: ${LOG_FILE})..."
nohup "${BIN}" \
  --host 127.0.0.1 \
  --port "${PORT}" \
  --profile "${PROFILE}" \
  --low-vram "${LOW_VRAM}" \
  --whisper-model "${WHISPER_MODEL}" \
  --idle-unload-seconds "${IDLE_UNLOAD_SECONDS}" \
  >> "${LOG_FILE}" 2>&1 < /dev/null &
SERVER_PID=$!
echo "${SERVER_PID}" > "${PID_FILE}"
echo "[Stood Dub] PID registrado: ${SERVER_PID}"

wait_for_health || true
