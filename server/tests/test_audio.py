"""Unit tests for audio decoding, resampling, assembly, and WAV writing."""

from pathlib import Path

import numpy as np
import pytest
import soundfile as sf

from stood_dub.audio import (
    AudioProcessingError,
    STT_SAMPLE_RATE,
    TTS_SAMPLE_RATE,
    apply_fade,
    assemble_segments,
    decode_media,
    normalize_peak,
    resample_audio,
    write_wav,
)


def _sine(freq_hz: float, duration_s: float, sample_rate: int, amp: float = 0.5) -> np.ndarray:
    t = np.linspace(0.0, duration_s, int(round(sample_rate * duration_s)), endpoint=False)
    return (amp * np.sin(2.0 * np.pi * freq_hz * t)).astype(np.float32)


def test_write_and_decode_wav_roundtrip(tmp_path: Path) -> None:
    wav_path = tmp_path / "sample.wav"
    tone = _sine(440.0, 0.5, 48_000, amp=0.4)
    sf.write(str(wav_path), tone, 48_000, subtype="PCM_16")

    decoded = decode_media(wav_path, target_tts_rate=TTS_SAMPLE_RATE)
    assert decoded.sample_rate_16k == STT_SAMPLE_RATE
    assert decoded.sample_rate_tts == TTS_SAMPLE_RATE
    assert decoded.samples_16k.dtype == np.float32
    assert decoded.samples_tts.dtype == np.float32
    assert abs(decoded.duration_s - 0.5) < 0.05
    assert decoded.samples_16k.size == pytest.approx(8_000, abs=100)
    assert decoded.samples_tts.size == pytest.approx(12_000, abs=150)


def test_decode_media_errors(tmp_path: Path) -> None:
    with pytest.raises(FileNotFoundError):
        decode_media(tmp_path / "missing.wav")

    bad_ext = tmp_path / "notes.txt"
    bad_ext.write_text("not audio", encoding="utf-8")
    with pytest.raises(AudioProcessingError, match="Unsupported media format"):
        decode_media(bad_ext)


def test_resample_audio_length() -> None:
    src = _sine(220.0, 1.0, 24_000)
    out = resample_audio(src, 24_000, 16_000)
    assert out.dtype == np.float32
    assert out.size == 16_000


def test_apply_fade_and_normalize_peak() -> None:
    loud = np.ones(2_000, dtype=np.float32) * 2.5
    faded = apply_fade(loud, 16_000, fade_ms=10.0)
    assert faded[0] == 0.0
    assert faded[-1] == 0.0

    norm = normalize_peak(loud, peak_limit=0.98)
    assert float(np.max(np.abs(norm))) <= 0.98001


def test_assemble_segments_prevents_overlap_and_clipping() -> None:
    sr = 16_000
    seg1 = _sine(300.0, 0.5, sr, amp=0.9)
    seg2 = _sine(500.0, 0.5, sr, amp=0.9)
    # Intentionally overlapping desired timestamps (0.1s < 0.5s)
    out = assemble_segments([(0.0, seg1), (0.1, seg2)], sr, min_gap_ms=20.0, peak_limit=0.98)
    # Should shift seg2 after seg1 + 20ms gap -> total >= 1.02s
    assert out.size >= int(sr * 1.02)
    assert float(np.max(np.abs(out))) <= 0.98001


def test_write_wav_creates_parent_dirs(tmp_path: Path) -> None:
    target = tmp_path / "nested" / "dir" / "out.wav"
    written = write_wav(target, _sine(440.0, 0.25, 24_000, amp=1.5), 24_000)
    assert written == target
    assert target.exists()
    data, sr = sf.read(str(target), dtype="float32")
    assert sr == 24_000
    assert data.size == 6_000
    assert float(np.max(np.abs(data))) <= 0.981
