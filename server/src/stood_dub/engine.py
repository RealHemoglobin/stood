"""Shared CPU model registry, serialized inference executor, and server configuration."""

from __future__ import annotations

import asyncio
import ctypes
import gc
import os
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any, Sequence

import numpy as np

from stood_dub import __version__
from stood_dub.audio import STT_SAMPLE_RATE, TTS_SAMPLE_RATE
from stood_dub.hardware import HardwareReport, detect_hardware
from stood_dub.profiles import (
    DEFAULT_PROFILE_ID,
    ProfileRegistry,
    get_default_profile_registry,
)
from stood_dub.streaming_vad import StreamingVoiceActivityDetector
from stood_dub.stt import LocalTranscriber
from stood_dub.translator import SUPPORTED_LANGUAGES, LocalTranslator, normalize_lang
from stood_dub.tts import NEUTTS_DEFAULT_REPO, LocalVoiceCloner, resolve_neutts_model_dir
from stood_dub.vad import VoiceActivityDetector
from stood_dub.vram import get_vram_used_mb, release_cuda_memory, resolve_low_vram_mode

AVAILABLE_WHISPER_MODELS: tuple[str, ...] = ("tiny", "base", "small")

_PATCHABLE_CONFIG_KEYS = frozenset({
    "source_lang",
    "target_lang",
    "whisper_model",
    "cpu_threads",
    "vad_threshold",
    "vad_min_speech_ms",
    "vad_min_silence_ms",
    "vad_speech_pad_ms",
    "vad_max_segment_s",
    "ref_min_seconds",
    "ref_max_seconds",
    "max_queue_segments",
    "idle_unload_seconds",
    "low_vram",
    "translation_context_size",
})


def _malloc_trim() -> None:
    """Ask glibc on Linux to return freed heap pages to the OS (best-effort)."""
    if not sys.platform.startswith("linux"):
        return
    try:
        libc = ctypes.CDLL("libc.so.6")
        if hasattr(libc, "malloc_trim"):
            libc.malloc_trim(0)
    except Exception:
        pass


def _env_int(name: str, default: int) -> int:
    raw = os.environ.get(name)
    if raw is None or not raw.strip():
        return default
    return int(raw.strip())


def _env_float(name: str, default: float) -> float:
    raw = os.environ.get(name)
    if raw is None or not raw.strip():
        return default
    return float(raw.strip())


def get_process_rss_mb() -> float | None:
    """Return current process RSS in MiB using only the Python standard library."""
    # Linux: /proc/self/status reports VmRSS directly.
    proc_status = Path("/proc/self/status")
    if proc_status.is_file():
        try:
            for line in proc_status.read_text(encoding="utf-8").splitlines():
                if line.startswith("VmRSS:"):
                    parts = line.split()
                    if len(parts) >= 2:
                        return round(float(parts[1]) / 1024.0, 2)
        except OSError:
            pass

    # Windows: GetProcessMemoryInfo via ctypes.
    if sys.platform == "win32":
        try:
            import ctypes
            from ctypes import wintypes

            class _ProcessMemoryCounters(ctypes.Structure):
                _fields_ = [
                    ("cb", wintypes.DWORD),
                    ("PageFaultCount", wintypes.DWORD),
                    ("PeakWorkingSetSize", ctypes.c_size_t),
                    ("WorkingSetSize", ctypes.c_size_t),
                    ("QuotaPeakPagedPoolUsage", ctypes.c_size_t),
                    ("QuotaPagedPoolUsage", ctypes.c_size_t),
                    ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t),
                    ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
                    ("PagefileUsage", ctypes.c_size_t),
                    ("PeakPagefileUsage", ctypes.c_size_t),
                ]

            counters = _ProcessMemoryCounters()
            counters.cb = ctypes.sizeof(_ProcessMemoryCounters)
            handle = ctypes.windll.kernel32.GetCurrentProcess()
            if ctypes.windll.psapi.GetProcessMemoryInfo(
                handle, ctypes.byref(counters), counters.cb
            ):
                return round(float(counters.WorkingSetSize) / (1024.0 * 1024.0), 2)
        except Exception:
            return None

    # POSIX fallback (macOS/BSD): ru_maxrss.
    try:
        import resource

        usage = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
        divisor = 1024.0 * 1024.0 if sys.platform == "darwin" else 1024.0
        return round(float(usage) / divisor, 2)
    except Exception:
        return None


@dataclass(slots=True)
class ServerConfig:
    """Configuration for the local Stood Dub FastAPI/WebSocket server."""

    host: str = "127.0.0.1"
    port: int = 8765
    profile: str = DEFAULT_PROFILE_ID
    whisper_model: str = "small"
    cpu_threads: int = 0
    models_dir: str | None = None
    source_lang: str = "auto"
    target_lang: str = "es"
    vad_threshold: float = 0.5
    vad_min_speech_ms: int = 250
    vad_min_silence_ms: int = 350
    vad_speech_pad_ms: int = 120
    vad_max_segment_s: float = 10.0
    ref_min_seconds: float = 5.0
    ref_max_seconds: float = 10.0
    max_queue_segments: int = 8
    idle_unload_seconds: int = 300
    low_vram: str = "auto"
    translation_context_size: int = 4

    @classmethod
    def from_env(cls) -> ServerConfig:
        """Build a ServerConfig overriding defaults with STOOD_DUB_* environment variables."""
        models_dir = os.environ.get("STOOD_DUB_MODELS_DIR") or None
        raw_low_vram = os.environ.get("STOOD_DUB_LOW_VRAM", "auto").strip().lower() or "auto"
        ctx_size = max(0, min(8, _env_int("STOOD_DUB_CONTEXT_SEGMENTS", 4)))
        return cls(
            host=os.environ.get("STOOD_DUB_HOST", "127.0.0.1").strip() or "127.0.0.1",
            port=_env_int("STOOD_DUB_PORT", 8765),
            profile=os.environ.get("STOOD_DUB_PROFILE", DEFAULT_PROFILE_ID).strip() or DEFAULT_PROFILE_ID,
            whisper_model=os.environ.get("STOOD_DUB_WHISPER_MODEL", "small").strip() or "small",
            cpu_threads=_env_int("STOOD_DUB_CPU_THREADS", 0),
            models_dir=models_dir,
            source_lang=os.environ.get("STOOD_DUB_SOURCE_LANG", "auto").strip() or "auto",
            target_lang=os.environ.get("STOOD_DUB_TARGET_LANG", "es").strip() or "es",
            vad_threshold=_env_float("STOOD_DUB_VAD_THRESHOLD", 0.5),
            vad_min_speech_ms=_env_int("STOOD_DUB_VAD_MIN_SPEECH_MS", 250),
            vad_min_silence_ms=_env_int("STOOD_DUB_VAD_MIN_SILENCE_MS", 350),
            vad_speech_pad_ms=_env_int("STOOD_DUB_VAD_SPEECH_PAD_MS", 120),
            vad_max_segment_s=_env_float("STOOD_DUB_VAD_MAX_SEGMENT_S", 10.0),
            ref_min_seconds=_env_float("STOOD_DUB_REF_MIN_SECONDS", 5.0),
            ref_max_seconds=_env_float("STOOD_DUB_REF_MAX_SECONDS", 10.0),
            max_queue_segments=_env_int("STOOD_DUB_MAX_QUEUE_SEGMENTS", 8),
            idle_unload_seconds=_env_int("STOOD_DUB_IDLE_UNLOAD_SECONDS", 300),
            low_vram=raw_low_vram,
            translation_context_size=ctx_size,
        )

    def to_public_dict(self) -> dict[str, Any]:
        return asdict(self)

    def apply_patch(self, updates: dict[str, Any]) -> None:
        """Apply validated runtime updates to mutable configuration fields."""
        for key, value in updates.items():
            if value is None or key not in _PATCHABLE_CONFIG_KEYS:
                continue
            if key == "whisper_model":
                if value not in AVAILABLE_WHISPER_MODELS:
                    raise ValueError(
                        f"Unsupported whisper_model '{value}'. Expected one of {AVAILABLE_WHISPER_MODELS}."
                    )
            elif key in ("source_lang", "target_lang"):
                norm = "auto" if (key == "source_lang" and str(value).strip().lower() == "auto") else normalize_lang(str(value))
                if not (key == "source_lang" and norm == "auto") and norm not in SUPPORTED_LANGUAGES:
                    raise ValueError(
                        f"Unsupported {key} '{value}'. Expected one of {SUPPORTED_LANGUAGES}."
                    )
                value = norm
            elif key == "cpu_threads" and int(value) < 0:
                raise ValueError("cpu_threads must be >= 0.")
            elif key == "vad_threshold" and not (0.0 < float(value) < 1.0):
                raise ValueError("vad_threshold must be between 0 and 1.")
            elif key in ("vad_min_speech_ms", "vad_min_silence_ms") and int(value) < 0:
                raise ValueError(f"{key} must be >= 0.")
            elif key == "vad_speech_pad_ms" and int(value) < 0:
                raise ValueError("vad_speech_pad_ms must be >= 0.")
            elif key in ("vad_max_segment_s", "ref_min_seconds", "ref_max_seconds") and float(value) <= 0.0:
                raise ValueError(f"{key} must be > 0.")
            elif key == "max_queue_segments" and int(value) < 1:
                raise ValueError("max_queue_segments must be >= 1.")
            elif key == "idle_unload_seconds" and int(value) < 0:
                raise ValueError("idle_unload_seconds must be >= 0.")
            elif key == "low_vram":
                norm_lv = str(value).strip().lower()
                if norm_lv not in ("auto", "on", "off", "1", "0", "true", "false", "yes", "no"):
                    raise ValueError("low_vram must be one of 'auto', 'on', 'off'.")
                value = norm_lv
            elif key == "translation_context_size":
                ival = int(value)
                if not (0 <= ival <= 8):
                    raise ValueError("translation_context_size must be between 0 and 8.")
                value = ival
            setattr(self, key, value)

        if self.ref_max_seconds < self.ref_min_seconds:
            self.ref_max_seconds = self.ref_min_seconds


@dataclass(slots=True)
class SegmentProcessResult:
    """Output of STT -> Translate -> TTS for a single speech segment."""

    source_text: str
    translated_text: str
    detected_lang: str
    audio_24k: np.ndarray
    sample_rate: int
    stt_s: float
    translate_s: float
    tts_s: float
    total_s: float


def _check_cancelled(cancel_event: asyncio.Event | None) -> bool:
    return cancel_event is not None and cancel_event.is_set()


class SharedDubbingEngine:
    """Owns shared CPU model instances and serializes heavy inference safely."""

    def __init__(
        self,
        config: ServerConfig | None = None,
        *,
        vad: VoiceActivityDetector | None = None,
        transcriber: Any | None = None,
        translator: Any | None = None,
        voice_cloner: Any | None = None,
        profile_registry: ProfileRegistry | None = None,
    ) -> None:
        self.config = config or ServerConfig()
        self.profile_registry = profile_registry or get_default_profile_registry()
        self.profile_spec = self.profile_registry.validate_profile(self.config.profile)
        self._config_lock = threading.Lock()
        self._cpu_lock = asyncio.Lock()
        self._executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix="stood-cpu")
        self._closed = False
        self.last_unload_at: float | None = None
        self.last_activity_at: float = time.monotonic()

        self.vad = vad or VoiceActivityDetector(
            threshold=self.config.vad_threshold,
            min_speech_ms=self.config.vad_min_speech_ms,
            min_silence_ms=self.config.vad_min_silence_ms,
            speech_pad_ms=self.config.vad_speech_pad_ms,
            max_segment_s=self.config.vad_max_segment_s,
            cpu_threads=max(1, self.config.cpu_threads or 1),
        )
        if transcriber is None or translator is None or voice_cloner is None:
            backends = self.profile_registry.create_backends(self.config.profile, self.config)
            self.transcriber = transcriber if transcriber is not None else backends.stt
            self.translator = translator if translator is not None else backends.translator
            self.voice_cloner = voice_cloner if voice_cloner is not None else backends.tts
        else:
            self.transcriber = transcriber
            self.translator = translator
            self.voice_cloner = voice_cloner

    def get_hardware_report(self, *, force_refresh: bool = False) -> HardwareReport:
        """Return detected local hardware report (cached unless force_refresh=True)."""
        return detect_hardware(force_refresh=force_refresh)

    def get_capabilities(self, *, force_refresh: bool = False) -> dict[str, Any]:
        """Return hardware report, active/recommended profiles, and profile catalog."""
        hw = self.get_hardware_report(force_refresh=force_refresh)
        return {
            "version": __version__,
            "active_profile": self.config.profile,
            "recommended_profile": hw.recommended_profile,
            "recommendation_reason": hw.recommendation_reason,
            "hardware": hw.to_dict(),
            "profiles": self.profile_registry.describe_all(),
        }

    @property
    def sample_rate_out(self) -> int:
        return int(getattr(self.voice_cloner, "sample_rate", TTS_SAMPLE_RATE))

    def is_gpu_profile(self) -> bool:
        return self.profile_spec.device == "cuda"

    def should_use_low_vram(self) -> bool:
        return resolve_low_vram_mode(
            self.config.low_vram,
            is_gpu_profile=self.is_gpu_profile(),
        )

    def update_config(self, updates: dict[str, Any]) -> dict[str, Any]:
        with self._config_lock:
            self.config.apply_patch(updates)
            self.vad.threshold = self.config.vad_threshold
            self.vad.min_speech_ms = self.config.vad_min_speech_ms
            self.vad.min_silence_ms = self.config.vad_min_silence_ms
            self.vad.speech_pad_ms = self.config.vad_speech_pad_ms
            self.vad.max_segment_s = self.config.vad_max_segment_s
            if (
                hasattr(self.transcriber, "model_size")
                and self.transcriber.model_size != self.config.whisper_model
            ):
                self.transcriber.model_size = self.config.whisper_model
                self.transcriber._model = None
            return self.config.to_public_dict()

    def create_streaming_vad(self) -> StreamingVoiceActivityDetector:
        """Create a per-session StreamingVAD sharing the underlying ONNX session."""
        return StreamingVoiceActivityDetector(
            vad=self.vad,
            threshold=self.config.vad_threshold,
            min_speech_ms=self.config.vad_min_speech_ms,
            min_silence_ms=self.config.vad_min_silence_ms,
            speech_pad_ms=self.config.vad_speech_pad_ms,
            max_segment_s=self.config.vad_max_segment_s,
        )

    async def _run_in_cpu_executor(self, fn, *args, **kwargs):
        loop = asyncio.get_running_loop()
        return await loop.run_in_executor(self._executor, lambda: fn(*args, **kwargs))

    async def encode_speaker_reference(
        self,
        voice_name: str,
        audio: np.ndarray,
        *,
        sample_rate: int = STT_SAMPLE_RATE,
        source_lang: str | None = None,
        ref_text: str | None = None,
        cancel_event: asyncio.Event | None = None,
    ) -> tuple[str, str, str, float] | None:
        """Transcribe (if needed) and encode a speaker voice reference once for a session."""
        if _check_cancelled(cancel_event):
            return None

        self.last_activity_at = time.monotonic()
        src_req = None if source_lang in (None, "", "auto") else normalize_lang(source_lang)

        async with self._cpu_lock:
            if _check_cancelled(cancel_event):
                return None

            t0 = time.perf_counter()
            transcript = (ref_text or "").strip()
            ref_lang = src_req or ""
            if not transcript:
                tr = await self._run_in_cpu_executor(
                    self.transcriber.transcribe_reference,
                    audio,
                    language=src_req,
                )
                transcript = tr.text.strip()
                if not ref_lang:
                    ref_lang = tr.language

            if _check_cancelled(cancel_event):
                return None

            if not transcript:
                return None

            resolved_lang = normalize_lang(ref_lang or "en")
            await self._run_in_cpu_executor(
                self.voice_cloner.prepare_reference,
                audio,
                transcript,
                sample_rate=sample_rate,
                language=resolved_lang,
                voice_name=voice_name,
            )
            elapsed = time.perf_counter() - t0
            return voice_name, transcript, resolved_lang, elapsed

    async def remove_speaker_voice(self, voice_name: str) -> None:
        """Release cached voice codes belonging to a closed or recapturing session."""
        if self._closed:
            return

        def _remove():
            if hasattr(self.voice_cloner, "remove_voice"):
                try:
                    self.voice_cloner.remove_voice(voice_name)
                except Exception:
                    pass
                return
            model = getattr(self.voice_cloner, "_model", None)
            if model is not None and hasattr(model, "remove_voice"):
                try:
                    model.remove_voice(voice_name)
                except Exception:
                    pass
            if getattr(self.voice_cloner, "_active_speaker", None) == voice_name:
                self.voice_cloner._active_speaker = None

        async with self._cpu_lock:
            await self._run_in_cpu_executor(_remove)

    def _safe_unload_backend(self, backend: Any) -> None:
        if hasattr(backend, "unload"):
            try:
                backend.unload()
            except Exception:
                pass

    async def process_segment(
        self,
        audio_16k: np.ndarray,
        *,
        source_lang: str | None,
        target_lang: str,
        voice_name: str,
        fallback_lang: str = "en",
        context: Sequence[str] | None = None,
        cancel_event: asyncio.Event | None = None,
    ) -> SegmentProcessResult | None:
        """Run STT -> Translate -> TTS with cooperative cancellation and optional low-VRAM."""
        if _check_cancelled(cancel_event):
            return None

        self.last_activity_at = time.monotonic()
        src_req = None if source_lang in (None, "", "auto") else normalize_lang(source_lang)
        tgt_lang = normalize_lang(target_lang)
        low_vram = self.should_use_low_vram()

        async with self._cpu_lock:
            if _check_cancelled(cancel_event):
                return None

            t0 = time.perf_counter()
            if low_vram:
                # Ensure previous stage models are released before loading STT.
                self._safe_unload_backend(self.translator)
                self._safe_unload_backend(self.voice_cloner)

            stt_res = await self._run_in_cpu_executor(
                self.transcriber.transcribe,
                audio_16k,
                language=src_req,
            )
            if low_vram:
                await self._run_in_cpu_executor(self._safe_unload_backend, self.transcriber)

            if _check_cancelled(cancel_event) or not stt_res.text:
                return None

            seg_src_lang = normalize_lang(stt_res.language or src_req or fallback_lang or "en")

            def _run_translate() -> tuple[str, float]:
                if hasattr(self.translator, "translate_with_timing"):
                    try:
                        return self.translator.translate_with_timing(
                            stt_res.text,
                            seg_src_lang,
                            tgt_lang,
                            context=context,
                        )
                    except TypeError:
                        return self.translator.translate_with_timing(
                            stt_res.text,
                            seg_src_lang,
                            tgt_lang,
                        )
                tr_t0 = time.perf_counter()
                out = self.translator.translate(
                    stt_res.text,
                    seg_src_lang,
                    tgt_lang,
                    context=context,
                )
                return out, time.perf_counter() - tr_t0

            translated_text, tr_elapsed = await self._run_in_cpu_executor(_run_translate)
            if low_vram:
                await self._run_in_cpu_executor(self._safe_unload_backend, self.translator)

            if _check_cancelled(cancel_event) or not translated_text:
                return None

            tts_res = await self._run_in_cpu_executor(
                self.voice_cloner.synthesize,
                translated_text,
                target_lang=tgt_lang,
                speaker=voice_name,
            )
            if low_vram:
                await self._run_in_cpu_executor(self._safe_unload_backend, self.voice_cloner)

            if _check_cancelled(cancel_event) or tts_res.audio.size == 0:
                return None

            total_s = time.perf_counter() - t0
            return SegmentProcessResult(
                source_text=stt_res.text,
                translated_text=translated_text,
                detected_lang=seg_src_lang,
                audio_24k=tts_res.audio,
                sample_rate=tts_res.sample_rate,
                stt_s=stt_res.duration_s,
                translate_s=tr_elapsed,
                tts_s=tts_res.duration_s,
                total_s=total_s,
            )

    def loaded_models(self) -> dict[str, bool]:
        whisper_loaded = getattr(self.transcriber, "is_loaded", None)
        if whisper_loaded is None:
            whisper_loaded = getattr(self.transcriber, "_model", None) is not None
        translator_loaded = getattr(self.translator, "is_loaded", None)
        if translator_loaded is None:
            translator_loaded = bool(getattr(self.translator, "_loaded", {}))
        tts_loaded = getattr(self.voice_cloner, "is_loaded", None)
        if tts_loaded is None:
            tts_loaded = getattr(self.voice_cloner, "_model", None) is not None
        return {
            "vad": getattr(self.vad, "_session", None) is not None,
            "whisper": bool(whisper_loaded),
            "translator_pairs": bool(translator_loaded),
            "tts": bool(tts_loaded),
        }

    def any_model_loaded(self) -> bool:
        return any(self.loaded_models().values())

    def unload_models(self) -> dict[str, bool]:
        """Release all loaded models from memory and ask the OS to reclaim free pages."""
        unloaded: dict[str, bool] = {
            "vad": False,
            "whisper": False,
            "translator_pairs": False,
            "tts": False,
        }

        if hasattr(self.voice_cloner, "unload"):
            try:
                unloaded["tts"] = bool(self.voice_cloner.unload())
            except Exception:
                self.voice_cloner._model = None
                self.voice_cloner._active_speaker = None
                unloaded["tts"] = True
        elif getattr(self.voice_cloner, "_model", None) is not None:
            try:
                self.voice_cloner.close()
            except Exception:
                self.voice_cloner._model = None
                self.voice_cloner._active_speaker = None
            unloaded["tts"] = True
        elif hasattr(self.voice_cloner, "_active_speaker"):
            self.voice_cloner._active_speaker = None

        if hasattr(self.transcriber, "unload"):
            unloaded["whisper"] = bool(self.transcriber.unload())
        elif getattr(self.transcriber, "_model", None) is not None:
            self.transcriber._model = None
            unloaded["whisper"] = True

        if hasattr(self.translator, "unload"):
            unloaded["translator_pairs"] = bool(self.translator.unload())
        else:
            translator_loaded = getattr(self.translator, "_loaded", None)
            if translator_loaded:
                translator_loaded.clear()
                unloaded["translator_pairs"] = True

        if getattr(self.vad, "_session", None) is not None:
            self.vad._session = None
            unloaded["vad"] = True

        gc.collect()
        if self.is_gpu_profile():
            release_cuda_memory()
        _malloc_trim()
        self.last_unload_at = time.time()
        return unloaded

    async def unload_models_async(self) -> dict[str, bool]:
        """Thread- and coroutine-safe wrapper around ``unload_models``."""
        if self._closed:
            return {
                "vad": False,
                "whisper": False,
                "translator_pairs": False,
                "tts": False,
            }
        async with self._cpu_lock:
            return await self._run_in_cpu_executor(self.unload_models)

    def list_models_status(self) -> dict[str, Any]:
        loaded_pairs = [
            f"{src}->{tgt}"
            for (src, tgt) in getattr(self.translator, "_loaded", {}).keys()
        ]
        cached_repos: list[str] = []
        hf_cache = self._resolve_cache_dirs()
        for root in hf_cache:
            if root.is_dir():
                for entry in sorted(root.glob("models--*")):
                    cached_repos.append(entry.name.removeprefix("models--").replace("--", "/"))

        bundled_tts_dir = resolve_neutts_model_dir(self.config.models_dir)
        if bundled_tts_dir is not None:
            cached_repos.append(NEUTTS_DEFAULT_REPO)

        return {
            "profile": self.config.profile,
            "profiles_available": self.profile_registry.available_profile_ids(),
            "supported_languages": list(SUPPORTED_LANGUAGES),
            "whisper_models": list(AVAILABLE_WHISPER_MODELS),
            "active_whisper_model": self.config.whisper_model,
            "loaded": {
                **self.loaded_models(),
                "translator_loaded_pairs": loaded_pairs,
            },
            "cached_repos": sorted(set(cached_repos)),
            "models_dir": self.config.models_dir,
            "bundled_tts_dir": str(bundled_tts_dir) if bundled_tts_dir is not None else None,
        }

    def _resolve_cache_dirs(self) -> list[Path]:
        dirs: list[Path] = []
        if self.config.models_dir:
            base = Path(self.config.models_dir)
            dirs.extend([base, base / "whisper", base / "translation"])
        hf_home = os.environ.get("HF_HOME")
        if hf_home:
            dirs.append(Path(hf_home) / "hub")
        else:
            dirs.append(Path.home() / ".cache" / "huggingface" / "hub")
        return dirs

    def preload(self) -> None:
        """Eagerly load shared VAD, Whisper, and NeuTTS models on CPU."""
        self.vad._ensure_session()
        self.transcriber._ensure_model()
        self.voice_cloner._ensure_model()

    def close(self) -> None:
        if self._closed:
            return
        self._closed = True
        try:
            if hasattr(self.voice_cloner, "close"):
                self.voice_cloner.close()
            elif hasattr(self.voice_cloner, "unload"):
                self.voice_cloner.unload()
        finally:
            self._executor.shutdown(wait=True, cancel_futures=True)
