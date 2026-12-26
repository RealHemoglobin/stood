"""Command-line interface (`stood-dub`) for local CPU dubbing and benchmarking."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Callable, Sequence

from stood_dub.pipeline import DubbingPipeline, DubbingResult
from stood_dub.translator import SUPPORTED_LANGUAGES


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="stood-dub",
        description="Local CPU dubbing pipeline (PyAV -> Silero VAD -> faster-whisper -> CTranslate2 Opus-MT -> NeuTTS Mini 1).",
    )
    parser.add_argument(
        "input_path",
        type=Path,
        help="Input audio or video file (.wav, .mp3, .m4a, .ogg, .mp4, .mkv, .webm).",
    )
    parser.add_argument(
        "-o",
        "--output",
        type=Path,
        default=Path("out/dubbed.wav"),
        help="Output dubbed WAV file path (default: out/dubbed.wav).",
    )
    parser.add_argument(
        "--source-lang",
        default="auto",
        help="Source language code (e.g. en, es) or 'auto' (default: auto).",
    )
    parser.add_argument(
        "--target-lang",
        default="es",
        choices=SUPPORTED_LANGUAGES,
        help="Target language code supported by NeuTTS Mini 1 (default: es).",
    )
    parser.add_argument(
        "--whisper-model",
        default="base",
        choices=("tiny", "base", "small"),
        help="faster-whisper model size for CPU int8 STT (default: base).",
    )
    parser.add_argument(
        "--ref-audio",
        type=Path,
        default=None,
        help="Optional external speaker reference audio file (overrides auto extraction).",
    )
    parser.add_argument(
        "--ref-text",
        default=None,
        help="Optional transcript matching --ref-audio (auto-transcribed if omitted).",
    )
    parser.add_argument(
        "--report-json",
        type=Path,
        default=None,
        help="Optional path to export detailed per-segment metrics as JSON.",
    )
    parser.add_argument(
        "--cpu-threads",
        type=int,
        default=0,
        help="Number of CPU threads to use (0 = runtime default).",
    )
    parser.add_argument(
        "--models-dir",
        type=Path,
        default=None,
        help="Optional local cache directory for Whisper and translation models.",
    )
    return parser


def format_summary_table(result: DubbingResult) -> str:
    t = result.timings
    lat = result.latency_summary
    rows = [
        ("decode", t.decode_s),
        ("vad", t.vad_s),
        ("ref_extract", t.ref_extract_s),
        ("stt", t.stt_total_s),
        ("translate", t.translate_total_s),
        ("tts", t.tts_total_s),
        ("assemble", t.assemble_s),
        ("total", t.total_s),
    ]
    lines = [
        "",
        f"Stood Dub Report  ({result.source_lang} -> {result.target_lang}, whisper={result.whisper_model})",
        f"Input:     {result.input_path} ({result.input_duration_s:.2f}s)",
        f"Output:    {result.output_path or '(in-memory)'} ({result.output_duration_s:.2f}s @ {result.sample_rate} Hz)",
        f"Reference: {result.ref_source} [{result.ref_start_s:.2f}s - {result.ref_end_s:.2f}s]",
        "",
        f"{'Stage':<14} {'Time (s)':>10}",
        "-" * 26,
    ]
    for name, secs in rows:
        lines.append(f"{name:<14} {secs:>10.3f}")
    lines.extend(
        [
            "-" * 26,
            f"Segments:  {lat.count}",
            f"Per-seg:   mean={lat.mean_s:.3f}s  p95={lat.p95_s:.3f}s  max={lat.max_s:.3f}s",
            "",
        ]
    )
    return "\n".join(lines)


def main(
    argv: Sequence[str] | None = None,
    *,
    pipeline_factory: Callable[[argparse.Namespace], DubbingPipeline] | None = None,
) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    if pipeline_factory is not None:
        pipeline = pipeline_factory(args)
    else:
        pipeline = DubbingPipeline(
            whisper_model=args.whisper_model,
            cpu_threads=args.cpu_threads,
            models_dir=args.models_dir,
        )

    try:
        result = pipeline.run(
            args.input_path,
            output_path=args.output,
            source_lang=args.source_lang,
            target_lang=args.target_lang,
            ref_audio=args.ref_audio,
            ref_text=args.ref_text,
        )
    except Exception as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1
    finally:
        pipeline.close()

    if args.report_json is not None:
        args.report_json.parent.mkdir(parents=True, exist_ok=True)
        args.report_json.write_text(
            json.dumps(result.to_report_dict(), indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )

    print(format_summary_table(result))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
