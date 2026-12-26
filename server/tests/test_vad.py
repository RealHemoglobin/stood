"""Unit tests for Silero VAD segmentation logic and speaker reference extraction."""

import numpy as np
import pytest

from stood_dub.audio import STT_SAMPLE_RATE
from stood_dub.vad import (
    SpeechSegment,
    VoiceActivityDetector,
    extract_speaker_reference,
)


def _speech_chunk(duration_s: float, amp: float = 0.2, sr: int = STT_SAMPLE_RATE) -> np.ndarray:
    t = np.linspace(0.0, duration_s, int(round(duration_s * sr)), endpoint=False)
    return (amp * np.sin(2.0 * np.pi * 180.0 * t)).astype(np.float32)


def test_segment_from_probabilities_groups_short_silence_and_splits_long() -> None:
    vad = VoiceActivityDetector(
        threshold=0.5,
        min_speech_ms=250,
        min_silence_ms=350,
        max_segment_s=4.0,
        speech_pad_ms=64,
    )
    frame_s = 512 / STT_SAMPLE_RATE  # 0.032s
    total_frames = int(round(12.0 / frame_s))
    probs = np.zeros(total_frames, dtype=np.float32)
    # Continuous speech from frame 10 to frame 300 (~9.28s) with a tiny dip at frame 140
    probs[10:300] = 0.9
    probs[138:142] = 0.1  # dip shorter than min_silence_ms, ideal split point

    audio = _speech_chunk(total_frames * frame_s)
    segments = vad.segment_from_probabilities(audio, probs, STT_SAMPLE_RATE)

    assert len(segments) >= 2
    for seg in segments:
        assert seg.duration_s <= 4.3  # includes padding allowance
        assert seg.audio_16k.size > 0
    assert segments[0].start_s < segments[1].start_s


def test_extract_speaker_reference_prefers_single_ideal_segment() -> None:
    segs = [
        SpeechSegment(0.0, 2.0, _speech_chunk(2.0, amp=0.3)),
        SpeechSegment(3.0, 9.5, _speech_chunk(6.5, amp=0.25)),
        SpeechSegment(10.0, 16.0, _speech_chunk(6.0, amp=0.05)),
    ]
    ref = extract_speaker_reference(segs, min_duration_s=5.0, max_duration_s=10.0)
    assert ref.segment_count == 1
    assert 5.0 <= ref.duration_s <= 10.0
    assert ref.start_s == pytest.approx(3.0)


def test_extract_speaker_reference_concatenates_short_segments() -> None:
    segs = [
        SpeechSegment(0.0, 2.2, _speech_chunk(2.2, amp=0.25)),
        SpeechSegment(2.6, 5.0, _speech_chunk(2.4, amp=0.22)),
        SpeechSegment(5.5, 8.0, _speech_chunk(2.5, amp=0.20)),
    ]
    ref = extract_speaker_reference(segs, min_duration_s=5.0, max_duration_s=10.0, gap_ms=100)
    assert ref.segment_count == 3
    assert 5.0 <= ref.duration_s <= 10.0


def test_extract_speaker_reference_rejects_empty() -> None:
    with pytest.raises(ValueError, match="empty VAD segments"):
        extract_speaker_reference([])


def test_silero_vad_onnx_runs_on_synthetic_silence() -> None:
    """Smoke-test that the bundled silero_vad_v6.onnx loads and runs in CPU ONNX Runtime."""
    vad = VoiceActivityDetector()
    silence = np.zeros(STT_SAMPLE_RATE, dtype=np.float32)
    segments = vad.detect(silence, sample_rate=STT_SAMPLE_RATE)
    assert segments == []
