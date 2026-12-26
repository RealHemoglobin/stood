"""Offline tests for idle model unloading, reload-on-demand, and /models/unload."""

from __future__ import annotations

import asyncio

import numpy as np
import pytest
from fastapi.testclient import TestClient

from stood_dub.api import IdleUnloadMonitor, create_app
from stood_dub.audio import TTS_SAMPLE_RATE
from stood_dub.engine import ServerConfig, SharedDubbingEngine
from stood_dub.session import SessionManager
from stood_dub.stt import TranscriptionResult
from stood_dub.translator import LocalTranslator
from stood_dub.tts import LocalVoiceCloner


class _ReloadableTranscriber:
    def __init__(self) -> None:
        self.model_size = "small"
        self._model = None
        self.load_count = 0

    def _ensure_model(self):
        if self._model is None:
            self.load_count += 1
            self._model = object()
        return self._model

    def transcribe(self, audio_16k: np.ndarray, *, language: str | None = None, beam_size: int = 1):
        self._ensure_model()
        return TranscriptionResult(
            text="Hello world.",
            language=language or "en",
            language_probability=0.99,
            duration_s=0.01,
        )

    def transcribe_reference(self, ref_audio_16k: np.ndarray, *, language: str | None = None):
        self._ensure_model()
        return TranscriptionResult(
            text="Reference phrase.",
            language=language or "en",
            language_probability=0.99,
            duration_s=0.01,
        )


class _FakePairModel:
    def translate(self, text: str) -> str:
        return f"ES({text})"


class _FakeNeuTTS:
    def __init__(self) -> None:
        self.sample_rate = TTS_SAMPLE_RATE
        self.closed = False
        self.voices: dict[str, str] = {}

    def add_voice(self, name: str, audio, transcript: str, language: str, save_as=None) -> None:
        self.voices[name] = transcript

    def remove_voice(self, name: str) -> None:
        self.voices.pop(name, None)

    def infer(self, text: str, speaker=None, language: str = "es"):
        return np.full(800, 0.2, dtype=np.float32)

    def close(self) -> None:
        self.closed = True
        self.voices.clear()


class _FakeVAD:
    def __init__(self) -> None:
        self._session = object()
        self.threshold = 0.5
        self.min_speech_ms = 250
        self.min_silence_ms = 350
        self.speech_pad_ms = 120
        self.max_segment_s = 10.0


def _make_engine(idle_unload_seconds: int = 300):
    cfg = ServerConfig(
        whisper_model="small",
        source_lang="en",
        target_lang="es",
        idle_unload_seconds=idle_unload_seconds,
    )
    tts_instances: list[_FakeNeuTTS] = []

    def tts_factory():
        inst = _FakeNeuTTS()
        tts_instances.append(inst)
        return inst

    transcriber = _ReloadableTranscriber()
    translator = LocalTranslator(model_loader=lambda pair, repo: _FakePairModel())
    cloner = LocalVoiceCloner(model_factory=tts_factory)
    vad = _FakeVAD()
    engine = SharedDubbingEngine(
        cfg,
        vad=vad,
        transcriber=transcriber,
        translator=translator,
        voice_cloner=cloner,
    )
    return engine, vad, transcriber, translator, cloner, tts_instances


def test_unload_models_and_transparent_reload():
    async def _run():
        engine, vad, transcriber, translator, cloner, tts_instances = _make_engine()
        try:
            audio = np.zeros(16000, dtype=np.float32)
            encoded = await engine.encode_speaker_reference(
                "sess-1", audio, source_lang="en", ref_text="Ref"
            )
            assert encoded is not None
            res1 = await engine.process_segment(
                audio, source_lang="en", target_lang="es", voice_name="sess-1"
            )
            assert res1 is not None
            assert res1.translated_text == "ES(Hello world.)"
            assert engine.loaded_models() == {
                "vad": True,
                "whisper": True,
                "translator_pairs": True,
                "tts": True,
            }

            unloaded = await engine.unload_models_async()
            assert unloaded == {
                "vad": True,
                "whisper": True,
                "translator_pairs": True,
                "tts": True,
            }
            assert engine.loaded_models() == {
                "vad": False,
                "whisper": False,
                "translator_pairs": False,
                "tts": False,
            }
            assert tts_instances[0].closed is True
            assert engine.last_unload_at is not None

            # Transparent reload on next session
            encoded2 = await engine.encode_speaker_reference(
                "sess-2", audio, source_lang="en", ref_text="Ref 2"
            )
            assert encoded2 is not None
            res2 = await engine.process_segment(
                audio, source_lang="en", target_lang="es", voice_name="sess-2"
            )
            assert res2 is not None
            assert res2.translated_text == "ES(Hello world.)"
            assert transcriber.load_count == 2
            assert len(tts_instances) == 2
            assert engine.loaded_models()["whisper"] is True
            assert engine.loaded_models()["tts"] is True
            assert engine.loaded_models()["translator_pairs"] is True
        finally:
            engine.close()

    asyncio.run(_run())


def test_idle_monitor_unloads_after_timeout():
    async def _run():
        engine, _, transcriber, translator, cloner, _ = _make_engine(idle_unload_seconds=1)
        engine.config.idle_unload_seconds = 0.08  # type: ignore[assignment]
        transcriber._ensure_model()
        translator._get_pair_model(("en", "es"))
        cloner._ensure_model()

        sessions = SessionManager(engine)
        monitor = IdleUnloadMonitor(engine, sessions)
        try:
            monitor.schedule_if_idle()
            await asyncio.sleep(0.2)
            assert engine.any_model_loaded() is False
            assert engine.last_unload_at is not None
        finally:
            monitor.stop()
            engine.close()

    asyncio.run(_run())


def test_idle_monitor_cancelled_when_session_becomes_active():
    async def _run():
        engine, _, transcriber, _, _, _ = _make_engine(idle_unload_seconds=1)
        engine.config.idle_unload_seconds = 0.12  # type: ignore[assignment]
        transcriber._ensure_model()

        sessions = SessionManager(engine)
        monitor = IdleUnloadMonitor(engine, sessions)
        try:
            monitor.schedule_if_idle()
            await asyncio.sleep(0.04)

            async def _noop(payload, audio=None):
                return None

            session = sessions.create(on_output=_noop)
            monitor.mark_active()
            await asyncio.sleep(0.16)
            assert transcriber._model is not None

            await sessions.close_session(session.session_id)
            monitor.schedule_if_idle()
            await asyncio.sleep(0.2)
            assert engine.any_model_loaded() is False
        finally:
            monitor.stop()
            await sessions.close_all()
            engine.close()

    asyncio.run(_run())


def test_rest_health_config_and_unload_endpoints():
    engine, _, transcriber, translator, cloner, _ = _make_engine(idle_unload_seconds=300)
    transcriber._ensure_model()
    translator._get_pair_model(("en", "es"))
    cloner._ensure_model()

    app = create_app(config=engine.config, engine=engine, own_engine=True)
    with TestClient(app) as client:
        health = client.get("/health")
        assert health.status_code == 200
        body = health.json()
        assert body["status"] == "ok"
        assert body["idle_unload_seconds"] == 300
        assert "idle_seconds" in body
        assert "last_unload_at" in body
        assert body["models_loaded"]["whisper"] is True

        # Update idle_unload_seconds via PATCH /config
        patched = client.patch("/config", json={"idle_unload_seconds": 120})
        assert patched.status_code == 200
        assert patched.json()["idle_unload_seconds"] == 120

        bad_patch = client.patch("/config", json={"idle_unload_seconds": -5})
        assert bad_patch.status_code == 422

        # Manual unload while idle returns 200 and clears models
        unload_resp = client.post("/models/unload")
        assert unload_resp.status_code == 200
        unload_body = unload_resp.json()
        assert unload_body["unloaded"]["whisper"] is True
        assert unload_body["unloaded"]["tts"] is True
        assert unload_body["models_loaded"] == {
            "vad": False,
            "whisper": False,
            "translator_pairs": False,
            "tts": False,
        }
        assert unload_body["last_unload_at"] is not None


def test_models_unload_returns_409_when_session_active():
    engine, _, transcriber, _, _, _ = _make_engine(idle_unload_seconds=300)
    transcriber._ensure_model()
    app = create_app(config=engine.config, engine=engine, own_engine=True)

    with TestClient(app) as client:
        with client.websocket_connect("/ws/dub") as ws:
            ready = ws.receive_json()
            assert ready["type"] == "ready"
            resp = client.post("/models/unload")
            assert resp.status_code == 409
            assert transcriber._model is not None

        # After closing WebSocket session, unload succeeds
        resp_after = client.post("/models/unload")
        assert resp_after.status_code == 200
        assert transcriber._model is None
