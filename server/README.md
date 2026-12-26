# Stood Dub — Local CPU Dubbing Server & CLI

Local, privacy-first CPU dubbing pipeline and streaming server for **Stood Dub**:

`PyAV / WebSocket PCM16 (16 kHz) → Streaming Silero VAD (ONNX Runtime) → Auto speaker reference (~5 s) → faster-whisper (int8) → CTranslate2 Opus-MT (SentencePiece, sentence-split) → NeuTTS Mini 1 → PCM16 (24 kHz)`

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

## Streaming Server (Phase 14)

Launch the local FastAPI + Uvicorn server (bound strictly to `127.0.0.1` by default):

```bash
cd server
HF_HUB_OFFLINE=1 uv run stood-dub-server --host 127.0.0.1 --port 8765 --whisper-model small
```

Environment variables supported: `STOOD_DUB_HOST`, `STOOD_DUB_PORT`, `STOOD_DUB_WHISPER_MODEL`, `STOOD_DUB_CPU_THREADS`, `STOOD_DUB_MODELS_DIR`, `STOOD_DUB_SOURCE_LANG`, `STOOD_DUB_TARGET_LANG`, `STOOD_DUB_VAD_THRESHOLD`, `STOOD_DUB_REF_MIN_SECONDS`, `STOOD_DUB_MAX_QUEUE_SEGMENTS`.

### REST API

| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/health` | Server status, version, active sessions, process RSS (MiB), loaded models, audio format. |
| `GET` | `/models` | Supported languages (9), available Whisper sizes, loaded state, and locally cached HF repos. |
| `GET` | `/config` | Active default server configuration. |
| `PATCH` | `/config` | Update default languages, Whisper size, VAD parameters, reference length, or queue limit. |
| `GET` | `/sessions` | Inspect active streaming sessions (queue size, dropped segments, latency/bytes). |
| `DELETE` | `/sessions/{session_id}` | Cancel and cleanly dispose of an active session. |

### WebSocket Protocol (`/ws/dub`)

- **Client → Server (binary):** PCM `int16` little-endian (`pcm_s16le`), mono, `16000 Hz`.
- **Server → Client (binary):** Dubbed PCM `int16` little-endian (`pcm_s16le`), mono, `24000 Hz` (sent immediately after its matching `segment` JSON frame).
- **Client → Server (JSON text):**
  - `{"type": "start", "source_lang": "en", "target_lang": "es", "ref_min_seconds": 5.0, "ref_audio_b64": "...", "ref_text": "..."}` *(all fields optional)*
  - `{"type": "config", "source_lang": "auto", "target_lang": "fr"}`
  - `{"type": "recapture_reference"}` *(discard cached speaker voice and recapture ~5 s)*
  - `{"type": "flush", "wait": true}`
  - `{"type": "ping"}`
  - `{"type": "cancel"}` / `{"type": "stop"}`
- **Server → Client (JSON text):**
  - `ready` (`session_id`, `input_sample_rate=16000`, `output_sample_rate=24000`, `sample_format="pcm_s16le"`)
  - `reference_ready` (`source`, `duration_s`, `language`, `ref_text`, `encode_s`)
  - `segment` (`segment_index`, `start_s`, `end_s`, `source_text`, `translated_text`, `detected_lang`, `stt_s`, `translate_s`, `tts_s`, `total_s`, `sample_rate`, `audio_bytes`, `duration_s`, `queue_size`)
  - `status` (`started`, `config_updated`, `capturing_reference`, `queue_drop`, `flushed`, `stopped`)
  - `pong` (`session_id`, `rss_mb`)
  - `error` (`code`, `message`, `recoverable`)

CORS allows `http://127.0.0.1:*`, `http://localhost:*`, and `chrome-extension://*`.

## Streaming & Soak Test Client

```bash
# 60-second real-time test recording dubbed audio
cd server
uv run stood-dub-client ../android/.neutts-build/neutts/samples/jo.wav \
  --url ws://127.0.0.1:8765/ws/dub \
  --source-lang en --target-lang es \
  --duration 60 --realtime \
  --output out/stream_60s_es.wav \
  --report-json out/stream_60s_report.json

# 10-minute stability soak test
uv run stood-dub-client ../android/.neutts-build/neutts/samples/jo.wav \
  --url ws://127.0.0.1:8765/ws/dub \
  --source-lang en --target-lang es \
  --duration 600 --realtime \
  --report-json out/stream_600s_report.json
```

## Offline CLI Usage (Phase 13)

```bash
cd server
HF_HUB_OFFLINE=1 uv run stood-dub <input.wav_or_mp4> \
  --source-lang en \
  --target-lang es \
  --whisper-model base \
  --output out/dub_es.wav \
  --report-json out/report.json
```

## Architecture

- `src/stood_dub/audio.py` — PyAV decoding, resampling, overlap-safe assembly with fades & peak limiting, WAV writing.
- `src/stood_dub/vad.py` — Silero VAD ONNX Runtime (`silero_vad_v6.onnx`) and automatic 5–10 s clean speaker reference extraction.
- `src/stood_dub/streaming_vad.py` — Incremental chunked Silero VAD with isolated per-session LSTM state and PCM16 conversion helpers.
- `src/stood_dub/stt.py` — `faster-whisper` CPU `int8` wrapper (with reference transcript helper).
- `src/stood_dub/translator.py` — Extensible CTranslate2 + `ct2fast-opus-mt-*` + `sentencepiece` translator with sentence splitting, English pivot, and passthrough.
- `src/stood_dub/tts.py` — `NeuTTSMini` CPU wrapper caching the encoded speaker voice per session.
- `src/stood_dub/engine.py` — Shared CPU model registry, serialized single-worker inference executor, config management, and stdlib RSS reader.
- `src/stood_dub/session.py` — Per-session lifecycle, cold-start ~5 s reference capture, bounded queue backpressure, cancellation, and cleanup.
- `src/stood_dub/api.py` — FastAPI REST endpoints and `/ws/dub` WebSocket handler.
- `src/stood_dub/pipeline.py` — Offline `DubbingPipeline` orchestrator (Phase 13).
- `src/stood_dub/cli.py` — `stood-dub` offline CLI.
- `src/stood_dub/server_cli.py` — `stood-dub-server` entry point.
- `src/stood_dub/stream_client.py` — `stood-dub-client` automated streaming & soak test CLI.

## Tests

All unit and integration tests run 100% offline using mocks and synthetic waveforms:

```bash
cd server
uv run pytest -v
```
