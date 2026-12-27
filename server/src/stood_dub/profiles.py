"""Declarative dubbing profile catalog and backend factory registry."""

from __future__ import annotations

from dataclasses import dataclass
from typing import TYPE_CHECKING, Any, Callable

from stood_dub.backends import STTBackend, TranslatorBackend, TTSBackend
from stood_dub.gpu_stt import GPU_STT_BALANCED_REPO, GPU_STT_QUALITY_REPO, GPUTranscriber
from stood_dub.gpu_translator import (
    GPU_TRANSLATOR_BALANCED_REPO,
    GPU_TRANSLATOR_QUALITY_REPO,
    GPUContextualTranslator,
)
from stood_dub.gpu_tts import GPU_TTS_BALANCED_REPO, GPU_TTS_QUALITY_REPO, GPUQwenVoiceCloner
from stood_dub.stt import LocalTranscriber
from stood_dub.translator import LocalTranslator
from stood_dub.tts import LocalVoiceCloner
from stood_dub.vram import check_gpu_runtime_availability

if TYPE_CHECKING:
    from stood_dub.engine import ServerConfig

DEFAULT_PROFILE_ID = "cpu-fast"


class UnknownProfileError(ValueError):
    """Raised when a requested profile ID is not registered."""


class ProfileUnavailableError(ValueError):
    """Raised when a registered profile does not have runnable backends in this environment."""


@dataclass(frozen=True, slots=True)
class LatencyEstimate:
    """Expected end-to-end latency range in seconds for a speech segment."""

    min_s: float
    typical_s: float
    max_s: float

    def to_dict(self) -> dict[str, float]:
        return {
            "min": self.min_s,
            "typical": self.typical_s,
            "max": self.max_s,
        }


@dataclass(frozen=True, slots=True)
class ProfileRequirements:
    """Hardware and disk requirements for running a profile."""

    min_vram_gb: float
    recommended_ram_gb: float
    disk_gb: float
    requires_cuda: bool = False

    def to_dict(self) -> dict[str, Any]:
        return {
            "min_vram_gb": self.min_vram_gb,
            "recommended_ram_gb": self.recommended_ram_gb,
            "disk_gb": self.disk_gb,
            "requires_cuda": self.requires_cuda,
        }


@dataclass(frozen=True, slots=True)
class ProfileModels:
    """Human-readable model identifiers associated with a profile."""

    stt: str
    translator: str
    tts: str

    def to_dict(self) -> dict[str, str]:
        return {
            "stt": self.stt,
            "translator": self.translator,
            "tts": self.tts,
        }


@dataclass(frozen=True, slots=True)
class ProfileSpec:
    """Metadata specification of an official Stood Dub server profile."""

    id: str
    label: str
    description: str
    device: str
    requirements: ProfileRequirements
    models: ProfileModels
    expected_latency_s: LatencyEstimate

    def to_dict(
        self,
        *,
        available: bool,
        unavailable_reason: str | None = None,
    ) -> dict[str, Any]:
        return {
            "id": self.id,
            "label": self.label,
            "description": self.description,
            "device": self.device,
            "requirements": self.requirements.to_dict(),
            "models": self.models.to_dict(),
            "expected_latency_s": self.expected_latency_s.to_dict(),
            "available": available,
            "unavailable_reason": unavailable_reason,
        }


STTFactory = Callable[["ServerConfig"], STTBackend]
TranslatorFactory = Callable[["ServerConfig"], TranslatorBackend]
TTSFactory = Callable[["ServerConfig"], TTSBackend]


@dataclass(frozen=True, slots=True)
class _ProfileFactories:
    stt_factory: STTFactory
    translator_factory: TranslatorFactory
    tts_factory: TTSFactory


@dataclass(slots=True)
class ProfileBackends:
    """Concrete backend instances constructed for a profile."""

    stt: STTBackend
    translator: TranslatorBackend
    tts: TTSBackend


OFFICIAL_PROFILE_SPECS: tuple[ProfileSpec, ...] = (
    ProfileSpec(
        id="cpu-fast",
        label="CPU Fast",
        description="Lightweight local CPU profile with fastest latency and lowest memory usage.",
        device="cpu",
        requirements=ProfileRequirements(
            min_vram_gb=0.0,
            recommended_ram_gb=4.0,
            disk_gb=1.2,
            requires_cuda=False,
        ),
        models=ProfileModels(
            stt="faster-whisper (small/base/tiny, int8, CPU)",
            translator="ct2fast-opus-mt-* (int8, CPU)",
            tts="neuphonic/neutts-mini-1 (Q8_0, CPU)",
        ),
        expected_latency_s=LatencyEstimate(min_s=2.0, typical_s=2.5, max_s=4.0),
    ),
    ProfileSpec(
        id="gpu-balanced",
        label="GPU Balanced (6-8 GB VRAM)",
        description="Higher quality NVIDIA CUDA profile targeting 6-11.9 GB VRAM GPUs.",
        device="cuda",
        requirements=ProfileRequirements(
            min_vram_gb=6.0,
            recommended_ram_gb=8.0,
            disk_gb=6.5,
            requires_cuda=True,
        ),
        models=ProfileModels(
            stt="mobiuslabsgmbh/faster-whisper-large-v3-turbo",
            translator="Qwen/Qwen3-4B-GGUF",
            tts="Qwen/Qwen3-TTS-12Hz-0.6B-Base",
        ),
        expected_latency_s=LatencyEstimate(min_s=6.0, typical_s=8.0, max_s=12.0),
    ),
    ProfileSpec(
        id="gpu-quality",
        label="GPU Quality (>= 12 GB VRAM)",
        description="Maximum quality NVIDIA CUDA profile targeting GPUs with >= 12 GB VRAM.",
        device="cuda",
        requirements=ProfileRequirements(
            min_vram_gb=12.0,
            recommended_ram_gb=16.0,
            disk_gb=12.0,
            requires_cuda=True,
        ),
        models=ProfileModels(
            stt="Systran/faster-whisper-large-v3",
            translator="Qwen/Qwen2.5-7B-Instruct-GGUF",
            tts="Qwen/Qwen3-TTS-12Hz-1.7B-Base",
        ),
        expected_latency_s=LatencyEstimate(min_s=8.0, typical_s=10.5, max_s=16.0),
    ),
)

GPUProbe = Callable[[], tuple[bool, str | None]]

_DEFAULT_GPU_UNAVAILABLE_REASON = (
    "GPU runtime dependencies are not installed or CUDA is unavailable. "
    "Install with 'uv sync --extra gpu' or use --profile cpu-fast (STOOD_DUB_PROFILE=cpu-fast)."
)


_DEFAULT_GPU_UNAVAILABLE_REASON = (
    "GPU runtime dependencies are not installed or CUDA is unavailable. "
    "Install with 'uv sync --extra gpu' or use --profile cpu-fast (STOOD_DUB_PROFILE=cpu-fast)."
)


class ProfileRegistry:
    """Registry mapping profile IDs to specs and backend factory triples."""

    def __init__(self) -> None:
        self._specs: dict[str, ProfileSpec] = {}
        self._factories: dict[str, _ProfileFactories] = {}
        self._unavailable_reasons: dict[str, str] = {}

    def register_spec(
        self,
        spec: ProfileSpec,
        *,
        unavailable_reason: str | None = None,
    ) -> None:
        self._specs[spec.id] = spec
        if unavailable_reason is not None:
            self._unavailable_reasons[spec.id] = unavailable_reason

    def register_factories(
        self,
        profile_id: str,
        *,
        stt_factory: STTFactory,
        translator_factory: TranslatorFactory,
        tts_factory: TTSFactory,
    ) -> None:
        if profile_id not in self._specs:
            raise UnknownProfileError(
                f"Cannot register factories for unknown profile '{profile_id}'."
            )
        self._factories[profile_id] = _ProfileFactories(
            stt_factory=stt_factory,
            translator_factory=translator_factory,
            tts_factory=tts_factory,
        )
        self._unavailable_reasons.pop(profile_id, None)

    def get_spec(self, profile_id: str) -> ProfileSpec:
        spec = self._specs.get(profile_id)
        if spec is None:
            known = ", ".join(self._specs.keys())
            raise UnknownProfileError(
                f"Unknown profile '{profile_id}'. Available profile IDs: {known}. "
                f"Use --profile {DEFAULT_PROFILE_ID}."
            )
        return spec

    def is_available(self, profile_id: str) -> bool:
        return profile_id in self._factories

    def unavailable_reason(self, profile_id: str) -> str | None:
        if profile_id in self._factories:
            return None
        return self._unavailable_reasons.get(
            profile_id,
            f"Profile '{profile_id}' has no registered backends. Use --profile {DEFAULT_PROFILE_ID}.",
        )

    def validate_profile(self, profile_id: str) -> ProfileSpec:
        spec = self.get_spec(profile_id)
        if not self.is_available(profile_id):
            reason = self.unavailable_reason(profile_id)
            raise ProfileUnavailableError(
                f"Profile '{profile_id}' is not available: {reason}"
            )
        return spec

    def create_backends(self, profile_id: str, config: ServerConfig) -> ProfileBackends:
        self.validate_profile(profile_id)
        factories = self._factories[profile_id]
        return ProfileBackends(
            stt=factories.stt_factory(config),
            translator=factories.translator_factory(config),
            tts=factories.tts_factory(config),
        )

    def available_profile_ids(self) -> list[str]:
        return [pid for pid in self._specs if pid in self._factories]

    def describe(self, profile_id: str) -> dict[str, Any]:
        spec = self.get_spec(profile_id)
        available = self.is_available(profile_id)
        return spec.to_dict(
            available=available,
            unavailable_reason=None if available else self.unavailable_reason(profile_id),
        )

    def describe_all(self) -> list[dict[str, Any]]:
        return [self.describe(pid) for pid in self._specs]


def _gpu_factories_for(profile_id: str) -> tuple[STTFactory, TranslatorFactory, TTSFactory]:
    if profile_id == "gpu-balanced":
        return (
            lambda cfg: GPUTranscriber(
                model_repo=GPU_STT_BALANCED_REPO,
                compute_type="int8_float16",
                models_dir=cfg.models_dir,
            ),
            lambda cfg: GPUContextualTranslator(
                model_repo=GPU_TRANSLATOR_BALANCED_REPO,
                max_context_items=cfg.translation_context_size,
                models_dir=cfg.models_dir,
            ),
            lambda cfg: GPUQwenVoiceCloner(
                model_repo=GPU_TTS_BALANCED_REPO,
                models_dir=cfg.models_dir,
            ),
        )
    if profile_id == "gpu-quality":
        return (
            lambda cfg: GPUTranscriber(
                model_repo=GPU_STT_QUALITY_REPO,
                compute_type="int8_float16",
                models_dir=cfg.models_dir,
            ),
            lambda cfg: GPUContextualTranslator(
                model_repo=GPU_TRANSLATOR_QUALITY_REPO,
                max_context_items=cfg.translation_context_size,
                models_dir=cfg.models_dir,
            ),
            lambda cfg: GPUQwenVoiceCloner(
                model_repo=GPU_TTS_QUALITY_REPO,
                models_dir=cfg.models_dir,
            ),
        )
    raise UnknownProfileError(f"No GPU backend factories defined for profile '{profile_id}'.")


def build_default_profile_registry(*, gpu_probe: GPUProbe | None = None) -> ProfileRegistry:
    """Build a ProfileRegistry registering cpu-fast and conditionally GPU profiles."""
    probe = gpu_probe or check_gpu_runtime_availability
    gpu_available, gpu_reason = probe()

    registry = ProfileRegistry()
    for spec in OFFICIAL_PROFILE_SPECS:
        if spec.id == DEFAULT_PROFILE_ID:
            registry.register_spec(spec, unavailable_reason=None)
        elif gpu_available:
            registry.register_spec(spec, unavailable_reason=None)
        else:
            registry.register_spec(
                spec,
                unavailable_reason=gpu_reason or _DEFAULT_GPU_UNAVAILABLE_REASON,
            )

    registry.register_factories(
        DEFAULT_PROFILE_ID,
        stt_factory=lambda cfg: LocalTranscriber(
            model_size=cfg.whisper_model,
            cpu_threads=cfg.cpu_threads,
            models_dir=cfg.models_dir,
        ),
        translator_factory=lambda cfg: LocalTranslator(
            models_dir=cfg.models_dir,
            cpu_threads=cfg.cpu_threads,
        ),
        tts_factory=lambda cfg: LocalVoiceCloner(
            n_threads=cfg.cpu_threads,
            models_dir=cfg.models_dir,
        ),
    )

    if gpu_available:
        for gpu_pid in ("gpu-balanced", "gpu-quality"):
            stt_f, tr_f, tts_f = _gpu_factories_for(gpu_pid)
            registry.register_factories(
                gpu_pid,
                stt_factory=stt_f,
                translator_factory=tr_f,
                tts_factory=tts_f,
            )

    return registry


def _build_default_registry() -> ProfileRegistry:
    return build_default_profile_registry()


_DEFAULT_REGISTRY = _build_default_registry()


def get_default_profile_registry() -> ProfileRegistry:
    """Return the shared default ProfileRegistry with official specs and cpu-fast factories."""
    return _DEFAULT_REGISTRY
