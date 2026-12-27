"""Typed backend protocols decoupling SharedDubbingEngine from concrete AI engines."""

from __future__ import annotations

from pathlib import Path
from typing import Protocol, Sequence, runtime_checkable

import numpy as np

from stood_dub.stt import TranscriptionResult
from stood_dub.tts import SynthesisResult


@runtime_checkable
class STTBackend(Protocol):
    """Speech-to-text backend contract."""

    @property
    def device(self) -> str: ...

    @property
    def is_loaded(self) -> bool: ...

    def transcribe(
        self,
        audio_16k: np.ndarray,
        *,
        language: str | None = None,
        beam_size: int = 1,
    ) -> TranscriptionResult: ...

    def transcribe_reference(
        self,
        ref_audio_16k: np.ndarray,
        *,
        language: str | None = None,
    ) -> TranscriptionResult: ...

    def unload(self) -> bool: ...


@runtime_checkable
class TranslatorBackend(Protocol):
    """Translation backend contract (supports optional context for future LLM backends)."""

    @property
    def device(self) -> str: ...

    @property
    def is_loaded(self) -> bool: ...

    def translate(
        self,
        text: str,
        source_lang: str,
        target_lang: str,
        *,
        context: Sequence[str] | None = None,
    ) -> str: ...

    def unload(self) -> bool: ...


@runtime_checkable
class TTSBackend(Protocol):
    """Zero-shot voice cloning / TTS backend contract."""

    @property
    def device(self) -> str: ...

    @property
    def sample_rate(self) -> int: ...

    @property
    def is_loaded(self) -> bool: ...

    def clone_speaker(self, ref_audio_path: str | Path, ref_text: str) -> str: ...

    def synthesize(
        self,
        text: str,
        *,
        target_lang: str | None = None,
        speaker: str | None = None,
    ) -> SynthesisResult: ...

    def unload(self) -> bool: ...
