"""Unit tests for DubbingSession lifecycle, reference accumulation, backpressure, and cleanup."""

from __future__ import annotations

import asyncio
import time
from typing import Any

import numpy as np

from stood_dub.audio import STT_SAMPLE_RATE, TTS_SAMPLE_RATE
from stood_dub.engine import ServerConfig, SharedDubbingEngine
from stood_dub.session import DubbingSession, SessionConfig, SessionManager
from stood_dub.streaming_vad import StreamingVoiceActivityDetector
from stood_dub.stt import TranscriptionResult
from stood_dub.translator import LocalTranslator
from stood_dub.tts import LocalVoiceCloner
from stood_dub.vad import SpeechSegment, _FRAME_SAMPLES


class _FakeTranscriber:
    def __init__(self, delay_s: float = 0.0) -> None:
        self.delay_s = delay_s
        self.calls = 0

    def transcribe(self, audio_16k: np.ndarray, *, language: str | None = None, beam_size: int = 1):
        if self.delay_s:
            time.sleep(self.delay_s)
        self.calls += 1
        return TranscriptionResult(
            text=f"Hello segment {self.calls}.",
            language=language or "en",
            language_probability=0.99,
            duration_s=0.01,
        )

    def transcribe_reference(self, ref_audio_16k: np.ndarray, *, language: str | None = None):
        return TranscriptionResult(
            text="Reference transcript.",
            language=language or "en",
            language_probability=0.99,
            duration_s=0.01,
        )


class _FakePairModel:
    def translate(self, text: str) -> str:
        return f"ES:{text}"


class _FakeNeuTTS:
    def __init__(self) -> None:
        self.sample_rate = TTS_SAMPLE_RATE
        self.voices: dict[str, str] = {}
        self.removed: list[str] = []

    def add_voice(self, name: str, audio, transcript: str, language: str, save_as=None) -> None:
        self.voices[name] = transcript

    def remove_voice(self, name: str) -> None:
        self.voices.pop(name, None)
        self.removed.append(name)

    def infer(self, text: str, speaker=None, language: str = "es"):
        return np.full(2400, 0.2, dtype=np.float32)

    def close(self) -> None:
        self.voices.clear()


def _make_engine(*, stt_delay_s: float = 0.0, max_queue: int = 8) -> tuple[SharedDubbingEngine, _FakeNeuTTS]:
    fake_tts = _FakeNeuTTS()
    cfg = ServerConfig(ref_min_seconds=0.5, ref_max_seconds=2.0, max_queue_segments=max_queue)
    engine = SharedDubbingEngine(
        cfg,
        transcriber=_FakeTranscriber(delay_s=stt_delay_s),
        translator=LocalTranslator(model_loader=lambda pair, repo: _FakePairModel()),
        voice_cloner=LocalVoiceCloner(model_factory=lambda: fake_tts),
    )
    return engine, fake_tts


def _make_energy_vad() -> StreamingVoiceActivityDetector:
    def scorer(model_input: np.ndarray, h: np.ndarray, c: np.ndarray):
        rms = float(np.sqrt(np.mean(np.square(model_input[0, 64:]))))
        return (0.9 if rms >= 0.05 else 0.05), h, c

    return StreamingVoiceActivityDetector(
        scorer=scorer,
        min_speech_ms=128,
        min_silence_ms=128,
        speech_pad_ms=0,
        max_segment_s=3.0,
    )


def _speech_seg(start_s: float, duration_s: float = 0.35) -> SpeechSegment:
    n = int(round(duration_s * STT_SAMPLE_RATE))
    return SpeechSegment(
        start_s=start_s,
        end_s=start_s + duration_s,
        audio_16k=np.full(n, 0.25, dtype=np.float32),
    )


def test_cold_start_reference_and_recapture() -> None:
    async def scenario():
        engine, fake_tts = _make_engine()
        events: list[tuple[dict[str, Any], bytes | None]] = []

        async def on_output(payload: dict[str, Any], audio: bytes | None) -> None:
            events.append((payload, audio))

        session = DubbingSession(
            engine,
            on_output=on_output,
            config=SessionConfig(source_lang="en", target_lang="es", ref_min_seconds=0.5, ref_max_seconds=2.0),
            streaming_vad=_make_energy_vad(),
        )
        session.start()
        try:
            await session._enqueue_segment(_speech_seg(0.0, 0.3))
            await session._queue.join()
            assert not session.reference_ready

            # Second segment crosses ref_min_seconds (0.6 >= 0.5) -> encodes voice once and processes both.
            await session._enqueue_segment(_speech_seg(0.5, 0.3))
            await session._queue.join()
            assert session.reference_ready
            assert session.voice_name in fake_tts.voices

            ref_events = [p for p, _ in events if p.get("type") == "reference_ready"]
            seg_events = [(p, b) for p, b in events if p.get("type") == "segment"]
            assert len(ref_events) == 1
            assert len(seg_events) == 2
            assert seg_events[0][1] is not None and len(seg_events[0][1]) > 0

            # Recapture discards current voice codes and resets reference_ready.
            await session.recapture_reference()
            assert not session.reference_ready
            assert session.voice_name in fake_tts.removed
        finally:
            await session.close()
            engine.close()

    asyncio.run(scenario())


def test_backpressure_drops_oldest_segment_when_queue_full() -> None:
    async def scenario():
        engine, _ = _make_engine(stt_delay_s=0.05, max_queue=2)
        events: list[dict[str, Any]] = []

        async def on_output(payload: dict[str, Any], audio: bytes | None) -> None:
            events.append(payload)

        session = DubbingSession(
            engine,
            on_output=on_output,
            config=SessionConfig(source_lang="en", target_lang="es", ref_min_seconds=0.5, max_queue_segments=2),
            streaming_vad=_make_energy_vad(),
        )
        # Do NOT start worker yet so we can deterministically fill the bounded queue.
        for i in range(5):
            await session._enqueue_segment(_speech_seg(float(i), 0.25))

        assert session._queue.qsize() == 2
        assert session.stats.dropped_segments == 3
        drop_events = [e for e in events if e.get("type") == "status" and e.get("state") == "queue_drop"]
        assert len(drop_events) == 3

        await session.close()
        assert session._queue.empty()
        engine.close()

    asyncio.run(scenario())


def test_session_manager_closes_and_cleans_all_buffers() -> None:
    async def scenario():
        engine, fake_tts = _make_engine()
        mgr = SessionManager(engine)

        async def noop(payload: dict[str, Any], audio: bytes | None) -> None:
            return None

        s1 = mgr.create(on_output=noop)
        s2 = mgr.create(on_output=noop)
        assert mgr.active_count == 2

        await s1.push_pcm16(np.full(_FRAME_SAMPLES * 2, 1000, dtype="<i2").tobytes())
        assert await mgr.close_session(s1.session_id) is True
        assert mgr.active_count == 1
        assert s1.is_closed
        assert s1._queue.empty()
        assert s1.vad._total_frames == 0
        assert not fake_tts.voices

        await mgr.close_all()
        assert mgr.active_count == 0
        assert s2.is_closed
        engine.close()

    asyncio.run(scenario())
