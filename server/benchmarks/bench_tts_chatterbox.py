"""Benchmark Chatterbox Multilingual TTS zero-shot voice cloning on GPU.

Run inside its dedicated sub-venv (.venv-chatterbox):
    server/benchmarks/.venv-chatterbox/bin/python server/benchmarks/bench_tts_chatterbox.py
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
OUT_DIR = BENCH_DIR / "outputs" / "tts_chatterbox"
AB_DIR = BENCH_DIR / "outputs" / "ab_samples"
OUT_JSON = BENCH_DIR / "outputs" / "tts_chatterbox.json"


def _get_translated_texts(mt_path: Path, model_id: str = "qwen3-8b-q4_k_m") -> dict[str, str]:
    if not mt_path.exists():
        return {}
    data = json.loads(mt_path.read_text(encoding="utf-8"))
    chosen = next((r for r in data if r["id"] == model_id), data[0] if data else None)
    if not chosen:
        return {}
    return {c["id"]: c["translated_with_ctx"] for c in chosen["clips"]}


def main() -> int:
    import perth

    # Documented workaround for resemble-perth 1.0.1 on Python 3.12 where
    # PerthImplicitWatermarker fails optional backend import and evaluates to None.
    if getattr(perth, "PerthImplicitWatermarker", None) is None:
        class _NoOpWatermarker:
            def apply_watermark(self, wav, sample_rate):
                return wav

        perth.PerthImplicitWatermarker = _NoOpWatermarker

    from chatterbox.mtl_tts import ChatterboxMultilingualTTS

    manifest = json.loads(CLIPS_MANIFEST.read_text(encoding="utf-8"))
    clips = [c for c in manifest if c["id"] != "dave_noisy"]
    translations = _get_translated_texts(MT_RESULTS)

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    AB_DIR.mkdir(parents=True, exist_ok=True)

    print("\n[TTS GPU] Loading ResembleAI/chatterbox (Multilingual) ...")
    with measure_stage() as load_m:
        model = ChatterboxMultilingualTTS.from_pretrained(device="cuda")

    sr = model.sr
    # Warm-up
    try:
        model.generate("Hola.", language_id="es", audio_prompt_path=clips[0]["wav"])
    except Exception as exc:
        print(f"  [WARN] warm-up failed: {exc}")

    latencies = []
    clip_results = []
    for clip in clips:
        tgt_text = translations.get(clip["id"], clip["transcript"])
        tgt_lang = clip["target_lang"]
        t0 = time.perf_counter()
        wav_tensor = model.generate(
            tgt_text,
            language_id=tgt_lang,
            audio_prompt_path=clip["wav"],
        )
        dt = time.perf_counter() - t0
        wav = wav_tensor.squeeze().detach().cpu().numpy()
        out_wav = OUT_DIR / f"{clip['id']}_chatterbox_mtl.wav"
        ab_wav = AB_DIR / f"{clip['id']}_{clip['source_lang']}-{clip['target_lang']}__chatterbox-mtl.wav"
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
    result = [
        {
            "id": "chatterbox-mtl",
            "repo_id": "ResembleAI/chatterbox",
            "license": "mit",
            "profile_hint": "gpu-balanced / alt",
            "cold_load_s": load_m.cold_load_s,
            "vram_delta_mb": load_m.vram_delta_mb,
            "torch_peak_vram_mb": torch_peak,
            "ram_delta_mb": load_m.ram_delta_mb,
            "latency_summary": lat_summary,
            "clips": clip_results,
        }
    ]
    print(
        f"  => load={load_m.cold_load_s:.2f}s | vram_delta={load_m.vram_delta_mb} MiB "
        f"| torch_peak={torch_peak} MiB | lat_mean={lat_summary['mean_s']:.2f}s"
    )
    del model
    gc.collect()
    if torch.cuda.is_available():
        torch.cuda.empty_cache()

    save_json(OUT_JSON, result)
    print(f"\nSaved Chatterbox GPU benchmark -> {OUT_JSON}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
