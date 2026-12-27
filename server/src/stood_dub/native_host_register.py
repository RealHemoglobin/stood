"""Register, inspect, and unregister the Stood Dub Native Messaging Host.

Installs user-level manifests and wrapper scripts without admin privileges for
Google Chrome, Chromium, Brave, and Microsoft Edge on Linux and Windows.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import stat
import sys
from pathlib import Path
from typing import Any

from stood_dub.native_host import HOST_NAME, get_server_dir

HOST_DESCRIPTION = "Stood Dub local server lifecycle controller"
MANIFEST_FILENAME = f"{HOST_NAME}.json"
EXTENSION_ID_RE = re.compile(r"^[a-p]{32}$")

# Paste the 32-character Chrome Web Store extension ID here once the draft listing
# is created in the Chrome Web Store Developer Dashboard (e.g. "abcdefghijklmnopabcdefghijklmnop").
# It can also be supplied via the STOOD_DUB_CWS_EXTENSION_ID environment variable.
DEFAULT_CWS_EXTENSION_ID = ""


def get_default_cws_extension_id() -> str | None:
    """Return the configured Chrome Web Store extension ID if present and valid."""
    raw = os.environ.get("STOOD_DUB_CWS_EXTENSION_ID", DEFAULT_CWS_EXTENSION_ID).strip()
    if not raw:
        return None
    return validate_extension_id(raw)


def validate_extension_id(raw: str) -> str:
    """Normalize and validate a 32-character Chromium extension ID."""
    cleaned = raw.strip()
    if cleaned.startswith("chrome-extension://"):
        cleaned = cleaned[len("chrome-extension://") :]
    cleaned = cleaned.rstrip("/").lower()
    if not EXTENSION_ID_RE.match(cleaned):
        raise ValueError(
            f"Invalid Chromium extension ID '{raw}'. Expected 32 letters from 'a' to 'p'."
        )
    return cleaned


def parse_extension_ids(values: list[str]) -> list[str]:
    """Parse one or more IDs (including comma- or whitespace-separated strings)."""
    seen: set[str] = set()
    result: list[str] = []
    for raw in values:
        for token in re.split(r"[\s,]+", raw.strip()):
            if not token:
                continue
            ext_id = validate_extension_id(token)
            if ext_id not in seen:
                seen.add(ext_id)
                result.append(ext_id)
    return result


def linux_browser_dirs(home: Path | None = None) -> dict[str, Path]:
    base = (home or Path.home()) / ".config"
    return {
        "chrome": base / "google-chrome" / "NativeMessagingHosts",
        "chromium": base / "chromium" / "NativeMessagingHosts",
        "brave": base / "BraveSoftware" / "Brave-Browser" / "NativeMessagingHosts",
        "edge": base / "microsoft-edge" / "NativeMessagingHosts",
    }


def linux_wrapper_path(home: Path | None = None) -> Path:
    xdg_data = os.environ.get("XDG_DATA_HOME") if home is None else None
    base = Path(xdg_data) if xdg_data else (home or Path.home()) / ".local" / "share"
    return base / "stood-dub" / "stood-dub-native-host.sh"


def windows_host_dir(local_app_data: Path | None = None) -> Path:
    if local_app_data is not None:
        return local_app_data / "StoodDub" / "native-host"
    env_val = os.environ.get("LOCALAPPDATA")
    base = Path(env_val) if env_val else Path.home() / "AppData" / "Local"
    return base / "StoodDub" / "native-host"


def windows_registry_keys() -> dict[str, str]:
    return {
        "chrome": rf"Software\Google\Chrome\NativeMessagingHosts\{HOST_NAME}",
        "brave": rf"Software\BraveSoftware\Brave-Browser\NativeMessagingHosts\{HOST_NAME}",
        "edge": rf"Software\Microsoft\Edge\NativeMessagingHosts\{HOST_NAME}",
    }


def build_manifest(wrapper_path: Path, extension_ids: list[str]) -> dict[str, Any]:
    return {
        "name": HOST_NAME,
        "description": HOST_DESCRIPTION,
        "path": str(wrapper_path),
        "type": "stdio",
        "allowed_origins": [f"chrome-extension://{ext_id}/" for ext_id in extension_ids],
    }


def _read_existing_extension_ids(manifest_path: Path) -> list[str]:
    if not manifest_path.is_file():
        return []
    try:
        data = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return []
    origins = data.get("allowed_origins")
    if not isinstance(origins, list):
        return []
    found: list[str] = []
    for origin in origins:
        if not isinstance(origin, str):
            continue
        try:
            ext_id = validate_extension_id(origin)
        except ValueError:
            continue
        if ext_id not in found:
            found.append(ext_id)
    return found


def _write_linux_wrapper(wrapper_path: Path, server_dir: Path) -> None:
    venv_python = server_dir / ".venv" / "bin" / "python"
    python_exec = str(venv_python) if venv_python.is_file() else sys.executable
    escaped_python = python_exec.replace('"', '\\"')
    wrapper_path.parent.mkdir(parents=True, exist_ok=True)
    content = (
        "#!/usr/bin/env bash\n"
        f'exec "{escaped_python}" -m stood_dub.native_host "$@"\n'
    )
    wrapper_path.write_text(content, encoding="utf-8")
    current_mode = wrapper_path.stat().st_mode
    wrapper_path.chmod(current_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def _write_windows_wrapper(wrapper_path: Path, server_dir: Path) -> None:
    venv_python = server_dir / ".venv" / "Scripts" / "python.exe"
    python_exec = str(venv_python) if venv_python.is_file() else sys.executable
    wrapper_path.parent.mkdir(parents=True, exist_ok=True)
    content = f'@echo off\r\n"{python_exec}" -m stood_dub.native_host %*\r\n'
    wrapper_path.write_text(content, encoding="utf-8")


def _select_linux_targets(
    home: Path | None = None,
    all_browsers: bool = False,
) -> dict[str, Path]:
    browsers = linux_browser_dirs(home=home)
    if all_browsers:
        return browsers
    selected: dict[str, Path] = {}
    for name, manifest_dir in browsers.items():
        if name == "chrome" or manifest_dir.parent.is_dir():
            selected[name] = manifest_dir
    return selected


def register_linux(
    extension_ids: list[str],
    *,
    merge: bool = True,
    all_browsers: bool = False,
    home: Path | None = None,
    server_dir: Path | None = None,
) -> dict[str, Any]:
    resolved_server_dir = server_dir or get_server_dir()
    wrapper_path = linux_wrapper_path(home=home)
    targets = _select_linux_targets(home=home, all_browsers=all_browsers)

    merged_ids = list(extension_ids)
    if merge:
        for manifest_dir in targets.values():
            for existing_id in _read_existing_extension_ids(manifest_dir / MANIFEST_FILENAME):
                if existing_id not in merged_ids:
                    merged_ids.append(existing_id)

    if not merged_ids:
        raise ValueError("At least one valid extension ID is required to register.")

    _write_linux_wrapper(wrapper_path, resolved_server_dir)
    manifest = build_manifest(wrapper_path, merged_ids)
    manifest_json = json.dumps(manifest, indent=2) + "\n"

    registered: dict[str, str] = {}
    for browser, manifest_dir in targets.items():
        manifest_dir.mkdir(parents=True, exist_ok=True)
        manifest_path = manifest_dir / MANIFEST_FILENAME
        manifest_path.write_text(manifest_json, encoding="utf-8")
        registered[browser] = str(manifest_path)

    return {
        "ok": True,
        "platform": "linux",
        "host_name": HOST_NAME,
        "wrapper_path": str(wrapper_path),
        "extension_ids": merged_ids,
        "allowed_origins": manifest["allowed_origins"],
        "browsers": registered,
    }


def unregister_linux(*, home: Path | None = None) -> dict[str, Any]:
    removed_manifests: list[str] = []
    for manifest_dir in linux_browser_dirs(home=home).values():
        manifest_path = manifest_dir / MANIFEST_FILENAME
        if manifest_path.is_file():
            manifest_path.unlink()
            removed_manifests.append(str(manifest_path))

    wrapper_path = linux_wrapper_path(home=home)
    wrapper_removed = False
    if wrapper_path.is_file():
        wrapper_path.unlink()
        wrapper_removed = True

    return {
        "ok": True,
        "platform": "linux",
        "host_name": HOST_NAME,
        "removed_manifests": removed_manifests,
        "wrapper_removed": wrapper_removed,
    }


def status_linux(*, home: Path | None = None) -> dict[str, Any]:
    wrapper_path = linux_wrapper_path(home=home)
    browsers: dict[str, dict[str, Any]] = {}
    for browser, manifest_dir in linux_browser_dirs(home=home).items():
        manifest_path = manifest_dir / MANIFEST_FILENAME
        exists = manifest_path.is_file()
        allowed_origins: list[str] = []
        if exists:
            allowed_origins = [
                f"chrome-extension://{ext_id}/"
                for ext_id in _read_existing_extension_ids(manifest_path)
            ]
        browsers[browser] = {
            "installed": exists,
            "manifest_path": str(manifest_path),
            "allowed_origins": allowed_origins,
        }
    return {
        "ok": True,
        "platform": "linux",
        "host_name": HOST_NAME,
        "wrapper_path": str(wrapper_path),
        "wrapper_exists": wrapper_path.is_file(),
        "browsers": browsers,
    }


def register_windows(
    extension_ids: list[str],
    *,
    merge: bool = True,
    local_app_data: Path | None = None,
    server_dir: Path | None = None,
    winreg_module: Any | None = None,
) -> dict[str, Any]:
    if winreg_module is None:
        import winreg as winreg_module  # type: ignore[import-not-found]

    resolved_server_dir = server_dir or get_server_dir()
    host_dir = windows_host_dir(local_app_data=local_app_data)
    wrapper_path = host_dir / "stood-dub-native-host.bat"
    manifest_path = host_dir / MANIFEST_FILENAME

    merged_ids = list(extension_ids)
    if merge:
        for existing_id in _read_existing_extension_ids(manifest_path):
            if existing_id not in merged_ids:
                merged_ids.append(existing_id)

    if not merged_ids:
        raise ValueError("At least one valid extension ID is required to register.")

    _write_windows_wrapper(wrapper_path, resolved_server_dir)
    manifest = build_manifest(wrapper_path, merged_ids)
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

    registered_keys: dict[str, str] = {}
    for browser, subkey in windows_registry_keys().items():
        key = winreg_module.CreateKey(winreg_module.HKEY_CURRENT_USER, subkey)
        try:
            winreg_module.SetValueEx(key, "", 0, winreg_module.REG_SZ, str(manifest_path))
        finally:
            winreg_module.CloseKey(key)
        registered_keys[browser] = f"HKCU\\{subkey}"

    return {
        "ok": True,
        "platform": "win32",
        "host_name": HOST_NAME,
        "wrapper_path": str(wrapper_path),
        "manifest_path": str(manifest_path),
        "extension_ids": merged_ids,
        "allowed_origins": manifest["allowed_origins"],
        "registry_keys": registered_keys,
    }


def unregister_windows(
    *,
    local_app_data: Path | None = None,
    winreg_module: Any | None = None,
) -> dict[str, Any]:
    if winreg_module is None:
        import winreg as winreg_module  # type: ignore[import-not-found]

    removed_keys: list[str] = []
    for subkey in windows_registry_keys().values():
        try:
            winreg_module.DeleteKey(winreg_module.HKEY_CURRENT_USER, subkey)
            removed_keys.append(f"HKCU\\{subkey}")
        except FileNotFoundError:
            pass
        except OSError:
            pass

    host_dir = windows_host_dir(local_app_data=local_app_data)
    removed_files: list[str] = []
    for filename in (MANIFEST_FILENAME, "stood-dub-native-host.bat"):
        candidate = host_dir / filename
        if candidate.is_file():
            candidate.unlink()
            removed_files.append(str(candidate))
    if host_dir.is_dir():
        try:
            host_dir.rmdir()
        except OSError:
            pass

    return {
        "ok": True,
        "platform": "win32",
        "host_name": HOST_NAME,
        "removed_keys": removed_keys,
        "removed_files": removed_files,
    }


def status_windows(
    *,
    local_app_data: Path | None = None,
    winreg_module: Any | None = None,
) -> dict[str, Any]:
    if winreg_module is None:
        import winreg as winreg_module  # type: ignore[import-not-found]

    host_dir = windows_host_dir(local_app_data=local_app_data)
    manifest_path = host_dir / MANIFEST_FILENAME
    wrapper_path = host_dir / "stood-dub-native-host.bat"
    allowed_origins = [
        f"chrome-extension://{ext_id}/"
        for ext_id in _read_existing_extension_ids(manifest_path)
    ]

    browsers: dict[str, dict[str, Any]] = {}
    for browser, subkey in windows_registry_keys().items():
        reg_value: str | None = None
        try:
            key = winreg_module.OpenKey(winreg_module.HKEY_CURRENT_USER, subkey)
            try:
                val, _ = winreg_module.QueryValueEx(key, "")
                reg_value = str(val)
            finally:
                winreg_module.CloseKey(key)
        except OSError:
            reg_value = None
        browsers[browser] = {
            "installed": reg_value is not None,
            "registry_key": f"HKCU\\{subkey}",
            "manifest_path": reg_value or str(manifest_path),
            "allowed_origins": allowed_origins if reg_value is not None else [],
        }

    return {
        "ok": True,
        "platform": "win32",
        "host_name": HOST_NAME,
        "wrapper_path": str(wrapper_path),
        "wrapper_exists": wrapper_path.is_file(),
        "browsers": browsers,
    }


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="stood-dub-register-host",
        description="Register, inspect, or unregister the Stood Dub Native Messaging Host.",
    )
    parser.add_argument(
        "positional_ids",
        nargs="*",
        metavar="EXTENSION_ID",
        help="One or more 32-character Chromium extension IDs.",
    )
    parser.add_argument(
        "--extension-id",
        dest="extension_ids",
        action="append",
        default=[],
        help="Chromium extension ID to authorize (repeatable or comma-separated).",
    )
    parser.add_argument(
        "--replace",
        action="store_true",
        help="Replace existing allowed_origins instead of merging with them.",
    )
    parser.add_argument(
        "--all-browsers",
        action="store_true",
        help="On Linux, write manifests for Chrome, Chromium, Brave, and Edge even if not detected.",
    )
    parser.add_argument(
        "--unregister",
        action="store_true",
        help="Remove Native Messaging Host manifests, wrappers, and registry keys.",
    )
    parser.add_argument(
        "--status",
        action="store_true",
        help="Show current registration status per browser.",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="Output result as JSON.",
    )
    return parser


def _print_human(result: dict[str, Any], mode: str) -> None:
    if mode == "status":
        print(f"[Stood Dub] Native Messaging Host: {result['host_name']}")
        print(f"  Wrapper: {result['wrapper_path']} ({'OK' if result['wrapper_exists'] else 'no encontrado'})")
        for browser, info in result["browsers"].items():
            state = "registrado" if info["installed"] else "no registrado"
            print(f"  - {browser}: {state} ({info['manifest_path']})")
            for origin in info.get("allowed_origins", []):
                print(f"      origin: {origin}")
        return

    if mode == "unregister":
        print(f"[Stood Dub] Native Messaging Host '{result['host_name']}' desregistrado.")
        return

    print(f"[Stood Dub] Native Messaging Host '{result['host_name']}' registrado.")
    print(f"  Wrapper: {result['wrapper_path']}")
    print(f"  Orígenes permitidos: {', '.join(result['allowed_origins'])}")
    if "browsers" in result:
        for browser, path in result["browsers"].items():
            print(f"  - {browser}: {path}")
    if "registry_keys" in result:
        for browser, key in result["registry_keys"].items():
            print(f"  - {browser}: {key}")


def main(argv: list[str] | None = None) -> int:
    parser = _build_parser()
    args = parser.parse_args(argv)

    is_windows = sys.platform == "win32"

    try:
        if args.unregister:
            mode = "unregister"
            result = unregister_windows() if is_windows else unregister_linux()
        elif args.status:
            mode = "status"
            result = status_windows() if is_windows else status_linux()
        else:
            mode = "register"
            raw_ids = list(args.positional_ids) + list(args.extension_ids)
            ext_ids = parse_extension_ids(raw_ids)
            default_cws_id = get_default_cws_extension_id()
            if default_cws_id and default_cws_id not in ext_ids:
                ext_ids.insert(0, default_cws_id)
            if not ext_ids:
                raise ValueError(
                    "Debes indicar al menos un ID de extensión (--extension-id <ID> o posicional), "
                    "o configurar STOOD_DUB_CWS_EXTENSION_ID. Puedes copiar el ID desde "
                    "chrome://extensions o desde Ajustes del popup de Stood Dub."
                )
            if is_windows:
                result = register_windows(ext_ids, merge=not args.replace)
            else:
                result = register_linux(
                    ext_ids,
                    merge=not args.replace,
                    all_browsers=args.all_browsers,
                )
    except ValueError as exc:
        if args.json:
            print(json.dumps({"ok": False, "error": str(exc)}, ensure_ascii=False))
        else:
            print(f"Error: {exc}", file=sys.stderr)
        return 2

    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        _print_human(result, mode)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
