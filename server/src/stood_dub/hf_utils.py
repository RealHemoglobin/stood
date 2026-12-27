"""Windows-safe helpers for Hugging Face Hub downloads."""

from __future__ import annotations

import os
from pathlib import Path
from typing import Any


def prewarm_hf_symlink_check(
    repo_id: str,
    *,
    cache_dir: str | Path | None = None,
    repo_type: str = "model",
) -> None:
    """Pre-populate huggingface_hub's symlink capability cache on the calling thread.

    huggingface_hub<=0.36 has a thread-safety race in `are_symlinks_supported()`:
    it optimistically stores `True` before testing `os.symlink()`, so parallel
    worker threads inside `snapshot_download()` can observe `True` and crash with
    `[WinError 1314]` on Windows machines without Developer Mode.
    """
    if os.name != "nt":
        return
    try:
        from huggingface_hub import constants
        from huggingface_hub.file_download import are_symlinks_supported, repo_folder_name
    except Exception:
        return

    base = Path(cache_dir) if cache_dir is not None else Path(constants.HF_HUB_CACHE)
    storage_folder = base / repo_folder_name(repo_id=repo_id, repo_type=repo_type)
    try:
        are_symlinks_supported(base)
        are_symlinks_supported(storage_folder)
    except Exception:
        pass


def safe_snapshot_download(*, repo_id: str, **kwargs: Any) -> str:
    """Call `huggingface_hub.snapshot_download` after pre-warming the Windows symlink check."""
    from huggingface_hub import snapshot_download

    prewarm_hf_symlink_check(
        repo_id,
        cache_dir=kwargs.get("cache_dir"),
        repo_type=str(kwargs.get("repo_type") or "model"),
    )
    return snapshot_download(repo_id=repo_id, **kwargs)
