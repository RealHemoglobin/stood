"""Shared instrumentation helpers for Phase 22 GPU/CPU benchmarks."""

from __future__ import annotations

import json
import os
import subprocess
import time
from contextlib import contextmanager
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any, Iterator

import psutil


def _query_nvidia_smi_mem_mb() -> int | None:
    try:
        out = subprocess.check_output(
            [
                "nvidia-smi",
                "--query-gpu=memory.used",
                "--format=csv,noheader,nounits",
            ],
            text=True,
            stderr=subprocess.DEVNULL,
            timeout=5,
        ).strip()
        if not out:
            return None
        return int(out.splitlines()[0].strip())
    except Exception:
        return None


def _torch_peak_vram_mb() -> float | None:
    try:
        import torch

        if torch.cuda.is_available():
            return round(torch.cuda.max_memory_allocated() / (1024 * 1024), 1)
    except Exception:
        pass
    return None


def _reset_torch_peak_vram() -> None:
    try:
        import torch

        if torch.cuda.is_available():
            torch.cuda.reset_peak_memory_stats()
    except Exception:
        pass


def dir_size_mb(path: Path) -> float:
    if not path.exists():
        return 0.0
    total = 0
    for root, _, files in os.walk(path):
        for f in files:
            fp = Path(root) / f
            if fp.is_file() and not fp.is_symlink():
                total += fp.stat().st_size
    return round(total / (1024 * 1024), 1)


def percentile(values: list[float], p: float) -> float:
    if not values:
        return 0.0
    s = sorted(values)
    k = (len(s) - 1) * (p / 100.0)
    f = int(k)
    c = min(f + 1, len(s) - 1)
    if f == c:
        return s[f]
    return s[f] * (c - k) + s[c] * (k - f)


def summarize_latencies(latencies_s: list[float]) -> dict[str, float]:
    if not latencies_s:
        return {"mean_s": 0.0, "p95_s": 0.0, "min_s": 0.0, "max_s": 0.0, "total_s": 0.0}
    return {
        "mean_s": round(sum(latencies_s) / len(latencies_s), 3),
        "p95_s": round(percentile(latencies_s, 95), 3),
        "min_s": round(min(latencies_s), 3),
        "max_s": round(max(latencies_s), 3),
        "total_s": round(sum(latencies_s), 3),
    }


@dataclass
class RunMeasurement:
    cold_load_s: float = 0.0
    ram_before_mb: float = 0.0
    ram_after_mb: float = 0.0
    ram_delta_mb: float = 0.0
    vram_before_mb: int | None = None
    vram_after_mb: int | None = None
    vram_delta_mb: int | None = None
    torch_peak_vram_mb: float | None = None
    extra: dict[str, Any] = field(default_factory=dict)


@contextmanager
def measure_stage() -> Iterator[RunMeasurement]:
    proc = psutil.Process(os.getpid())
    m = RunMeasurement()
    m.ram_before_mb = round(proc.memory_info().rss / (1024 * 1024), 1)
    m.vram_before_mb = _query_nvidia_smi_mem_mb()
    _reset_torch_peak_vram()
    t0 = time.perf_counter()
    try:
        yield m
    finally:
        m.cold_load_s = round(time.perf_counter() - t0, 3)
        m.ram_after_mb = round(proc.memory_info().rss / (1024 * 1024), 1)
        m.ram_delta_mb = round(max(0.0, m.ram_after_mb - m.ram_before_mb), 1)
        m.vram_after_mb = _query_nvidia_smi_mem_mb()
        if m.vram_before_mb is not None and m.vram_after_mb is not None:
            m.vram_delta_mb = max(0, m.vram_after_mb - m.vram_before_mb)
        m.torch_peak_vram_mb = _torch_peak_vram_mb()


def save_json(path: Path, data: Any) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def measurement_to_dict(m: RunMeasurement) -> dict[str, Any]:
    return asdict(m)
