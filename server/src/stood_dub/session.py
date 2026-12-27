"""Per-session streaming dubbing lifecycle, cold-start reference capture, and cleanup."""

from __future__ import annotations

import asyncio
import base64
import io
import logging
import time
import uuid
from collections import deque
from dataclasses import dataclass, field
from typing import Any, Awaitable, Callable

import numpy as np
import soundfile as sf

from stood_dub.audio import STT_SAMPLE_RATE, apply_fade, normalize_peak
from stood_dub.engine import SharedDubbingEngine
from stood_dub.streaming_vad import (
    StreamingVoiceActivityDetector,
    float32_to_pcm16_bytes,
    pcm16_bytes_to_float32,
)
from stood_dub.translator import SUPPORTED_LANGUAGES, normalize_lang
from stood_dub.vad import SpeechSegment

EventCallback = Callable[[dict[str, Any], bytes | None], Awaitable[None]]
logger = logging.getLogger("stood_dub.session")


def _decode_b64_reference_audio(audio_b64: str, sample_rate_hint: int = STT_SAMPLE_RATE) -> tuple[np.ndarray, int]:
    """Decode base64-encoded WAV/FLAC/OGG or raw int16 PCM reference audio."""
    raw = base64.b64decode(audio_b64)
    try:
        data, sr = sf.read(io.BytesIO(raw), dtype="float32")
        if data.ndim == 2:
            data = data.mean(axis=1)
        return np.ascontiguousarray(data, dtype=np.float32), int(sr)
    except Exception:
        return pcm16_bytes_to_float32(raw), int(sample_rate_hint)


@dataclass(slots=True)
class SessionConfig:
    """Mutable configuration isolated to a single WebSocket dubbing session."""

    source_lang: str = "auto"
    target_lang: str = "es"
    ref_min_seconds: float = 5.0
    ref_max_seconds: float = 10.0
    max_queue_segments: int = 8


@dataclass(slots=True)
class SessionStats:
    """Runtime metrics exposed via /sessions and status messages."""

    created_at: float = field(default_factory=time.time)
    input_bytes: int = 0
    output_bytes: int = 0
    segments_emitted: int = 0
    dropped_segments: int = 0
    errors: int = 0
    reference_ready: bool = False
    reference_duration_s: float = 0.0
    reference_lang: str = ""
    segment_latencies_s: list[float] = field(default_factory=list)


class DubbingSession:
    """Isolated streaming dubbing session sharing the engine's CPU models."""

    def __init__(
        self,
        engine: SharedDubbingEngine,
        *,
        on_output: EventCallback,
        session_id: str | None = None,
        config: SessionConfig | None = None,
        streaming_vad: StreamingVoiceActivityDetector | None = None,
    ) -> None:
        self.engine = engine
        self.session_id = session_id or uuid.uuid4().hex[:12]
        self.voice_name = f"sess_{self.session_id}"
        self._on_output = on_output

        base_cfg = engine.config
        self.config = config or SessionConfig(
            source_lang=base_cfg.source_lang,
            target_lang=base_cfg.target_lang,
            ref_min_seconds=base_cfg.ref_min_seconds,
            ref_max_seconds=base_cfg.ref_max_seconds,
            max_queue_segments=base_cfg.max_queue_segments,
        )

        self.vad = streaming_vad or engine.create_streaming_vad()
        self.stats = SessionStats()
        self.cancel_event = asyncio.Event()
        self._closed = False

        self._queue: asyncio.Queue[SpeechSegment] = asyncio.Queue(
            maxsize=max(1, self.config.max_queue_segments)
        )
        self._ref_segments: list[SpeechSegment] = []
        self._ref_accum_s: float = 0.0
        self._ref_ready = False
        self._ref_lang = "en"
        self._ref_text = ""

        ctx_len = max(0, int(getattr(base_cfg, "translation_context_size", 4)))
        self._context_maxlen = ctx_len
        self._context_history: deque[str] = deque(maxlen=ctx_len if ctx_len > 0 else 0)

        self._worker_task: asyncio.Task[None] | None = None
        self._next_segment_index = 0

    @property
    def is_closed(self) -> bool:
        return self._closed

    @property
    def reference_ready(self) -> bool:
        return self._ref_ready

    def start(self) -> None:
        """Start the background consumer task for this session."""
        if self._worker_task is None and not self._closed:
            self._worker_task = asyncio.create_task(
                self._worker_loop(),
                name=f"stood-session-{self.session_id}",
            )

    def info_dict(self) -> dict[str, Any]:
        return {
            "session_id": self.session_id,
            "source_lang": self.config.source_lang,
            "target_lang": self.config.target_lang,
            "queue_size": self._queue.qsize(),
            "queue_capacity": self._queue.maxsize,
            "reference_ready": self._ref_ready,
            "reference_duration_s": round(self.stats.reference_duration_s, 3),
            "segments_emitted": self.stats.segments_emitted,
            "dropped_segments": self.stats.dropped_segments,
            "input_bytes": self.stats.input_bytes,
            "output_bytes": self.stats.output_bytes,
            "errors": self.stats.errors,
            "uptime_s": round(max(0.0, time.time() - self.stats.created_at), 2),
        }

    async def _emit(self, payload: dict[str, Any], audio_bytes: bytes | None = None) -> None:
        if self._closed:
            return
        await self._on_output(payload, audio_bytes)

    def update_config(
        self,
        *,
        source_lang: str | None = None,
        target_lang: str | None = None,
        ref_min_seconds: float | None = None,
        ref_max_seconds: float | None = None,
    ) -> dict[str, Any]:
        if source_lang is not None:
            norm = "auto" if source_lang.strip().lower() == "auto" else normalize_lang(source_lang)
            if norm != "auto" and norm not in SUPPORTED_LANGUAGES:
                raise ValueError(f"Unsupported source_lang '{source_lang}'.")
            self.config.source_lang = norm
        if target_lang is not None:
            norm = normalize_lang(target_lang)
            if norm not in SUPPORTED_LANGUAGES:
                raise ValueError(f"Unsupported target_lang '{target_lang}'.")
            self.config.target_lang = norm
        if ref_min_seconds is not None:
            if ref_min_seconds <= 0:
                raise ValueError("ref_min_seconds must be > 0.")
            self.config.ref_min_seconds = float(ref_min_seconds)
        if ref_max_seconds is not None:
            if ref_max_seconds < self.config.ref_min_seconds:
                raise ValueError("ref_max_seconds must be >= ref_min_seconds.")
            self.config.ref_max_seconds = float(ref_max_seconds)

        return {
            "source_lang": self.config.source_lang,
            "target_lang": self.config.target_lang,
            "ref_min_seconds": self.config.ref_min_seconds,
            "ref_max_seconds": self.config.ref_max_seconds,
        }

    async def set_manual_reference(
        self,
        audio_b64: str,
        *,
        ref_text: str | None = None,
        sample_rate: int = STT_SAMPLE_RATE,
    ) -> bool:
        """Encode an explicit speaker reference sent in the WebSocket start message."""
        samples, sr = _decode_b64_reference_audio(audio_b64, sample_rate_hint=sample_rate)
        if samples.size == 0:
            return False

        encoded = await self.engine.encode_speaker_reference(
            self.voice_name,
            samples,
            sample_rate=sr,
            source_lang=self.config.source_lang,
            ref_text=ref_text,
            cancel_event=self.cancel_event,
        )
        if encoded is None:
            return False

        _, transcript, detected_lang, elapsed_s = encoded
        duration_s = float(samples.size) / float(sr)
        self._ref_ready = True
        self._ref_lang = detected_lang
        self._ref_text = transcript
        self._ref_segments.clear()
        self._ref_accum_s = 0.0
        self.stats.reference_ready = True
        self.stats.reference_duration_s = duration_s
        self.stats.reference_lang = detected_lang

        await self._emit({
            "type": "reference_ready",
            "session_id": self.session_id,
            "source": "manual",
            "duration_s": round(duration_s, 3),
            "language": detected_lang,
            "ref_text": transcript,
            "encode_s": round(elapsed_s, 4),
        })
        return True

    async def recapture_reference(self) -> None:
        """Discard the cached voice reference and accumulate ~5 s of clean speech again."""
        self._ref_ready = False
        self._ref_segments.clear()
        self._ref_accum_s = 0.0
        self._ref_text = ""
        self.stats.reference_ready = False
        self.stats.reference_duration_s = 0.0
        await self.engine.remove_speaker_voice(self.voice_name)
        await self._emit({
            "type": "status",
            "session_id": self.session_id,
            "state": "capturing_reference",
            "target_seconds": self.config.ref_min_seconds,
        })

    async def _enqueue_segment(self, seg: SpeechSegment) -> None:
        if self._closed or self.cancel_event.is_set():
            return
        if self._queue.full():
            try:
                self._queue.get_nowait()
                self._queue.task_done()
            except asyncio.QueueEmpty:
                pass
            self.stats.dropped_segments += 1
            await self._emit({
                "type": "status",
                "session_id": self.session_id,
                "state": "queue_drop",
                "dropped_segments": self.stats.dropped_segments,
                "queue_size": self._queue.qsize(),
            })
        await self._queue.put(seg)

    async def push_pcm16(self, chunk_bytes: bytes) -> None:
        """Feed incoming PCM16 mono 16 kHz bytes into VAD and queue completed segments."""
        if self._closed or not chunk_bytes:
            return
        self.stats.input_bytes += len(chunk_bytes)
        segments = self.vad.push_pcm16(chunk_bytes)
        for seg in segments:
            await self._enqueue_segment(seg)

    async def flush(self, *, wait: bool = False) -> None:
        """Flush trailing VAD buffers and optionally wait until queued segments finish."""
        if self._closed:
            return
        segments = self.vad.flush()
        for seg in segments:
            await self._enqueue_segment(seg)
        if not self._ref_ready and self._ref_segments:
            await self._finalize_reference_if_ready(force=True)
        if wait and not self._closed:
            await self._queue.join()

    async def _finalize_reference_if_ready(self, *, force: bool = False) -> bool:
        if self._ref_ready or not self._ref_segments:
            return self._ref_ready

        if not force and self._ref_accum_s < self.config.ref_min_seconds:
            return False

        gap = np.zeros(int(round(0.12 * STT_SAMPLE_RATE)), dtype=np.float32)
        parts: list[np.ndarray] = []
        for idx, seg in enumerate(self._ref_segments):
            if idx > 0 and gap.size > 0:
                parts.append(gap)
            parts.append(seg.audio_16k)
        combined = np.concatenate(parts, axis=0)
        max_samples = int(round(self.config.ref_max_seconds * STT_SAMPLE_RATE))
        if combined.size > max_samples:
            combined = combined[:max_samples]
        combined = np.ascontiguousarray(combined, dtype=np.float32)

        encoded = await self.engine.encode_speaker_reference(
            self.voice_name,
            combined,
            sample_rate=STT_SAMPLE_RATE,
            source_lang=self.config.source_lang,
            cancel_event=self.cancel_event,
        )
        if encoded is None:
            # Keep waiting for clearer speech unless forced on flush.
            if force:
                self._ref_segments.clear()
                self._ref_accum_s = 0.0
            return False

        _, transcript, detected_lang, elapsed_s = encoded
        duration_s = float(combined.size) / float(STT_SAMPLE_RATE)
        self._ref_ready = True
        self._ref_lang = detected_lang
        self._ref_text = transcript
        self.stats.reference_ready = True
        self.stats.reference_duration_s = duration_s
        self.stats.reference_lang = detected_lang

        await self._emit({
            "type": "reference_ready",
            "session_id": self.session_id,
            "source": "auto",
            "duration_s": round(duration_s, 3),
            "language": detected_lang,
            "ref_text": transcript,
            "encode_s": round(elapsed_s, 4),
        })

        pending_segments = list(self._ref_segments)
        self._ref_segments.clear()
        self._ref_accum_s = 0.0
        for pending in pending_segments:
            if self.cancel_event.is_set() or self._closed:
                break
            await self._process_and_emit(pending)
        return True

    async def _process_and_emit(self, seg: SpeechSegment) -> None:
        if self._closed or self.cancel_event.is_set():
            return
        ctx_snapshot = list(self._context_history) if self._context_history else None
        res = await self.engine.process_segment(
            seg.audio_16k,
            source_lang=self.config.source_lang,
            target_lang=self.config.target_lang,
            voice_name=self.voice_name,
            fallback_lang=self._ref_lang,
            context=ctx_snapshot,
            cancel_event=self.cancel_event,
        )
        if res is None or self._closed or self.cancel_event.is_set():
            return

        if self._context_maxlen > 0 and res.source_text.strip():
            self._context_history.append(res.source_text.strip())

        cleaned = normalize_peak(apply_fade(res.audio_24k, res.sample_rate, fade_ms=10.0))
        pcm_bytes = float32_to_pcm16_bytes(cleaned)
        out_duration_s = float(cleaned.size) / float(res.sample_rate) if res.sample_rate else 0.0

        seg_index = self._next_segment_index
        self._next_segment_index += 1
        self.stats.segments_emitted += 1
        self.stats.output_bytes += len(pcm_bytes)
        self.stats.segment_latencies_s.append(res.total_s)

        await self._emit(
            {
                "type": "segment",
                "session_id": self.session_id,
                "segment_index": seg_index,
                "start_s": round(seg.start_s, 3),
                "end_s": round(seg.end_s, 3),
                "source_text": res.source_text,
                "translated_text": res.translated_text,
                "detected_lang": res.detected_lang,
                "stt_s": round(res.stt_s, 4),
                "translate_s": round(res.translate_s, 4),
                "tts_s": round(res.tts_s, 4),
                "total_s": round(res.total_s, 4),
                "sample_rate": res.sample_rate,
                "audio_bytes": len(pcm_bytes),
                "duration_s": round(out_duration_s, 3),
                "queue_size": self._queue.qsize(),
            },
            pcm_bytes,
        )

    async def _worker_loop(self) -> None:
        try:
            while not self.cancel_event.is_set():
                seg = await self._queue.get()
                try:
                    if not self._ref_ready:
                        self._ref_segments.append(seg)
                        self._ref_accum_s += seg.duration_s
                        await self._finalize_reference_if_ready(force=False)
                    else:
                        await self._process_and_emit(seg)
                except asyncio.CancelledError:
                    raise
                except Exception as exc:
                    self.stats.errors += 1
                    logger.exception("Session %s processing error: %s", self.session_id, exc)
                    await self._emit({
                        "type": "error",
                        "session_id": self.session_id,
                        "code": "processing_error",
                        "message": str(exc),
                        "recoverable": True,
                    })
                finally:
                    self._queue.task_done()
        except asyncio.CancelledError:
            return

    async def close(self) -> None:
        """Cooperatively cancel work, clear all buffers, and free session voice codes."""
        if self._closed:
            return
        self._closed = True
        self.cancel_event.set()

        if self._worker_task is not None:
            self._worker_task.cancel()
            try:
                await self._worker_task
            except (asyncio.CancelledError, Exception):
                pass
            self._worker_task = None

        while not self._queue.empty():
            try:
                self._queue.get_nowait()
                self._queue.task_done()
            except asyncio.QueueEmpty:
                break

        self._ref_segments.clear()
        self._ref_accum_s = 0.0
        self._context_history.clear()
        self.vad.reset()
        await self.engine.remove_speaker_voice(self.voice_name)


class SessionManager:
    """Tracks active WebSocket sessions and guarantees deterministic cleanup."""

    def __init__(self, engine: SharedDubbingEngine) -> None:
        self.engine = engine
        self._sessions: dict[str, DubbingSession] = {}

    @property
    def active_count(self) -> int:
        return len(self._sessions)

    def create(
        self,
        *,
        on_output: EventCallback,
        session_id: str | None = None,
    ) -> DubbingSession:
        session = DubbingSession(self.engine, on_output=on_output, session_id=session_id)
        self._sessions[session.session_id] = session
        session.start()
        return session

    def get(self, session_id: str) -> DubbingSession | None:
        return self._sessions.get(session_id)

    def list_info(self) -> list[dict[str, Any]]:
        return [s.info_dict() for s in list(self._sessions.values())]

    async def close_session(self, session_id: str) -> bool:
        session = self._sessions.pop(session_id, None)
        if session is None:
            return False
        await session.close()
        return True

    async def close_all(self) -> None:
        sessions = list(self._sessions.values())
        self._sessions.clear()
        for session in sessions:
            await session.close()
