"""GPU zero-shot voice cloning TTS backend using Qwen3-TTS on PyTorch CUDA."""

from __future__ import annotations

import time
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable

import numpy as np

from stood_dub.audio import TTS_SAMPLE_RATE
from stood_dub.translator import normalize_lang
from stood_dub.tts import SynthesisResult
from stood_dub.vram import release_cuda_memory

GPU_TTS_BALANCED_REPO = "Qwen/Qwen3-TTS-12Hz-0.6B-Base"
GPU_TTS_QUALITY_REPO = "Qwen/Qwen3-TTS-12Hz-1.7B-Base"

QWEN_TTS_LANG_MAP: dict[str, str] = {
    "en": "English",
    "es": "Spanish",
    "fr": "French",
    "de": "German",
    "pt": "Portuguese",
    "it": "Italian",
    "zh": "Chinese",
    "ja": "Japanese",
    "ko": "Korean",
}


def map_lang_to_qwen_tts(lang_code: str | None) -> str:
    """Map a Stood Dub ISO language code to the language name expected by Qwen3-TTS."""
    if not lang_code:
        return "Auto"
    norm = normalize_lang(lang_code)
    return QWEN_TTS_LANG_MAP.get(norm, "Auto")


def _resample_if_needed(audio: np.ndarray, src_sr: int, dst_sr: int) -> np.ndarray:
    if src_sr == dst_sr or audio.size == 0 or src_sr <= 0:
        return np.ascontiguousarray(audio, dtype=np.float32)
    n_out = max(1, int(round(audio.size * float(dst_sr) / float(src_sr))))
    x_old = np.linspace(0.0, 1.0, audio.size, endpoint=False)
    x_new = np.linspace(0.0, 1.0, n_out, endpoint=False)
    return np.ascontiguousarray(np.interp(x_new, x_old, audio), dtype=np.float32)


def resolve_gpu_tts_snapshot(
    model_repo: str,
    models_dir: Path | None = None,
) -> str:
    """Download/resolve a Qwen3-TTS model snapshot anonymously (token=False)."""
    from huggingface_hub import snapshot_download

    kwargs: dict[str, object] = {
        "repo_id": model_repo,
        "token": False,
    }
    if models_dir is not None:
        tts_dir = models_dir / "tts"
        tts_dir.mkdir(parents=True, exist_ok=True)
        kwargs["cache_dir"] = str(tts_dir)
    return snapshot_download(**kwargs)


@dataclass(slots=True)
class _SpeakerReference:
    ref_audio: str | tuple[np.ndarray, int]
    ref_text: str


class GPUQwenVoiceCloner:
    """Lazy-loaded Qwen3-TTS wrapper on CUDA with cached speaker clone prompts."""

    def __init__(
        self,
        *,
        model_repo: str = GPU_TTS_QUALITY_REPO,
        device_map: str = "cuda:0",
        target_sample_rate: int = TTS_SAMPLE_RATE,
        models_dir: str | Path | None = None,
        model_factory: Callable[[str], object] | None = None,
        snapshot_resolver: Callable[[str, Path | None], str] | None = None,
    ) -> None:
        self.model_repo = model_repo
        self.device_map = device_map
        self._target_sample_rate = int(target_sample_rate)
        self.models_dir = Path(models_dir) if models_dir is not None else None
        self._model_factory = model_factory
        self._snapshot_resolver = snapshot_resolver or resolve_gpu_tts_snapshot
        self._model = None
        # Raw CPU references survive unload() so low-VRAM mode preserves voice cloning.
        self._speaker_refs: dict[str, _SpeakerReference] = {}
        # Cached GPU voice_clone_prompt objects (cleared on unload()).
        self._prompt_cache: dict[str, Any] = {}
        self._active_speaker: str | None = None

    @property
    def device(self) -> str:
        return "cuda"

    @property
    def sample_rate(self) -> int:
        return self._target_sample_rate

    @property
    def is_loaded(self) -> bool:
        return self._model is not None

    def _ensure_model(self):
        if self._model is None:
            model_path = self._snapshot_resolver(self.model_repo, self.models_dir)
            if self._model_factory is not None:
                self._model = self._model_factory(model_path)
            else:
                import torch
                from qwen_tts import Qwen3TTSModel

                dtype = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
                self._model = Qwen3TTSModel.from_pretrained(
                    model_path,
                    device_map=self.device_map,
                    dtype=dtype,
                )
        return self._model

    def _get_or_create_prompt(self, model: Any, speaker_id: str) -> Any | None:
        if speaker_id in self._prompt_cache:
            return self._prompt_cache[speaker_id]
        ref = self._speaker_refs.get(speaker_id)
        if ref is None:
            return None
        if hasattr(model, "create_voice_clone_prompt"):
            prompt = model.create_voice_clone_prompt(
                ref_audio=ref.ref_audio,
                ref_text=ref.ref_text,
            )
            self._prompt_cache[speaker_id] = prompt
            return prompt
        return None

    def prepare_reference(
        self,
        ref_audio: np.ndarray | str | Path,
        ref_text: str,
        *,
        sample_rate: int | None = None,
        language: str | None = None,
        voice_name: str | None = None,
        save_as: str | Path | None = None,
    ) -> tuple[str, float]:
        """Store speaker reference and precompute/cache its Qwen3-TTS voice clone prompt."""
        speaker_id = voice_name or f"qwen_spk_{uuid.uuid4().hex[:8]}"
        if isinstance(ref_audio, np.ndarray):
            if sample_rate is None:
                raise ValueError("sample_rate is required when ref_audio is a numpy array.")
            stored_audio: str | tuple[np.ndarray, int] = (
                np.ascontiguousarray(ref_audio, dtype=np.float32),
                int(sample_rate),
            )
        else:
            stored_audio = str(ref_audio)

        t0 = time.perf_counter()
        self._speaker_refs[speaker_id] = _SpeakerReference(
            ref_audio=stored_audio,
            ref_text=ref_text.strip(),
        )
        self._prompt_cache.pop(speaker_id, None)
        model = self._ensure_model()
        self._get_or_create_prompt(model, speaker_id)
        self._active_speaker = speaker_id
        elapsed = time.perf_counter() - t0
        return speaker_id, elapsed

    def clone_speaker(self, ref_audio_path: str | Path, ref_text: str) -> str:
        """Create and cache a voice clone prompt from an audio file and return its speaker_id."""
        speaker_id, _ = self.prepare_reference(ref_audio_path, ref_text)
        return speaker_id

    def remove_voice(self, speaker_id: str) -> None:
        """Forget a session speaker reference and its cached GPU prompt."""
        self._speaker_refs.pop(speaker_id, None)
        self._prompt_cache.pop(speaker_id, None)
        if self._active_speaker == speaker_id:
            self._active_speaker = None

    def synthesize(
        self,
        text: str,
        *,
        target_lang: str | None = None,
        speaker: str | None = None,
    ) -> SynthesisResult:
        """Synthesize speech in ``target_lang`` using the cached cloned speaker."""
        cleaned = text.strip()
        if not cleaned:
            return SynthesisResult(
                audio=np.zeros(0, dtype=np.float32),
                sample_rate=self._target_sample_rate,
                duration_s=0.0,
            )

        speaker_id = speaker or self._active_speaker
        if not speaker_id or speaker_id not in self._speaker_refs:
            raise ValueError(
                f"Unknown speaker '{speaker_id}'. Call clone_speaker() or prepare_reference() first."
            )

        model = self._ensure_model()
        qwen_lang = map_lang_to_qwen_tts(target_lang)
        prompt = self._get_or_create_prompt(model, speaker_id)
        ref = self._speaker_refs[speaker_id]

        t0 = time.perf_counter()
        # Qwen3-TTS-12Hz emits ~12 codec tokens per second of speech.
        # Cap max_new_tokens proportionally to text length to prevent runaway
        # open-end generation when EOS is missed on short/noisy segments.
        est_max_tokens = max(96, min(600, len(cleaned) * 3))
        gen_kwargs: dict[str, Any] = {
            "text": cleaned,
            "language": qwen_lang,
            "max_new_tokens": est_max_tokens,
        }
        if prompt is not None:
            gen_kwargs["voice_clone_prompt"] = prompt
        else:
            gen_kwargs["ref_audio"] = ref.ref_audio
            gen_kwargs["ref_text"] = ref.ref_text

        try:
            wavs, sr = model.generate_voice_clone(**gen_kwargs)
        except TypeError:
            gen_kwargs.pop("max_new_tokens", None)
            wavs, sr = model.generate_voice_clone(**gen_kwargs)
        elapsed = time.perf_counter() - t0

        wav = np.asarray(wavs[0], dtype=np.float32)
        if wav.ndim > 1:
            wav = wav.mean(axis=-1)
        wav = _resample_if_needed(wav.reshape(-1), int(sr), self._target_sample_rate)
        return SynthesisResult(
            audio=wav,
            sample_rate=self._target_sample_rate,
            duration_s=elapsed,
        )

    def unload(self) -> bool:
        """Release the Qwen3-TTS model and GPU prompt cache while keeping CPU refs."""
        was_loaded = self._model is not None or bool(self._prompt_cache)
        self._prompt_cache.clear()
        self._model = None
        if was_loaded:
            release_cuda_memory()
        return was_loaded

    def close(self) -> None:
        self._speaker_refs.clear()
        self._active_speaker = None
        self.unload()
