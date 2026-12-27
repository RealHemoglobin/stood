"""Unit tests for hardware detection, profile recommendation, and stood-dub-hardware CLI."""

from __future__ import annotations

import json
import subprocess
from unittest.mock import patch

from stood_dub.hardware import (
    CPUInfo,
    GPUInfo,
    HardwareReport,
    MemoryInfo,
    clear_hardware_cache,
    detect_hardware,
    detect_memory,
    detect_non_nvidia_gpus,
    detect_nvidia_gpus,
    parse_lspci_gpus,
    parse_proc_meminfo,
    parse_windows_cim_gpus,
    recommend_profile,
)
from stood_dub.hardware_cli import main as hardware_cli_main


def _cp(stdout: str = "", returncode: int = 0) -> subprocess.CompletedProcess[str]:
    return subprocess.CompletedProcess(args=[], returncode=returncode, stdout=stdout, stderr="")


def test_detect_nvidia_gpus_missing_error_timeout() -> None:
    def raise_not_found(cmd, *, timeout=3.0):
        raise FileNotFoundError("nvidia-smi not found")

    def raise_timeout(cmd, *, timeout=3.0):
        raise subprocess.TimeoutExpired(cmd, timeout)

    def return_error(cmd, *, timeout=3.0):
        return _cp(stdout="", returncode=1)

    assert detect_nvidia_gpus(runner=raise_not_found) == []
    assert detect_nvidia_gpus(runner=raise_timeout) == []
    assert detect_nvidia_gpus(runner=return_error) == []


def test_recommend_profile_thresholds_and_multi_gpu() -> None:
    # No GPU -> cpu-fast
    r_none = detect_hardware(
        runner=lambda cmd, *, timeout=3.0: _cp("", returncode=1),
        platform_name="linux",
    )
    assert r_none.cuda_available is False
    assert r_none.recommended_profile == "cpu-fast"

    # 4 GB NVIDIA GPU -> cpu-fast
    r_4gb = detect_hardware(
        runner=lambda cmd, *, timeout=3.0: _cp(
            "NVIDIA GeForce GTX 1650, 4096, 3800, 550.54\n" if cmd[0] == "nvidia-smi" else ""
        ),
        platform_name="linux",
    )
    assert r_4gb.cuda_available is True
    assert r_4gb.recommended_profile == "cpu-fast"
    assert r_4gb.primary_gpu is not None
    assert r_4gb.primary_gpu.vram_total_mb == 4096

    # 8 GB NVIDIA GPU -> gpu-balanced
    r_8gb = detect_hardware(
        runner=lambda cmd, *, timeout=3.0: _cp(
            "NVIDIA GeForce RTX 4060, 8188, 7900, 560.35\n" if cmd[0] == "nvidia-smi" else ""
        ),
        platform_name="linux",
    )
    assert r_8gb.recommended_profile == "gpu-balanced"

    # Multi-GPU (4 GB + 24 GB) -> picks 24 GB -> gpu-quality
    r_multi = detect_hardware(
        runner=lambda cmd, *, timeout=3.0: _cp(
            "NVIDIA T400, 4096, 3900, 560.35\n"
            "NVIDIA GeForce RTX 4090, 24564, 24000, 560.35\n"
            if cmd[0] == "nvidia-smi"
            else ""
        ),
        platform_name="linux",
    )
    assert r_multi.recommended_profile == "gpu-quality"
    assert r_multi.primary_gpu is not None
    assert r_multi.primary_gpu.name == "NVIDIA GeForce RTX 4090"
    assert r_multi.primary_gpu.vram_total_mb == 24564


def test_parse_proc_meminfo_and_non_nvidia_gpus() -> None:
    mem = parse_proc_meminfo(
        "MemTotal:       32768000 kB\n"
        "MemFree:         8192000 kB\n"
        "MemAvailable:   24576000 kB\n"
    )
    assert mem.total_mb == 32000
    assert mem.available_mb == 24000
    assert mem.total_gb == 31.25

    lspci_out = (
        "00:02.0 VGA compatible controller: Intel Corporation UHD Graphics 770\n"
        "03:00.0 VGA compatible controller: Advanced Micro Devices, Inc. [AMD/ATI] Radeon RX 7800 XT\n"
        "01:00.0 VGA compatible controller: NVIDIA Corporation AD102 [GeForce RTX 4090]\n"
    )
    parsed_linux = parse_lspci_gpus(lspci_out)
    assert len(parsed_linux) == 3
    assert parsed_linux[0].vendor == "intel"
    assert parsed_linux[0].cuda_supported is False
    assert parsed_linux[1].vendor == "amd"

    # When nvidia-smi already detected an NVIDIA card, duplicate NVIDIA entry from lspci is filtered.
    filtered = detect_non_nvidia_gpus(
        existing_nvidia_count=1,
        runner=lambda cmd, *, timeout=3.0: _cp(lspci_out),
        platform_name="linux",
    )
    assert all(g.vendor != "nvidia" for g in filtered)
    assert len(filtered) == 2

    # Windows CIM JSON parsing (single dict and list)
    cim_single = json.dumps({"Name": "AMD Radeon RX 6700 XT", "AdapterRAM": 4293918720})
    win_gpus = parse_windows_cim_gpus(cim_single)
    assert len(win_gpus) == 1
    assert win_gpus[0].vendor == "amd"
    assert win_gpus[0].cuda_supported is False
    assert win_gpus[0].vram_total_mb is not None and win_gpus[0].vram_total_mb > 0

    win_multi = detect_non_nvidia_gpus(
        existing_nvidia_count=0,
        runner=lambda cmd, *, timeout=3.0: _cp(
            json.dumps([
                {"Name": "Intel(R) Iris(R) Xe Graphics", "AdapterRAM": 1073741824},
                {"Name": "AMD Radeon(TM) Graphics", "AdapterRAM": 536870912},
            ])
        ),
        platform_name="win32",
    )
    assert len(win_multi) == 2
    assert {g.vendor for g in win_multi} == {"intel", "amd"}


def test_detect_memory_windows_fallback_mock() -> None:
    with patch("stood_dub.hardware.sys.platform", "win32"), patch(
        "stood_dub.hardware._detect_memory_windows",
        return_value=MemoryInfo(total_mb=16384, available_mb=10240),
    ):
        mem = detect_memory()
        assert mem.total_mb == 16384
        assert mem.available_mb == 10240


def test_recommend_profile_mentions_non_nvidia_gpu() -> None:
    report = HardwareReport(
        os="linux",
        cpu=CPUInfo(model="Test CPU", cores=8, architecture="x86_64"),
        memory=MemoryInfo(total_mb=16384, available_mb=12000),
        gpus=(GPUInfo(name="AMD Radeon RX 7800 XT", vendor="amd", cuda_supported=False),),
        cuda_available=False,
        primary_gpu=GPUInfo(name="AMD Radeon RX 7800 XT", vendor="amd", cuda_supported=False),
        recommended_profile="cpu-fast",
        recommendation_reason="",
        detected_at=0.0,
    )
    profile, reason = recommend_profile(report)
    assert profile == "cpu-fast"
    assert "AMD Radeon RX 7800 XT" in reason


def test_hardware_cli_json_output(capsys) -> None:
    clear_hardware_cache()
    fake_report = HardwareReport(
        os="linux",
        cpu=CPUInfo(model="Ryzen 9", cores=16, architecture="x86_64"),
        memory=MemoryInfo(total_mb=32768, available_mb=24576),
        gpus=(
            GPUInfo(
                name="NVIDIA GeForce RTX 4090",
                vendor="nvidia",
                cuda_supported=True,
                vram_total_mb=24564,
                vram_free_mb=24000,
                driver_version="560.35",
            ),
        ),
        cuda_available=True,
        primary_gpu=GPUInfo(
            name="NVIDIA GeForce RTX 4090",
            vendor="nvidia",
            cuda_supported=True,
            vram_total_mb=24564,
            vram_free_mb=24000,
            driver_version="560.35",
        ),
        recommended_profile="gpu-quality",
        recommendation_reason="Detected NVIDIA GeForce RTX 4090 with 24.0 GiB VRAM (>= 12 GiB); recommending gpu-quality.",
        detected_at=12345.0,
    )
    with patch("stood_dub.hardware_cli.detect_hardware", return_value=fake_report):
        rc = hardware_cli_main(["--json"])
    assert rc == 0
    payload = json.loads(capsys.readouterr().out)
    assert payload["recommended_profile"] == "gpu-quality"
    assert payload["hardware"]["cuda_available"] is True
    assert payload["hardware"]["cpu"]["cores"] == 16
    profile_ids = [p["id"] for p in payload["profiles"]]
    assert profile_ids == ["cpu-fast", "gpu-balanced", "gpu-quality"]
    by_id = {p["id"]: p for p in payload["profiles"]}
    assert by_id["cpu-fast"]["available"] is True
    assert by_id["gpu-balanced"]["available"] is False
    assert by_id["gpu-quality"]["available"] is False
