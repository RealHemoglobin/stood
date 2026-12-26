"""Unit tests for incremental StreamingVoiceActivityDetector."""

from __future__ import annotations

import numpy as np

from stood_dub.audio import STT_SAMPLE_RATE
from stood_dub.streaming_vad import (
    StreamingVoiceActivityDetector,
    float32_to_pcm16_bytes,
    pcm16_bytes_to_float32,
)
from stood_dub.vad import _FRAME_SAMPLES


def _make_energy_scorer(threshold_rms: float = 0.05):
    """Deterministic mock Silero scorer based on frame RMS, mutating h/c per instance."""

    def scorer(model_input: np.ndarray, h: np.ndarray, c: np.ndarray):
        frame = model_input[0, 64:]
        rms = float(np.sqrt(np.mean(np.square(frame))))
        prob = 0.9 if rms >= threshold_rms else 0.05
        return prob, h + 1.0, c + 0.5

    return scorer


def _speech_chunk(num_frames: int, amp: float = 0.25) -> np.ndarray:
    return np.full(num_frames * _FRAME_SAMPLES, amp, dtype=np.float32)


def _silence_chunk(num_frames: int) -> np.ndarray:
    return np.zeros(num_frames * _FRAME_SAMPLES, dtype=np.float32)


def test_pcm16_roundtrip_and_peak_limit() -> None:
    src = np.array([-1.5, -0.5, 0.0, 0.5, 1.5], dtype=np.float32)
    raw = float32_to_pcm16_bytes(src, peak_limit=0.98)
    assert len(raw) == 10
    decoded = pcm16_bytes_to_float32(raw)
    assert decoded.shape == (5,)
    assert float(np.max(np.abs(decoded))) <= 0.99


def test_incremental_emission_across_arbitrary_chunks() -> None:
    vad = StreamingVoiceActivityDetector(
        scorer=_make_energy_scorer(),
        min_speech_ms=160,
        min_silence_ms=160,
        speech_pad_ms=64,
        max_segment_s=5.0,
    )
    signal = np.concatenate([_silence_chunk(5), _speech_chunk(10), _silence_chunk(10)], axis=0)
    raw = float32_to_pcm16_bytes(signal)

    emitted = []
    step = 777 * 2  # deliberately unaligned to 512-sample frame boundary
    for i in range(0, len(raw), step):
        emitted.extend(vad.push_pcm16(raw[i : i + step]))
    emitted.extend(vad.flush())

    assert len(emitted) == 1
    seg = emitted[0]
    assert seg.duration_s >= 0.32
    assert seg.start_s > 0.0
    assert seg.end_s > seg.start_s


def test_max_segment_s_forces_safe_split() -> None:
    vad = StreamingVoiceActivityDetector(
        scorer=_make_energy_scorer(),
        min_speech_ms=128,
        min_silence_ms=256,
        speech_pad_ms=0,
        max_segment_s=0.512,  # 16 frames @ 32 ms
    )
    long_speech = _speech_chunk(40)
    emitted = vad.push_audio(long_speech)
    emitted.extend(vad.flush())

    assert len(emitted) == 3  # 16 + 16 + 8 frames
    assert all(seg.duration_s <= 0.513 for seg in emitted)


def test_flush_emits_trailing_speech_and_reset_clears_state() -> None:
    vad = StreamingVoiceActivityDetector(
        scorer=_make_energy_scorer(),
        min_speech_ms=128,
        min_silence_ms=320,
        speech_pad_ms=0,
    )
    assert vad.push_audio(_speech_chunk(8)) == []
    flushed = vad.flush()
    assert len(flushed) == 1

    vad.reset()
    assert float(np.sum(np.abs(vad._h))) == 0.0
    assert float(np.sum(np.abs(vad._c))) == 0.0
    assert vad._total_frames == 0


def test_two_instances_have_isolated_state() -> None:
    shared_scorer = _make_energy_scorer()
    vad_a = StreamingVoiceActivityDetector(scorer=shared_scorer, min_speech_ms=128, min_silence_ms=160)
    vad_b = StreamingVoiceActivityDetector(scorer=shared_scorer, min_speech_ms=128, min_silence_ms=160)

    vad_a.push_audio(_speech_chunk(10))
    assert float(vad_a._h.sum()) > 0.0
    assert float(vad_b._h.sum()) == 0.0
    assert vad_b._total_frames == 0
    assert vad_a._total_frames == 10
    assert vad_a.sample_rate == STT_SAMPLE_RATE
