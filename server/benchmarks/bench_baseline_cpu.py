"""Capture baseline CPU metrics & audio outputs using the unmodified server/ package.

Run with the existing server venv:
    uv run --project server python server/benchmarks/bench_baseline_cpu.py
"""

from __future__ import annotations

import json
import sys
import time
from pathlib import Path

import soundfile as sf

BENCH_DIR = Path(__file__).resolve().parent
CLIPS_MANIFEST = BENCH_DIR / "clips" / "manifest.json"
OUT_DIR = BENCH_DIR / "outputs" / "baseline_cpu"
AB_DIR = BENCH_DIR / "outputs" / "ab_samples"


def _rss_mb() -> float:
    try:
        for line in Path("/proc/self/status").read_text().splitlines():
            if line.startswith("VmRSS:"):
                return int(line.split()[1]) / 1024.0
    except Exception:
        pass
    return 0.0


def main() -> int:
    if not CLIPS_MANIFEST.exists():
        print("Missing clips manifest. Run prepare_clips.py first.", file=sys.stderr)
        return 1

    from stood_dub.pipeline import DubbingPipeline

    manifest = json.loads(CLIPS_MANIFEST.read_text(encoding="utf-8"))
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    AB_DIR.mkdir(parents=True, exist_ok=True)

    target_ids = {"jo", "dave", "dave_noisy", "mateo", "juliette"}
    results = []

    for clip in manifest:
        if clip["id"] not in target_ids:
            continue
        src = clip["source_lang"]
        tgt = clip["target_lang"]
        print(f"[CPU baseline] {clip['id']} ({src}->{tgt})...")
        ram_before = _rss_mb()
        t_load0 = time.perf_counter()
        pipeline = DubbingPipeline(whisper_model="small")
        out_wav = OUT_DIR / f"{clip['id']}_{src}_{tgt}_cpu.wav"
        try:
            report = pipeline.run(
                Path(clip["wav"]),
                output_path=out_wav,
                source_lang=src,
                target_lang=tgt,
            )
        except Exception as exc:
            print(f"  [SKIP] {clip['id']} failed on CPU baseline: {exc}")
            results.append(
                {
                    "id": clip["id"],
                    "source_lang": src,
                    "target_lang": tgt,
                    "error": str(exc),
                }
            )
            continue
        elapsed_s = time.perf_counter() - t_load0
        ram_after = _rss_mb()

        ab_wav = AB_DIR / f"{clip['id']}_{src}-{tgt}__00_baseline_cpu.wav"
        if out_wav.exists():
            data, sr = sf.read(str(out_wav), dtype="float32")
            sf.write(str(ab_wav), data, sr)

        segs = [
            {
                "index": s.index,
                "source_text": s.source_text,
                "translated_text": s.translated_text,
                "stt_s": round(s.stt_s, 3),
                "translate_s": round(s.translate_s, 3),
                "tts_s": round(s.tts_s, 3),
                "total_s": round(s.segment_total_s, 3),
            }
            for s in report.segments
        ]
        results.append(
            {
                "id": clip["id"],
                "source_lang": src,
                "target_lang": tgt,
                "duration_s": clip["duration_s"],
                "total_wall_s": round(elapsed_s, 3),
                "ram_before_mb": round(ram_before, 1),
                "ram_after_mb": round(ram_after, 1),
                "ram_delta_mb": round(max(0.0, ram_after - ram_before), 1),
                "segment_count": len(segs),
                "segments": segs,
                "output_wav": ab_wav.name if ab_wav.exists() else None,
                "avg_stt_s": round(sum(s["stt_s"] for s in segs) / max(1, len(segs)), 3),
                "avg_translate_s": round(sum(s["translate_s"] for s in segs) / max(1, len(segs)), 3),
                "avg_tts_s": round(sum(s["tts_s"] for s in segs) / max(1, len(segs)), 3),
                "avg_total_s": round(sum(s["total_s"] for s in segs) / max(1, len(segs)), 3),
                "full_source_text": " ".join(s["source_text"] for s in segs).strip(),
                "full_translated_text": " ".join(s["translated_text"] for s in segs).strip(),
            }
        )
        print(
            f"  -> wall={elapsed_s:.2f}s | seg_avg={results[-1]['avg_total_s']:.2f}s "
            f"(stt={results[-1]['avg_stt_s']:.2f}s, mt={results[-1]['avg_translate_s']:.2f}s, tts={results[-1]['avg_tts_s']:.2f}s)"
        )

    out_json = BENCH_DIR / "outputs" / "baseline_cpu.json"
    out_json.write_text(json.dumps(results, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Saved CPU baseline report -> {out_json}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
