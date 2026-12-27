"""CLI utility (`stood-dub-models`) to inspect environment and pre-download local models."""

from __future__ import annotations

import argparse
import json
import os
import platform
import shutil
import sys
from pathlib import Path
from typing import Any, Callable, Sequence

from stood_dub.engine import AVAILABLE_WHISPER_MODELS
from stood_dub.gpu_stt import GPU_STT_BALANCED_REPO, GPU_STT_QUALITY_REPO
from stood_dub.gpu_translator import (
    APPROVED_GGUF_MODELS,
    GPU_TRANSLATOR_BALANCED_REPO,
    GPU_TRANSLATOR_QUALITY_REPO,
)
from stood_dub.translator import DEFAULT_MODEL_REGISTRY, normalize_lang, resolve_route
from stood_dub.tts import NEUTTS_DEFAULT_REPO, resolve_neutts_model_dir

SUPPORTED_PROFILES: tuple[str, ...] = ("cpu-fast", "gpu-balanced", "gpu-quality")

GPU_PROFILE_SPECS: dict[str, dict[str, Any]] = {
    "gpu-balanced": {
        "disk_estimate_gb": 4.5,
        "stt": {"repo_id": GPU_STT_BALANCED_REPO, "allow_patterns": None},
        "translator": {
            "repo_id": GPU_TRANSLATOR_BALANCED_REPO,
            "allow_patterns": list(APPROVED_GGUF_MODELS[GPU_TRANSLATOR_BALANCED_REPO].allow_patterns),
        },
        "tts": {"repo_id": NEUTTS_DEFAULT_REPO, "allow_patterns": None, "engine": "neutts"},
    },
    "gpu-quality": {
        "disk_estimate_gb": 7.5,
        "stt": {"repo_id": GPU_STT_QUALITY_REPO, "allow_patterns": None},
        "translator": {
            "repo_id": GPU_TRANSLATOR_QUALITY_REPO,
            "allow_patterns": list(APPROVED_GGUF_MODELS[GPU_TRANSLATOR_QUALITY_REPO].allow_patterns),
        },
        "tts": {"repo_id": NEUTTS_DEFAULT_REPO, "allow_patterns": None, "engine": "neutts"},
    },
}

EXIT_OK = 0
EXIT_ERROR = 1
EXIT_BAD_ARGS = 2
EXIT_HF_AUTH_REQUIRED = 3

NEUTTS_REPO = "neuphonic/neutts-mini-1"
WHISPER_REPO_PREFIX = "Systran/faster-whisper-"

TRANSLATION_ALLOW_PATTERNS = [
    "model.bin",
    "config.json",
    "shared_vocabulary.txt",
    "shared_vocabulary.json",
    "source.spm",
    "target.spm",
    "vocab.json",
]


def _default_hf_hub_dir() -> Path:
    hf_home = os.environ.get("HF_HOME")
    if hf_home:
        return Path(hf_home) / "hub"
    return Path.home() / ".cache" / "huggingface" / "hub"


def _repo_cache_name(repo_id: str) -> str:
    return f"models--{repo_id.replace('/', '--')}"


def _is_repo_cached(repo_id: str, cache_dirs: Sequence[Path]) -> bool:
    folder = _repo_cache_name(repo_id)
    for root in cache_dirs:
        candidate = root / folder
        if candidate.is_dir():
            snapshots = candidate / "snapshots"
            if snapshots.is_dir() and any(snapshots.iterdir()):
                return True
            if any(candidate.iterdir()):
                return True
    return False


def _disk_free_gb(target: Path) -> float | None:
    probe = target
    while not probe.exists() and probe != probe.parent:
        probe = probe.parent
    try:
        usage = shutil.disk_usage(probe)
        return round(usage.free / (1024.0 ** 3), 2)
    except OSError:
        return None


def parse_lang_pair(raw: str) -> tuple[str, str]:
    sep = ":" if ":" in raw else ("->" if "->" in raw else ("-" if "-" in raw else None))
    if sep is None:
        raise ValueError(f"Invalid language pair '{raw}'. Expected format SRC:TGT (e.g. en:es).")
    src_raw, tgt_raw = raw.split(sep, 1)
    src = normalize_lang(src_raw)
    tgt = normalize_lang(tgt_raw)
    if not src or not tgt:
        raise ValueError(f"Invalid language pair '{raw}'. Expected format SRC:TGT (e.g. en:es).")
    return src, tgt


def resolve_translation_repos(pairs: Sequence[tuple[str, str]]) -> list[tuple[tuple[str, str], str]]:
    seen: set[tuple[str, str]] = set()
    resolved: list[tuple[tuple[str, str], str]] = []
    for src, tgt in pairs:
        route = resolve_route(src, tgt, DEFAULT_MODEL_REGISTRY)
        for hop in route.hops:
            if hop not in seen:
                seen.add(hop)
                resolved.append((hop, DEFAULT_MODEL_REGISTRY[hop]))
    return resolved


def is_hf_auth_or_license_error(exc: BaseException) -> bool:
    """Return True when an exception indicates a gated repo, missing token, or HTTP 401/403."""
    cls_name = type(exc).__name__
    if cls_name in ("GatedRepoError", "LocalTokenNotFoundError"):
        return True
    response = getattr(exc, "response", None)
    status_code = getattr(response, "status_code", None)
    if status_code in (401, 403):
        return True
    msg = str(exc).lower()
    markers = (
        "401",
        "403",
        "gated",
        "unauthorized",
        "forbidden",
        "access to model",
        "authentication",
        "hf_token",
    )
    return any(m in msg for m in markers)


def format_hf_auth_help(repo_id: str) -> str:
    return (
        f"\n[Stood Dub] No se pudo acceder a '{repo_id}' (requiere aceptar licencia o autenticarse en Hugging Face).\n"
        f"  1. Visita https://huggingface.co/{repo_id} y acepta las condiciones de acceso.\n"
        "  2. Ejecuta 'hf auth login' (o define la variable de entorno HF_TOKEN).\n"
        "  3. Vuelve a ejecutar: uv run stood-dub-models --skip-whisper --no-translation-pair\n"
    )


def _cache_dirs_for(models_dir: Path | None) -> list[Path]:
    dirs: list[Path] = []
    if models_dir is not None:
        dirs.extend([
            models_dir,
            models_dir / "whisper",
            models_dir / "translation",
            models_dir / "tts",
        ])
    dirs.append(_default_hf_hub_dir())
    return dirs


def check_gpu_profile_environment(
    profile: str,
    *,
    models_dir: Path | None = None,
) -> dict[str, Any]:
    """Inspect cache and disk status for a GPU profile without requiring HF_TOKEN."""
    spec = GPU_PROFILE_SPECS[profile]
    cache_dirs = _cache_dirs_for(models_dir)
    primary_cache = models_dir if models_dir is not None else _default_hf_hub_dir()

    models_info: dict[str, Any] = {}
    missing: list[str] = []
    bundled_neutts = resolve_neutts_model_dir()
    for stage in ("stt", "translator", "tts"):
        repo_id = spec[stage]["repo_id"]
        is_neutts = spec[stage].get("engine") == "neutts"
        if is_neutts and bundled_neutts is not None:
            cached = True
        else:
            cached = _is_repo_cached(repo_id, cache_dirs)
        if not cached:
            missing.append(stage)
        models_info[stage] = {
            "repo_id": repo_id,
            "cached": cached,
            "anonymous_download": not is_neutts,
            "allow_patterns": spec[stage]["allow_patterns"],
        }
        if is_neutts and bundled_neutts is not None:
            models_info[stage]["bundled"] = True
            models_info[stage]["local_dir"] = str(bundled_neutts)

    return {
        "profile": profile,
        "python_version": platform.python_version(),
        "platform": sys.platform,
        "arch": platform.machine(),
        "cpu_count": os.cpu_count() or 1,
        "cache_dir": str(primary_cache),
        "disk_free_gb": _disk_free_gb(primary_cache),
        "disk_estimate_gb": spec["disk_estimate_gb"],
        "hf_token_required": False,
        "hf_token_configured": bool(os.environ.get("HF_TOKEN") or os.environ.get("HUGGING_FACE_HUB_TOKEN")),
        "missing_models": missing,
        "models": models_info,
    }


def _default_download_gpu_repo(
    repo_id: str,
    *,
    stage: str,
    allow_patterns: list[str] | None,
    models_dir: Path | None,
) -> str:
    """Download a GPU model repository strictly anonymously (token=False)."""
    from stood_dub.hf_utils import safe_snapshot_download

    kwargs: dict[str, Any] = {
        "repo_id": repo_id,
        "token": False,
    }
    if allow_patterns:
        kwargs["allow_patterns"] = allow_patterns
    if models_dir is not None:
        sub_name = "whisper" if stage == "stt" else ("translation" if stage == "translator" else "tts")
        target = models_dir / sub_name
        target.mkdir(parents=True, exist_ok=True)
        kwargs["cache_dir"] = str(target)
    return safe_snapshot_download(**kwargs)


def check_environment(
    *,
    whisper_model: str = "small",
    lang_pairs: Sequence[tuple[str, str]] = (("en", "es"),),
    models_dir: Path | None = None,
    include_tts: bool = True,
    include_whisper: bool = True,
    include_translation: bool = True,
) -> dict[str, Any]:
    cache_dirs = _cache_dirs_for(models_dir)
    primary_cache = models_dir if models_dir is not None else _default_hf_hub_dir()

    whisper_repo = f"{WHISPER_REPO_PREFIX}{whisper_model}"
    translation_items: list[dict[str, Any]] = []
    if include_translation:
        for (src, tgt), repo_id in resolve_translation_repos(lang_pairs):
            translation_items.append({
                "pair": f"{src}->{tgt}",
                "repo_id": repo_id,
                "cached": _is_repo_cached(repo_id, cache_dirs),
            })

    bundled_tts_dir = resolve_neutts_model_dir(models_dir)
    return {
        "python_version": platform.python_version(),
        "platform": sys.platform,
        "arch": platform.machine(),
        "cpu_count": os.cpu_count() or 1,
        "cache_dir": str(primary_cache),
        "disk_free_gb": _disk_free_gb(primary_cache),
        "hf_token_configured": bool(os.environ.get("HF_TOKEN") or os.environ.get("HUGGING_FACE_HUB_TOKEN")),
        "models": {
            "tts": {
                "repo_id": NEUTTS_REPO,
                "enabled": include_tts,
                "cached": bundled_tts_dir is not None or _is_repo_cached(NEUTTS_REPO, cache_dirs),
                "bundled": bundled_tts_dir is not None,
                "local_dir": str(bundled_tts_dir) if bundled_tts_dir is not None else None,
            },
            "whisper": {
                "model_size": whisper_model,
                "repo_id": whisper_repo,
                "enabled": include_whisper,
                "cached": _is_repo_cached(whisper_repo, cache_dirs),
            },
            "translation": translation_items,
        },
    }


def _default_download_tts(repo_id: str) -> str:
    from stood_dub.hf_utils import safe_snapshot_download

    return safe_snapshot_download(repo_id=repo_id)


def _default_download_whisper(model_size: str, models_dir: Path | None) -> str:
    from faster_whisper import WhisperModel

    download_root = None
    if models_dir is not None:
        whisper_dir = models_dir / "whisper"
        whisper_dir.mkdir(parents=True, exist_ok=True)
        download_root = str(whisper_dir)

    WhisperModel(
        model_size,
        device="cpu",
        compute_type="int8",
        download_root=download_root,
    )
    return f"{WHISPER_REPO_PREFIX}{model_size}"


def _default_download_translation(repo_id: str, models_dir: Path | None) -> str:
    from stood_dub.hf_utils import safe_snapshot_download

    kwargs: dict[str, Any] = {
        "repo_id": repo_id,
        "allow_patterns": TRANSLATION_ALLOW_PATTERNS,
    }
    if models_dir is not None:
        tr_dir = models_dir / "translation"
        tr_dir.mkdir(parents=True, exist_ok=True)
        kwargs["cache_dir"] = str(tr_dir)
    return safe_snapshot_download(**kwargs)


def run_models_cli(
    argv: Sequence[str] | None = None,
    *,
    download_tts: Callable[[str], str] | None = None,
    download_whisper: Callable[[str, Path | None], str] | None = None,
    download_translation: Callable[[str, Path | None], str] | None = None,
    download_gpu_repo: Callable[..., str] | None = None,
) -> int:
    parser = argparse.ArgumentParser(
        prog="stood-dub-models",
        description="Check system requirements and pre-download local Stood Dub models.",
    )
    parser.add_argument(
        "--profile",
        choices=SUPPORTED_PROFILES,
        default="cpu-fast",
        help="Target dubbing profile to check/download (default: cpu-fast).",
    )
    parser.add_argument(
        "--whisper-model",
        choices=AVAILABLE_WHISPER_MODELS,
        default="small",
        help="faster-whisper model size to check/download for cpu-fast (default: small).",
    )
    parser.add_argument(
        "--lang-pair",
        action="append",
        dest="lang_pairs",
        default=None,
        help="Translation pair SRC:TGT to download for cpu-fast (repeatable; default: en:es).",
    )
    parser.add_argument(
        "--no-translation-pair",
        action="store_true",
        help="Skip downloading any translation model pair (cpu-fast).",
    )
    parser.add_argument(
        "--skip-tts",
        action="store_true",
        help="Skip checking/downloading TTS model.",
    )
    parser.add_argument(
        "--skip-whisper",
        action="store_true",
        help="Skip checking/downloading STT/Whisper model.",
    )
    parser.add_argument(
        "--models-dir",
        default=None,
        help="Custom local directory for model caches.",
    )
    parser.add_argument(
        "--check",
        "--check-only",
        action="store_true",
        dest="check_only",
        help="Only report environment and cache status without downloading.",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        dest="as_json",
        help="Print structured JSON output.",
    )
    args = parser.parse_args(argv)

    models_dir = Path(args.models_dir) if args.models_dir else None

    # GPU profile anonymous check / download path (never requires HF_TOKEN).
    if args.profile in GPU_PROFILE_SPECS:
        gpu_report = check_gpu_profile_environment(args.profile, models_dir=models_dir)
        if args.check_only:
            if args.as_json:
                print(json.dumps({"ok": True, **gpu_report}, indent=2))
            else:
                print(f"Profile: {gpu_report['profile']} (anonymous download, no HF_TOKEN required)")
                print(f"Cache dir: {gpu_report['cache_dir']} (free: {gpu_report['disk_free_gb']} GiB, est: {gpu_report['disk_estimate_gb']} GiB)")
                for stage, info in gpu_report["models"].items():
                    status = "cached" if info["cached"] else "not cached"
                    print(f"  {stage} ({info['repo_id']}): {status}")
            return EXIT_OK

        dl_gpu = download_gpu_repo or _default_download_gpu_repo
        spec = GPU_PROFILE_SPECS[args.profile]
        gpu_results: dict[str, Any] = {"ok": True, "downloaded": {}, "errors": []}
        exit_code = EXIT_OK

        stages_to_run = [
            ("stt", not args.skip_whisper),
            ("translator", not args.no_translation_pair),
            ("tts", not args.skip_tts),
        ]
        for idx, (stage, enabled) in enumerate(stages_to_run, start=1):
            if not enabled:
                continue
            item = spec[stage]
            repo_id = item["repo_id"]
            is_neutts = item.get("engine") == "neutts"
            if is_neutts:
                bundled_neutts = resolve_neutts_model_dir()
                if bundled_neutts is not None:
                    gpu_results["downloaded"][stage] = str(bundled_neutts)
                    if not args.as_json:
                        print(f"[{idx}/3] TTS {repo_id} encontrado localmente en {bundled_neutts}.", flush=True)
                    continue
                if not args.as_json:
                    print(f"[{idx}/3] Descargando {stage} ({repo_id}, NeuTTS Mini 1 CPU)...", flush=True)
                try:
                    dl_tts = download_tts or _default_download_tts
                    dl_tts(repo_id)
                    gpu_results["downloaded"][stage] = repo_id
                    if not args.as_json:
                        print(f"      OK: {repo_id}")
                except Exception as exc:
                    is_auth = _is_hf_auth_error(exc)
                    gpu_results["ok"] = False
                    gpu_results["errors"].append({
                        "stage": stage,
                        "code": "hf_auth_required" if is_auth else "download_error",
                        "message": str(exc),
                    })
                    exit_code = EXIT_HF_AUTH_REQUIRED if is_auth else (EXIT_ERROR if exit_code == EXIT_OK else exit_code)
                    if not args.as_json:
                        print(f"      ERROR descargando {repo_id}: {exc}", file=sys.stderr)
                continue
            if not args.as_json:
                print(f"[{idx}/3] Descargando {stage} ({repo_id}, token=False)...", flush=True)
            try:
                dl_gpu(
                    repo_id,
                    stage=stage,
                    allow_patterns=item["allow_patterns"],
                    models_dir=models_dir,
                )
                gpu_results["downloaded"][stage] = repo_id
                if not args.as_json:
                    print(f"      OK: {repo_id}")
            except Exception as exc:
                gpu_results["ok"] = False
                gpu_results["errors"].append({
                    "stage": stage,
                    "code": "download_error",
                    "message": str(exc),
                })
                if exit_code == EXIT_OK:
                    exit_code = EXIT_ERROR
                if not args.as_json:
                    print(f"      ERROR descargando {repo_id}: {exc}", file=sys.stderr)

        if args.as_json:
            print(json.dumps({**gpu_report, **gpu_results}, indent=2))
        return exit_code

    raw_pairs = args.lang_pairs if args.lang_pairs is not None else ["en:es"]
    parsed_pairs: list[tuple[str, str]] = []
    if not args.no_translation_pair:
        try:
            for item in raw_pairs:
                parsed_pairs.append(parse_lang_pair(item))
            # Validate routes early.
            resolve_translation_repos(parsed_pairs)
        except ValueError as exc:
            if args.as_json:
                print(json.dumps({"ok": False, "error": str(exc)}))
            else:
                print(f"Error: {exc}", file=sys.stderr)
            return EXIT_BAD_ARGS

    report = check_environment(
        whisper_model=args.whisper_model,
        lang_pairs=parsed_pairs,
        models_dir=models_dir,
        include_tts=not args.skip_tts,
        include_whisper=not args.skip_whisper,
        include_translation=not args.no_translation_pair,
    )
    report["profile"] = args.profile

    if args.check_only:
        if args.as_json:
            print(json.dumps({"ok": True, **report}, indent=2))
        else:
            print(f"Python: {report['python_version']} ({report['platform']}/{report['arch']})")
            print(f"CPU threads: {report['cpu_count']}")
            print(f"Cache dir: {report['cache_dir']} (free: {report['disk_free_gb']} GiB)")
            print(f"HF_TOKEN configured: {report['hf_token_configured']}")
            tts = report["models"]["tts"]
            print(f"  TTS ({tts['repo_id']}): {'cached' if tts['cached'] else 'not cached'}")
            wh = report["models"]["whisper"]
            print(f"  Whisper ({wh['model_size']}): {'cached' if wh['cached'] else 'not cached'}")
            for tr in report["models"]["translation"]:
                print(f"  Translation ({tr['pair']} {tr['repo_id']}): {'cached' if tr['cached'] else 'not cached'}")
        return EXIT_OK

    dl_tts = download_tts or _default_download_tts
    dl_whisper = download_whisper or _default_download_whisper
    dl_tr = download_translation or _default_download_translation

    results: dict[str, Any] = {"ok": True, "downloaded": {}, "errors": []}
    exit_code = EXIT_OK

    # 1. NeuTTS Mini 1
    if not args.skip_tts:
        bundled_tts_dir = resolve_neutts_model_dir(models_dir) if download_tts is None else None
        if bundled_tts_dir is not None:
            results["downloaded"]["tts"] = str(bundled_tts_dir)
            if not args.as_json:
                print(f"[1/3] Modelo TTS empaquetado localmente ({bundled_tts_dir}) — sin descarga de Hugging Face.", flush=True)
        else:
            if not args.as_json:
                print(f"[1/3] Descargando modelo TTS ({NEUTTS_REPO})...", flush=True)
            try:
                dl_tts(NEUTTS_REPO)
                results["downloaded"]["tts"] = NEUTTS_REPO
                if not args.as_json:
                    print(f"      OK: {NEUTTS_REPO}")
            except Exception as exc:
                if is_hf_auth_or_license_error(exc):
                    results["ok"] = False
                    results["errors"].append({"stage": "tts", "code": "hf_auth_required", "message": str(exc)})
                    exit_code = EXIT_HF_AUTH_REQUIRED
                    if not args.as_json:
                        print(format_hf_auth_help(NEUTTS_REPO), file=sys.stderr)
                else:
                    results["ok"] = False
                    results["errors"].append({"stage": "tts", "code": "download_error", "message": str(exc)})
                    if exit_code == EXIT_OK:
                        exit_code = EXIT_ERROR
                    if not args.as_json:
                        print(f"      ERROR descargando {NEUTTS_REPO}: {exc}", file=sys.stderr)

    # 2. faster-whisper
    if not args.skip_whisper:
        if not args.as_json:
            print(f"[2/3] Descargando modelo Whisper ({args.whisper_model}, int8 CPU)...", flush=True)
        try:
            dl_whisper(args.whisper_model, models_dir)
            results["downloaded"]["whisper"] = f"{WHISPER_REPO_PREFIX}{args.whisper_model}"
            if not args.as_json:
                print(f"      OK: faster-whisper {args.whisper_model}")
        except Exception as exc:
            results["ok"] = False
            results["errors"].append({"stage": "whisper", "code": "download_error", "message": str(exc)})
            if exit_code == EXIT_OK:
                exit_code = EXIT_ERROR
            if not args.as_json:
                print(f"      ERROR descargando faster-whisper ({args.whisper_model}): {exc}", file=sys.stderr)

    # 3. Translation pairs
    if not args.no_translation_pair:
        tr_repos = resolve_translation_repos(parsed_pairs)
        results["downloaded"]["translation"] = []
        for (src, tgt), repo_id in tr_repos:
            if not args.as_json:
                print(f"[3/3] Descargando traductor {src}->{tgt} ({repo_id})...", flush=True)
            try:
                dl_tr(repo_id, models_dir)
                results["downloaded"]["translation"].append({"pair": f"{src}->{tgt}", "repo_id": repo_id})
                if not args.as_json:
                    print(f"      OK: {src}->{tgt}")
            except Exception as exc:
                results["ok"] = False
                results["errors"].append({
                    "stage": f"translation:{src}->{tgt}",
                    "code": "download_error",
                    "message": str(exc),
                })
                if exit_code == EXIT_OK:
                    exit_code = EXIT_ERROR
                if not args.as_json:
                    print(f"      ERROR descargando {src}->{tgt} ({repo_id}): {exc}", file=sys.stderr)

    if args.as_json:
        print(json.dumps({**report, **results}, indent=2))
    return exit_code


def main(argv: Sequence[str] | None = None) -> int:
    return run_models_cli(argv)


if __name__ == "__main__":
    sys.exit(main())
