from __future__ import annotations

import io
import json
import struct
from unittest.mock import patch

import pytest

from stood_dub import native_host


def _encode(payload: dict) -> bytes:
    raw = json.dumps(payload, separators=(",", ":")).encode("utf-8")
    return struct.pack("<I", len(raw)) + raw


def test_read_and_write_message_roundtrip() -> None:
    buf = io.BytesIO()
    native_host.write_message(buf, {"action": "status", "server_url": "http://127.0.0.1:8765"})
    buf.seek(0)
    assert native_host.read_message(buf) == {
        "action": "status",
        "server_url": "http://127.0.0.1:8765",
    }


def test_read_message_clean_eof_returns_none() -> None:
    assert native_host.read_message(io.BytesIO(b"")) is None


def test_read_message_rejects_invalid_frames() -> None:
    with pytest.raises(native_host.NativeHostProtocolError, match="header"):
        native_host.read_message(io.BytesIO(b"\x01\x00"))

    with pytest.raises(native_host.NativeHostProtocolError, match="empty"):
        native_host.read_message(io.BytesIO(struct.pack("<I", 0)))

    with pytest.raises(native_host.NativeHostProtocolError, match="too large"):
        native_host.read_message(io.BytesIO(struct.pack("<I", native_host.MAX_MESSAGE_BYTES + 1)))

    with pytest.raises(native_host.NativeHostProtocolError, match="Truncated"):
        native_host.read_message(io.BytesIO(struct.pack("<I", 10) + b"{}"))

    bad_json = b"not-json"
    with pytest.raises(native_host.NativeHostProtocolError, match="JSON"):
        native_host.read_message(io.BytesIO(struct.pack("<I", len(bad_json)) + bad_json))

    list_json = b"[1,2,3]"
    with pytest.raises(native_host.NativeHostProtocolError, match="object"):
        native_host.read_message(io.BytesIO(struct.pack("<I", len(list_json)) + list_json))


def test_validate_local_server_url() -> None:
    assert native_host.validate_local_server_url(None) == ("http://127.0.0.1:8765", 8765)
    assert native_host.validate_local_server_url("http://localhost:9001/") == (
        "http://localhost:9001",
        9001,
    )

    for bad_url in (
        "http://example.com:8765",
        "https://127.0.0.1:8765",
        "http://127.0.0.1:8765/health",
        "http://user:pass@127.0.0.1:8765",
        "http://127.0.0.1:8765?foo=bar",
        "ftp://127.0.0.1:8765",
    ):
        with pytest.raises(native_host.InvalidServerUrlError):
            native_host.validate_local_server_url(bad_url)


def test_handle_request_rejects_invalid_action_and_url() -> None:
    res = native_host.handle_request({"action": "exec", "cmd": "rm -rf /"})
    assert res["ok"] is False
    assert res["error_code"] == "invalid_action"

    res_url = native_host.handle_request({"action": "status", "server_url": "http://evil.local:8765"})
    assert res_url["ok"] is False
    assert res_url["error_code"] == "invalid_server_url"


def test_handle_version_and_status() -> None:
    ver = native_host.handle_request({"action": "version"})
    assert ver["ok"] is True
    assert ver["host_name"] == native_host.HOST_NAME

    with patch.object(native_host, "check_health", return_value={"status": "ok", "rss_mb": 120.5}):
        st = native_host.handle_request({"action": "status"})
        assert st["ok"] is True
        assert st["running"] is True
        assert st["health"]["rss_mb"] == 120.5


def test_handle_start_already_running() -> None:
    with patch.object(native_host, "check_health", return_value={"status": "ok"}):
        res = native_host.handle_request({"action": "start"})
        assert res["ok"] is True
        assert res["running"] is True
        assert res["already_running"] is True


def test_handle_start_launches_and_polls_health() -> None:
    checks = [None, None, {"status": "ok", "version": "0.1.0"}]
    with (
        patch.object(native_host.sys, "platform", "linux"),
        patch.object(native_host, "check_health", side_effect=checks),
        patch.object(native_host, "_start_linux", return_value=(True, None)) as mock_start,
        patch.object(native_host.time, "sleep", return_value=None),
    ):
        res = native_host.handle_request({"action": "start", "timeout_s": 5})
        assert res["ok"] is True
        assert res["running"] is True
        assert res["already_running"] is False
        mock_start.assert_called_once()


def test_handle_start_timeout_and_failure() -> None:
    with (
        patch.object(native_host.sys, "platform", "linux"),
        patch.object(native_host, "check_health", return_value=None),
        patch.object(native_host, "_start_linux", return_value=(False, "missing binary")),
    ):
        res = native_host.handle_request({"action": "start"})
        assert res["ok"] is False
        assert res["error_code"] == "start_failed"
        assert "missing binary" in res["error"]

    with (
        patch.object(native_host.sys, "platform", "linux"),
        patch.object(native_host, "check_health", return_value=None),
        patch.object(native_host, "_start_linux", return_value=(True, None)),
        patch.object(native_host.time, "monotonic", side_effect=[0.0, 0.5, 2.0]),
        patch.object(native_host.time, "sleep", return_value=None),
    ):
        res_to = native_host.handle_request({"action": "start", "timeout_s": 1})
        assert res_to["ok"] is False
        assert res_to["error_code"] == "start_timeout"


def test_handle_start_windows_dispatch() -> None:
    with (
        patch.object(native_host.sys, "platform", "win32"),
        patch.object(native_host, "check_health", side_effect=[None, {"status": "ok"}]),
        patch.object(native_host, "_start_windows", return_value=(True, None)) as mock_win,
        patch.object(native_host.time, "sleep", return_value=None),
    ):
        res = native_host.handle_request({"action": "start"})
        assert res["ok"] is True
        mock_win.assert_called_once()


def test_handle_stop_verifies_server_down() -> None:
    with (
        patch.object(native_host.sys, "platform", "linux"),
        patch.object(native_host, "_stop_linux", return_value=(True, None)) as mock_stop,
        patch.object(native_host, "check_health", side_effect=[{"status": "ok"}, None]),
        patch.object(native_host.time, "sleep", return_value=None),
    ):
        res = native_host.handle_request({"action": "stop"})
        assert res["ok"] is True
        assert res["running"] is False
        mock_stop.assert_called_once()


def test_handle_stop_windows_dispatch() -> None:
    with (
        patch.object(native_host.sys, "platform", "win32"),
        patch.object(native_host, "_stop_windows", return_value=(True, None)) as mock_win_stop,
        patch.object(native_host, "check_health", side_effect=[{"status": "ok"}, None]),
        patch.object(native_host.time, "sleep", return_value=None),
    ):
        res = native_host.handle_request({"action": "stop"})
        assert res["ok"] is True
        assert res["running"] is False
        mock_win_stop.assert_called_once()


def test_main_one_shot_roundtrip() -> None:
    stdin = io.BytesIO(_encode({"action": "version"}))
    stdout = io.BytesIO()
    rc = native_host.main(stdin=stdin, stdout=stdout)
    assert rc == 0
    stdout.seek(0)
    response = native_host.read_message(stdout)
    assert response is not None
    assert response["ok"] is True
    assert response["host_name"] == native_host.HOST_NAME
