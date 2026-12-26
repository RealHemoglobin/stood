"""Unit tests for DubbingPipeline orchestration and latency reporting."""

from pathlib import Path

import numpy as np

from stood_dub.audio import DecodedAudio, STT_SAMPLE_RATE, TTS_SAMPLE_RATE
from stood_dub.pipeline import DubbingPipeline
from stood_dub.stt import TranscriptionResult
from stood_dub.tts import SynthesisResult
from stood_dub.vad import SpeechSegment


class _FakeVAD:
    def __init__(self, segments: list[SpeechSegment]) -> None:
        self._segments = segments

    def detect(self, audio_16k: np.ndarray, sample_rate: int = STT_SAMPLE_RATE) -> list[SpeechSegment]:
        return self._segments


class _FakeSTT:
    def __init__(self) -> None:
        self.ref_calls = 0
        self.seg_calls = 0

    def transcribe_reference(self, audio_16k: np.ndarray, *, language: str | None = None) -> TranscriptionResult:
        self.ref_calls += 1
        return TranscriptionResult(text="Hello everyone", language="en", language_probability=0.99, duration_s=0.12)

    def transcribe(self, audio_16k: np.ndarray, *, language: str | None = None) -> TranscriptionResult:
        self.seg_calls += 1
        return TranscriptionResult(
            text=f"Segment {self.seg_calls}",
            language="en",
            language_probability=0.98,
            duration_s=0.15,
        )


class _FakeTranslator:
    def translate_with_timing(self, text: str, source_lang: str, target_lang: str) -> tuple[str, float]:
        return f"TR({source_lang}->{target_lang}): {text}", 0.05


class _FakeCloner:
    sample_rate = TTS_SAMPLE_RATE

    def __init__(self) -> None:
        self.prepare_calls: list[tuple[str, str]] = []
        self.synth_calls: list[str] = []
        self.closed = False

    def prepare_reference(self, ref_audio, ref_text: str, *, sample_rate=None, language=None, voice_name="speaker_ref", save_as=None):
        self.prepare_calls.append((ref_text, language or ""))
        return voice_name, 0.20

    def synthesize(self, text: str, *, target_lang: str | None = None, speaker: str | None = None) -> SynthesisResult:
        self.synth_calls.append(text)
        return SynthesisResult(
            audio=np.full(TTS_SAMPLE_RATE // 2, 0.1, dtype=np.float32),
            sample_rate=TTS_SAMPLE_RATE,
            duration_s=0.30,
        )

    def close(self) -> None:
        self.closed = True


def _fake_decoder(path: str | Path) -> DecodedAudio:
    return DecodedAudio(
        samples_16k=np.zeros(STT_SAMPLE_RATE * 7, dtype=np.float32),
        sample_rate_16k=STT_SAMPLE_RATE,
        samples_tts=np.zeros(TTS_SAMPLE_RATE * 7, dtype=np.float32),
        sample_rate_tts=TTS_SAMPLE_RATE,
        duration_s=7.0,
        source_sample_rate=TTS_SAMPLE_RATE,
    )


def test_pipeline_auto_reference_and_metrics(tmp_path: Path) -> None:
    segs = [
        SpeechSegment(0.0, 5.5, np.ones(int(STT_SAMPLE_RATE * 5.5), dtype=np.float32) * 0.2),
        SpeechSegment(6.0, 7.0, np.ones(STT_SAMPLE_RATE, dtype=np.float32) * 0.2),
    ]
    stt = _FakeSTT()
    cloner = _FakeCloner()
    pipeline = DubbingPipeline(
        vad=_FakeVAD(segs),
        transcriber=stt,
        translator=_FakeTranslator(),
        voice_cloner=cloner,
        decoder=_fake_decoder,
    )

    out_wav = tmp_path / "dub.wav"
    res = pipeline.run("input.mp4", output_path=out_wav, source_lang="en", target_lang="es")

    assert out_wav.exists()
    assert res.ref_source == "auto"
    assert stt.ref_calls == 1
    assert stt.seg_calls == 2
    assert len(cloner.prepare_calls) == 1
    assert len(cloner.synth_calls) == 2
    assert res.latency_summary.count == 2
    assert res.timings.stt_total_s > 0
    assert res.timings.translate_total_s > 0
    assert res.timings.tts_total_s > 0
    report = res.to_report_dict()
    assert len(report["segments"]) == 2
    pipeline.close()
    assert cloner.closed


def test_pipeline_manual_ref_audio_with_ref_text(tmp_path: Path) -> None:
    segs = [
        SpeechSegment(0.0, 3.0, np.ones(STT_SAMPLE_RATE * 3, dtype=np.float32) * 0.2),
    ]
    stt = _FakeSTT()
    cloner = _FakeCloner()
    pipeline = DubbingPipeline(
        vad=_FakeVAD(segs),
        transcriber=stt,
        translator=_FakeTranslator(),
        voice_cloner=cloner,
        decoder=_fake_decoder,
    )

    res = pipeline.run(
        "input.wav",
        source_lang="en",
        target_lang="es",
        ref_audio="custom_ref.wav",
        ref_text="Provided reference transcript",
    )

    assert res.ref_source == "manual"
    assert res.ref_text == "Provided reference transcript"
    assert stt.ref_calls == 0  # skipped because --ref-text was provided
    assert cloner.prepare_calls == [("Provided reference transcript", "en")]
