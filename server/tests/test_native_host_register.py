from __future__ import annotations

import json
import stat
from pathlib import Path
from types import SimpleNamespace

import pytest

from stood_dub import native_host_register as reg

ID_A = "a" * 32
ID_B = "b" * 32


def test_validate_and_parse_extension_ids() -> None:
    assert reg.validate_extension_id(ID_A) == ID_A
    assert reg.validate_extension_id(f"chrome-extension://{ID_B.upper()}/") == ID_B

    parsed = reg.parse_extension_ids([f"{ID_A}, {ID_B}", ID_A])
    assert parsed == [ID_A, ID_B]

    for bad in ("short", "z" * 32, "1" * 32, "a" * 31):
        with pytest.raises(ValueError):
            reg.validate_extension_id(bad)


def test_register_status_merge_and_unregister_linux(tmp_path: Path) -> None:
    home = tmp_path / "home"
    server_dir = tmp_path / "server"
    venv_python = server_dir / ".venv" / "bin" / "python"
    venv_python.parent.mkdir(parents=True)
    venv_python.write_text("#!/bin/sh\n", encoding="utf-8")

    # Simulate Chrome and Brave existing
    (home / ".config" / "google-chrome").mkdir(parents=True)
    (home / ".config" / "BraveSoftware" / "Brave-Browser").mkdir(parents=True)

    result = reg.register_linux([ID_A], home=home, server_dir=server_dir)
    assert result["ok"] is True
    assert set(result["browsers"].keys()) == {"chrome", "brave"}

    wrapper = Path(result["wrapper_path"])
    assert wrapper.is_file()
    assert wrapper.stat().st_mode & stat.S_IXUSR
    assert "stood_dub.native_host" in wrapper.read_text(encoding="utf-8")

    chrome_manifest = home / ".config" / "google-chrome" / "NativeMessagingHosts" / reg.MANIFEST_FILENAME
    data = json.loads(chrome_manifest.read_text(encoding="utf-8"))
    assert data["name"] == reg.HOST_NAME
    assert data["type"] == "stdio"
    assert data["allowed_origins"] == [f"chrome-extension://{ID_A}/"]

    # Merge preserves existing ID
    merged = reg.register_linux([ID_B], merge=True, all_browsers=True, home=home, server_dir=server_dir)
    assert set(merged["browsers"].keys()) == {"chrome", "chromium", "brave", "edge"}
    assert set(merged["extension_ids"]) == {ID_A, ID_B}

    status = reg.status_linux(home=home)
    assert status["wrapper_exists"] is True
    assert status["browsers"]["chrome"]["installed"] is True
    assert len(status["browsers"]["chrome"]["allowed_origins"]) == 2

    removed = reg.unregister_linux(home=home)
    assert removed["wrapper_removed"] is True
    assert len(removed["removed_manifests"]) == 4

    status_after = reg.status_linux(home=home)
    assert status_after["wrapper_exists"] is False
    assert all(not info["installed"] for info in status_after["browsers"].values())


def test_register_and_unregister_windows_mocked_winreg(tmp_path: Path) -> None:
    store: dict[str, str] = {}

    class FakeWinreg:
        HKEY_CURRENT_USER = "HKCU"
        REG_SZ = 1

        @staticmethod
        def CreateKey(_root: str, subkey: str) -> SimpleNamespace:
            return SimpleNamespace(subkey=subkey)

        @staticmethod
        def OpenKey(_root: str, subkey: str) -> SimpleNamespace:
            if subkey not in store:
                raise FileNotFoundError(subkey)
            return SimpleNamespace(subkey=subkey)

        @staticmethod
        def SetValueEx(key: SimpleNamespace, _name: str, _res: int, _typ: int, val: str) -> None:
            store[key.subkey] = val

        @staticmethod
        def QueryValueEx(key: SimpleNamespace, _name: str) -> tuple[str, int]:
            return store[key.subkey], 1

        @staticmethod
        def DeleteKey(_root: str, subkey: str) -> None:
            if subkey not in store:
                raise FileNotFoundError(subkey)
            del store[subkey]

        @staticmethod
        def CloseKey(_key: SimpleNamespace) -> None:
            return None

    local_app_data = tmp_path / "LocalAppData"
    server_dir = tmp_path / "Stood Server"
    python_exe = server_dir / ".venv" / "Scripts" / "python.exe"
    python_exe.parent.mkdir(parents=True)
    python_exe.write_text("", encoding="utf-8")

    result = reg.register_windows(
        [ID_A],
        local_app_data=local_app_data,
        server_dir=server_dir,
        winreg_module=FakeWinreg,
    )
    assert result["ok"] is True
    assert set(result["registry_keys"].keys()) == {"chrome", "brave", "edge"}
    assert len(store) == 3

    wrapper = Path(result["wrapper_path"])
    assert wrapper.is_file()
    assert f'"{python_exe}"' in wrapper.read_text(encoding="utf-8")

    manifest = Path(result["manifest_path"])
    assert manifest.is_file()
    assert json.loads(manifest.read_text(encoding="utf-8"))["allowed_origins"] == [
        f"chrome-extension://{ID_A}/"
    ]

    status = reg.status_windows(local_app_data=local_app_data, winreg_module=FakeWinreg)
    assert status["browsers"]["chrome"]["installed"] is True

    removed = reg.unregister_windows(local_app_data=local_app_data, winreg_module=FakeWinreg)
    assert len(removed["removed_keys"]) == 3
    assert len(removed["removed_files"]) == 2
    assert store == {}
