#!/usr/bin/env bash
set -euo pipefail

STATE_DIR="${XDG_STATE_HOME:-$HOME/.local/state}/stood-dub"
PID_FILE="${STATE_DIR}/server.pid"
UNIT_FILE="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/stood-dub.service"

systemd_user_available() {
  command -v systemctl >/dev/null 2>&1 && systemctl --user show-environment >/dev/null 2>&1
}

STOPPED=0

if [[ -f "${UNIT_FILE}" ]] && systemd_user_available; then
  if systemctl --user is-active --quiet stood-dub.service 2>/dev/null; then
    echo "[Stood Dub] Deteniendo servicio systemd --user (stood-dub.service)..."
    systemctl --user stop stood-dub.service
    STOPPED=1
  fi
fi

if [[ -f "${PID_FILE}" ]]; then
  PID="$(cat "${PID_FILE}" 2>/dev/null || true)"
  if [[ -n "${PID}" ]] && kill -0 "${PID}" 2>/dev/null; then
    echo "[Stood Dub] Deteniendo proceso PID ${PID}..."
    kill -TERM "${PID}" 2>/dev/null || true
    for _ in $(seq 1 20); do
      if ! kill -0 "${PID}" 2>/dev/null; then
        break
      fi
      sleep 0.25
    done
    if kill -0 "${PID}" 2>/dev/null; then
      kill -KILL "${PID}" 2>/dev/null || true
    fi
    STOPPED=1
  fi
  rm -f "${PID_FILE}"
fi

if [[ "${STOPPED}" -eq 1 ]]; then
  echo "[Stood Dub] Servidor detenido."
else
  echo "[Stood Dub] No se encontró ninguna instancia activa."
fi
