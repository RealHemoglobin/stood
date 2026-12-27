"""Lazy-loaded GPU runtime detection, VRAM monitoring, and CUDA cleanup helpers."""

from __future__ import annotations

import gc
import importlib.util
import shutil
import subprocess
from typing import Any

# Free VRAM threshold (7.5 GiB = 7680 MiB) below which auto low-VRAM mode engages.
LOW_VRAM_THRESHOLD_MB = 7680.0

_REQUIRED_GPU_MODULES: tuple[tuple[str, str], ...] = (
    ("torch", "torch (CUDA)"),
    ("llama_cpp", "llama-cpp-python"),
    ("qwen_tts", "qwen-tts"),
)


def _module_is_installed(module_name: str) -> bool:
    try:
        return importlib.util.find_spec(module_name) is not None
    except Exception:
        return False


def check_gpu_runtime_availability() -> tuple[bool, str | None]:
    """Check whether GPU dependencies and CUDA are available without crashing on CPU builds.

    Returns ``(True, None)`` when ready, or ``(False, reason)`` with an actionable message.
    """
    missing = [label for mod, label in _REQUIRED_GPU_MODULES if not _module_is_installed(mod)]
    if missing:
        missing_str = ", ".join(missing)
        return (
            False,
            f"Missing GPU runtime dependencies: {missing_str}. "
            "Install with 'uv sync --extra gpu' (or use --profile cpu-fast).",
        )

    try:
        import torch

        cuda_ok = bool(torch.cuda.is_available())
    except Exception as exc:
        return (
            False,
            f"Failed to initialize torch CUDA runtime: {exc}. "
            "Install CUDA-enabled PyTorch via 'uv sync --extra gpu' or use --profile cpu-fast.",
        )

    if not cuda_ok:
        return (
            False,
            "No CUDA-capable NVIDIA GPU detected by PyTorch (torch.cuda.is_available() is False). "
            "Use --profile cpu-fast (or STOOD_DUB_PROFILE=cpu-fast).",
        )

    return True, None


def _query_nvidia_smi() -> dict[str, float] | None:
    """Query total, used, and free VRAM (MiB) of GPU 0 via nvidia-smi (best-effort)."""
    if shutil.which("nvidia-smi") is None:
        return None
    try:
        proc = subprocess.run(
            [
                "nvidia-smi",
                "--query-gpu=memory.total,memory.used,memory.free",
                "--format=csv,noheader,nounits",
            ],
            capture_output=True,
            text=True,
            timeout=5,
            check=False,
        )
        if proc.returncode != 0 or not proc.stdout.strip():
            return None
        first_line = proc.stdout.strip().splitlines()[0]
        parts = [p.strip() for p in first_line.split(",")]
        if len(parts) < 3:
            return None
        total, used, free = float(parts[0]), float(parts[1]), float(parts[2])
        return {
            "total_mb": round(total, 2),
            "used_mb": round(used, 2),
            "free_mb": round(free, 2),
        }
    except Exception:
        return None


def get_vram_usage_mb() -> dict[str, float] | None:
    """Return VRAM usage stats in MiB from torch.cuda or nvidia-smi, or None on CPU."""
    info: dict[str, float] = {}

    if _module_is_installed("torch"):
        try:
            import torch

            if torch.cuda.is_available():
                free_b, total_b = torch.cuda.mem_get_info()
                allocated_b = torch.cuda.memory_allocated()
                reserved_b = torch.cuda.memory_reserved()
                mib = 1024.0 * 1024.0
                total_mb = total_b / mib
                free_mb = free_b / mib
                info.update({
                    "total_mb": round(total_mb, 2),
                    "free_mb": round(free_mb, 2),
                    "used_mb": round(max(0.0, total_mb - free_mb), 2),
                    "allocated_mb": round(allocated_b / mib, 2),
                    "reserved_mb": round(reserved_b / mib, 2),
                })
                return info
        except Exception:
            pass

    return _query_nvidia_smi()


def get_vram_used_mb() -> float | None:
    """Return currently used VRAM in MiB, or None if unavailable."""
    stats = get_vram_usage_mb()
    if stats is None:
        return None
    return stats.get("used_mb")


def get_free_vram_mb() -> float | None:
    """Return currently free VRAM in MiB, or None if unavailable."""
    stats = get_vram_usage_mb()
    if stats is None:
        return None
    return stats.get("free_mb")


def release_cuda_memory() -> None:
    """Run garbage collection and release cached CUDA allocations (best-effort)."""
    gc.collect()
    if not _module_is_installed("torch"):
        return
    try:
        import torch

        if torch.cuda.is_available():
            torch.cuda.empty_cache()
            if hasattr(torch.cuda, "ipc_collect"):
                torch.cuda.ipc_collect()
    except Exception:
        pass


def resolve_low_vram_mode(
    mode: str | bool | None,
    *,
    is_gpu_profile: bool,
    free_vram_mb_fn: Any = get_free_vram_mb,
    threshold_mb: float = LOW_VRAM_THRESHOLD_MB,
) -> bool:
    """Determine whether sequential stage unloading (low-VRAM mode) should be active."""
    if not is_gpu_profile:
        return False

    if isinstance(mode, bool):
        return mode

    normalized = (mode or "auto").strip().lower()
    if normalized in ("on", "1", "true", "yes"):
        return True
    if normalized in ("off", "0", "false", "no"):
        return False

    # "auto": engage low-VRAM when free VRAM is below threshold (e.g. 6 GB cards).
    free_mb = free_vram_mb_fn()
    if free_mb is None:
        return False
    return float(free_mb) < threshold_mb
