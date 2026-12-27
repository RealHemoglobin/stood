# Stood Dub — GPU Model Benchmark Suite (Phase 22)

Isolated, reproducible benchmark environment for evaluating open-source, **zero-token** GPU models across STT, contextual local AI translation, and zero-shot voice-cloning TTS against the existing CPU baseline (`server/`).

> **Isolation guarantee:** `server/pyproject.toml` and the `cpu-fast` production server are **never modified** by these scripts. Heavy outputs, model caches, and virtual environments are git-ignored.

## Structure

| File | Purpose |
| :--- | :--- |
| `pyproject.toml` | Core isolated `uv` environment (`faster-whisper`, `jiwer`, `torch`, `soundfile`, `nvidia-ml-py`). |
| `metrics.py` | Shared timing, RAM, `nvidia-smi` VRAM, and `torch.cuda.max_memory_allocated` helpers. |
| `prepare_clips.py` | Copies local sample clips (`jo`, `dave`, `mateo`, `juliette`) from `android/.neutts-build/neutts/samples/` and creates deterministic `dave_noisy.wav` (15 dB SNR). |
| `check_anonymous_download.py` | Verifies HTTP/API access to every shortlisted Hugging Face repo with `HF_TOKEN` unset. |
| `bench_baseline_cpu.py` | Captures `cpu-fast` baseline metrics & A/B WAVs using unmodified `server/`. |
| `bench_stt_gpu.py` | Benchmarks `faster-whisper` (`large-v3-turbo`, `large-v3`) in `float16` / `int8_float16` with WER. |
| `bench_translate_gpu.py` | Benchmarks GGUF LLMs (`Qwen3-4B`, `Qwen3-8B`, `Qwen2.5-7B-Instruct`) via `llama-cpp-python` (CUDA), comparing sentence-by-sentence vs. contextual translation. |
| `bench_tts_qwen3.py` | Benchmarks `Qwen3-TTS-12Hz-0.6B-Base` and `1.7B-Base` in `.venv-qwen-tts`. |
| `bench_tts_chatterbox.py` | Benchmarks `ResembleAI/chatterbox` (Multilingual) in `.venv-chatterbox`. |
| `run_benchmarks.py` | Prints a consolidated summary table from exported JSON reports. |

## Why separate sub-venvs for TTS?

`qwen-tts` pins `transformers==4.57.3`, whereas `chatterbox-tts` pins `transformers==4.46.3` (`<=0.1.6`) or `transformers==5.2.0` (`>=0.1.7`). Keeping `.venv-qwen-tts` and `.venv-chatterbox` separate avoids dependency conflicts while allowing fair A/B comparison on the same clips and translations.

## Quick Commands

```bash
# 1. Sync core venv & prepare clips
uv sync --project server/benchmarks
uv run --project server/benchmarks python server/benchmarks/prepare_clips.py

# 2. Verify 100% anonymous HF access (no HF_TOKEN)
env -u HF_TOKEN -u HUGGING_FACE_HUB_TOKEN HF_HOME=/tmp/stood-anon-check \
    uv run --project server/benchmarks python server/benchmarks/check_anonymous_download.py

# 3. Capture CPU baseline (uses existing server/ venv)
uv run --project server python server/benchmarks/bench_baseline_cpu.py

# 4. Run GPU STT benchmark
uv run --project server/benchmarks python server/benchmarks/bench_stt_gpu.py

# 5. Summary of all exported JSON results
uv run --project server/benchmarks python server/benchmarks/run_benchmarks.py --summary
```

## Outputs (Git-ignored)

- `outputs/ab_samples/` — Side-by-side WAVs for manual A/B listening (`<clip>_<src>-<tgt>__<model>.wav`).
- `outputs/*.json` — Machine-readable latency, VRAM, RAM, and WER metrics.
