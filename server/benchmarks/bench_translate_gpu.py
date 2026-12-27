"""Benchmark local contextual AI translation GGUF models via llama-cpp-python (CUDA).

Compares sentence-by-sentence vs. contextual (previous 2-3 sentences) translation.

Usage:
    uv run --no-sync --python server/benchmarks/.venv-llama/bin/python \
        python server/benchmarks/bench_translate_gpu.py
"""

from __future__ import annotations

import gc
import json
import re
import sys
import time
from pathlib import Path

from huggingface_hub import hf_hub_download

from metrics import measure_stage, save_json, summarize_latencies

BENCH_DIR = Path(__file__).resolve().parent
CLIPS_MANIFEST = BENCH_DIR / "clips" / "manifest.json"
OUT_JSON = BENCH_DIR / "outputs" / "translate_gpu.json"

LANG_NAMES = {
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

CANDIDATES = [
    {
        "id": "qwen3-4b-q4_k_m",
        "repo_id": "Qwen/Qwen3-4B-GGUF",
        "filename": "Qwen3-4B-Q4_K_M.gguf",
        "license": "apache-2.0",
        "profile_hint": "gpu-balanced",
    },
    {
        "id": "qwen3-8b-q4_k_m",
        "repo_id": "Qwen/Qwen3-8B-GGUF",
        "filename": "Qwen3-8B-Q4_K_M.gguf",
        "license": "apache-2.0",
        "profile_hint": "gpu-quality",
    },
    {
        "id": "qwen2.5-7b-q4_k_m",
        "repo_id": "Qwen/Qwen2.5-7B-Instruct-GGUF",
        "filename": "qwen2.5-7b-instruct-q4_k_m-00001-of-00002.gguf",
        "extra_files": ["qwen2.5-7b-instruct-q4_k_m-00002-of-00002.gguf"],
        "license": "apache-2.0",
        "profile_hint": "comparison alt",
    },
]


def _split_sentences(text: str) -> list[str]:
    parts = re.split(r"(?<=[.!?])\s+", text.strip())
    return [p.strip() for p in parts if p.strip()]


def _clean_output(text: str) -> str:
    # Strip Qwen3 <think>...</think> blocks if any appear
    cleaned = re.sub(r"<think>.*?</think>", "", text, flags=re.DOTALL).strip()
    # Strip surrounding quotes if model wrapped the translation
    if len(cleaned) >= 2 and cleaned[0] in "\"'" and cleaned[-1] == cleaned[0]:
        cleaned = cleaned[1:-1].strip()
    return cleaned


def _translate_one(llm, sentence: str, src_lang: str, tgt_lang: str, context: list[str] | None = None, is_qwen3: bool = False) -> tuple[str, float, bool]:
    src_name = LANG_NAMES.get(src_lang, src_lang)
    tgt_name = LANG_NAMES.get(tgt_lang, tgt_lang)
    sys_msg = (
        f"You are a professional dubbing translator. Translate the user's {src_name} text "
        f"into natural, idiomatic {tgt_name} suitable for spoken voiceover. "
        f"Output ONLY the translation with no explanations, quotes, or extra notes."
    )
    if is_qwen3:
        sys_msg += " /no_think"

    if context:
        ctx_str = " ".join(context[-3:])
        user_msg = (
            f"Previous context (DO NOT translate, use only for tone and meaning):\n{ctx_str}\n\n"
            f"Translate ONLY this sentence into {tgt_name}:\n{sentence}"
        )
    else:
        user_msg = f"Translate into {tgt_name}:\n{sentence}"

    t0 = time.perf_counter()
    resp = llm.create_chat_completion(
        messages=[
            {"role": "system", "content": sys_msg},
            {"role": "user", "content": user_msg},
        ],
        temperature=0.1,
        max_tokens=256,
    )
    dt = time.perf_counter() - t0
    raw = resp["choices"][0]["message"]["content"] or ""
    had_think = "<think>" in raw
    return _clean_output(raw), dt, had_think


def main() -> int:
    from llama_cpp import Llama

    manifest = json.loads(CLIPS_MANIFEST.read_text(encoding="utf-8"))
    # Exclude noisy duplicate for MT benchmark
    clips = [c for c in manifest if c["id"] != "dave_noisy"]

    all_results = []
    for cand in CANDIDATES:
        print(f"\n[MT GPU] Downloading/loading {cand['id']} ({cand['repo_id']}) ...")
        model_path = hf_hub_download(repo_id=cand["repo_id"], filename=cand["filename"])
        for ef in cand.get("extra_files", []):
            hf_hub_download(repo_id=cand["repo_id"], filename=ef)
        disk_mb = round(Path(model_path).stat().st_size / (1024 * 1024), 1)
        if cand.get("extra_files"):
            for ef in cand["extra_files"]:
                ep = hf_hub_download(repo_id=cand["repo_id"], filename=ef)
                disk_mb = round(disk_mb + Path(ep).stat().st_size / (1024 * 1024), 1)

        with measure_stage() as load_m:
            llm = Llama(
                model_path=model_path,
                n_gpu_layers=-1,
                n_ctx=2048,
                verbose=False,
            )

        is_qwen3 = "qwen3" in cand["id"]
        # Warm-up
        _translate_one(llm, "Hello world.", "en", "es", is_qwen3=is_qwen3)

        no_ctx_lats = []
        ctx_lats = []
        think_leaks = 0
        clip_results = []

        for clip in clips:
            sents = _split_sentences(clip["transcript"])
            no_ctx_out = []
            ctx_out = []
            prev: list[str] = []
            for s in sents:
                tr_nc, dt_nc, leak1 = _translate_one(llm, s, clip["source_lang"], clip["target_lang"], context=None, is_qwen3=is_qwen3)
                tr_c, dt_c, leak2 = _translate_one(llm, s, clip["source_lang"], clip["target_lang"], context=prev if prev else None, is_qwen3=is_qwen3)
                no_ctx_out.append(tr_nc)
                ctx_out.append(tr_c)
                no_ctx_lats.append(dt_nc)
                ctx_lats.append(dt_c)
                think_leaks += int(leak1) + int(leak2)
                prev.append(s)

            full_nc = " ".join(no_ctx_out)
            full_c = " ".join(ctx_out)
            clip_results.append(
                {
                    "id": clip["id"],
                    "source_lang": clip["source_lang"],
                    "target_lang": clip["target_lang"],
                    "source_text": clip["transcript"],
                    "translated_no_ctx": full_nc,
                    "translated_with_ctx": full_c,
                }
            )
            print(f"  {clip['id']:<10} ({clip['source_lang']}->{clip['target_lang']}) | ctx: {full_c[:85]}")

        res = {
            "id": cand["id"],
            "repo_id": cand["repo_id"],
            "filename": cand["filename"],
            "license": cand["license"],
            "profile_hint": cand["profile_hint"],
            "disk_mb": disk_mb,
            "cold_load_s": load_m.cold_load_s,
            "vram_before_mb": load_m.vram_before_mb,
            "vram_after_mb": load_m.vram_after_mb,
            "vram_delta_mb": load_m.vram_delta_mb,
            "ram_delta_mb": load_m.ram_delta_mb,
            "think_tag_occurrences": think_leaks,
            "latency_no_ctx": summarize_latencies(no_ctx_lats),
            "latency_with_ctx": summarize_latencies(ctx_lats),
            "clips": clip_results,
        }
        all_results.append(res)
        print(
            f"  => load={load_m.cold_load_s:.2f}s | vram_delta={load_m.vram_delta_mb} MiB "
            f"| disk={disk_mb} MiB | lat_ctx_mean={res['latency_with_ctx']['mean_s']:.3f}s"
        )
        del llm
        gc.collect()

    save_json(OUT_JSON, all_results)
    print(f"\nSaved Translation GPU benchmark -> {OUT_JSON}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
