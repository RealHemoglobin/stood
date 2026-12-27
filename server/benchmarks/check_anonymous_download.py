"""Verify 100% anonymous Hugging Face access (no HF_TOKEN, no gated repos).

Usage:
    env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN HF_HOME=/tmp/stood-anon-check \
        uv run --project server/benchmarks python server/benchmarks/check_anonymous_download.py
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class RepoSpec:
    stage: str
    repo_id: str
    role: str
    required_files: tuple[str, ...] = ()


# Winning / shortlisted GPU candidates for Phase 22 (zero token, permissive license).
CANDIDATE_REPOS: tuple[RepoSpec, ...] = (
    # STT
    RepoSpec("stt", "mobiuslabsgmbh/faster-whisper-large-v3-turbo", "gpu-balanced / gpu-quality", ("model.bin", "config.json", "tokenizer.json")),
    RepoSpec("stt", "Systran/faster-whisper-large-v3", "gpu-quality alt", ("model.bin", "config.json", "tokenizer.json")),
    # Translation (GGUF, Apache 2.0)
    RepoSpec("translation", "Qwen/Qwen3-4B-GGUF", "gpu-balanced", ("Qwen3-4B-Q4_K_M.gguf",)),
    RepoSpec("translation", "Qwen/Qwen3-8B-GGUF", "gpu-quality", ("Qwen3-8B-Q4_K_M.gguf",)),
    RepoSpec("translation", "Qwen/Qwen2.5-7B-Instruct-GGUF", "comparison alt", ("qwen2.5-7b-instruct-q4_k_m-00001-of-00002.gguf",)),
    # TTS (zero-shot multilingual, Apache 2.0 / MIT)
    RepoSpec("tts", "Qwen/Qwen3-TTS-12Hz-0.6B-Base", "gpu-balanced", ("model.safetensors", "config.json")),
    RepoSpec("tts", "Qwen/Qwen3-TTS-12Hz-1.7B-Base", "gpu-quality", ("model.safetensors", "config.json")),
    RepoSpec("tts", "ResembleAI/chatterbox", "gpu-balanced / alt", ("t3_mtl23ls_v3.safetensors", "s3gen_v3.safetensors", "ve.safetensors")),
)


def _check_http_head(url: str, timeout: int = 20) -> int:
    req = urllib.request.Request(
        url,
        method="HEAD",
        headers={"User-Agent": "stood-dub-anon-check/1.0"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.status


def verify_repo(spec: RepoSpec, check_resolve: bool = True) -> dict:
    # Ensure no auth token leaks into requests
    for key in ("HF_TOKEN", "HUGGING_FACE_HUB_TOKEN"):
        if os.environ.get(key):
            raise RuntimeError(f"Environment variable {key} must be unset for anonymous check.")

    api_url = f"https://huggingface.co/api/models/{spec.repo_id}"
    req = urllib.request.Request(api_url, headers={"User-Agent": "stood-dub-anon-check/1.0"})
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            meta = json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        return {
            "stage": spec.stage,
            "repo_id": spec.repo_id,
            "role": spec.role,
            "ok": False,
            "error": f"API HTTP {exc.code}",
        }

    gated = meta.get("gated", False)
    license_name = (meta.get("cardData") or {}).get("license")
    if not license_name:
        for tag in meta.get("tags") or []:
            if tag.startswith("license:"):
                license_name = tag.split(":", 1)[1]
                break

    file_checks: dict[str, str] = {}
    ok = not bool(gated)
    if check_resolve and ok:
        for fname in spec.required_files:
            url = f"https://huggingface.co/{spec.repo_id}/resolve/main/{fname}"
            try:
                status = _check_http_head(url)
                file_checks[fname] = f"HTTP {status}"
                if status >= 400:
                    ok = False
            except urllib.error.HTTPError as exc:
                file_checks[fname] = f"HTTP {exc.code}"
                ok = False
            except Exception as exc:
                file_checks[fname] = f"ERR: {exc}"
                ok = False

    return {
        "stage": spec.stage,
        "repo_id": spec.repo_id,
        "role": spec.role,
        "gated": gated,
        "license": license_name,
        "file_checks": file_checks,
        "ok": ok,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify anonymous HF downloads without HF_TOKEN.")
    parser.add_argument("--json-out", type=Path, default=None, help="Optional JSON report path.")
    parser.add_argument("--skip-files", action="store_true", help="Only check repo metadata API.")
    args = parser.parse_args()

    results = []
    all_ok = True
    print("Checking anonymous Hugging Face access (no HF_TOKEN)...")
    for spec in CANDIDATE_REPOS:
        res = verify_repo(spec, check_resolve=not args.skip_files)
        results.append(res)
        status = "PASS" if res["ok"] else "FAIL"
        all_ok = all_ok and res["ok"]
        extra = f"gated={res.get('gated')} license={res.get('license')}"
        if res.get("error"):
            extra = res["error"]
        print(f"  [{status}] {spec.stage:<11} {spec.repo_id:<46} {extra}")
        for fname, fstat in res.get("file_checks", {}).items():
            print(f"         └─ {fname}: {fstat}")

    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(json.dumps(results, indent=2) + "\n", encoding="utf-8")

    return 0 if all_ok else 1


if __name__ == "__main__":
    sys.exit(main())
