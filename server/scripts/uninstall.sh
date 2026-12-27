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

rm -f "${STATE_DIR}/server.pid" "${STATE_DIR}/server.log"
rmdir "${STATE_DIR}" 2>/dev/null || true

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
  STOOD_MODEL_PATTERNS=(
    "models--neuphonic--neutts-mini-1"
    "models--Systran--faster-whisper-*"
    "models--mobiuslabsgmbh--faster-whisper-*"
    "models--michaelfeil--ct2fast-opus-mt-*"
    "models--ooeoeo--opus-mt-*"
    "models--craftwise--ct2-opus-mt-*"
    "models--ilsp--opus-mt-*"
    "models--Qwen--Qwen3-4B-GGUF"
    "models--Qwen--Qwen2.5-7B-Instruct-GGUF"
    "models--Qwen--Qwen3-8B-GGUF"
    "models--Qwen--Qwen3-TTS-*"
    "models--ResembleAI--chatterbox"
  )
  for pattern in "${STOOD_MODEL_PATTERNS[@]}"; do
    rm -rf "${HF_HUB_DIR}"/${pattern}
  done

  # huggingface_hub >= 1.x stores weights in a shared content-addressed pool
  # under hub/blobs/<2-hex>/<hash> with <hash>.refs listing owning models.
  # Remove only blobs referenced exclusively by Stood Dub models.
  HF_BLOBS_DIR="${HF_HUB_DIR}/blobs"
  if [[ -d "${HF_BLOBS_DIR}" ]]; then
    is_stood_blob_ref() {
      local ref_line="$1"
      local model_dir="${ref_line%%/*}"
      local pat
      for pat in "${STOOD_MODEL_PATTERNS[@]}"; do
        # shellcheck disable=SC2053
        if [[ "${model_dir}" == ${pat} ]]; then
          return 0
        fi
      done
      return 1
    }

    shopt -s nullglob
    for refs_file in "${HF_BLOBS_DIR}"/*/*.refs; do
      has_ref=0
      all_stood=1
      while IFS= read -r line || [[ -n "${line}" ]]; do
        line="${line%$'\r'}"
        [[ -z "${line}" ]] && continue
        has_ref=1
        if ! is_stood_blob_ref "${line}"; then
          all_stood=0
          break
        fi
      done < "${refs_file}"

      if [[ "${has_ref}" -eq 1 && "${all_stood}" -eq 1 ]]; then
        blob_base="${refs_file%.refs}"
        rm -f "${blob_base}" "${refs_file}" "${blob_base}.lock"
      fi
    done
    for sub in "${HF_BLOBS_DIR}"/*; do
      [[ -d "${sub}" ]] && rmdir "${sub}" 2>/dev/null || true
    done
    shopt -u nullglob
  fi

  echo "[Stood Dub] Caché de modelos eliminada en ${HF_HUB_DIR}."
else
  echo "[Stood Dub] Caché de modelos conservada en ${HF_HOME:-$HOME/.cache/huggingface}/hub."
fi

echo "[Stood Dub] Desinstalación completada."
