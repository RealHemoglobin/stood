# Stood Dub — Local CPU Dubbing Pipeline (CLI)

Local, privacy-first CPU dubbing pipeline for **Stood Dub**:

`PyAV → Silero VAD (ONNX Runtime) → Auto speaker reference → faster-whisper (int8) → CTranslate2 Opus-MT (SentencePiece) → NeuTTS Mini 1`

No PyTorch, no CUDA, and no external inference APIs are required.

## Requirements

- Python `3.11`–`3.13` (pinned to `3.12` via `.python-version`)
- [`uv`](https://docs.astral.sh/uv/)
- Internet access **once** to populate local model caches (afterward runs offline with `HF_HUB_OFFLINE=1`). Note that `neuphonic/neutts-mini-1` uses *NeuTTS Open License 1.1* and may require accepting its terms on Hugging Face with a local token (`hf auth login`).

## Installation

```bash
cd server
uv sync
```

## Usage

```bash
cd server
uv run stood-dub <input.wav_or_mp4> \
  --source-lang en \
  --target-lang es \
  --whisper-model base \
  --output out/dub_es.wav \
  --report-json out/report.json
```

### Main CLI options

| Option | Default | Description |
| :--- | :--- | :--- |
| `input_path` | *(required)* | Audio or video file (`.wav`, `.mp3`, `.m4a`, `.ogg`, `.mp4`, `.mkv`, `.webm`). |
| `-o`, `--output` | `out/dubbed.wav` | Output dubbed WAV path (16-bit PCM mono, 24 kHz). |
| `--source-lang` | `auto` | Source language code (e.g. `en`, `es`) or `auto`. |
| `--target-lang` | `es` | Target language (`en`, `es`, `fr`, `de`, `pt`, `it`, `zh`, `ja`, `ko`). |
| `--whisper-model` | `base` | `faster-whisper` model size (`tiny`, `base`, `small`). |
| `--ref-audio` | *(auto)* | External speaker reference audio file (overrides auto extraction of 5–10 s). |
| `--ref-text` | *(auto)* | Transcript for `--ref-audio` (auto-transcribed via Whisper if omitted). |
| `--report-json` | *(none)* | Export detailed stage & per-segment metrics as JSON. |
| `--cpu-threads` | `0` | CPU threads (`0` = runtime default). |
| `--models-dir` | *(HF default)* | Custom local cache directory for Whisper and translation models. |

### Offline execution

After the first download populates your Hugging Face / `--models-dir` cache:

```bash
HF_HUB_OFFLINE=1 uv run stood-dub clip.wav --source-lang en --target-lang es --output out/dub_es.wav
```

## Architecture (reusable by Phase 14 FastAPI/WebSocket server)

- `src/stood_dub/audio.py` — PyAV decoding, resampling, overlap-safe assembly with fades & peak limiting, WAV writing.
- `src/stood_dub/vad.py` — Silero VAD ONNX Runtime (`silero_vad_v6.onnx`) and automatic 5–10 s clean speaker reference extraction.
- `src/stood_dub/stt.py` — `faster-whisper` CPU `int8` wrapper (with reference transcript helper).
- `src/stood_dub/translator.py` — Extensible CTranslate2 + `ct2fast-opus-mt-*` + `sentencepiece` translator covering all 9 NeuTTS Mini languages with automatic English pivot and passthrough.
- `src/stood_dub/tts.py` — `NeuTTSMini` CPU wrapper caching the encoded speaker voice across all segments.
- `src/stood_dub/pipeline.py` — Dependency-injectable `DubbingPipeline` orchestrator with stage and per-segment latency metrics.
- `src/stood_dub/cli.py` — `stood-dub` CLI entry point.

## Tests

All unit tests run 100% offline using mocks and synthetic waveforms:

```bash
cd server
uv run pytest -v
```
