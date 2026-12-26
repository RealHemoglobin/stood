"""Local CPU voice cloning and TTS using NeuTTS Mini 1 (`neutts`)."""

from __future__ import annotations

import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import numpy as np

from stood_dub.audio import TTS_SAMPLE_RATE


@dataclass(slots=True)
class SynthesisResult:
    """Synthesized speech waveform and timing metadata."""

    audio: np.ndarray
    sample_rate: int
    duration_s: float


class LocalVoiceCloner:
    """Wraps NeuTTSMini on CPU and caches the cloned speaker voice for the session."""

    def __init__(
        self,
        *,
        backbone_repo: str = "neuphonic/neutts-mini-1",
        language: str = "en",
        n_threads: int = 0,
        seed: int | None = None,
        telemetry: bool = False,
        model_factory: Callable[[], object] | None = None,
    ) -> None:
        self.backbone_repo = backbone_repo
        self.language = language
        self.n_threads = n_threads
        self.seed = seed
        self.telemetry = telemetry
        self._model_factory = model_factory
        self._model = None
        self._active_speaker: str | None = None

    @property
    def sample_rate(self) -> int:
        if self._model is not None:
            return int(getattr(self._model, "sample_rate", TTS_SAMPLE_RATE))
        return TTS_SAMPLE_RATE

    def _ensure_model(self):
        if self._model is None:
            if self._model_factory is not None:
                self._model = self._model_factory()
            else:
                from neutts import NeuTTSMini

                self._model = NeuTTSMini(
                    backbone_repo=self.backbone_repo,
                    language=self.language,
                    n_threads=self.n_threads,
                    seed=self.seed,
                    neural_engine="off",
                    watermark=False,
                    telemetry=self.telemetry,
                )
        return self._model

    def prepare_reference(
        self,
        ref_audio: np.ndarray | str | Path,
        ref_text: str,
        *,
        sample_rate: int | None = None,
        language: str | None = None,
        voice_name: str = "speaker_ref",
        save_as: str | Path | None = None,
    ) -> tuple[str, float]:
        """Encode the speaker reference once and keep it cached in memory."""
        model = self._ensure_model()

        if isinstance(ref_audio, np.ndarray):
            if sample_rate is None:
                raise ValueError("sample_rate is required when ref_audio is a numpy array.")
            audio_arg: tuple[np.ndarray, int] | str | Path = (
                np.ascontiguousarray(ref_audio, dtype=np.float32),
                int(sample_rate),
            )
        else:
            audio_arg = str(ref_audio)

        t0 = time.perf_counter()
        if self._active_speaker == voice_name and hasattr(model, "remove_voice"):
            model.remove_voice(voice_name)
        model.add_voice(
            name=voice_name,
            audio=audio_arg,
            transcript=ref_text.strip(),
            language=language or self.language,
            save_as=str(save_as) if save_as is not None else None,
        )
        elapsed = time.perf_counter() - t0
        self._active_speaker = voice_name
        return voice_name, elapsed

    def synthesize(
        self,
        text: str,
        *,
        target_lang: str | None = None,
        speaker: str | None = None,
    ) -> SynthesisResult:
        """Synthesize text using the cached cloned voice."""
        cleaned = text.strip()
        if not cleaned:
            return SynthesisResult(
                audio=np.zeros(0, dtype=np.float32),
                sample_rate=self.sample_rate,
                duration_s=0.0,
            )

        model = self._ensure_model()
        chosen_speaker = speaker or self._active_speaker
        t0 = time.perf_counter()
        wav = model.infer(
            cleaned,
            speaker=chosen_speaker,
            language=target_lang or self.language,
        )
        elapsed = time.perf_counter() - t0
        audio = np.ascontiguousarray(np.asarray(wav, dtype=np.float32).reshape(-1))
        return SynthesisResult(
            audio=audio,
            sample_rate=self.sample_rate,
            duration_s=elapsed,
        )

    def close(self) -> None:
        if self._model is not None and hasattr(self._model, "close"):
            self._model.close()
        self._model = None
        self._active_speaker = None
