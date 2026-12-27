"""Benchmark GPU STT candidates (faster-whisper large-v3-turbo & large-v3) in float16 / int8_float16.

Usage:
    uv run --project server/benchmarks python server/benchmarks/bench_stt_gpu.py
"""

from __future__ import annotations

import gc
import json
import sys
import time
from pathlib import Path

import numpy as np
import soundfile as sf
from faster_whisper import WhisperModel
from jiwer import wer

from metrics import measure_stage, save_json, summarize_latencies


def _load_audio_16k(path: str) -> np.ndarray:
    data, sr = sf.read(path, dtype="float32")
    if data.ndim > 1:
        data = data.mean(axis=1)
    if sr != 16000:
        n_out = int(round(len(data) * 16000.0 / sr))
        x_old = np.linspace(0.0, 1.0, len(data), endpoint=False)
        x_new = np.linspace(0.0, 1.0, n_out, endpoint=False)
        data = np.interp(x_new, x_old, data).astype(np.float32)
    return data

BENCH_DIR = Path(__file__).resolve().parent
CLIPS_MANIFEST = BENCH_DIR / "clips" / "manifest.json"
OUT_JSON = BENCH_DIR / "outputs" / "stt_gpu.json"

CANDIDATES = [
    ("mobiuslabsgmbh/faster-whisper-large-v3-turbo", "float16"),
    ("mobiuslabsgmbh/faster-whisper-large-v3-turbo", "int8_float16"),
    ("Systran/faster-whisper-large-v3", "float16"),
    ("Systran/faster-whisper-large-v3", "int8_float16"),
]


def _normalize(text: str) -> str:
    import re

    t = text.lower()
    t = re.sub(r"[^\w\s]", " ", t, flags=re.UNICODE)
    return " ".join(t.split())


def main() -> int:
    if not CLIPS_MANIFEST.exists():
        print("Missing clips manifest. Run prepare_clips.py first.", file=sys.stderr)
        return 1

    manifest = json.loads(CLIPS_MANIFEST.read_text(encoding="utf-8"))
    all_results = []

    for repo_id, compute_type in CANDIDATES:
        label = f"{repo_id.split('/')[-1]} ({compute_type})"
        print(f"\n[STT GPU] Loading {label} ...")
        with measure_stage() as load_m:
            model = WhisperModel(repo_id, device="cuda", compute_type=compute_type)

        # Warm-up pass (not counted)
        list(model.transcribe(_load_audio_16k(manifest[0]["wav"]), language=manifest[0]["source_lang"], beam_size=5)[0])

        latencies = []
        wers = []
        clip_results = []
        for clip in manifest:
            audio_16k = _load_audio_16k(clip["wav"])
            t0 = time.perf_counter()
            segments, info = model.transcribe(
                audio_16k,
                language=clip["source_lang"],
                beam_size=5,
                vad_filter=False,
            )
            seg_texts = [s.text.strip() for s in segments if s.text.strip()]
            dt = time.perf_counter() - t0
            hyp = " ".join(seg_texts).strip()
            ref = clip["transcript"]
            score = round(float(wer(_normalize(ref), _normalize(hyp))), 4)
            latencies.append(dt)
            wers.append(score)
            clip_results.append(
                {
                    "id": clip["id"],
                    "source_lang": clip["source_lang"],
                    "duration_s": clip["duration_s"],
                    "latency_s": round(dt, 3),
                    "rtf": round(dt / max(0.01, clip["duration_s"]), 3),
                    "wer": score,
                    "reference": ref,
                    "hypothesis": hyp,
                }
            )
            print(f"  {clip['id']:<12} lat={dt:.3f}s  rtf={dt/clip['duration_s']:.3f}  wer={score:.3f} | {hyp[:70]}")

        lat_summary = summarize_latencies(latencies)
        avg_wer = round(sum(wers) / len(wers), 4)
        all_results.append(
            {
                "model": repo_id,
                "compute_type": compute_type,
                "label": label,
                "cold_load_s": load_m.cold_load_s,
                "vram_before_mb": load_m.vram_before_mb,
                "vram_after_mb": load_m.vram_after_mb,
                "vram_delta_mb": load_m.vram_delta_mb,
                "ram_delta_mb": load_m.ram_delta_mb,
                "latency_summary": lat_summary,
                "avg_wer": avg_wer,
                "clips": clip_results,
            }
        )
        print(
            f"  => load={load_m.cold_load_s:.2f}s | vram_delta={load_m.vram_delta_mb} MiB "
            f"| lat_mean={lat_summary['mean_s']:.3f}s | avg_wer={avg_wer:.3f}"
        )

        del model
        gc.collect()
        try:
            import torch

            if torch.cuda.is_available():
                torch.cuda.empty_cache()
        except Exception:
            pass

    save_json(OUT_JSON, all_results)
    print(f"\nSaved STT GPU benchmark -> {OUT_JSON}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
