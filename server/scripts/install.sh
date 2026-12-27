#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
STATE_DIR="${XDG_STATE_HOME:-$HOME/.local/state}/stood-dub"
UNIT_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user"
UNIT_FILE="${UNIT_DIR}/stood-dub.service"

# ID oficial de Chrome Web Store (32 caracteres a-p).
# Puede sobrescribirse mediante la variable de entorno STOOD_DUB_CWS_EXTENSION_ID.
DEFAULT_CWS_EXTENSION_ID="hagifkhmcbjidpbpakoakenodaedcpkb"
STOOD_DUB_CWS_EXTENSION_ID="${STOOD_DUB_CWS_EXTENSION_ID:-$DEFAULT_CWS_EXTENSION_ID}"

SKIP_MODELS=0
NO_SERVICE=0
NO_TRANSLATION_PAIR=0
PROFILE="auto"
PROFILE_EXPLICIT=0
LOW_VRAM="auto"
WHISPER_MODEL="small"
PORT="8765"
IDLE_UNLOAD_SECONDS="300"
ASSUME_YES=0
LANG_PAIRS=()
EXTENSION_IDS=()

TORCH_INDEX_URL="${STOOD_DUB_TORCH_INDEX_URL:-https://download.pytorch.org/whl/cu124}"
LLAMA_CPP_INDEX_URL="${STOOD_DUB_LLAMA_CPP_INDEX_URL:-https://abetlen.github.io/llama-cpp-python/whl/cu124}"

usage() {
  cat <<'EOF'
Uso: ./server/scripts/install.sh [opciones]

Opciones:
  --profile <perfil>            auto | cpu-fast | gpu-balanced | gpu-quality (por defecto: auto)
  --low-vram <modo>             auto | on | off (por defecto: auto)
  --skip-models                 Omite la predescarga de modelos (se descargarán al primer uso)
  --no-service                  No registra ni arranca el servicio systemd --user
  --whisper-model <tamaño>      tiny | base | small (solo perfil cpu-fast; por defecto: small)
  --lang-pair <src:tgt>         Par de traducción inicial (repetible; por defecto: en:es)
  --no-translation-pair         No descarga ningún par de traducción inicial
  --port <puerto>               Puerto local en 127.0.0.1 (por defecto: 8765)
  --idle-unload-seconds <seg>   Segundos en reposo antes de liberar RAM (por defecto: 300; 0 desactiva)
  --extension-id <ID>           ID de la extensión Chromium para registrar Native Messaging (repetible)
  --yes                         Modo no interactivo (acepta opciones por defecto)
  --help                        Muestra esta ayuda
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --profile)
      PROFILE="${2:?Falta valor para --profile}"
      PROFILE_EXPLICIT=1
      shift 2
      ;;
    --low-vram)
      LOW_VRAM="${2:?Falta valor para --low-vram}"
      shift 2
      ;;
    --skip-models)
      SKIP_MODELS=1
      shift
      ;;
    --no-service)
      NO_SERVICE=1
      shift
      ;;
    --no-translation-pair)
      NO_TRANSLATION_PAIR=1
      shift
      ;;
    --whisper-model)
      WHISPER_MODEL="${2:?Falta valor para --whisper-model}"
      shift 2
      ;;
    --lang-pair)
      LANG_PAIRS+=("${2:?Falta valor para --lang-pair}")
      shift 2
      ;;
    --port)
      PORT="${2:?Falta valor para --port}"
      shift 2
      ;;
    --idle-unload-seconds)
      IDLE_UNLOAD_SECONDS="${2:?Falta valor para --idle-unload-seconds}"
      shift 2
      ;;
    --extension-id)
      EXTENSION_IDS+=("${2:?Falta valor para --extension-id}")
      shift 2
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

case "${PROFILE}" in
  auto|cpu-fast|gpu-balanced|gpu-quality) ;;
  *)
    echo "Error: --profile debe ser auto, cpu-fast, gpu-balanced o gpu-quality (recibido: '${PROFILE}')." >&2
    exit 2
    ;;
esac

case "${LOW_VRAM}" in
  auto|on|off) ;;
  *)
    echo "Error: --low-vram debe ser auto, on o off (recibido: '${LOW_VRAM}')." >&2
    exit 2
    ;;
esac

case "${WHISPER_MODEL}" in
  tiny|base|small) ;;
  *)
    echo "Error: --whisper-model debe ser tiny, base o small (recibido: '${WHISPER_MODEL}')." >&2
    exit 2
    ;;
esac

if [[ "$(uname -s)" != "Linux" ]]; then
  echo "Aviso: este instalador está pensado para Linux. En Windows usa server\\scripts\\install.bat." >&2
fi

export PATH="${HOME}/.local/bin:${HOME}/.cargo/bin:${PATH}"

ensure_uv() {
  if command -v uv >/dev/null 2>&1; then
    echo "[Stood Dub] uv encontrado: $(command -v uv)"
    return 0
  fi

  echo "[Stood Dub] Instalando uv (gestor rápido de Python)..."
  if command -v curl >/dev/null 2>&1; then
    curl -LsSf https://astral.sh/uv/install.sh | sh
  elif command -v wget >/dev/null 2>&1; then
    wget -qO- https://astral.sh/uv/install.sh | sh
  else
    echo "Error: se necesita curl o wget para instalar uv automáticamente." >&2
    echo "Instala uv manualmente desde https://docs.astral.sh/uv/ y vuelve a ejecutar este script." >&2
    exit 1
  fi

  export PATH="${HOME}/.local/bin:${HOME}/.cargo/bin:${PATH}"
  if ! command -v uv >/dev/null 2>&1; then
    echo "Error: uv se instaló pero no se encuentra en PATH. Añade ~/.local/bin a tu PATH." >&2
    exit 1
  fi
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
      echo "            Respuesta /health: ${body}"
      return 0
    fi
    sleep 0.5
  done
  echo "[Stood Dub] Aviso: /health no respondió en el tiempo esperado (http://127.0.0.1:${PORT}/health)." >&2
  return 1
}

systemd_user_available() {
  command -v systemctl >/dev/null 2>&1 && systemctl --user show-environment >/dev/null 2>&1
}

profile_disk_estimate() {
  case "$1" in
    gpu-quality)  echo "~7.5 GB" ;;
    gpu-balanced) echo "~4.5 GB" ;;
    *)            echo "~0.8 GB" ;;
  esac
}

detect_hardware_profile() {
  DETECTED_GPU_NAME=""
  DETECTED_GPU_VRAM_MB=0
  RECOMMENDED_PROFILE="cpu-fast"

  if command -v nvidia-smi >/dev/null 2>&1; then
    local smi_out
    if smi_out="$(nvidia-smi --query-gpu=name,memory.total --format=csv,noheader,nounits 2>/dev/null)"; then
      local best_vram=0
      local best_name=""
      while IFS= read -r line; do
        [[ -z "${line// }" ]] && continue
        local name="${line%,*}"
        local mem="${line##*,}"
        name="$(echo "${name}" | sed 's/^[[:space:]]*//;s/[[:space:]]*$//')"
        mem="$(echo "${mem}" | sed 's/^[[:space:]]*//;s/[[:space:]]*$//' | cut -d. -f1)"
        if [[ "${mem}" =~ ^[0-9]+$ ]] && (( mem > best_vram )); then
          best_vram="${mem}"
          best_name="${name}"
        fi
      done <<< "${smi_out}"
      if (( best_vram > 0 )); then
        DETECTED_GPU_NAME="${best_name}"
        DETECTED_GPU_VRAM_MB="${best_vram}"
        if (( best_vram >= 12288 )); then
          RECOMMENDED_PROFILE="gpu-quality"
        elif (( best_vram >= 6144 )); then
          RECOMMENDED_PROFILE="gpu-balanced"
        fi
      fi
    fi
  fi
}

detect_hardware_profile

if [[ "${DETECTED_GPU_VRAM_MB}" -gt 0 ]]; then
  DETECTED_VRAM_GB=$(( (DETECTED_GPU_VRAM_MB + 512) / 1024 ))
  echo "[Stood Dub] Hardware detectado: ${DETECTED_GPU_NAME} (~${DETECTED_VRAM_GB} GB VRAM) → recomendado: ${RECOMMENDED_PROFILE} ($(profile_disk_estimate "${RECOMMENDED_PROFILE}"))"
else
  echo "[Stood Dub] Hardware detectado: sin GPU NVIDIA compatible → recomendado: cpu-fast (~0.8 GB)"
fi

if [[ "${PROFILE}" == "auto" ]]; then
  PROFILE="${RECOMMENDED_PROFILE}"
  if [[ "${PROFILE_EXPLICIT}" -eq 0 ]] && [[ "${ASSUME_YES}" -eq 0 ]] && [[ -t 0 ]]; then
    echo ""
    echo "Selecciona el perfil de instalación:"
    echo "  1) cpu-fast      (~0.8 GB) — Ligero, 100 % CPU sin PyTorch"
    echo "  2) gpu-balanced  (~4.5 GB) — NVIDIA 6–8 GB VRAM (STT/traducción GPU + NeuTTS Mini 1)"
    echo "  3) gpu-quality   (~7.5 GB) — NVIDIA 12+ GB VRAM (STT/traducción GPU + NeuTTS Mini 1)"
    default_choice=1
    case "${RECOMMENDED_PROFILE}" in
      gpu-balanced) default_choice=2 ;;
      gpu-quality)  default_choice=3 ;;
    esac
    read -r -p "Opción [${default_choice}]: " prof_reply
    case "${prof_reply:-${default_choice}}" in
      1|cpu-fast)     PROFILE="cpu-fast" ;;
      2|gpu-balanced) PROFILE="gpu-balanced" ;;
      3|gpu-quality)  PROFILE="gpu-quality" ;;
      *)
        echo "[Stood Dub] Opción no reconocida; usando recomendado: ${RECOMMENDED_PROFILE}"
        PROFILE="${RECOMMENDED_PROFILE}"
        ;;
    esac
  fi
fi

echo "[Stood Dub] Perfil seleccionado: ${PROFILE} (espacio estimado en disco: $(profile_disk_estimate "${PROFILE}"), low-vram: ${LOW_VRAM})"

ensure_uv

echo "[Stood Dub] Sincronizando entorno Python en ${SERVER_DIR} (perfil: ${PROFILE})..."
cd "${SERVER_DIR}"
if [[ -f "${SERVER_DIR}/uv.lock" ]]; then
  uv sync --frozen || uv sync
else
  uv sync
fi
if [[ "${PROFILE}" != "cpu-fast" ]]; then
  echo "[Stood Dub] Instalando PyTorch CUDA 12.4 + librerías CUDA..."
  uv pip install --extra-index-url "${TORCH_INDEX_URL}" "torch>=2.4" "nvidia-cublas-cu12>=12.4" "nvidia-cudnn-cu12>=9.1"
  echo "[Stood Dub] Instalando llama-cpp-python (rueda precompilada CUDA 12.4)..."
  uv pip install --extra-index-url "${LLAMA_CPP_INDEX_URL}" --only-binary llama-cpp-python "llama-cpp-python>=0.3"
  echo "[Stood Dub] Verificando imports GPU y soporte CUDA..."
  uv run --no-sync python -c "import torch, llama_cpp; print('GPU imports OK | torch=' + torch.__version__ + ' | cuda=' + str(torch.cuda.is_available())); assert torch.cuda.is_available(), 'PyTorch sin soporte CUDA (torch.cuda.is_available() == False)'"
fi

if [[ "${SKIP_MODELS}" -eq 0 ]]; then
  if [[ "${PROFILE}" == "cpu-fast" ]]; then
    MODEL_ARGS=(--whisper-model "${WHISPER_MODEL}")
    if [[ "${NO_TRANSLATION_PAIR}" -eq 1 ]]; then
      MODEL_ARGS+=(--no-translation-pair)
    elif [[ ${#LANG_PAIRS[@]} -gt 0 ]]; then
      for pair in "${LANG_PAIRS[@]}"; do
        MODEL_ARGS+=(--lang-pair "${pair}")
      done
    fi

    echo "[Stood Dub] Comprobando y descargando modelos locales (CPU)..."
    set +e
    uv run --no-sync stood-dub-models "${MODEL_ARGS[@]}"
    MODEL_EXIT=$?
    set -e

    if [[ "${MODEL_EXIT}" -eq 3 ]]; then
      echo "[Stood Dub] La instalación del entorno continúa, pero falta aceptar la licencia de neuphonic/neutts-mini-1 en Hugging Face." >&2
      echo "            Cuando la aceptes y ejecutes 'hf auth login' (o definas HF_TOKEN), lanza:" >&2
      echo "            cd \"${SERVER_DIR}\" && uv run --no-sync stood-dub-models --skip-whisper --no-translation-pair" >&2
    elif [[ "${MODEL_EXIT}" -ne 0 ]]; then
      echo "[Stood Dub] Aviso: algún modelo no pudo descargarse ahora (código ${MODEL_EXIT}). Se descargará bajo demanda al primer uso." >&2
    fi
  else
    echo "[Stood Dub] Comprobando y descargando modelos para perfil '${PROFILE}' (STT/traducción GPU anónimos + NeuTTS Mini 1)..."
    set +e
    uv run --no-sync stood-dub-models --profile "${PROFILE}"
    MODEL_EXIT=$?
    set -e
    if [[ "${MODEL_EXIT}" -eq 3 ]]; then
      echo "[Stood Dub] Falta aceptar la licencia de neuphonic/neutts-mini-1 en Hugging Face (o copiar los GGUF locales en server/models/neutts/)." >&2
    elif [[ "${MODEL_EXIT}" -ne 0 ]]; then
      echo "[Stood Dub] Aviso: algún modelo no pudo descargarse ahora (código ${MODEL_EXIT}). Puedes reintentar con: uv run --no-sync stood-dub-models --profile ${PROFILE}" >&2
    fi
  fi
else
  echo "[Stood Dub] Predescarga de modelos omitida (--skip-models)."
fi

INSTALL_SERVICE=0
if [[ "${NO_SERVICE}" -eq 0 ]]; then
  if [[ "${ASSUME_YES}" -eq 1 ]] || [[ ! -t 0 ]]; then
    INSTALL_SERVICE=1
  else
    read -r -p "¿Registrar y arrancar el servicio en segundo plano systemd --user? [S/n] " reply
    case "${reply:-S}" in
      [sS]|[sS][iI]|[yY]|[yY][eE][sS]|"")
        INSTALL_SERVICE=1
        ;;
      *)
        INSTALL_SERVICE=0
        ;;
    esac
  fi
fi

mkdir -p "${STATE_DIR}"

if [[ "${INSTALL_SERVICE}" -eq 1 ]]; then
  if systemd_user_available; then
    mkdir -p "${UNIT_DIR}"
    cat > "${UNIT_FILE}" <<EOF
[Unit]
Description=Stood Dub Local Streaming Server (${PROFILE})
After=network.target

[Service]
Type=simple
WorkingDirectory=${SERVER_DIR}
Environment="STOOD_DUB_HOST=127.0.0.1"
Environment="STOOD_DUB_PORT=${PORT}"
Environment="STOOD_DUB_PROFILE=${PROFILE}"
Environment="STOOD_DUB_LOW_VRAM=${LOW_VRAM}"
Environment="STOOD_DUB_WHISPER_MODEL=${WHISPER_MODEL}"
Environment="STOOD_DUB_IDLE_UNLOAD_SECONDS=${IDLE_UNLOAD_SECONDS}"
Environment="PYTHONUNBUFFERED=1"
ExecStart="${SERVER_DIR}/.venv/bin/stood-dub-server" --host 127.0.0.1 --port ${PORT} --profile ${PROFILE} --low-vram ${LOW_VRAM} --whisper-model ${WHISPER_MODEL} --idle-unload-seconds ${IDLE_UNLOAD_SECONDS}
Restart=on-failure
RestartSec=3

[Install]
WantedBy=default.target
EOF

    echo "[Stood Dub] Unidad creada en ${UNIT_FILE}"
    systemctl --user daemon-reload
    systemctl --user enable stood-dub.service
    systemctl --user restart stood-dub.service
    wait_for_health || true
  else
    echo "[Stood Dub] Aviso: no se detectó sesión activa de systemd --user. Reiniciando en segundo plano con start.sh..."
    "${SCRIPT_DIR}/stop.sh" || true
    "${SCRIPT_DIR}/start.sh" --port "${PORT}" --profile "${PROFILE}" --low-vram "${LOW_VRAM}" --whisper-model "${WHISPER_MODEL}" --idle-unload-seconds "${IDLE_UNLOAD_SECONDS}"
  fi
else
  echo "[Stood Dub] Servicio no registrado (--no-service o decisión del usuario)."
  echo "            Para iniciarlo manualmente: ${SCRIPT_DIR}/start.sh"
fi

if [[ -n "${STOOD_DUB_CWS_EXTENSION_ID}" ]]; then
  EXTENSION_IDS=("${STOOD_DUB_CWS_EXTENSION_ID}" "${EXTENSION_IDS[@]}")
fi

if [[ ${#EXTENSION_IDS[@]} -gt 0 ]]; then
  REGISTER_ARGS=()
  for ext_id in "${EXTENSION_IDS[@]}"; do
    REGISTER_ARGS+=(--extension-id "${ext_id}")
  done
  echo "[Stood Dub] Registrando Native Messaging Host para control desde la extensión..."
  "${SCRIPT_DIR}/register-native-host.sh" "${REGISTER_ARGS[@]}" || \
    echo "[Stood Dub] Aviso: no se pudo registrar el Native Messaging Host. Puedes reintentar con: ${SCRIPT_DIR}/register-native-host.sh <EXTENSION_ID>" >&2
else
  echo ""
  echo "[Stood Dub] Nota: no se indicó --extension-id ni hay STOOD_DUB_CWS_EXTENSION_ID configurado."
  echo "            El control de arranque/parada desde la extensión aún no está registrado."
  echo "            Cuando cargues la extensión en Chrome/Brave/Edge, copia su ID desde chrome://extensions (o Ajustes del popup) y ejecuta:"
  echo "            ${SCRIPT_DIR}/register-native-host.sh <EXTENSION_ID>"
fi

echo ""
echo "[Stood Dub] Instalación completada."
echo "  - Arrancar:    ${SCRIPT_DIR}/start.sh"
echo "  - Detener:     ${SCRIPT_DIR}/stop.sh"
echo "  - Desinstalar: ${SCRIPT_DIR}/uninstall.sh"
if systemd_user_available && [[ -f "${UNIT_FILE}" ]]; then
  echo "  - Logs:        journalctl --user -u stood-dub.service -f"
else
  echo "  - Logs:        ${STATE_DIR}/server.log"
fi
