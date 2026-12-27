"""Unit tests for VRAM helpers, low-VRAM sequential unloading, and session context window."""

from __future__ import annotations

import asyncio
from typing import Any

import numpy as np

from stood_dub.audio import STT_SAMPLE_RATE, TTS_SAMPLE_RATE
from stood_dub.engine import ServerConfig, SharedDubbingEngine
from stood_dub.profiles import OFFICIAL_PROFILE_SPECS, ProfileRegistry
from stood_dub.session import DubbingSession, SessionConfig
from stood_dub.streaming_vad import StreamingVoiceActivityDetector
from stood_dub.stt import TranscriptionResult
from stood_dub.tts import SynthesisResult
from stood_dub.vad import SpeechSegment
from stood_dub.vram import LOW_VRAM_THRESHOLD_MB, resolve_low_vram_mode


def test_resolve_low_vram_mode_thresholds_and_overrides() -> None:
    assert resolve_low_vram_mode("on", is_gpu_profile=False) is False
    assert resolve_low_vram_mode("on", is_gpu_profile=True) is True
    assert resolve_low_vram_mode("off", is_gpu_profile=True, free_vram_mb_fn=lambda: 2048.0) is False

    # Auto mode compares free VRAM against 7.5 GiB (7680 MiB).
    assert resolve_low_vram_mode(
        "auto",
        is_gpu_profile=True,
        free_vram_mb_fn=lambda: LOW_VRAM_THRESHOLD_MB - 100.0,
    ) is True
    assert resolve_low_vram_mode(
        "auto",
        is_gpu_profile=True,
        free_vram_mb_fn=lambda: LOW_VRAM_THRESHOLD_MB + 512.0,
    ) is False
    assert resolve_low_vram_mode("auto", is_gpu_profile=True, free_vram_mb_fn=lambda: None) is False


def test_engine_low_vram_unloads_between_stages_and_on_unload_models(monkeypatch) -> None:
    events: list[str] = []
    cuda_releases: list[bool] = []
    monkeypatch.setattr("stood_dub.engine.release_cuda_memory", lambda: cuda_releases.append(True))

    class _FakeSTT:
        device = "cuda"
        is_loaded = True

        def transcribe(self, audio_16k, *, language=None, beam_size=1):
            events.append("stt_run")
            return TranscriptionResult(text="Hello", language="en", language_probability=1.0, duration_s=0.1)

        def transcribe_reference(self, ref_audio_16k, *, language=None):
            return self.transcribe(ref_audio_16k, language=language)

        def unload(self) -> bool:
            events.append("stt_unload")
            return True

    class _FakeTranslator:
        device = "cuda"
        is_loaded = True

        def translate(self, text, source_lang, target_lang, *, context=None):
            events.append("tr_run")
            return f"ES:{text}"

        def unload(self) -> bool:
            events.append("tr_unload")
            return True

    class _FakeTTS:
        device = "cuda"
        sample_rate = TTS_SAMPLE_RATE
        is_loaded = True

        def clone_speaker(self, ref_audio_path, ref_text) -> str:
            return "spk"

        def prepare_reference(self, ref_audio, ref_text, *, sample_rate=None, language=None, voice_name=None, save_as=None):
            return voice_name or "spk", 0.01

        def synthesize(self, text, *, target_lang=None, speaker=None):
            events.append("tts_run")
            return SynthesisResult(audio=np.full(240, 0.2, dtype=np.float32), sample_rate=TTS_SAMPLE_RATE, duration_s=0.1)

        def unload(self) -> bool:
            events.append("tts_unload")
            return True

    registry = ProfileRegistry()
    for spec in OFFICIAL_PROFILE_SPECS:
        registry.register_spec(spec)
    registry.register_factories(
        "gpu-balanced",
        stt_factory=lambda cfg: _FakeSTT(),
        translator_factory=lambda cfg: _FakeTranslator(),
        tts_factory=lambda cfg: _FakeTTS(),
    )

    cfg = ServerConfig(profile="gpu-balanced", low_vram="on")
    engine = SharedDubbingEngine(cfg, profile_registry=registry)
    try:
        res = asyncio.run(
            engine.process_segment(
                np.zeros(1600, dtype=np.float32),
                source_lang="en",
                target_lang="es",
                voice_name="spk",
            )
        )
        assert res is not None
        assert events == [
            "tr_unload",
            "tts_unload",
            "stt_run",
            "stt_unload",
            "tr_run",
            "tr_unload",
            "tts_run",
            "tts_unload",
        ]

        # Full unload_models() triggers CUDA cleanup on GPU profiles.
        unloaded = engine.unload_models()
        assert unloaded["whisper"] is True
        assert unloaded["translator_pairs"] is True
        assert unloaded["tts"] is True
        assert len(cuda_releases) == 1
    finally:
        engine.close()


def test_session_tracks_bounded_context_window_and_clears_on_close() -> None:
    async def scenario():
        seen_contexts: list[list[str] | None] = []
        counter = 0

        class _FakeSTT:
            device = "cuda"
            is_loaded = False

            def transcribe(self, audio_16k, *, language=None, beam_size=1):
                nonlocal counter
                counter += 1
                return TranscriptionResult(
                    text=f"Phrase {counter}",
                    language="en",
                    language_probability=1.0,
                    duration_s=0.01,
                )

            def transcribe_reference(self, ref_audio_16k, *, language=None):
                return TranscriptionResult(text="Ref", language="en", language_probability=1.0, duration_s=0.01)

            def unload(self) -> bool:
                return False

        class _FakeTranslator:
            device = "cuda"
            is_loaded = False

            def translate(self, text, source_lang, target_lang, *, context=None):
                seen_contexts.append(list(context) if context is not None else None)
                return f"TR:{text}"

            def unload(self) -> bool:
                return False

        class _FakeTTS:
            device = "cuda"
            sample_rate = TTS_SAMPLE_RATE
            is_loaded = False

            def prepare_reference(self, *args, **kwargs):
                return "spk", 0.01

            def synthesize(self, text, *, target_lang=None, speaker=None):
                return SynthesisResult(audio=np.full(240, 0.1, dtype=np.float32), sample_rate=TTS_SAMPLE_RATE, duration_s=0.01)

            def unload(self) -> bool:
                return False

        def scorer(model_input: np.ndarray, h: np.ndarray, c: np.ndarray):
            return 0.05, h, c

        cfg = ServerConfig(profile="cpu-fast", translation_context_size=3, ref_min_seconds=0.2)
        engine = SharedDubbingEngine(
            cfg,
            transcriber=_FakeSTT(),
            translator=_FakeTranslator(),
            voice_cloner=_FakeTTS(),
        )
        events: list[tuple[dict[str, Any], bytes | None]] = []

        async def on_output(payload: dict[str, Any], audio: bytes | None) -> None:
            events.append((payload, audio))

        session = DubbingSession(
            engine,
            on_output=on_output,
            config=SessionConfig(source_lang="en", target_lang="es", ref_min_seconds=0.2),
            streaming_vad=StreamingVoiceActivityDetector(scorer=scorer),
        )
        session._ref_ready = True
        session.start()
        try:
            for i in range(5):
                seg = SpeechSegment(
                    start_s=float(i),
                    end_s=float(i) + 0.3,
                    audio_16k=np.zeros(int(0.3 * STT_SAMPLE_RATE), dtype=np.float32),
                )
                await session._enqueue_segment(seg)
            await session._queue.join()

            assert seen_contexts == [
                None,
                ["Phrase 1"],
                ["Phrase 1", "Phrase 2"],
                ["Phrase 1", "Phrase 2", "Phrase 3"],
                ["Phrase 2", "Phrase 3", "Phrase 4"],
            ]
        finally:
            await session.close()
            assert len(session._context_history) == 0
            engine.close()

    asyncio.run(scenario())
