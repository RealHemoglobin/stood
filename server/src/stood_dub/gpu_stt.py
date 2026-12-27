"""GPU speech-to-text backend using faster-whisper on NVIDIA CUDA."""

from __future__ import annotations

import time
from pathlib import Path
from typing import Callable

import numpy as np

from stood_dub.stt import TranscriptionResult
from stood_dub.vram import release_cuda_memory

GPU_STT_BALANCED_REPO = "mobiuslabsgmbh/faster-whisper-large-v3-turbo"
GPU_STT_QUALITY_REPO = "Systran/faster-whisper-large-v3"


def resolve_gpu_stt_snapshot(
    model_repo: str,
    models_dir: Path | None = None,
) -> str:
    """Resolve/download a faster-whisper CUDA model snapshot anonymously (token=False)."""
    from stood_dub.hf_utils import safe_snapshot_download

    kwargs: dict[str, object] = {
        "repo_id": model_repo,
        "token": False,
    }
    if models_dir is not None:
        whisper_dir = models_dir / "whisper"
        whisper_dir.mkdir(parents=True, exist_ok=True)
        kwargs["cache_dir"] = str(whisper_dir)
    return safe_snapshot_download(**kwargs)


class GPUTranscriber:
    """Lazy-loaded faster-whisper wrapper targeting CUDA (int8_float16 by default)."""

    def __init__(
        self,
        *,
        model_repo: str = GPU_STT_QUALITY_REPO,
        compute_type: str = "int8_float16",
        models_dir: str | Path | None = None,
        model_factory: Callable[[str], object] | None = None,
        snapshot_resolver: Callable[[str, Path | None], str] | None = None,
    ) -> None:
        self.model_repo = model_repo
        self.compute_type = compute_type
        self.models_dir = Path(models_dir) if models_dir is not None else None
        self._model_factory = model_factory
        self._snapshot_resolver = snapshot_resolver or resolve_gpu_stt_snapshot
        self._model = None

    @property
    def device(self) -> str:
        return "cuda"

    @property
    def is_loaded(self) -> bool:
        return self._model is not None

    def _ensure_model(self):
        if self._model is None:
            model_path = self._snapshot_resolver(self.model_repo, self.models_dir)
            if self._model_factory is not None:
                self._model = self._model_factory(model_path)
            else:
                from faster_whisper import WhisperModel

                self._model = WhisperModel(
                    model_path,
                    device="cuda",
                    compute_type=self.compute_type,
                )
        return self._model

    def transcribe(
        self,
        audio_16k: np.ndarray,
        *,
        language: str | None = None,
        beam_size: int = 5,
    ) -> TranscriptionResult:
        """Transcribe a 16 kHz mono float32 waveform on CUDA."""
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
        """Transcribe speaker reference audio on CUDA."""
        return self.transcribe(ref_audio_16k, language=language, beam_size=5)

    def unload(self) -> bool:
        """Unload the CUDA Whisper model and release GPU memory."""
        if self._model is None:
            return False
        self._model = None
        release_cuda_memory()
        return True
