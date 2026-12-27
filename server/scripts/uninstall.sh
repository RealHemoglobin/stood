#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
STATE_DIR="${XDG_STATE_HOME:-$HOME/.local/state}/stood-dub"
UNIT_FILE="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/stood-dub.service"

REMOVE_VENV=0
PURGE_CACHE=0
ASSUME_YES=0

usage() {
  cat <<'EOF'
Uso: ./server/scripts/uninstall.sh [opciones]

Opciones:
  --remove-venv    Elimina server/.venv
  --purge-cache    Elimina también la caché de modelos de Hugging Face (irreversible)
  --yes            No pide confirmación interactiva
  --help           Muestra esta ayuda
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --remove-venv)
      REMOVE_VENV=1
      shift
      ;;
    --purge-cache)
      PURGE_CACHE=1
      shift
      ;;
    --yes|-y)
      ASSUME_YES=1
      shift
      ;;
    --help|-h)
      usage
      exit 0
      ;;
    *)
      echo "Error: opción desconocida '$1'." >&2
      usage >&2
      exit 2
      ;;
  esac
done

systemd_user_available() {
  command -v systemctl >/dev/null 2>&1 && systemctl --user show-environment >/dev/null 2>&1
}

"${SCRIPT_DIR}/stop.sh" || true

if [[ -f "${UNIT_FILE}" ]]; then
  if systemd_user_available; then
    systemctl --user disable stood-dub.service >/dev/null 2>&1 || true
  fi
  rm -f "${UNIT_FILE}"
  if systemd_user_available; then
    systemctl --user daemon-reload >/dev/null 2>&1 || true
  fi
  echo "[Stood Dub] Unidad eliminada: ${UNIT_FILE}"
fi

rm -f "${STATE_DIR}/server.pid"

if [[ -x "${SERVER_DIR}/.venv/bin/stood-dub-register-host" ]]; then
  "${SERVER_DIR}/.venv/bin/stood-dub-register-host" --unregister >/dev/null 2>&1 || true
fi

# Clean up any residual Native Messaging Host manifests and wrapper even if .venv is gone
for manifest_path in \
  "${HOME}/.config/google-chrome/NativeMessagingHosts/com.stood.dub_host.json" \
  "${HOME}/.config/chromium/NativeMessagingHosts/com.stood.dub_host.json" \
  "${HOME}/.config/BraveSoftware/Brave-Browser/NativeMessagingHosts/com.stood.dub_host.json" \
  "${HOME}/.config/microsoft-edge/NativeMessagingHosts/com.stood.dub_host.json" \
  "${XDG_DATA_HOME:-$HOME/.local/share}/stood-dub/stood-dub-native-host.sh"; do
  if [[ -f "${manifest_path}" ]]; then
    rm -f "${manifest_path}"
    echo "[Stood Dub] Eliminado: ${manifest_path}"
  fi
done

if [[ "${REMOVE_VENV}" -eq 0 && "${ASSUME_YES}" -eq 0 && -t 0 && -d "${SERVER_DIR}/.venv" ]]; then
  read -r -p "¿Eliminar también el entorno virtual ${SERVER_DIR}/.venv? [s/N] " reply
  case "${reply:-N}" in
    [sS]|[sS][iI]|[yY]|[yY][eE][sS])
      REMOVE_VENV=1
      ;;
  esac
fi

if [[ "${REMOVE_VENV}" -eq 1 && -d "${SERVER_DIR}/.venv" ]]; then
  rm -rf "${SERVER_DIR}/.venv"
  echo "[Stood Dub] Entorno virtual eliminado: ${SERVER_DIR}/.venv"
fi

if [[ "${PURGE_CACHE}" -eq 1 ]]; then
  HF_HUB_DIR="${HF_HOME:-$HOME/.cache/huggingface}/hub"
  for pattern in \
    "models--neuphonic--neutts-mini-1" \
    "models--Systran--faster-whisper-*" \
    "models--mobiuslabsgmbh--faster-whisper-*" \
    "models--michaelfeil--ct2fast-opus-mt-*" \
    "models--ooeoeo--opus-mt-*" \
    "models--craftwise--ct2-opus-mt-*" \
    "models--ilsp--opus-mt-*" \
    "models--Qwen--Qwen3-4B-GGUF" \
    "models--Qwen--Qwen2.5-7B-Instruct-GGUF" \
    "models--Qwen--Qwen3-TTS-*"; do
    rm -rf "${HF_HUB_DIR}"/${pattern}
  done
  echo "[Stood Dub] Caché de modelos eliminada en ${HF_HUB_DIR}."
else
  echo "[Stood Dub] Caché de modelos conservada en ${HF_HOME:-$HOME/.cache/huggingface}/hub."
fi

echo "[Stood Dub] Desinstalación completada."
