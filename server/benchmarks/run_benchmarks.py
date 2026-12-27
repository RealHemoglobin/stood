"""Summarize Phase 22 benchmark JSON outputs into a compact console report.

Usage:
    uv run --project server/benchmarks python server/benchmarks/run_benchmarks.py --summary
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

BENCH_DIR = Path(__file__).resolve().parent
OUT_DIR = BENCH_DIR / "outputs"


def _load(name: str):
    p = OUT_DIR / name
    if not p.exists():
        return None
    return json.loads(p.read_text(encoding="utf-8"))


def print_summary() -> int:
    print("=" * 72)
    print("STOOD DUB — PHASE 22 BENCHMARK SUMMARY (RTX 4090 vs CPU baseline)")
    print("=" * 72)

    cpu = _load("baseline_cpu.json")
    if cpu:
        print("\n[Baseline CPU (cpu-fast)]")
        for r in cpu:
            if "error" in r:
                print(f"  {r['id']:<12} ERROR: {r['error']}")
                continue
            print(
                f"  {r['id']:<12} ({r['source_lang']}->{r['target_lang']}) "
                f"seg_avg={r['avg_total_s']:.2f}s (stt={r['avg_stt_s']:.2f}s, "
                f"mt={r['avg_translate_s']:.2f}s, tts={r['avg_tts_s']:.2f}s) | wall={r['total_wall_s']:.2f}s"
            )

    stt = _load("stt_gpu.json")
    if stt:
        print("\n[STT GPU (faster-whisper)]")
        for r in stt:
            ls = r["latency_summary"]
            print(
                f"  {r['label']:<44} load={r['cold_load_s']:.2f}s "
                f"lat={ls['mean_s']:.3f}s (p95={ls['p95_s']:.3f}s) "
                f"vram_d={r['vram_delta_mb']}MiB wer={r['avg_wer']:.3f}"
            )

    mt = _load("translate_gpu.json")
    if mt:
        print("\n[Translation GPU (llama.cpp GGUF)]")
        for r in mt:
            ls = r["latency_with_ctx"]
            print(
                f"  {r['id']:<24} load={r['cold_load_s']:.2f}s "
                f"lat_ctx={ls['mean_s']:.3f}s (p95={ls['p95_s']:.3f}s) "
                f"vram_d={r['vram_delta_mb']}MiB disk={r['disk_mb']}MiB think={r['think_tag_occurrences']}"
            )

    for fname, title in [("tts_qwen3.json", "TTS GPU (Qwen3-TTS)"), ("tts_chatterbox.json", "TTS GPU (Chatterbox)")]:
        tts = _load(fname)
        if tts:
            print(f"\n[{title}]")
            for r in tts:
                ls = r["latency_summary"]
                print(
                    f"  {r['id']:<24} load={r['cold_load_s']:.2f}s "
                    f"lat={ls['mean_s']:.2f}s (p95={ls['p95_s']:.2f}s) "
                    f"vram_d={r['vram_delta_mb']}MiB torch_peak={r['torch_peak_vram_mb']}MiB"
                )

    print("\n" + "=" * 72)
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Phase 22 benchmark summary helper.")
    parser.add_argument("--summary", action="store_true", help="Print summary from JSON outputs.")
    args = parser.parse_args()
    if args.summary:
        return print_summary()
    return print_summary()


if __name__ == "__main__":
    sys.exit(main())
