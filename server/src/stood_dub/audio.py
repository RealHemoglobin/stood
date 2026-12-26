"""Audio/video ingestion, resampling, segment assembly, and WAV writing."""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

import numpy as np
import soundfile as sf

STT_SAMPLE_RATE = 16_000
TTS_SAMPLE_RATE = 24_000

SUPPORTED_AUDIO_EXTENSIONS = frozenset({".wav", ".mp3", ".m4a", ".ogg"})
SUPPORTED_VIDEO_EXTENSIONS = frozenset({".mp4", ".mkv", ".webm"})
SUPPORTED_EXTENSIONS = SUPPORTED_AUDIO_EXTENSIONS | SUPPORTED_VIDEO_EXTENSIONS


class AudioProcessingError(RuntimeError):
    """Raised when media decoding or audio assembly fails."""


@dataclass(slots=True)
class DecodedAudio:
    """Decoded mono float32 waveforms normalized for STT/VAD and TTS reference."""

    samples_16k: np.ndarray
    sample_rate_16k: int
    samples_tts: np.ndarray
    sample_rate_tts: int
    duration_s: float
    source_sample_rate: int


def _to_mono_float32(array: np.ndarray) -> np.ndarray:
    data = np.asarray(array, dtype=np.float32)
    if data.ndim == 2:
        data = data.mean(axis=1)
    elif data.ndim != 1:
        raise AudioProcessingError(f"Expected 1D or 2D audio array, got shape {data.shape}")
    return np.ascontiguousarray(data, dtype=np.float32)


def resample_audio(samples: np.ndarray, orig_rate: int, target_rate: int) -> np.ndarray:
    """Resample a 1D float32 waveform to target_rate using PyAV when available."""
    mono = _to_mono_float32(samples)
    if orig_rate == target_rate or mono.size == 0:
        return mono
    if orig_rate <= 0 or target_rate <= 0:
        raise ValueError("Sample rates must be positive integers.")

    target_len = max(1, int(round(mono.shape[0] * (target_rate / orig_rate))))
    x_old = np.linspace(0.0, 1.0, num=mono.shape[0], endpoint=False)
    x_new = np.linspace(0.0, 1.0, num=target_len, endpoint=False)
    return np.interp(x_new, x_old, mono).astype(np.float32, copy=False)


def _decode_with_pyav(path: Path, target_rate: int) -> tuple[np.ndarray, int]:
    import av

    try:
        container = av.open(str(path))
    except av.FFmpegError as exc:
        raise AudioProcessingError(f"Unable to open media file '{path}': {exc}") from exc

    with container:
        if not container.streams.audio:
            raise AudioProcessingError(f"No audio track found in '{path}'.")

        stream = container.streams.audio[0]
        cctx = getattr(stream, "cctx", None) or getattr(stream, "codec_context", None)
        source_rate = int(getattr(cctx, "rate", 0) or target_rate)
        resampler = av.AudioResampler(format="flt", layout="mono", rate=target_rate)
        chunks: list[np.ndarray] = []

        for frame in container.decode(audio=0):
            resampled_frames = resampler.resample(frame)
            if not isinstance(resampled_frames, list):
                resampled_frames = [resampled_frames]
            for r_frame in resampled_frames:
                arr = r_frame.to_ndarray()
                chunks.append(arr.reshape(-1).astype(np.float32, copy=False))

        for r_frame in resampler.resample(None):
            arr = r_frame.to_ndarray()
            chunks.append(arr.reshape(-1).astype(np.float32, copy=False))

    if not chunks:
        raise AudioProcessingError(f"Decoded audio track in '{path}' is empty.")

    return np.ascontiguousarray(np.concatenate(chunks, axis=0), dtype=np.float32), source_rate


def decode_media(
    path: str | Path,
    *,
    target_tts_rate: int = TTS_SAMPLE_RATE,
) -> DecodedAudio:
    """Decode an audio or video file into mono float32 arrays at 16 kHz and TTS rate."""
    media_path = Path(path)
    if not media_path.exists():
        raise FileNotFoundError(f"Media file not found: '{media_path}'.")
    if media_path.is_dir():
        raise AudioProcessingError(f"Expected a file path, got directory: '{media_path}'.")

    suffix = media_path.suffix.lower()
    if suffix not in SUPPORTED_EXTENSIONS:
        supported = ", ".join(sorted(SUPPORTED_EXTENSIONS))
        raise AudioProcessingError(
            f"Unsupported media format '{suffix}' for '{media_path}'. Supported: {supported}"
        )

    samples_16k, source_rate = _decode_with_pyav(media_path, STT_SAMPLE_RATE)
    if target_tts_rate == STT_SAMPLE_RATE:
        samples_tts = samples_16k
    elif source_rate == target_tts_rate:
        samples_tts, _ = _decode_with_pyav(media_path, target_tts_rate)
    else:
        samples_tts, _ = _decode_with_pyav(media_path, target_tts_rate)

    duration_s = float(samples_16k.shape[0]) / float(STT_SAMPLE_RATE)
    return DecodedAudio(
        samples_16k=samples_16k,
        sample_rate_16k=STT_SAMPLE_RATE,
        samples_tts=samples_tts,
        sample_rate_tts=target_tts_rate,
        duration_s=duration_s,
        source_sample_rate=source_rate,
    )


def apply_fade(samples: np.ndarray, sample_rate: int, fade_ms: float = 12.0) -> np.ndarray:
    """Apply short linear fade-in and fade-out to avoid clicks between segments."""
    mono = _to_mono_float32(samples).copy()
    if mono.size == 0 or fade_ms <= 0:
        return mono

    fade_samples = int(round(sample_rate * (fade_ms / 1000.0)))
    fade_samples = min(fade_samples, mono.size // 2)
    if fade_samples <= 0:
        return mono

    ramp = np.linspace(0.0, 1.0, num=fade_samples, dtype=np.float32)
    mono[:fade_samples] *= ramp
    mono[-fade_samples:] *= ramp[::-1]
    return mono


def normalize_peak(samples: np.ndarray, peak_limit: float = 0.98) -> np.ndarray:
    """Normalize waveform safely so peaks never exceed peak_limit."""
    mono = _to_mono_float32(samples)
    if mono.size == 0:
        return mono
    peak = float(np.max(np.abs(mono)))
    if peak > peak_limit and peak > 0.0:
        mono = mono * (peak_limit / peak)
    return np.clip(mono, -peak_limit, peak_limit).astype(np.float32, copy=False)


def assemble_segments(
    segments: Sequence[tuple[float, np.ndarray]],
    sample_rate: int,
    *,
    total_duration_s: float | None = None,
    fade_ms: float = 12.0,
    peak_limit: float = 0.98,
    min_gap_ms: float = 15.0,
) -> np.ndarray:
    """Place dubbed segments along a timeline with overlap protection, fades, and limiting."""
    if sample_rate <= 0:
        raise ValueError("sample_rate must be positive.")

    if not segments:
        length = int(round((total_duration_s or 0.0) * sample_rate))
        return np.zeros(max(0, length), dtype=np.float32)

    min_gap_samples = int(round(sample_rate * (min_gap_ms / 1000.0)))
    ordered = sorted(segments, key=lambda item: item[0])

    placements: list[tuple[int, np.ndarray]] = []
    cursor = 0
    max_end = int(round((total_duration_s or 0.0) * sample_rate))

    for start_s, raw_audio in ordered:
        chunk = apply_fade(raw_audio, sample_rate, fade_ms=fade_ms)
        if chunk.size == 0:
            continue
        desired_start = max(0, int(round(start_s * sample_rate)))
        actual_start = max(desired_start, cursor)
        end = actual_start + chunk.size
        placements.append((actual_start, chunk))
        cursor = end + min_gap_samples
        if end > max_end:
            max_end = end

    if max_end <= 0:
        return np.zeros(0, dtype=np.float32)

    timeline = np.zeros(max_end, dtype=np.float32)
    for start_idx, chunk in placements:
        timeline[start_idx : start_idx + chunk.size] += chunk

    return normalize_peak(timeline, peak_limit=peak_limit)


def write_wav(path: str | Path, samples: np.ndarray, sample_rate: int) -> Path:
    """Write a mono float32 waveform to a 16-bit PCM WAV file."""
    out_path = Path(path)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    safe = normalize_peak(samples, peak_limit=0.98)
    sf.write(str(out_path), safe, sample_rate, subtype="PCM_16")
    return out_path
