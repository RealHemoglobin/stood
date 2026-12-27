"""GPU contextual translation backend using llama-cpp-python (GGUF Q4_K_M on CUDA)."""

from __future__ import annotations

import re
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Sequence

from stood_dub.translator import normalize_lang
from stood_dub.vram import release_cuda_memory

GPU_TRANSLATOR_BALANCED_REPO = "Qwen/Qwen3-4B-GGUF"
GPU_TRANSLATOR_QUALITY_REPO = "Qwen/Qwen2.5-7B-Instruct-GGUF"

LANG_NAMES: dict[str, str] = {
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


@dataclass(frozen=True, slots=True)
class GGUFModelSpec:
    """Approved GGUF model specification for anonymous Hugging Face download."""

    repo_id: str
    filename: str
    extra_files: tuple[str, ...] = ()
    allow_patterns: tuple[str, ...] = ()
    is_qwen3: bool = False


APPROVED_GGUF_MODELS: dict[str, GGUFModelSpec] = {
    GPU_TRANSLATOR_BALANCED_REPO: GGUFModelSpec(
        repo_id=GPU_TRANSLATOR_BALANCED_REPO,
        filename="Qwen3-4B-Q4_K_M.gguf",
        allow_patterns=("*Q4_K_M*.gguf",),
        is_qwen3=True,
    ),
    GPU_TRANSLATOR_QUALITY_REPO: GGUFModelSpec(
        repo_id=GPU_TRANSLATOR_QUALITY_REPO,
        filename="qwen2.5-7b-instruct-q4_k_m-00001-of-00002.gguf",
        extra_files=("qwen2.5-7b-instruct-q4_k_m-00002-of-00002.gguf",),
        allow_patterns=("*q4_k_m*.gguf",),
        is_qwen3=False,
    ),
}

_THINK_BLOCK_RE = re.compile(r"<think>.*?</think>", flags=re.DOTALL | re.IGNORECASE)
_UNCLOSED_THINK_RE = re.compile(r"<think>.*$", flags=re.DOTALL | re.IGNORECASE)


def clean_llm_translation(text: str) -> str:
    """Strip Qwen3 ``<think>...</think>`` tags, extra whitespace, and wrapping quotes."""
    cleaned = _THINK_BLOCK_RE.sub("", text or "")
    cleaned = _UNCLOSED_THINK_RE.sub("", cleaned)
    cleaned = " ".join(cleaned.splitlines()).strip()
    cleaned = re.sub(r"\s{2,}", " ", cleaned)
    if len(cleaned) >= 2 and cleaned[0] in "\"'“”" and cleaned[-1] in "\"'“”":
        if (cleaned[0] == cleaned[-1]) or (cleaned[0] == "“" and cleaned[-1] == "”"):
            cleaned = cleaned[1:-1].strip()
    return cleaned


def resolve_gguf_model_path(
    model_repo: str,
    models_dir: Path | None = None,
) -> str:
    """Download/resolve approved GGUF model files anonymously (token=False)."""
    from huggingface_hub import hf_hub_download

    spec = APPROVED_GGUF_MODELS.get(model_repo)
    kwargs: dict[str, object] = {
        "repo_id": model_repo,
        "token": False,
    }
    if models_dir is not None:
        tr_dir = models_dir / "translation"
        tr_dir.mkdir(parents=True, exist_ok=True)
        kwargs["cache_dir"] = str(tr_dir)

    if spec is None:
        raise ValueError(
            f"Unsupported GGUF translation repo '{model_repo}'. "
            f"Expected one of {tuple(APPROVED_GGUF_MODELS.keys())}."
        )

    main_path = hf_hub_download(filename=spec.filename, **kwargs)
    for extra in spec.extra_files:
        hf_hub_download(filename=extra, **kwargs)
    return main_path


class GPUContextualTranslator:
    """Contextual dubbing translator powered by local GGUF LLM via llama-cpp-python."""

    def __init__(
        self,
        *,
        model_repo: str = GPU_TRANSLATOR_QUALITY_REPO,
        n_gpu_layers: int = -1,
        n_ctx: int = 2048,
        max_context_items: int = 5,
        temperature: float = 0.1,
        max_tokens: int = 256,
        models_dir: str | Path | None = None,
        model_factory: Callable[[str], object] | None = None,
        model_resolver: Callable[[str, Path | None], str] | None = None,
    ) -> None:
        self.model_repo = model_repo
        self.n_gpu_layers = n_gpu_layers
        self.n_ctx = n_ctx
        self.max_context_items = max(0, int(max_context_items))
        self.temperature = temperature
        self.max_tokens = max_tokens
        self.models_dir = Path(models_dir) if models_dir is not None else None
        self._model_factory = model_factory
        self._model_resolver = model_resolver or resolve_gguf_model_path
        self._model = None

        spec = APPROVED_GGUF_MODELS.get(model_repo)
        self._is_qwen3 = bool(spec.is_qwen3) if spec is not None else ("qwen3" in model_repo.lower())

    @property
    def device(self) -> str:
        return "cuda"

    @property
    def is_loaded(self) -> bool:
        return self._model is not None

    def _ensure_model(self):
        if self._model is None:
            model_path = self._model_resolver(self.model_repo, self.models_dir)
            if self._model_factory is not None:
                self._model = self._model_factory(model_path)
            else:
                from llama_cpp import Llama

                self._model = Llama(
                    model_path=model_path,
                    n_gpu_layers=self.n_gpu_layers,
                    n_ctx=self.n_ctx,
                    verbose=False,
                )
        return self._model

    def build_messages(
        self,
        text: str,
        source_lang: str,
        target_lang: str,
        *,
        context: Sequence[str] | None = None,
    ) -> list[dict[str, str]]:
        """Build deterministic system/user prompt messages with optional sliding context."""
        src = normalize_lang(source_lang)
        tgt = normalize_lang(target_lang)
        src_name = LANG_NAMES.get(src, src)
        tgt_name = LANG_NAMES.get(tgt, tgt)

        sys_msg = (
            f"You are a professional dubbing translator. Translate the user's {src_name} text "
            f"into natural, idiomatic {tgt_name} suitable for spoken voiceover. "
            f"Output ONLY the translation with no explanations, quotes, or extra notes."
        )
        if self._is_qwen3:
            sys_msg += " /no_think"

        ctx_lines = [line.strip() for line in (context or ()) if line and line.strip()]
        if self.max_context_items > 0 and ctx_lines:
            ctx_window = ctx_lines[-self.max_context_items :]
            ctx_block = "\n".join(ctx_window)
            user_msg = (
                f"Previous context (DO NOT translate, use only for tone, gender, and meaning):\n"
                f"{ctx_block}\n\n"
                f"Translate ONLY this line into {tgt_name}:\n{text.strip()}"
            )
        else:
            user_msg = f"Translate into {tgt_name}:\n{text.strip()}"

        return [
            {"role": "system", "content": sys_msg},
            {"role": "user", "content": user_msg},
        ]

    def translate_with_timing(
        self,
        text: str,
        source_lang: str,
        target_lang: str,
        *,
        context: Sequence[str] | None = None,
    ) -> tuple[str, float]:
        """Translate text directly between supported languages and return ``(text, elapsed_s)``."""
        cleaned = text.strip()
        if not cleaned:
            return "", 0.0

        src = normalize_lang(source_lang)
        tgt = normalize_lang(target_lang)
        if src == tgt:
            return cleaned, 0.0

        model = self._ensure_model()
        messages = self.build_messages(cleaned, src, tgt, context=context)

        t0 = time.perf_counter()
        response = model.create_chat_completion(
            messages=messages,
            temperature=self.temperature,
            max_tokens=self.max_tokens,
        )
        elapsed = time.perf_counter() - t0
        raw_content = response["choices"][0]["message"]["content"] or ""
        return clean_llm_translation(str(raw_content)), elapsed

    def translate(
        self,
        text: str,
        source_lang: str,
        target_lang: str,
        *,
        context: Sequence[str] | None = None,
    ) -> str:
        """Translate text directly between supported languages with optional session context."""
        translated, _ = self.translate_with_timing(
            text,
            source_lang,
            target_lang,
            context=context,
        )
        return translated

    def unload(self) -> bool:
        """Close the Llama instance, drop references, and release CUDA memory."""
        if self._model is None:
            return False
        model = self._model
        self._model = None
        if hasattr(model, "close"):
            try:
                model.close()
            except Exception:
                pass
        release_cuda_memory()
        return True
