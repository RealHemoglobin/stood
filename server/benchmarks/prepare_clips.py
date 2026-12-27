"""Prepare reproducible benchmark clips from local neutts sample assets.

Reuses existing local audio samples in android/.neutts-build/neutts/samples/ and
generates one deterministic noisy English variant (dave_noisy.wav, ~15 dB SNR) to
stress-test STT robustness under light background noise.
"""

from __future__ import annotations

import json
from pathlib import Path

import numpy as np
import soundfile as sf

REPO_ROOT = Path(__file__).resolve().parents[2]
SAMPLES_DIR = REPO_ROOT / "android" / ".neutts-build" / "neutts" / "samples"
CLIPS_DIR = Path(__file__).resolve().parent / "clips"


def add_pink_like_noise(audio: np.ndarray, snr_db: float = 15.0, seed: int = 42) -> np.ndarray:
    rng = np.random.default_rng(seed)
    white = rng.standard_normal(len(audio)).astype(np.float32)
    # Simple 1-pole low-pass for realistic ambient/room hum character
    noise = np.zeros_like(white)
    alpha = 0.85
    for i in range(1, len(white)):
        noise[i] = alpha * noise[i - 1] + (1.0 - alpha) * white[i]
    sig_rms = float(np.sqrt(np.mean(audio**2)) + 1e-9)
    noise_rms = float(np.sqrt(np.mean(noise**2)) + 1e-9)
    target_noise_rms = sig_rms / (10.0 ** (snr_db / 20.0))
    noisy = audio + noise * (target_noise_rms / noise_rms)
    peak = float(np.max(np.abs(noisy)) + 1e-9)
    if peak > 0.98:
        noisy = noisy * (0.98 / peak)
    return noisy.astype(np.float32)


def main() -> None:
    CLIPS_DIR.mkdir(parents=True, exist_ok=True)
    specs = [
        ("jo", "en", "es", "EN->ES primary (Phase 13 baseline clip)"),
        ("dave", "en", "es", "EN->ES realistic (conversational radio story, idioms)"),
        ("mateo", "es", "en", "ES->EN secondary (cross-lingual cloning)"),
        ("juliette", "fr", "es", "FR->ES secondary (cross-lingual cloning)"),
    ]
    manifest = []
    for name, src_lang, tgt_lang, desc in specs:
        src_wav = SAMPLES_DIR / f"{name}.wav"
        src_txt = SAMPLES_DIR / f"{name}.txt"
        if not src_wav.exists() or not src_txt.exists():
            raise FileNotFoundError(f"Missing sample asset: {src_wav}")
        data, sr = sf.read(str(src_wav), dtype="float32")
        if data.ndim > 1:
            data = data.mean(axis=1)
        out_wav = CLIPS_DIR / f"{name}.wav"
        sf.write(str(out_wav), data, sr)
        transcript = src_txt.read_text(encoding="utf-8").strip()
        manifest.append(
            {
                "id": name,
                "wav": str(out_wav),
                "source_asset": str(src_wav.relative_to(REPO_ROOT)),
                "sr": sr,
                "duration_s": round(len(data) / sr, 2),
                "source_lang": src_lang,
                "target_lang": tgt_lang,
                "transcript": transcript,
                "description": desc,
            }
        )
        if name == "dave":
            noisy = add_pink_like_noise(data, snr_db=15.0, seed=42)
            noisy_wav = CLIPS_DIR / "dave_noisy.wav"
            sf.write(str(noisy_wav), noisy, sr)
            manifest.append(
                {
                    "id": "dave_noisy",
                    "wav": str(noisy_wav),
                    "source_asset": f"synthetic pink-like noise (SNR=15dB, seed=42) over {src_wav.relative_to(REPO_ROOT)}",
                    "sr": sr,
                    "duration_s": round(len(noisy) / sr, 2),
                    "source_lang": src_lang,
                    "target_lang": tgt_lang,
                    "transcript": transcript,
                    "description": "EN->ES noisy robustness test (15 dB SNR)",
                }
            )

    manifest_path = CLIPS_DIR / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Prepared {len(manifest)} benchmark clips -> {manifest_path}")
    for entry in manifest:
        print(f"  - {entry['id']:<12} {entry['source_lang']}->{entry['target_lang']} ({entry['duration_s']}s)")


if __name__ == "__main__":
    main()
