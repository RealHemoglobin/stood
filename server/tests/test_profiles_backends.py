"""Unit tests for backend protocols, ProfileRegistry, ServerConfig.profile, and server_cli --profile."""

from __future__ import annotations

import numpy as np
import pytest

from stood_dub.backends import STTBackend, TranslatorBackend, TTSBackend
from stood_dub.engine import ServerConfig, SharedDubbingEngine
from stood_dub.profiles import (
    DEFAULT_PROFILE_ID,
    OFFICIAL_PROFILE_SPECS,
    ProfileRegistry,
    ProfileUnavailableError,
    UnknownProfileError,
    get_default_profile_registry,
)
from stood_dub.server_cli import main as server_cli_main
from stood_dub.stt import LocalTranscriber, TranscriptionResult
from stood_dub.translator import LocalTranslator
from stood_dub.tts import LocalVoiceCloner, SynthesisResult


def test_cpu_adapters_implement_backend_protocols() -> None:
    stt = LocalTranscriber()
    translator = LocalTranslator()
    tts = LocalVoiceCloner()

    assert isinstance(stt, STTBackend)
    assert isinstance(translator, TranslatorBackend)
    assert isinstance(tts, TTSBackend)

    assert stt.device == "cpu"
    assert translator.device == "cpu"
    assert tts.device == "cpu"

    assert stt.is_loaded is False
    assert translator.is_loaded is False
    assert tts.is_loaded is False

    # Simulate loaded state and verify unload()
    stt._model = object()
    assert stt.is_loaded is True
    assert stt.unload() is True
    assert stt.is_loaded is False
    assert stt.unload() is False

    translator._loaded[("en", "es")] = object()
    assert translator.is_loaded is True
    assert translator.unload() is True
    assert translator.is_loaded is False
    assert translator.unload() is False

    class _DummyTTS:
        sample_rate = 24000
        closed = False

        def close(self) -> None:
            self.closed = True

    dummy = _DummyTTS()
    tts._model = dummy
    assert tts.is_loaded is True
    assert tts.unload() is True
    assert dummy.closed is True
    assert tts.is_loaded is False
    assert tts.unload() is False


def test_default_profile_registry_contracts() -> None:
    registry = get_default_profile_registry()
    assert registry.is_available("cpu-fast") is True
    assert registry.is_available("gpu-balanced") is False
    assert registry.is_available("gpu-quality") is False
    assert registry.available_profile_ids() == ["cpu-fast"]

    with pytest.raises(ProfileUnavailableError, match="cpu-fast"):
        registry.validate_profile("gpu-balanced")

    with pytest.raises(ProfileUnavailableError, match="cpu-fast"):
        registry.validate_profile("gpu-quality")

    with pytest.raises(UnknownProfileError, match="Unknown profile"):
        registry.validate_profile("nonexistent-profile")


def test_dynamic_profile_registration_for_future_gpu_backends() -> None:
    class _FakeSTT:
        device = "cuda"
        is_loaded = False

        def transcribe(self, audio_16k, *, language=None, beam_size=1):
            return TranscriptionResult(text="hi", language="en", language_probability=1.0, duration_s=0.1)

        def transcribe_reference(self, ref_audio_16k, *, language=None):
            return self.transcribe(ref_audio_16k, language=language, beam_size=2)

        def unload(self) -> bool:
            return False

    class _FakeTranslator:
        device = "cuda"
        is_loaded = False

        def translate(self, text, source_lang, target_lang, *, context=None):
            return f"GPU({text})"

        def unload(self) -> bool:
            return False

    class _FakeTTS:
        device = "cuda"
        sample_rate = 24000
        is_loaded = False

        def clone_speaker(self, ref_audio_path, ref_text) -> str:
            return "speaker_ref"

        def synthesize(self, text, *, target_lang=None, speaker=None):
            return SynthesisResult(audio=np.zeros(240, dtype=np.float32), sample_rate=24000, duration_s=0.1)

        def unload(self) -> bool:
            return False

    registry = ProfileRegistry()
    for spec in OFFICIAL_PROFILE_SPECS:
        registry.register_spec(spec)
    registry.register_factories(
        "gpu-quality",
        stt_factory=lambda cfg: _FakeSTT(),
        translator_factory=lambda cfg: _FakeTranslator(),
        tts_factory=lambda cfg: _FakeTTS(),
    )

    cfg = ServerConfig(profile="gpu-quality")
    engine = SharedDubbingEngine(cfg, profile_registry=registry)
    try:
        assert engine.config.profile == "gpu-quality"
        assert engine.transcriber.device == "cuda"
        assert engine.translator.device == "cuda"
        assert engine.voice_cloner.device == "cuda"
        assert engine.list_models_status()["profiles_available"] == ["gpu-quality"]
    finally:
        engine.close()


def test_server_config_env_profile_and_cli_error(monkeypatch, capsys) -> None:
    monkeypatch.delenv("STOOD_DUB_PROFILE", raising=False)
    assert ServerConfig.from_env().profile == DEFAULT_PROFILE_ID

    monkeypatch.setenv("STOOD_DUB_PROFILE", "gpu-quality")
    assert ServerConfig.from_env().profile == "gpu-quality"

    rc = server_cli_main(["--profile", "gpu-quality"])
    assert rc != 0
    err = capsys.readouterr().err
    assert "gpu-quality" in err
    assert "cpu-fast" in err

    rc_unknown = server_cli_main(["--profile", "does-not-exist"])
    assert rc_unknown != 0
    err_unknown = capsys.readouterr().err
    assert "does-not-exist" in err_unknown


def test_build_default_profile_registry_with_gpu_probe() -> None:
    from stood_dub.profiles import build_default_profile_registry

    cpu_only = build_default_profile_registry(gpu_probe=lambda: (False, "CUDA missing in test"))
    assert cpu_only.is_available("cpu-fast") is True
    assert cpu_only.is_available("gpu-balanced") is False
    assert cpu_only.is_available("gpu-quality") is False
    assert "CUDA missing in test" in (cpu_only.unavailable_reason("gpu-quality") or "")

    gpu_ready = build_default_profile_registry(gpu_probe=lambda: (True, None))
    assert gpu_ready.is_available("cpu-fast") is True
    assert gpu_ready.is_available("gpu-balanced") is True
    assert gpu_ready.is_available("gpu-quality") is True
    assert gpu_ready.available_profile_ids() == ["cpu-fast", "gpu-balanced", "gpu-quality"]
