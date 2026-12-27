"""Offline integration tests for FastAPI REST endpoints and /ws/dub WebSocket."""

from __future__ import annotations

import base64

import numpy as np
from fastapi.testclient import TestClient

from stood_dub.audio import STT_SAMPLE_RATE, TTS_SAMPLE_RATE
from stood_dub.api import create_app
from stood_dub.engine import ServerConfig, SharedDubbingEngine
from stood_dub.streaming_vad import StreamingVoiceActivityDetector, float32_to_pcm16_bytes
from stood_dub.stt import TranscriptionResult
from stood_dub.translator import LocalTranslator
from stood_dub.tts import LocalVoiceCloner
from stood_dub.vad import _FRAME_SAMPLES


class _MockTranscriber:
    def __init__(self) -> None:
        self.model_size = "base"
        self._model = object()
        self.counter = 0

    def transcribe(self, audio_16k: np.ndarray, *, language: str | None = None, beam_size: int = 1):
        self.counter += 1
        return TranscriptionResult(
            text=f"Sentence {self.counter}. Second part.",
            language=language or "en",
            language_probability=0.98,
            duration_s=0.012,
        )

    def transcribe_reference(self, ref_audio_16k: np.ndarray, *, language: str | None = None):
        return TranscriptionResult(
            text="Reference voice sample.",
            language=language or "en",
            language_probability=0.99,
            duration_s=0.015,
        )


class _MockPairModel:
    def translate(self, text: str) -> str:
        return f"TR({text})"


class _MockNeuTTS:
    def __init__(self) -> None:
        self.sample_rate = TTS_SAMPLE_RATE
        self.voices: dict[str, str] = {}

    def add_voice(self, name: str, audio, transcript: str, language: str, save_as=None) -> None:
        self.voices[name] = transcript

    def remove_voice(self, name: str) -> None:
        self.voices.pop(name, None)

    def infer(self, text: str, speaker=None, language: str = "es"):
        return np.full(1200, 0.25, dtype=np.float32)

    def close(self) -> None:
        self.voices.clear()


class _MockEngine(SharedDubbingEngine):
    def create_streaming_vad(self) -> StreamingVoiceActivityDetector:
        def scorer(model_input: np.ndarray, h: np.ndarray, c: np.ndarray):
            rms = float(np.sqrt(np.mean(np.square(model_input[0, 64:]))))
            return (0.9 if rms >= 0.05 else 0.05), h, c

        return StreamingVoiceActivityDetector(
            scorer=scorer,
            min_speech_ms=128,
            min_silence_ms=128,
            speech_pad_ms=0,
            max_segment_s=4.0,
        )


def _make_test_app():
    cfg = ServerConfig(
        whisper_model="base",
        source_lang="en",
        target_lang="es",
        ref_min_seconds=0.35,
        ref_max_seconds=2.0,
        max_queue_segments=6,
    )
    tts = _MockNeuTTS()
    engine = _MockEngine(
        cfg,
        transcriber=_MockTranscriber(),
        translator=LocalTranslator(model_loader=lambda pair, repo: _MockPairModel()),
        voice_cloner=LocalVoiceCloner(model_factory=lambda: tts),
    )
    return create_app(config=cfg, engine=engine, own_engine=True), tts


def _speech_pcm_bytes(speech_frames: int = 16, silence_frames: int = 10) -> bytes:
    speech = np.full(speech_frames * _FRAME_SAMPLES, 0.3, dtype=np.float32)
    silence = np.zeros(silence_frames * _FRAME_SAMPLES, dtype=np.float32)
    return float32_to_pcm16_bytes(np.concatenate([speech, silence], axis=0))


def test_rest_endpoints_health_models_config_sessions() -> None:
    app, _ = _make_test_app()
    with TestClient(app) as client:
        r = client.get("/health")
        assert r.status_code == 200
        health = r.json()
        assert health["status"] == "ok"
        assert health["active_sessions"] == 0
        assert health["input_sample_rate"] == STT_SAMPLE_RATE
        assert health["output_sample_rate"] == TTS_SAMPLE_RATE
        assert health["profile"] == "cpu-fast"
        assert "vram_used_mb" in health
        assert health["recommended_profile"] in {"cpu-fast", "gpu-balanced", "gpu-quality"}
        assert set(health["expected_latency_s"].keys()) == {"min", "typical", "max"}
        assert set(health["hardware_summary"].keys()) == {
            "cpu_cores",
            "ram_total_mb",
            "cuda_available",
            "gpu_name",
            "vram_total_mb",
        }

        r = client.get("/capabilities")
        assert r.status_code == 200
        caps = r.json()
        assert caps["active_profile"] == "cpu-fast"
        assert caps["recommended_profile"] in {"cpu-fast", "gpu-balanced", "gpu-quality"}
        assert "hardware" in caps
        assert "cpu" in caps["hardware"]
        assert "memory" in caps["hardware"]
        assert "gpus" in caps["hardware"]
        profile_map = {p["id"]: p for p in caps["profiles"]}
        assert set(profile_map.keys()) == {"cpu-fast", "gpu-balanced", "gpu-quality"}
        assert profile_map["cpu-fast"]["available"] is True
        assert profile_map["gpu-balanced"]["available"] is False
        assert profile_map["gpu-quality"]["available"] is False

        r = client.get("/models")
        assert r.status_code == 200
        models = r.json()
        assert len(models["supported_languages"]) == 9
        assert "base" in models["whisper_models"]
        assert models["profile"] == "cpu-fast"
        assert "cpu-fast" in models["profiles_available"]

        r = client.get("/config")
        assert r.status_code == 200
        assert r.json()["target_lang"] == "es"

        r = client.patch("/config", json={"target_lang": "fr", "vad_threshold": 0.45})
        assert r.status_code == 200
        assert r.json()["target_lang"] == "fr"
        assert r.json()["vad_threshold"] == 0.45

        r = client.patch("/config", json={"target_lang": "zz"})
        assert r.status_code == 400

        r = client.get("/sessions")
        assert r.status_code == 200
        assert r.json()["active_sessions"] == 0

        r = client.delete("/sessions/nonexistent")
        assert r.status_code == 404


def test_websocket_streaming_flow_and_cleanup() -> None:
    app, tts = _make_test_app()
    with TestClient(app) as client:
        with client.websocket_connect("/ws/dub") as ws:
            ready = ws.receive_json()
            assert ready["type"] == "ready"
            session_id = ready["session_id"]
            assert ready["output_sample_rate"] == TTS_SAMPLE_RATE

            ws.send_json({"type": "start", "source_lang": "en", "target_lang": "es"})
            started = ws.receive_json()
            assert started["type"] == "status"
            assert started["state"] == "started"

            # Stream speech + silence and flush
            ws.send_bytes(_speech_pcm_bytes(16, 10))
            ws.send_json({"type": "flush", "wait": True})

            received_ref = False
            received_seg = None
            received_audio = None
            for _ in range(10):
                msg = ws.receive()
                if "bytes" in msg and msg["bytes"] is not None:
                    received_audio = msg["bytes"]
                    if received_seg is not None:
                        break
                elif "text" in msg and msg["text"] is not None:
                    import json

                    data = json.loads(msg["text"])
                    if data["type"] == "reference_ready":
                        received_ref = True
                    elif data["type"] == "segment":
                        received_seg = data

            assert received_ref is True
            assert received_seg is not None
            assert received_seg["translated_text"] == "TR(Sentence 1.) TR(Second part.)"
            assert received_audio is not None and len(received_audio) == 2400

            # Active session appears in REST /sessions
            sess = client.get("/sessions").json()
            assert sess["active_sessions"] == 1
            assert sess["sessions"][0]["session_id"] == session_id

            ws.send_json({"type": "stop"})
            stopped = None
            for _ in range(5):
                evt = ws.receive_json()
                if evt.get("type") == "status" and evt.get("state") == "stopped":
                    stopped = evt
                    break
            assert stopped is not None
            assert stopped["state"] == "stopped"

        # After disconnect, session and voice codes are cleaned up deterministically
        assert client.get("/sessions").json()["active_sessions"] == 0
        assert len(tts.voices) == 0


def test_websocket_manual_reference_and_concurrent_sessions() -> None:
    app, tts = _make_test_app()
    ref_b64 = base64.b64encode(float32_to_pcm16_bytes(np.full(8000, 0.2, dtype=np.float32))).decode("ascii")

    with TestClient(app) as client:
        with client.websocket_connect("/ws/dub") as ws1, client.websocket_connect("/ws/dub") as ws2:
            r1 = ws1.receive_json()
            r2 = ws2.receive_json()
            assert r1["session_id"] != r2["session_id"]
            assert client.get("/health").json()["active_sessions"] == 2

            ws1.send_json({
                "type": "start",
                "source_lang": "en",
                "target_lang": "es",
                "ref_audio_b64": ref_b64,
                "ref_text": "Manual sample.",
            })
            ref_msg = ws1.receive_json()
            assert ref_msg["type"] == "reference_ready"
            assert ref_msg["source"] == "manual"
            started = ws1.receive_json()
            assert started["state"] == "started"

            # Close ws1 administratively via REST DELETE
            del_resp = client.delete(f"/sessions/{r1['session_id']}")
            assert del_resp.status_code == 200
            assert client.get("/sessions").json()["active_sessions"] == 1

        assert client.get("/sessions").json()["active_sessions"] == 0
        assert len(tts.voices) == 0
