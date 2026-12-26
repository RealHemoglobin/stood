"""One-shot Chromium Native Messaging Host for controlling stood-dub-server.

Speaks the standard Chromium Native Messaging protocol over binary stdin/stdout:
4-byte unsigned little-endian length prefix followed by UTF-8 JSON payload.
All diagnostic logs go strictly to stderr.
"""

from __future__ import annotations

import json
import os
import platform
import shutil
import signal
import struct
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, BinaryIO

from stood_dub import __version__

HOST_NAME = "com.stood.dub_host"
DEFAULT_SERVER_URL = "http://127.0.0.1:8765"
MAX_MESSAGE_BYTES = 64 * 1024
ALLOWED_ACTIONS = frozenset({"version", "status", "start", "stop"})
ALLOWED_HOSTS = frozenset({"127.0.0.1", "localhost"})
DEFAULT_START_TIMEOUT_S = 15.0
DEFAULT_STOP_TIMEOUT_S = 8.0
DEFAULT_HEALTH_TIMEOUT_S = 1.5
POLL_INTERVAL_S = 0.25

_CREATE_NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)


class NativeHostProtocolError(ValueError):
    """Raised when an incoming Native Messaging frame is malformed."""


class InvalidServerUrlError(ValueError):
    """Raised when server_url is not a plain local HTTP origin."""


def _log(message: str) -> None:
    print(f"[{HOST_NAME}] {message}", file=sys.stderr, flush=True)


def read_message(stream: BinaryIO) -> dict[str, Any] | None:
    """Read a single length-prefixed JSON object from a binary stream.

    Returns None on clean EOF before any bytes are read.
    """
    raw_length = stream.read(4)
    if not raw_length:
        return None
    if len(raw_length) < 4:
        raise NativeHostProtocolError("Truncated message length header.")

    (length,) = struct.unpack("<I", raw_length)
    if length == 0:
        raise NativeHostProtocolError("Message payload cannot be empty.")
    if length > MAX_MESSAGE_BYTES:
        raise NativeHostProtocolError(
            f"Message payload too large ({length} bytes; max {MAX_MESSAGE_BYTES})."
        )

    raw_payload = stream.read(length)
    if len(raw_payload) < length:
        raise NativeHostProtocolError("Truncated message payload.")

    try:
        decoded = raw_payload.decode("utf-8")
        payload = json.loads(decoded)
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise NativeHostProtocolError(f"Invalid UTF-8 JSON payload: {exc}") from exc

    if not isinstance(payload, dict):
        raise NativeHostProtocolError("Native Messaging payload must be a JSON object.")

    return payload


def write_message(stream: BinaryIO, payload: dict[str, Any]) -> None:
    """Write a single length-prefixed UTF-8 JSON object to a binary stream."""
    encoded = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    stream.write(struct.pack("<I", len(encoded)))
    stream.write(encoded)
    stream.flush()


def validate_local_server_url(raw_url: str | None) -> tuple[str, int]:
    """Validate and normalize a local HTTP server URL.

    Restricts strictly to http://127.0.0.1[:port] or http://localhost[:port].
    """
    candidate = (raw_url or DEFAULT_SERVER_URL).strip()
    if not candidate:
        candidate = DEFAULT_SERVER_URL

    parsed = urllib.parse.urlsplit(candidate)
    if parsed.scheme != "http":
        raise InvalidServerUrlError("Only http:// local URLs are allowed.")

    host = (parsed.hostname or "").lower()
    if host not in ALLOWED_HOSTS:
        raise InvalidServerUrlError("Only 127.0.0.1 and localhost are allowed.")

    if parsed.username or parsed.password:
        raise InvalidServerUrlError("Credentials are not allowed in server_url.")

    if parsed.query or parsed.fragment:
        raise InvalidServerUrlError("Query strings and fragments are not allowed in server_url.")

    if parsed.path not in ("", "/"):
        raise InvalidServerUrlError("server_url must not contain a path.")

    try:
        port = parsed.port if parsed.port is not None else 80
    except ValueError as exc:
        raise InvalidServerUrlError("Invalid port in server_url.") from exc

    if not (1 <= port <= 65535):
        raise InvalidServerUrlError("Port must be between 1 and 65535.")

    normalized = f"http://{host}:{port}"
    return normalized, port


def get_server_dir() -> Path:
    """Return the server/ root directory relative to this module."""
    return Path(__file__).resolve().parents[2]


def get_state_dir() -> Path:
    """Return the user-level state directory for Stood Dub."""
    if sys.platform == "win32":
        local_app_data = os.environ.get("LOCALAPPDATA")
        base = Path(local_app_data) if local_app_data else Path.home() / "AppData" / "Local"
        return base / "StoodDub"
    xdg_state = os.environ.get("XDG_STATE_HOME")
    base = Path(xdg_state) if xdg_state else Path.home() / ".local" / "state"
    return base / "stood-dub"


def get_systemd_unit_path() -> Path:
    xdg_config = os.environ.get("XDG_CONFIG_HOME")
    base = Path(xdg_config) if xdg_config else Path.home() / ".config"
    return base / "systemd" / "user" / "stood-dub.service"


def _systemd_user_available() -> bool:
    if sys.platform == "win32":
        return False
    if shutil.which("systemctl") is None:
        return False
    try:
        proc = subprocess.run(
            ["systemctl", "--user", "show-environment"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=2.0,
            check=False,
        )
        return proc.returncode == 0
    except (OSError, subprocess.SubprocessError):
        return False


def _is_systemd_unit_active() -> bool:
    if not _systemd_user_available():
        return False
    try:
        proc = subprocess.run(
            ["systemctl", "--user", "is-active", "--quiet", "stood-dub.service"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=2.0,
            check=False,
        )
        return proc.returncode == 0
    except (OSError, subprocess.SubprocessError):
        return False


def detect_managed_by() -> str:
    """Detect how stood-dub-server is managed on this machine."""
    if sys.platform == "win32":
        return "windows-process"
    if get_systemd_unit_path().is_file() and _systemd_user_available():
        return "systemd"
    return "process"


def _read_pid_file() -> int | None:
    pid_file = get_state_dir() / "server.pid"
    if not pid_file.is_file():
        return None
    try:
        raw = pid_file.read_text(encoding="utf-8").strip()
        pid = int(raw)
        return pid if pid > 0 else None
    except (OSError, ValueError):
        return None


def _pid_is_alive(pid: int) -> bool:
    if pid <= 0:
        return False
    try:
        os.kill(pid, 0)
        return True
    except OSError:
        return False


def check_health(server_url: str, timeout_s: float = DEFAULT_HEALTH_TIMEOUT_S) -> dict[str, Any] | None:
    """Query GET <server_url>/health without using environment proxies."""
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    request = urllib.request.Request(f"{server_url}/health", method="GET")
    try:
        with opener.open(request, timeout=timeout_s) as response:
            if response.status != 200:
                return None
            payload = json.loads(response.read().decode("utf-8"))
            if isinstance(payload, dict) and payload.get("status") == "ok":
                return payload
            return None
    except (urllib.error.URLError, TimeoutError, OSError, json.JSONDecodeError, UnicodeDecodeError):
        return None


def _start_linux(port: int, server_dir: Path) -> tuple[bool, str | None]:
    unit_path = get_systemd_unit_path()
    if unit_path.is_file() and _systemd_user_available():
        try:
            proc = subprocess.run(
                ["systemctl", "--user", "start", "stood-dub.service"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.PIPE,
                text=True,
                timeout=10.0,
                check=False,
            )
            if proc.returncode == 0:
                return True, None
            err = (proc.stderr or "").strip() or f"systemctl exited with code {proc.returncode}"
            _log(f"systemctl start failed ({err}); falling back to script/process.")
        except (OSError, subprocess.SubprocessError) as exc:
            _log(f"systemctl start error ({exc}); falling back to script/process.")

    start_script = server_dir / "scripts" / "start.sh"
    if start_script.is_file() and os.access(start_script, os.X_OK):
        try:
            proc = subprocess.run(
                [str(start_script), "--port", str(port)],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.PIPE,
                text=True,
                timeout=12.0,
                check=False,
            )
            if proc.returncode == 0:
                return True, None
            err = (proc.stderr or "").strip() or f"start.sh exited with code {proc.returncode}"
            return False, err
        except (OSError, subprocess.SubprocessError) as exc:
            return False, str(exc)

    server_bin = server_dir / ".venv" / "bin" / "stood-dub-server"
    if not server_bin.is_file():
        return False, f"Server binary not found at {server_bin}. Run server/scripts/install.sh first."

    state_dir = get_state_dir()
    state_dir.mkdir(parents=True, exist_ok=True)
    log_file = state_dir / "server.log"
    pid_file = state_dir / "server.pid"

    try:
        with log_file.open("ab") as log_handle:
            child = subprocess.Popen(
                [str(server_bin), "--host", "127.0.0.1", "--port", str(port)],
                stdin=subprocess.DEVNULL,
                stdout=log_handle,
                stderr=log_handle,
                start_new_session=True,
                close_fds=True,
            )
        pid_file.write_text(f"{child.pid}\n", encoding="utf-8")
        return True, None
    except OSError as exc:
        return False, str(exc)


def _start_windows(port: int, server_dir: Path) -> tuple[bool, str | None]:
    start_script = server_dir / "scripts" / "start.ps1"
    if not start_script.is_file():
        return False, f"Start script not found at {start_script}."

    try:
        proc = subprocess.run(
            [
                "powershell.exe",
                "-NoProfile",
                "-ExecutionPolicy",
                "Bypass",
                "-WindowStyle",
                "Hidden",
                "-File",
                str(start_script),
                "-Port",
                str(port),
            ],
            stdin=subprocess.DEVNULL,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
            text=True,
            timeout=15.0,
            creationflags=_CREATE_NO_WINDOW,
            check=False,
        )
        if proc.returncode == 0:
            return True, None
        err = (proc.stderr or "").strip() or f"start.ps1 exited with code {proc.returncode}"
        return False, err
    except (OSError, subprocess.SubprocessError) as exc:
        return False, str(exc)


def _stop_linux(server_dir: Path) -> tuple[bool, str | None]:
    had_error: str | None = None
    if get_systemd_unit_path().is_file() and _is_systemd_unit_active():
        try:
            proc = subprocess.run(
                ["systemctl", "--user", "stop", "stood-dub.service"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.PIPE,
                text=True,
                timeout=10.0,
                check=False,
            )
            if proc.returncode != 0:
                had_error = (proc.stderr or "").strip() or f"systemctl stop exited with code {proc.returncode}"
        except (OSError, subprocess.SubprocessError) as exc:
            had_error = str(exc)

    stop_script = server_dir / "scripts" / "stop.sh"
    if stop_script.is_file() and os.access(stop_script, os.X_OK):
        try:
            proc = subprocess.run(
                [str(stop_script)],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.PIPE,
                text=True,
                timeout=10.0,
                check=False,
            )
            if proc.returncode == 0:
                return True, None
            had_error = (proc.stderr or "").strip() or f"stop.sh exited with code {proc.returncode}"
        except (OSError, subprocess.SubprocessError) as exc:
            had_error = str(exc)

    pid = _read_pid_file()
    if pid is not None and _pid_is_alive(pid):
        try:
            os.kill(pid, signal.SIGTERM)
        except OSError as exc:
            had_error = str(exc)
    pid_file = get_state_dir() / "server.pid"
    if pid_file.is_file():
        try:
            pid_file.unlink()
        except OSError:
            pass

    return had_error is None, had_error


def _stop_windows(server_dir: Path) -> tuple[bool, str | None]:
    stop_script = server_dir / "scripts" / "stop.ps1"
    if not stop_script.is_file():
        return False, f"Stop script not found at {stop_script}."

    try:
        proc = subprocess.run(
            [
                "powershell.exe",
                "-NoProfile",
                "-ExecutionPolicy",
                "Bypass",
                "-WindowStyle",
                "Hidden",
                "-File",
                str(stop_script),
            ],
            stdin=subprocess.DEVNULL,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
            text=True,
            timeout=12.0,
            creationflags=_CREATE_NO_WINDOW,
            check=False,
        )
        if proc.returncode == 0:
            return True, None
        err = (proc.stderr or "").strip() or f"stop.ps1 exited with code {proc.returncode}"
        return False, err
    except (OSError, subprocess.SubprocessError) as exc:
        return False, str(exc)


def _clamp_timeout(raw: Any, default_s: float, min_s: float = 1.0, max_s: float = 60.0) -> float:
    if isinstance(raw, (int, float)) and not isinstance(raw, bool):
        return max(min_s, min(max_s, float(raw)))
    return default_s


def handle_version() -> dict[str, Any]:
    return {
        "ok": True,
        "action": "version",
        "host_name": HOST_NAME,
        "version": __version__,
        "platform": sys.platform,
        "os": platform.system(),
        "managed_by": detect_managed_by(),
    }


def handle_status(server_url: str) -> dict[str, Any]:
    health = check_health(server_url)
    pid = _read_pid_file()
    if pid is not None and not _pid_is_alive(pid):
        pid = None
    return {
        "ok": True,
        "action": "status",
        "host_name": HOST_NAME,
        "version": __version__,
        "server_url": server_url,
        "running": health is not None,
        "managed_by": detect_managed_by(),
        "health": health,
        "pid": pid,
    }


def handle_start(server_url: str, port: int, timeout_s: float = DEFAULT_START_TIMEOUT_S) -> dict[str, Any]:
    existing = check_health(server_url)
    if existing is not None:
        return {
            "ok": True,
            "action": "start",
            "host_name": HOST_NAME,
            "server_url": server_url,
            "running": True,
            "already_running": True,
            "managed_by": detect_managed_by(),
            "health": existing,
            "pid": _read_pid_file(),
        }

    server_dir = get_server_dir()
    if sys.platform == "win32":
        started, err = _start_windows(port, server_dir)
    else:
        started, err = _start_linux(port, server_dir)

    if not started:
        return {
            "ok": False,
            "action": "start",
            "server_url": server_url,
            "running": False,
            "error_code": "start_failed",
            "error": err or "Failed to launch stood-dub-server.",
        }

    deadline = time.monotonic() + timeout_s
    while time.monotonic() < deadline:
        health = check_health(server_url)
        if health is not None:
            return {
                "ok": True,
                "action": "start",
                "host_name": HOST_NAME,
                "server_url": server_url,
                "running": True,
                "already_running": False,
                "managed_by": detect_managed_by(),
                "health": health,
                "pid": _read_pid_file(),
            }
        time.sleep(POLL_INTERVAL_S)

    return {
        "ok": False,
        "action": "start",
        "server_url": server_url,
        "running": False,
        "error_code": "start_timeout",
        "error": f"Server did not respond on {server_url}/health within {int(timeout_s)} s.",
    }


def handle_stop(server_url: str, timeout_s: float = DEFAULT_STOP_TIMEOUT_S) -> dict[str, Any]:
    server_dir = get_server_dir()
    if sys.platform == "win32":
        stopped, err = _stop_windows(server_dir)
    else:
        stopped, err = _stop_linux(server_dir)

    deadline = time.monotonic() + timeout_s
    while time.monotonic() < deadline:
        if check_health(server_url, timeout_s=1.0) is None:
            return {
                "ok": True,
                "action": "stop",
                "host_name": HOST_NAME,
                "server_url": server_url,
                "running": False,
                "managed_by": detect_managed_by(),
            }
        time.sleep(POLL_INTERVAL_S)

    if not stopped and err:
        return {
            "ok": False,
            "action": "stop",
            "server_url": server_url,
            "running": True,
            "error_code": "stop_failed",
            "error": err,
        }

    return {
        "ok": False,
        "action": "stop",
        "server_url": server_url,
        "running": True,
        "error_code": "stop_timeout",
        "error": f"Server is still responding on {server_url}/health after {int(timeout_s)} s.",
    }


def handle_request(request: dict[str, Any]) -> dict[str, Any]:
    """Dispatch a validated Native Messaging request dict."""
    action = request.get("action")
    if not isinstance(action, str) or action not in ALLOWED_ACTIONS:
        return {
            "ok": False,
            "error_code": "invalid_action",
            "error": f"Unsupported action '{action}'. Allowed: {sorted(ALLOWED_ACTIONS)}.",
        }

    if action == "version":
        return handle_version()

    try:
        raw_url = request.get("server_url")
        if raw_url is not None and not isinstance(raw_url, str):
            raise InvalidServerUrlError("server_url must be a string.")
        server_url, port = validate_local_server_url(raw_url)
    except InvalidServerUrlError as exc:
        return {
            "ok": False,
            "action": action,
            "error_code": "invalid_server_url",
            "error": str(exc),
        }

    if action == "status":
        return handle_status(server_url)
    if action == "start":
        timeout_s = _clamp_timeout(request.get("timeout_s"), DEFAULT_START_TIMEOUT_S)
        return handle_start(server_url, port, timeout_s=timeout_s)
    if action == "stop":
        timeout_s = _clamp_timeout(request.get("timeout_s"), DEFAULT_STOP_TIMEOUT_S)
        return handle_stop(server_url, timeout_s=timeout_s)

    return {
        "ok": False,
        "error_code": "invalid_action",
        "error": f"Unsupported action '{action}'.",
    }


def main(stdin: BinaryIO | None = None, stdout: BinaryIO | None = None) -> int:
    """Process a single Native Messaging request from stdin and respond on stdout."""
    in_stream = stdin if stdin is not None else sys.stdin.buffer
    out_stream = stdout if stdout is not None else sys.stdout.buffer

    try:
        request = read_message(in_stream)
    except NativeHostProtocolError as exc:
        _log(f"Protocol error: {exc}")
        write_message(
            out_stream,
            {"ok": False, "error_code": "protocol_error", "error": str(exc)},
        )
        return 1

    if request is None:
        return 0

    try:
        response = handle_request(request)
    except Exception as exc:  # pragma: no cover - defensive top-level guard
        _log(f"Unexpected error: {exc}")
        response = {"ok": False, "error_code": "host_error", "error": str(exc)}

    write_message(out_stream, response)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
