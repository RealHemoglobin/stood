"""Local CPU speech-to-text using faster-whisper (CTranslate2 int8)."""

from __future__ import annotations

import time
from dataclasses import dataclass
from pathlib import Path

import numpy as np


@dataclass(slots=True)
class TranscriptionResult:
    """Result of transcribing a single audio segment."""

    text: str
    language: str
    language_probability: float
    duration_s: float


class LocalTranscriber:
    """Lazy-loaded faster-whisper wrapper configured strictly for CPU int8."""

    def __init__(
        self,
        *,
        model_size: str = "small",
        cpu_threads: int = 0,
        models_dir: str | Path | None = None,
        compute_type: str = "int8",
    ) -> None:
        self.model_size = model_size
        self.cpu_threads = cpu_threads
        self.models_dir = Path(models_dir) if models_dir is not None else None
        self.compute_type = compute_type
        self._model = None

    @property
    def device(self) -> str:
        return "cpu"

    @property
    def is_loaded(self) -> bool:
        return self._model is not None

    def unload(self) -> bool:
        """Unload the Whisper model from memory. Returns True if it was loaded."""
        if self._model is None:
            return False
        self._model = None
        return True

    def _ensure_model(self):
        if self._model is None:
            from faster_whisper import WhisperModel

            download_root = None
            if self.models_dir is not None:
                whisper_dir = self.models_dir / "whisper"
                whisper_dir.mkdir(parents=True, exist_ok=True)
                download_root = str(whisper_dir)

            self._model = WhisperModel(
                self.model_size,
                device="cpu",
                compute_type=self.compute_type,
                cpu_threads=self.cpu_threads,
                download_root=download_root,
            )
        return self._model

    def transcribe(
        self,
        audio_16k: np.ndarray,
        *,
        language: str | None = None,
        beam_size: int = 1,
    ) -> TranscriptionResult:
        """Transcribe a 16 kHz mono float32 waveform on CPU."""
        lang = None if language in (None, "", "auto") else language
        model = self._ensure_model()

        t0 = time.perf_counter()
        segments, info = model.transcribe(
            np.asarray(audio_16k, dtype=np.float32),
            language=lang,
            beam_size=beam_size,
            vad_filter=False,
            condition_on_previous_text=False,
        )
        text = " ".join(seg.text.strip() for seg in segments if seg.text.strip()).strip()
        elapsed = time.perf_counter() - t0

        return TranscriptionResult(
            text=text,
            language=str(getattr(info, "language", lang or "")),
            language_probability=float(getattr(info, "language_probability", 0.0)),
            duration_s=elapsed,
        )

    def transcribe_reference(
        self,
        ref_audio_16k: np.ndarray,
        *,
        language: str | None = None,
    ) -> TranscriptionResult:
        """Transcribe the extracted speaker reference audio needed by NeuTTSMini."""
        return self.transcribe(ref_audio_16k, language=language, beam_size=2)
