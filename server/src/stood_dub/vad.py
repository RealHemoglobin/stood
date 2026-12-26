"""Voice activity detection (Silero VAD ONNX CPU) and automatic speaker reference extraction."""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

import numpy as np

from stood_dub.audio import STT_SAMPLE_RATE

_FRAME_SAMPLES = 512
_CONTEXT_SAMPLES = 64


@dataclass(slots=True)
class SpeechSegment:
    """A detected contiguous speech segment at 16 kHz mono."""

    start_s: float
    end_s: float
    audio_16k: np.ndarray

    @property
    def duration_s(self) -> float:
        return max(0.0, self.end_s - self.start_s)


@dataclass(slots=True)
class SpeakerReference:
    """Clean speech sample extracted automatically for NeuTTS voice cloning."""

    audio_16k: np.ndarray
    start_s: float
    end_s: float
    segment_count: int

    @property
    def duration_s(self) -> float:
        return float(self.audio_16k.shape[0]) / float(STT_SAMPLE_RATE)


def _default_silero_onnx_path() -> Path:
    import faster_whisper

    candidate = Path(faster_whisper.__file__).parent / "assets" / "silero_vad_v6.onnx"
    if not candidate.exists():
        raise FileNotFoundError(
            f"Bundled Silero VAD ONNX model not found at '{candidate}'."
        )
    return candidate


def _split_long_range(
    probs: np.ndarray,
    start_frame: int,
    end_frame: int,
    max_frames: int,
    min_frames: int,
) -> list[tuple[int, int]]:
    """Split a long speech span near local probability minima."""
    ranges: list[tuple[int, int]] = []
    cur = start_frame
    while end_frame - cur > max_frames:
        search_start = cur + max(min_frames, int(max_frames * 0.55))
        search_end = min(end_frame - min_frames, cur + max_frames)
        if search_end <= search_start:
            split_at = cur + max_frames
        else:
            window = probs[search_start:search_end]
            split_at = search_start + int(np.argmin(window))
        ranges.append((cur, split_at))
        cur = split_at
    if end_frame - cur >= min_frames:
        ranges.append((cur, end_frame))
    elif ranges:
        prev_start, _ = ranges[-1]
        ranges[-1] = (prev_start, end_frame)
    elif end_frame > cur:
        ranges.append((cur, end_frame))
    return ranges


class VoiceActivityDetector:
    """CPU-only Silero VAD wrapper running directly on ONNX Runtime."""

    def __init__(
        self,
        *,
        threshold: float = 0.5,
        min_speech_ms: int = 250,
        min_silence_ms: int = 350,
        max_segment_s: float = 10.0,
        speech_pad_ms: int = 120,
        model_path: str | Path | None = None,
        cpu_threads: int = 1,
    ) -> None:
        self.threshold = threshold
        self.min_speech_ms = min_speech_ms
        self.min_silence_ms = min_silence_ms
        self.max_segment_s = max_segment_s
        self.speech_pad_ms = speech_pad_ms
        self._model_path = Path(model_path) if model_path is not None else None
        self._cpu_threads = max(1, cpu_threads)
        self._session = None

    def _ensure_session(self):
        if self._session is None:
            import onnxruntime as ort

            path = self._model_path or _default_silero_onnx_path()
            opts = ort.SessionOptions()
            opts.inter_op_num_threads = 1
            opts.intra_op_num_threads = self._cpu_threads
            opts.enable_cpu_mem_arena = False
            opts.log_severity_level = 4
            self._session = ort.InferenceSession(
                str(path),
                providers=["CPUExecutionProvider"],
                sess_options=opts,
            )
        return self._session

    def speech_probabilities(self, audio_16k: np.ndarray) -> np.ndarray:
        """Compute per-frame (512 samples = 32 ms) speech probabilities."""
        audio = np.asarray(audio_16k, dtype=np.float32).reshape(-1)
        if audio.size == 0:
            return np.zeros(0, dtype=np.float32)

        rem = audio.size % _FRAME_SAMPLES
        if rem != 0:
            audio = np.pad(audio, (0, _FRAME_SAMPLES - rem), mode="constant")

        batched = audio.reshape(-1, _FRAME_SAMPLES)
        context = batched[:, -_CONTEXT_SAMPLES:].copy()
        context[-1] = 0.0
        context = np.roll(context, 1, axis=0)
        inputs = np.concatenate([context, batched], axis=1)

        session = self._ensure_session()
        h = np.zeros((1, 1, 128), dtype=np.float32)
        c = np.zeros((1, 1, 128), dtype=np.float32)

        outputs: list[np.ndarray] = []
        batch_size = 10_000
        for i in range(0, inputs.shape[0], batch_size):
            out, h, c = session.run(
                None,
                {"input": inputs[i : i + batch_size], "h": h, "c": c},
            )
            outputs.append(out.reshape(-1))

        return np.concatenate(outputs, axis=0).astype(np.float32, copy=False)

    def segment_from_probabilities(
        self,
        audio_16k: np.ndarray,
        probs: np.ndarray,
        sample_rate: int = STT_SAMPLE_RATE,
    ) -> list[SpeechSegment]:
        """Convert frame probabilities into padded, bounded SpeechSegment objects."""
        audio = np.asarray(audio_16k, dtype=np.float32).reshape(-1)
        if audio.size == 0 or probs.size == 0:
            return []

        frame_s = float(_FRAME_SAMPLES) / float(sample_rate)
        min_speech_frames = max(1, int(round((self.min_speech_ms / 1000.0) / frame_s)))
        min_silence_frames = max(1, int(round((self.min_silence_ms / 1000.0) / frame_s)))
        max_frames = max(min_speech_frames, int(round(self.max_segment_s / frame_s)))
        pad_samples = int(round((self.speech_pad_ms / 1000.0) * sample_rate))

        active = probs >= self.threshold
        raw_spans: list[tuple[int, int]] = []
        in_speech = False
        start_idx = 0
        silence_run = 0

        for idx, is_voice in enumerate(active):
            if is_voice:
                if not in_speech:
                    in_speech = True
                    start_idx = idx
                silence_run = 0
            elif in_speech:
                silence_run += 1
                if silence_run >= min_silence_frames:
                    end_idx = idx - silence_run + 1
                    if end_idx - start_idx >= min_speech_frames:
                        raw_spans.append((start_idx, end_idx))
                    in_speech = False
                    silence_run = 0

        if in_speech:
            end_idx = len(active)
            if end_idx - start_idx >= min_speech_frames:
                raw_spans.append((start_idx, end_idx))

        bounded_spans: list[tuple[int, int]] = []
        for s_idx, e_idx in raw_spans:
            bounded_spans.extend(
                _split_long_range(probs, s_idx, e_idx, max_frames, min_speech_frames)
            )

        segments: list[SpeechSegment] = []
        total_samples = audio.size
        for s_idx, e_idx in bounded_spans:
            start_sample = max(0, s_idx * _FRAME_SAMPLES - pad_samples)
            end_sample = min(total_samples, e_idx * _FRAME_SAMPLES + pad_samples)
            if end_sample <= start_sample:
                continue
            seg_audio = np.ascontiguousarray(audio[start_sample:end_sample], dtype=np.float32)
            segments.append(
                SpeechSegment(
                    start_s=float(start_sample) / float(sample_rate),
                    end_s=float(end_sample) / float(sample_rate),
                    audio_16k=seg_audio,
                )
            )
        return segments

    def detect(self, audio_16k: np.ndarray, sample_rate: int = STT_SAMPLE_RATE) -> list[SpeechSegment]:
        """Run Silero VAD ONNX on a 16 kHz mono float32 signal."""
        if sample_rate != STT_SAMPLE_RATE:
            raise ValueError(f"Silero VAD expects {STT_SAMPLE_RATE} Hz audio, got {sample_rate} Hz.")
        probs = self.speech_probabilities(audio_16k)
        return self.segment_from_probabilities(audio_16k, probs, sample_rate=sample_rate)


def _segment_quality_score(segment: SpeechSegment) -> float:
    """Heuristic score preferring clean, energetic, non-clipped speech of good length."""
    audio = segment.audio_16k
    if audio.size == 0:
        return -1.0
    rms = float(np.sqrt(np.mean(np.square(audio))))
    peak = float(np.max(np.abs(audio)))
    clip_penalty = 0.25 if peak >= 0.99 else 1.0
    duration_bonus = min(segment.duration_s, 8.0) / 8.0
    return rms * clip_penalty * (0.5 + 0.5 * duration_bonus)


def extract_speaker_reference(
    segments: Sequence[SpeechSegment],
    *,
    sample_rate: int = STT_SAMPLE_RATE,
    min_duration_s: float = 5.0,
    max_duration_s: float = 10.0,
    gap_ms: int = 120,
) -> SpeakerReference:
    """Select 5–10 s of clean speech from VAD segments for voice cloning."""
    if not segments:
        raise ValueError("Cannot extract speaker reference from empty VAD segments.")

    max_samples = int(round(max_duration_s * sample_rate))
    min_samples = int(round(min_duration_s * sample_rate))
    gap = np.zeros(max(0, int(round((gap_ms / 1000.0) * sample_rate))), dtype=np.float32)

    # First prefer a single contiguous clean segment already inside [min, max]
    ideal = [
        seg for seg in segments if min_duration_s <= seg.duration_s <= max_duration_s
    ]
    if ideal:
        best = max(ideal, key=_segment_quality_score)
        audio = np.ascontiguousarray(best.audio_16k[:max_samples], dtype=np.float32)
        return SpeakerReference(
            audio_16k=audio,
            start_s=best.start_s,
            end_s=best.start_s + float(audio.size) / float(sample_rate),
            segment_count=1,
        )

    # Otherwise accumulate highest-quality segments in chronological order up to max_duration_s
    ranked = sorted(segments, key=_segment_quality_score, reverse=True)
    chosen: list[SpeechSegment] = []
    accum_samples = 0
    for seg in ranked:
        if seg.audio_16k.size == 0:
            continue
        extra = seg.audio_16k.size + (gap.size if chosen else 0)
        if chosen and accum_samples >= min_samples:
            break
        chosen.append(seg)
        accum_samples += extra
        if accum_samples >= max_samples:
            break

    chosen.sort(key=lambda s: s.start_s)
    parts: list[np.ndarray] = []
    for idx, seg in enumerate(chosen):
        if idx > 0 and gap.size > 0:
            parts.append(gap)
        parts.append(seg.audio_16k)

    combined = np.concatenate(parts, axis=0)
    if combined.size > max_samples:
        combined = combined[:max_samples]
    combined = np.ascontiguousarray(combined, dtype=np.float32)

    return SpeakerReference(
        audio_16k=combined,
        start_s=chosen[0].start_s,
        end_s=chosen[-1].end_s,
        segment_count=len(chosen),
    )
