"""Benchmark Qwen3-TTS (0.6B-Base and 1.7B-Base) zero-shot voice cloning on GPU.

Run inside its dedicated sub-venv (.venv-qwen-tts):
    server/benchmarks/.venv-qwen-tts/bin/python server/benchmarks/bench_tts_qwen3.py
"""

from __future__ import annotations

import gc
import json
import sys
import time
from pathlib import Path

import soundfile as sf
import torch

from metrics import measure_stage, save_json, summarize_latencies

BENCH_DIR = Path(__file__).resolve().parent
CLIPS_MANIFEST = BENCH_DIR / "clips" / "manifest.json"
MT_RESULTS = BENCH_DIR / "outputs" / "translate_gpu.json"
OUT_DIR = BENCH_DIR / "outputs" / "tts_qwen3"
AB_DIR = BENCH_DIR / "outputs" / "ab_samples"
OUT_JSON = BENCH_DIR / "outputs" / "tts_qwen3.json"

LANG_MAP = {
    "en": "English",
    "es": "Spanish",
    "fr": "French",
    "de": "German",
    "pt": "Portuguese",
    "it": "Italian",
    "zh": "Chinese",
    "ja": "Japanese",
    "ko": "Korean",
}

MODELS = [
    ("qwen3-tts-0.6b", "Qwen/Qwen3-TTS-12Hz-0.6B-Base", "gpu-balanced"),
    ("qwen3-tts-1.7b", "Qwen/Qwen3-TTS-12Hz-1.7B-Base", "gpu-quality"),
]


def _get_translated_texts(mt_path: Path, model_id: str = "qwen3-8b-q4_k_m") -> dict[str, str]:
    if not mt_path.exists():
        return {}
    data = json.loads(mt_path.read_text(encoding="utf-8"))
    chosen = next((r for r in data if r["id"] == model_id), data[0] if data else None)
    if not chosen:
        return {}
    return {c["id"]: c["translated_with_ctx"] for c in chosen["clips"]}


def main() -> int:
    from qwen_tts import Qwen3TTSModel

    manifest = json.loads(CLIPS_MANIFEST.read_text(encoding="utf-8"))
    clips = [c for c in manifest if c["id"] != "dave_noisy"]
    translations = _get_translated_texts(MT_RESULTS)

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    AB_DIR.mkdir(parents=True, exist_ok=True)

    all_results = []
    for short_id, repo_id, profile_hint in MODELS:
        print(f"\n[TTS GPU] Loading {short_id} ({repo_id}) ...")
        with measure_stage() as load_m:
            model = Qwen3TTSModel.from_pretrained(
                repo_id,
                device_map="cuda:0",
                dtype=torch.bfloat16,
            )

        # Warm-up pass
        try:
            _wavs, _sr = model.generate_voice_clone(
                text="Hola.",
                language="Spanish",
                ref_audio=clips[0]["wav"],
                ref_text=clips[0]["transcript"],
            )
        except Exception as exc:
            print(f"  [WARN] warm-up failed: {exc}")

        latencies = []
        clip_results = []
        for clip in clips:
            tgt_text = translations.get(clip["id"], clip["transcript"])
            tgt_lang = LANG_MAP.get(clip["target_lang"], "Auto")
            t0 = time.perf_counter()
            wavs, sr = model.generate_voice_clone(
                text=tgt_text,
                language=tgt_lang,
                ref_audio=clip["wav"],
                ref_text=clip["transcript"],
            )
            dt = time.perf_counter() - t0
            wav = wavs[0]
            out_wav = OUT_DIR / f"{clip['id']}_{short_id}.wav"
            ab_wav = AB_DIR / f"{clip['id']}_{clip['source_lang']}-{clip['target_lang']}__{short_id}.wav"
            sf.write(str(out_wav), wav, sr)
            sf.write(str(ab_wav), wav, sr)
            audio_dur = round(len(wav) / sr, 2)
            latencies.append(dt)
            clip_results.append(
                {
                    "id": clip["id"],
                    "source_lang": clip["source_lang"],
                    "target_lang": clip["target_lang"],
                    "text": tgt_text,
                    "latency_s": round(dt, 3),
                    "audio_duration_s": audio_dur,
                    "rtf": round(dt / max(0.01, audio_dur), 3),
                    "output_wav": ab_wav.name,
                }
            )
            print(f"  {clip['id']:<10} lat={dt:.2f}s | dur={audio_dur:.2f}s | rtf={dt/max(0.01,audio_dur):.2f}")

        torch_peak = round(torch.cuda.max_memory_allocated() / (1024 * 1024), 1) if torch.cuda.is_available() else None
        lat_summary = summarize_latencies(latencies)
        all_results.append(
            {
                "id": short_id,
                "repo_id": repo_id,
                "license": "apache-2.0",
                "profile_hint": profile_hint,
                "cold_load_s": load_m.cold_load_s,
                "vram_delta_mb": load_m.vram_delta_mb,
                "torch_peak_vram_mb": torch_peak,
                "ram_delta_mb": load_m.ram_delta_mb,
                "latency_summary": lat_summary,
                "clips": clip_results,
            }
        )
        print(
            f"  => load={load_m.cold_load_s:.2f}s | vram_delta={load_m.vram_delta_mb} MiB "
            f"| torch_peak={torch_peak} MiB | lat_mean={lat_summary['mean_s']:.2f}s"
        )
        del model
        gc.collect()
        if torch.cuda.is_available():
            torch.cuda.empty_cache()

    save_json(OUT_JSON, all_results)
    print(f"\nSaved Qwen3-TTS GPU benchmark -> {OUT_JSON}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
