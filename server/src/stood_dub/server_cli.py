"""CLI entry point (`stood-dub-server`) for launching the local FastAPI/Uvicorn server."""

from __future__ import annotations

import argparse
import sys
from typing import Sequence

from stood_dub.engine import AVAILABLE_WHISPER_MODELS, ServerConfig, SharedDubbingEngine


def build_parser() -> argparse.ArgumentParser:
    defaults = ServerConfig.from_env()
    parser = argparse.ArgumentParser(
        prog="stood-dub-server",
        description="Run the local Stood Dub FastAPI + WebSocket streaming server (CPU-only).",
    )
    parser.add_argument(
        "--host",
        default=defaults.host,
        help=f"Bind address (default: {defaults.host}, local-only recommended).",
    )
    parser.add_argument(
        "--port",
        type=int,
        default=defaults.port,
        help=f"TCP port (default: {defaults.port}).",
    )
    parser.add_argument(
        "--profile",
        default=defaults.profile,
        help=f"Dubbing profile to run (default: {defaults.profile}).",
    )
    parser.add_argument(
        "--whisper-model",
        choices=AVAILABLE_WHISPER_MODELS,
        default=defaults.whisper_model,
        help=f"faster-whisper model size (default: {defaults.whisper_model}).",
    )
    parser.add_argument(
        "--cpu-threads",
        type=int,
        default=defaults.cpu_threads,
        help="CPU threads for ONNX/CTranslate2/NeuTTS (0 = runtime default).",
    )
    parser.add_argument(
        "--models-dir",
        default=defaults.models_dir,
        help="Custom local directory for Whisper and translation model caches.",
    )
    parser.add_argument(
        "--source-lang",
        default=defaults.source_lang,
        help=f"Default source language or 'auto' (default: {defaults.source_lang}).",
    )
    parser.add_argument(
        "--target-lang",
        default=defaults.target_lang,
        help=f"Default target language (default: {defaults.target_lang}).",
    )
    parser.add_argument(
        "--idle-unload-seconds",
        type=int,
        default=defaults.idle_unload_seconds,
        help=(
            f"Seconds without active sessions before unloading models from RAM "
            f"(default: {defaults.idle_unload_seconds}; 0 disables auto-unload)."
        ),
    )
    parser.add_argument(
        "--low-vram",
        choices=("auto", "on", "off"),
        default=defaults.low_vram,
        help=(
            f"GPU sequential stage-unloading mode to fit in ~6 GB VRAM "
            f"(default: {defaults.low_vram}; 'auto' enables when free VRAM < 7.5 GiB)."
        ),
    )
    parser.add_argument(
        "--preload",
        action="store_true",
        help="Eagerly load Silero VAD, Whisper, and NeuTTS models before serving.",
    )
    parser.add_argument(
        "--log-level",
        default="info",
        choices=("debug", "info", "warning", "error", "critical"),
        help="Uvicorn log level (default: info).",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    config = ServerConfig.from_env()
    config.host = args.host
    config.port = args.port
    config.profile = args.profile
    config.whisper_model = args.whisper_model
    config.cpu_threads = args.cpu_threads
    config.models_dir = args.models_dir
    config.source_lang = args.source_lang
    config.target_lang = args.target_lang
    config.idle_unload_seconds = max(0, int(args.idle_unload_seconds))
    config.low_vram = args.low_vram

    try:
        engine = SharedDubbingEngine(config)
    except ValueError as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 2
    if args.preload:
        print("Preloading local CPU models...", flush=True)
        engine.preload()

    import uvicorn

    from stood_dub.api import create_app

    app = create_app(config=config, engine=engine, own_engine=True)
    try:
        uvicorn.run(
            app,
            host=config.host,
            port=config.port,
            log_level=args.log_level,
        )
    except KeyboardInterrupt:
        return 0
    return 0


if __name__ == "__main__":
    sys.exit(main())
