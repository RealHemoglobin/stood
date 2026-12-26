"""Incremental streaming Silero VAD (ONNX CPU) with per-session isolated state."""

from __future__ import annotations

from collections import deque
from typing import Callable

import numpy as np

from stood_dub.audio import STT_SAMPLE_RATE
from stood_dub.vad import (
    _CONTEXT_SAMPLES,
    _FRAME_SAMPLES,
    SpeechSegment,
    VoiceActivityDetector,
)

# Signature: (frame_with_context_576, h, c) -> (prob, new_h, new_c)
FrameScorer = Callable[[np.ndarray, np.ndarray, np.ndarray], tuple[float, np.ndarray, np.ndarray]]


def pcm16_bytes_to_float32(chunk_bytes: bytes) -> np.ndarray:
    """Convert little-endian int16 PCM bytes into contiguous float32 audio in [-1, 1]."""
    if not chunk_bytes:
        return np.zeros(0, dtype=np.float32)
    usable_len = len(chunk_bytes) - (len(chunk_bytes) % 2)
    if usable_len == 0:
        return np.zeros(0, dtype=np.float32)
    pcm = np.frombuffer(chunk_bytes[:usable_len], dtype="<i2")
    return np.ascontiguousarray(pcm.astype(np.float32) / 32768.0, dtype=np.float32)


def float32_to_pcm16_bytes(samples: np.ndarray, *, peak_limit: float = 0.98) -> bytes:
    """Convert float32 waveform in [-1, 1] into little-endian int16 PCM bytes safely."""
    arr = np.asarray(samples, dtype=np.float32).reshape(-1)
    if arr.size == 0:
        return b""
    peak = float(np.max(np.abs(arr)))
    if peak > peak_limit and peak > 0.0:
        arr = arr * (peak_limit / peak)
    clipped = np.clip(arr, -peak_limit, peak_limit)
    pcm = np.round(clipped * 32767.0).astype("<i2")
    return pcm.tobytes()


class StreamingVoiceActivityDetector:
    """Per-session streaming VAD over Silero VAD ONNX.

    The underlying ONNX session can be safely shared across sessions while every
    instance keeps its own recurrent LSTM state (h, c), 64-sample context tail,
    pre-roll padding buffer, and pending audio frame accumulator.
    """

    def __init__(
        self,
        *,
        vad: VoiceActivityDetector | None = None,
        session: object | None = None,
        scorer: FrameScorer | None = None,
        sample_rate: int = STT_SAMPLE_RATE,
        threshold: float = 0.5,
        min_speech_ms: int = 250,
        min_silence_ms: int = 350,
        speech_pad_ms: int = 120,
        max_segment_s: float = 10.0,
    ) -> None:
        if sample_rate != STT_SAMPLE_RATE:
            raise ValueError(
                f"StreamingVoiceActivityDetector expects {STT_SAMPLE_RATE} Hz audio, got {sample_rate} Hz."
            )
        self.sample_rate = sample_rate
        self.threshold = float(threshold)
        self.min_speech_ms = int(min_speech_ms)
        self.min_silence_ms = int(min_silence_ms)
        self.speech_pad_ms = int(speech_pad_ms)
        self.max_segment_s = float(max_segment_s)

        self._vad = vad
        self._session = session
        self._scorer = scorer

        frame_s = float(_FRAME_SAMPLES) / float(self.sample_rate)
        self._min_speech_frames = max(1, int(round((self.min_speech_ms / 1000.0) / frame_s)))
        self._min_silence_frames = max(1, int(round((self.min_silence_ms / 1000.0) / frame_s)))
        self._max_frames = max(self._min_speech_frames, int(round(self.max_segment_s / frame_s)))
        self._pad_frames = max(0, int(round((self.speech_pad_ms / 1000.0) / frame_s)))

        self._h = np.zeros((1, 1, 128), dtype=np.float32)
        self._c = np.zeros((1, 1, 128), dtype=np.float32)
        self._context = np.zeros(_CONTEXT_SAMPLES, dtype=np.float32)
        self._pending = np.zeros(0, dtype=np.float32)

        self._pre_roll: deque[np.ndarray] = deque(maxlen=max(1, self._pad_frames))
        self._in_speech = False
        self._speech_frames: list[np.ndarray] = []
        self._active_voice_frames = 0
        self._silence_run_frames = 0
        self._segment_start_frame = 0
        self._total_frames = 0

    def _get_session(self):
        if self._session is None:
            if self._vad is None:
                self._vad = VoiceActivityDetector(
                    threshold=self.threshold,
                    min_speech_ms=self.min_speech_ms,
                    min_silence_ms=self.min_silence_ms,
                    speech_pad_ms=self.speech_pad_ms,
                    max_segment_s=self.max_segment_s,
                )
            self._session = self._vad._ensure_session()
        return self._session

    def _score_frame(self, frame_512: np.ndarray) -> float:
        model_input = np.concatenate([self._context, frame_512], axis=0).reshape(1, -1)
        if self._scorer is not None:
            prob, self._h, self._c = self._scorer(model_input, self._h, self._c)
        else:
            session = self._get_session()
            out, self._h, self._c = session.run(
                None,
                {"input": model_input, "h": self._h, "c": self._c},
            )
            prob = float(np.asarray(out).reshape(-1)[0])
        self._context = frame_512[-_CONTEXT_SAMPLES:].copy()
        return float(prob)

    def _emit_current_segment(self, *, trim_trailing_silence: bool) -> SpeechSegment | None:
        if not self._speech_frames:
            self._reset_segment_state()
            return None

        frames = self._speech_frames
        if trim_trailing_silence and self._silence_run_frames > self._pad_frames:
            cut = self._silence_run_frames - self._pad_frames
            if cut < len(frames):
                frames = frames[:-cut]

        has_enough_speech = self._active_voice_frames >= self._min_speech_frames
        if not has_enough_speech or not frames:
            self._reset_segment_state()
            return None

        audio = np.ascontiguousarray(np.concatenate(frames, axis=0), dtype=np.float32)
        start_s = float(self._segment_start_frame * _FRAME_SAMPLES) / float(self.sample_rate)
        end_s = start_s + float(audio.size) / float(self.sample_rate)
        self._reset_segment_state()
        return SpeechSegment(start_s=start_s, end_s=end_s, audio_16k=audio)

    def _reset_segment_state(self) -> None:
        self._in_speech = False
        self._speech_frames = []
        self._active_voice_frames = 0
        self._silence_run_frames = 0
        self._segment_start_frame = 0

    def _process_frame(self, frame_512: np.ndarray) -> SpeechSegment | None:
        frame_idx = self._total_frames
        self._total_frames += 1

        prob = self._score_frame(frame_512)
        is_voice = prob >= self.threshold

        if not self._in_speech:
            if is_voice:
                self._in_speech = True
                self._active_voice_frames = 1
                self._silence_run_frames = 0
                if self._pad_frames > 0 and self._pre_roll:
                    pre = list(self._pre_roll)
                    self._speech_frames = [*pre, frame_512.copy()]
                    self._segment_start_frame = max(0, frame_idx - len(pre))
                else:
                    self._speech_frames = [frame_512.copy()]
                    self._segment_start_frame = frame_idx
                self._pre_roll.clear()
            else:
                if self._pad_frames > 0:
                    self._pre_roll.append(frame_512.copy())
            return None

        # Currently inside a speech segment
        self._speech_frames.append(frame_512.copy())
        if is_voice:
            self._active_voice_frames += 1
            self._silence_run_frames = 0
        else:
            self._silence_run_frames += 1

        if self._silence_run_frames >= self._min_silence_frames:
            return self._emit_current_segment(trim_trailing_silence=True)

        if len(self._speech_frames) >= self._max_frames:
            return self._emit_current_segment(trim_trailing_silence=False)

        return None

    def push_audio(self, samples_16k: np.ndarray) -> list[SpeechSegment]:
        """Push mono float32 audio at 16 kHz and return any completed SpeechSegments."""
        arr = np.asarray(samples_16k, dtype=np.float32).reshape(-1)
        if arr.size == 0:
            return []

        if self._pending.size > 0:
            buffer = np.concatenate([self._pending, arr], axis=0)
        else:
            buffer = arr

        emitted: list[SpeechSegment] = []
        offset = 0
        total = buffer.size
        while total - offset >= _FRAME_SAMPLES:
            frame = buffer[offset : offset + _FRAME_SAMPLES]
            offset += _FRAME_SAMPLES
            seg = self._process_frame(frame)
            if seg is not None:
                emitted.append(seg)

        self._pending = np.ascontiguousarray(buffer[offset:], dtype=np.float32)
        return emitted

    def push_pcm16(self, chunk_bytes: bytes) -> list[SpeechSegment]:
        """Push little-endian int16 PCM mono bytes at 16 kHz."""
        return self.push_audio(pcm16_bytes_to_float32(chunk_bytes))

    def flush(self) -> list[SpeechSegment]:
        """Flush any buffered trailing audio and emit pending speech segment if valid."""
        emitted: list[SpeechSegment] = []
        if self._pending.size > 0:
            pad_len = _FRAME_SAMPLES - self._pending.size
            padded = np.pad(self._pending, (0, pad_len), mode="constant")
            self._pending = np.zeros(0, dtype=np.float32)
            seg = self._process_frame(padded)
            if seg is not None:
                emitted.append(seg)

        if self._in_speech:
            seg = self._emit_current_segment(trim_trailing_silence=True)
            if seg is not None:
                emitted.append(seg)

        self._pre_roll.clear()
        return emitted

    def reset(self) -> None:
        """Reset all per-session recurrent state and buffers cleanly."""
        self._h.fill(0.0)
        self._c.fill(0.0)
        self._context.fill(0.0)
        self._pending = np.zeros(0, dtype=np.float32)
        self._pre_roll.clear()
        self._reset_segment_state()
        self._total_frames = 0
