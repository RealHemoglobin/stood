"""Local hardware detection (CPU, RAM, GPU/VRAM) using only the Python standard library."""

from __future__ import annotations

import ctypes
import json
import os
import platform
import re
import shutil
import subprocess
import sys
import threading
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable, Sequence

_SUBPROCESS_TIMEOUT_S = 3.0

# VRAM thresholds aligned with docs/gpu-models-benchmark.md and specs/tech-stack.md
BALANCED_MIN_VRAM_MB = 6144  # 6 GiB
QUALITY_MIN_VRAM_MB = 12288  # 12 GiB

SubprocessRunner = Callable[..., subprocess.CompletedProcess[str]]


@dataclass(frozen=True, slots=True)
class CPUInfo:
    """Basic CPU identification."""

    model: str
    cores: int
    architecture: str

    def to_dict(self) -> dict[str, Any]:
        return {
            "model": self.model,
            "cores": self.cores,
            "architecture": self.architecture,
        }


@dataclass(frozen=True, slots=True)
class MemoryInfo:
    """System RAM capacity in MiB."""

    total_mb: int
    available_mb: int | None = None

    @property
    def total_gb(self) -> float:
        return round(self.total_mb / 1024.0, 2)

    @property
    def available_gb(self) -> float | None:
        if self.available_mb is None:
            return None
        return round(self.available_mb / 1024.0, 2)

    def to_dict(self) -> dict[str, Any]:
        return {
            "total_mb": self.total_mb,
            "available_mb": self.available_mb,
            "total_gb": self.total_gb,
            "available_gb": self.available_gb,
        }


@dataclass(frozen=True, slots=True)
class GPUInfo:
    """Detected GPU device (NVIDIA CUDA or informational non-NVIDIA)."""

    name: str
    vendor: str
    cuda_supported: bool
    vram_total_mb: int | None = None
    vram_free_mb: int | None = None
    driver_version: str | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "name": self.name,
            "vendor": self.vendor,
            "cuda_supported": self.cuda_supported,
            "vram_total_mb": self.vram_total_mb,
            "vram_free_mb": self.vram_free_mb,
            "driver_version": self.driver_version,
        }


@dataclass(frozen=True, slots=True)
class HardwareReport:
    """Immutable snapshot of local machine hardware and profile recommendation."""

    os: str
    cpu: CPUInfo
    memory: MemoryInfo
    gpus: tuple[GPUInfo, ...]
    cuda_available: bool
    primary_gpu: GPUInfo | None
    recommended_profile: str
    recommendation_reason: str
    detected_at: float

    def summary(self) -> dict[str, Any]:
        """Compact summary suitable for GET /health."""
        return {
            "cpu_cores": self.cpu.cores,
            "ram_total_mb": self.memory.total_mb,
            "cuda_available": self.cuda_available,
            "gpu_name": self.primary_gpu.name if self.primary_gpu is not None else None,
            "vram_total_mb": (
                self.primary_gpu.vram_total_mb if self.primary_gpu is not None else None
            ),
        }

    def to_dict(self) -> dict[str, Any]:
        return {
            "os": self.os,
            "cpu": self.cpu.to_dict(),
            "memory": self.memory.to_dict(),
            "gpus": [gpu.to_dict() for gpu in self.gpus],
            "cuda_available": self.cuda_available,
            "primary_gpu": self.primary_gpu.to_dict() if self.primary_gpu is not None else None,
            "recommended_profile": self.recommended_profile,
            "recommendation_reason": self.recommendation_reason,
            "detected_at": self.detected_at,
        }


def _default_run(cmd: Sequence[str], *, timeout: float = _SUBPROCESS_TIMEOUT_S) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        list(cmd),
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
        check=False,
    )


def _infer_vendor(name: str) -> str:
    low = name.lower()
    if "nvidia" in low or "geforce" in low or "quadro" in low or "rtx" in low or "gtx" in low or "tesla" in low:
        return "nvidia"
    if "amd" in low or "radeon" in low or "ati " in low or low.startswith("ati"):
        return "amd"
    if "intel" in low or "iris" in low or "uhd graphics" in low or "arc " in low:
        return "intel"
    if "apple" in low:
        return "apple"
    return "other"


def _detect_cpu_model_linux(cpuinfo_path: Path = Path("/proc/cpuinfo")) -> str | None:
    if not cpuinfo_path.is_file():
        return None
    try:
        for line in cpuinfo_path.read_text(encoding="utf-8", errors="replace").splitlines():
            if line.lower().startswith("model name") and ":" in line:
                value = line.split(":", 1)[1].strip()
                if value:
                    return value
    except OSError:
        return None
    return None


def _detect_cpu_model_windows() -> str | None:
    try:
        import winreg  # type: ignore[import-not-found]

        with winreg.OpenKey(
            winreg.HKEY_LOCAL_MACHINE,
            r"HARDWARE\DESCRIPTION\System\CentralProcessor\0",
        ) as key:
            value, _ = winreg.QueryValueEx(key, "ProcessorNameString")
            cleaned = str(value).strip()
            return cleaned or None
    except Exception:
        return None


def detect_cpu() -> CPUInfo:
    """Detect logical core count, architecture, and CPU model name."""
    cores = os.cpu_count() or 1
    arch = platform.machine() or "unknown"
    model: str | None = None

    if sys.platform.startswith("linux"):
        model = _detect_cpu_model_linux()
    elif sys.platform == "win32":
        model = _detect_cpu_model_windows()

    if not model:
        proc = platform.processor().strip()
        model = proc if proc else "unknown"

    return CPUInfo(model=model, cores=cores, architecture=arch)


def parse_proc_meminfo(text: str) -> MemoryInfo:
    """Parse Linux /proc/meminfo contents into MemoryInfo (MiB)."""
    total_kb: int | None = None
    avail_kb: int | None = None
    for line in text.splitlines():
        if line.startswith("MemTotal:"):
            parts = line.split()
            if len(parts) >= 2 and parts[1].isdigit():
                total_kb = int(parts[1])
        elif line.startswith("MemAvailable:"):
            parts = line.split()
            if len(parts) >= 2 and parts[1].isdigit():
                avail_kb = int(parts[1])
    total_mb = (total_kb // 1024) if total_kb is not None else 0
    avail_mb = (avail_kb // 1024) if avail_kb is not None else None
    return MemoryInfo(total_mb=total_mb, available_mb=avail_mb)


def _detect_memory_linux(meminfo_path: Path = Path("/proc/meminfo")) -> MemoryInfo | None:
    if not meminfo_path.is_file():
        return None
    try:
        return parse_proc_meminfo(meminfo_path.read_text(encoding="utf-8", errors="replace"))
    except OSError:
        return None


def _detect_memory_windows() -> MemoryInfo | None:
    try:
        class _MemoryStatusEx(ctypes.Structure):
            _fields_ = [
                ("dwLength", ctypes.c_ulong),
                ("dwMemoryLoad", ctypes.c_ulong),
                ("ullTotalPhys", ctypes.c_ulonglong),
                ("ullAvailPhys", ctypes.c_ulonglong),
                ("ullTotalPageFile", ctypes.c_ulonglong),
                ("ullAvailPageFile", ctypes.c_ulonglong),
                ("ullTotalVirtual", ctypes.c_ulonglong),
                ("ullAvailVirtual", ctypes.c_ulonglong),
                ("ullAvailExtendedVirtual", ctypes.c_ulonglong),
            ]

        status = _MemoryStatusEx()
        status.dwLength = ctypes.sizeof(_MemoryStatusEx)
        if not ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status)):  # type: ignore[attr-defined]
            return None
        mib = 1024 * 1024
        return MemoryInfo(
            total_mb=int(status.ullTotalPhys // mib),
            available_mb=int(status.ullAvailPhys // mib),
        )
    except Exception:
        return None


def detect_memory() -> MemoryInfo:
    """Detect total and available system RAM using only the standard library."""
    if sys.platform.startswith("linux"):
        info = _detect_memory_linux()
        if info is not None and info.total_mb > 0:
            return info
    elif sys.platform == "win32":
        info = _detect_memory_windows()
        if info is not None and info.total_mb > 0:
            return info

    # Generic POSIX fallback (total RAM only)
    try:
        page_size = os.sysconf("SC_PAGE_SIZE")
        phys_pages = os.sysconf("SC_PHYS_PAGES")
        if page_size > 0 and phys_pages > 0:
            return MemoryInfo(total_mb=int((page_size * phys_pages) // (1024 * 1024)), available_mb=None)
    except (AttributeError, ValueError, OSError):
        pass

    return MemoryInfo(total_mb=0, available_mb=None)


def _parse_int_or_none(raw: str) -> int | None:
    cleaned = raw.strip()
    if not cleaned or cleaned.upper() in ("N/A", "[N/A]", "NOT SUPPORTED"):
        return None
    try:
        return int(round(float(cleaned)))
    except ValueError:
        return None


def parse_nvidia_smi_output(stdout: str) -> list[GPUInfo]:
    """Parse CSV output from nvidia-smi --query-gpu=name,memory.total,memory.free,driver_version."""
    gpus: list[GPUInfo] = []
    for raw_line in stdout.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        parts = [p.strip() for p in line.split(",")]
        if len(parts) < 2:
            continue
        name = parts[0]
        if not name:
            continue
        vram_total = _parse_int_or_none(parts[1])
        vram_free = _parse_int_or_none(parts[2]) if len(parts) >= 3 else None
        driver = parts[3] if len(parts) >= 4 and parts[3] else None
        gpus.append(
            GPUInfo(
                name=name,
                vendor="nvidia",
                cuda_supported=True,
                vram_total_mb=vram_total,
                vram_free_mb=vram_free,
                driver_version=driver,
            )
        )
    return gpus


def detect_nvidia_gpus(
    *,
    runner: SubprocessRunner = _default_run,
    timeout: float = _SUBPROCESS_TIMEOUT_S,
) -> list[GPUInfo]:
    """Detect CUDA-capable NVIDIA GPUs via nvidia-smi."""
    cmd = [
        "nvidia-smi",
        "--query-gpu=name,memory.total,memory.free,driver_version",
        "--format=csv,noheader,nounits",
    ]
    try:
        proc = runner(cmd, timeout=timeout)
    except (FileNotFoundError, OSError, subprocess.TimeoutExpired):
        return []
    if proc.returncode != 0 or not proc.stdout:
        return []
    return parse_nvidia_smi_output(proc.stdout)


_LSPCI_GPU_RE = re.compile(
    r"(?:VGA compatible controller|3D controller|Display controller)\s*:\s*(.+)",
    re.IGNORECASE,
)


def parse_lspci_gpus(stdout: str) -> list[GPUInfo]:
    """Extract informational non-NVIDIA GPU entries from `lspci` output."""
    gpus: list[GPUInfo] = []
    for raw_line in stdout.splitlines():
        match = _LSPCI_GPU_RE.search(raw_line)
        if not match:
            continue
        name = match.group(1).strip()
        if not name:
            continue
        vendor = _infer_vendor(name)
        gpus.append(
            GPUInfo(
                name=name,
                vendor=vendor,
                cuda_supported=False,
                vram_total_mb=None,
                vram_free_mb=None,
                driver_version=None,
            )
        )
    return gpus


def parse_windows_cim_gpus(stdout: str) -> list[GPUInfo]:
    """Extract informational GPU entries from PowerShell Get-CimInstance Win32_VideoController JSON."""
    cleaned = stdout.strip()
    if not cleaned:
        return []
    try:
        data = json.loads(cleaned)
    except json.JSONDecodeError:
        return []
    items = data if isinstance(data, list) else [data]
    gpus: list[GPUInfo] = []
    for item in items:
        if not isinstance(item, dict):
            continue
        name = str(item.get("Name") or "").strip()
        if not name:
            continue
        vendor = _infer_vendor(name)
        raw_ram = item.get("AdapterRAM")
        vram_mb: int | None = None
        if isinstance(raw_ram, (int, float)) and raw_ram > 0:
            vram_mb = int(raw_ram // (1024 * 1024))
        gpus.append(
            GPUInfo(
                name=name,
                vendor=vendor,
                cuda_supported=False,
                vram_total_mb=vram_mb,
                vram_free_mb=None,
                driver_version=None,
            )
        )
    return gpus


def detect_non_nvidia_gpus(
    *,
    existing_nvidia_count: int = 0,
    runner: SubprocessRunner = _default_run,
    timeout: float = _SUBPROCESS_TIMEOUT_S,
    platform_name: str | None = None,
) -> list[GPUInfo]:
    """Best-effort detection of non-NVIDIA GPUs for informational diagnostics."""
    plat = platform_name or sys.platform
    detected: list[GPUInfo] = []

    if plat.startswith("linux"):
        if runner is _default_run and shutil.which("lspci") is None:
            return []
        try:
            proc = runner(["lspci"], timeout=timeout)
        except (FileNotFoundError, OSError, subprocess.TimeoutExpired):
            return []
        if proc.returncode == 0 and proc.stdout:
            detected = parse_lspci_gpus(proc.stdout)
    elif plat == "win32":
        ps_cmd = [
            "powershell",
            "-NoProfile",
            "-NonInteractive",
            "-Command",
            "Get-CimInstance Win32_VideoController | Select-Object Name,AdapterRAM | ConvertTo-Json -Compress",
        ]
        try:
            proc = runner(ps_cmd, timeout=timeout)
        except (FileNotFoundError, OSError, subprocess.TimeoutExpired):
            return []
        if proc.returncode == 0 and proc.stdout:
            detected = parse_windows_cim_gpus(proc.stdout)

    if existing_nvidia_count > 0:
        # Avoid duplicating NVIDIA cards already reported with exact VRAM by nvidia-smi.
        return [gpu for gpu in detected if gpu.vendor != "nvidia"]
    return detected


def select_primary_gpu(gpus: Sequence[GPUInfo]) -> GPUInfo | None:
    """Pick the best GPU: CUDA GPU with highest VRAM first, else first detected GPU."""
    cuda_gpus = [g for g in gpus if g.cuda_supported]
    if cuda_gpus:
        return max(cuda_gpus, key=lambda g: g.vram_total_mb or 0)
    return gpus[0] if gpus else None


def recommend_profile(report: HardwareReport) -> tuple[str, str]:
    """Return (profile_id, human_readable_reason) based on Fase 22 VRAM thresholds."""
    cuda_gpus = [g for g in report.gpus if g.cuda_supported]
    if not cuda_gpus:
        if report.gpus:
            names = ", ".join(g.name for g in report.gpus[:2])
            return (
                "cpu-fast",
                f"No CUDA-capable NVIDIA GPU detected (found: {names}); recommending cpu-fast.",
            )
        return (
            "cpu-fast",
            "No CUDA-capable NVIDIA GPU detected; recommending cpu-fast.",
        )

    best = max(cuda_gpus, key=lambda g: g.vram_total_mb or 0)
    vram_mb = best.vram_total_mb or 0
    vram_gb = round(vram_mb / 1024.0, 1)

    if vram_mb >= QUALITY_MIN_VRAM_MB:
        return (
            "gpu-quality",
            f"Detected {best.name} with {vram_gb:.1f} GiB VRAM (>= 12 GiB); recommending gpu-quality.",
        )
    if vram_mb >= BALANCED_MIN_VRAM_MB:
        return (
            "gpu-balanced",
            f"Detected {best.name} with {vram_gb:.1f} GiB VRAM (6-11.9 GiB); recommending gpu-balanced.",
        )
    return (
        "cpu-fast",
        f"Detected {best.name} with {vram_gb:.1f} GiB VRAM (< 6 GiB); recommending cpu-fast.",
    )


_CACHE_LOCK = threading.Lock()
_CACHED_REPORT: HardwareReport | None = None


def clear_hardware_cache() -> None:
    """Clear the cached HardwareReport (primarily for tests)."""
    global _CACHED_REPORT
    with _CACHE_LOCK:
        _CACHED_REPORT = None


def _build_report(
    *,
    runner: SubprocessRunner = _default_run,
    timeout: float = _SUBPROCESS_TIMEOUT_S,
    platform_name: str | None = None,
) -> HardwareReport:
    cpu = detect_cpu()
    memory = detect_memory()
    nvidia_gpus = detect_nvidia_gpus(runner=runner, timeout=timeout)
    other_gpus = detect_non_nvidia_gpus(
        existing_nvidia_count=len(nvidia_gpus),
        runner=runner,
        timeout=timeout,
        platform_name=platform_name,
    )
    all_gpus = tuple(nvidia_gpus + other_gpus)
    cuda_available = bool(nvidia_gpus)
    primary = select_primary_gpu(all_gpus)

    preliminary = HardwareReport(
        os=platform_name or sys.platform,
        cpu=cpu,
        memory=memory,
        gpus=all_gpus,
        cuda_available=cuda_available,
        primary_gpu=primary,
        recommended_profile="cpu-fast",
        recommendation_reason="",
        detected_at=time.time(),
    )
    rec_profile, rec_reason = recommend_profile(preliminary)
    return HardwareReport(
        os=preliminary.os,
        cpu=preliminary.cpu,
        memory=preliminary.memory,
        gpus=preliminary.gpus,
        cuda_available=preliminary.cuda_available,
        primary_gpu=preliminary.primary_gpu,
        recommended_profile=rec_profile,
        recommendation_reason=rec_reason,
        detected_at=preliminary.detected_at,
    )


def detect_hardware(
    *,
    force_refresh: bool = False,
    runner: SubprocessRunner | None = None,
    timeout: float = _SUBPROCESS_TIMEOUT_S,
    platform_name: str | None = None,
) -> HardwareReport:
    """Detect local hardware and cache the report unless force_refresh or custom runner is passed."""
    global _CACHED_REPORT

    # Custom probes bypass the global cache so unit tests remain isolated and deterministic.
    if runner is not None or platform_name is not None:
        return _build_report(
            runner=runner or _default_run,
            timeout=timeout,
            platform_name=platform_name,
        )

    with _CACHE_LOCK:
        if not force_refresh and _CACHED_REPORT is not None:
            return _CACHED_REPORT
        report = _build_report(timeout=timeout)
        _CACHED_REPORT = report
        return report
