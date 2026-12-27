"""Extensible local CPU translation using CTranslate2 + Opus-MT (ct2fast) + SentencePiece."""

from __future__ import annotations

import os
import re
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Sequence

SUPPORTED_LANGUAGES: tuple[str, ...] = (
    "en",
    "es",
    "fr",
    "de",
    "pt",
    "it",
    "zh",
    "ja",
    "ko",
)

# Direct preconverted CTranslate2 Opus-MT repositories verified on Hugging Face
# for all 9 NeuTTS Mini languages. Any non-English pair pivots automatically through "en".
DEFAULT_MODEL_REGISTRY: dict[tuple[str, str], str] = {
    ("en", "es"): "michaelfeil/ct2fast-opus-mt-en-es",
    ("es", "en"): "michaelfeil/ct2fast-opus-mt-es-en",
    ("en", "fr"): "michaelfeil/ct2fast-opus-mt-en-fr",
    ("fr", "en"): "michaelfeil/ct2fast-opus-mt-fr-en",
    ("en", "de"): "michaelfeil/ct2fast-opus-mt-en-de",
    ("de", "en"): "michaelfeil/ct2fast-opus-mt-de-en",
    ("en", "it"): "ooeoeo/opus-mt-en-it-ct2-float16",
    ("it", "en"): "ooeoeo/opus-mt-it-en-ct2-float16",
    ("en", "pt"): "ooeoeo/opus-mt-tc-big-en-pt-ct2-float16",
    ("pt", "en"): "ilsp/opus-mt-pt-en_ct2_ft-SciLake",
    ("en", "zh"): "ooeoeo/opus-mt-en-zh-ct2-float16",
    ("zh", "en"): "ooeoeo/opus-mt-zh-en-ct2-float16",
    ("en", "ja"): "craftwise/ct2-opus-mt-en-ja-int8",
    ("ja", "en"): "craftwise/ct2-opus-mt-ja-en-int8",
    ("en", "ko"): "ooeoeo/opus-mt-tc-big-en-ko-ct2-float16",
    ("ko", "en"): "ooeoeo/opus-mt-ko-en-ct2-float16",
}


class UnsupportedLanguagePairError(ValueError):
    """Raised when a translation pair cannot be routed directly or via English pivot."""


@dataclass(frozen=True, slots=True)
class TranslationPlan:
    """Sequence of model hops required to translate from source to target."""

    hops: tuple[tuple[str, str], ...]

    @property
    def is_passthrough(self) -> bool:
        return len(self.hops) == 0


_COMMON_ABBREVIATIONS = frozenset({
    "mr", "mrs", "ms", "dr", "prof", "sr", "sra", "srta", "st", "vs",
    "etc", "jr", "inc", "ltd", "co", "no", "fig", "vol", "al",
    "e.g", "i.e", "u.s", "u.k",
})

_SENTENCE_BOUNDARY_RE = re.compile(
    r"(?:(?<=[.!?])(?:\s+)|(?<=[。？！])\s*)"
)


def split_sentences(text: str) -> list[str]:
    """Split text into sentences while avoiding breaks on decimals or common abbreviations."""
    cleaned = re.sub(r"\s+", " ", text).strip()
    if not cleaned:
        return []

    raw_parts = _SENTENCE_BOUNDARY_RE.split(cleaned)
    sentences: list[str] = []

    for part in raw_parts:
        chunk = part.strip()
        if not chunk:
            continue
        if sentences:
            prev = sentences[-1]
            # Avoid splitting on decimals like "3. 14" (already wouldn't match without space)
            # or abbreviations like "Dr. Smith", "e.g. this", "J. R. R."
            if prev.endswith("."):
                last_token = prev.rsplit(" ", 1)[-1].rstrip(".").lower()
                if (
                    last_token in _COMMON_ABBREVIATIONS
                    or (len(last_token) == 1 and last_token.isalpha())
                ):
                    sentences[-1] = f"{prev} {chunk}"
                    continue
        sentences.append(chunk)

    return sentences


def normalize_lang(code: str) -> str:
    """Normalize a BCP-47 tag (e.g. 'en-US') to its 2-letter base code."""
    return code.strip().lower().split("-", 1)[0].split("_", 1)[0]


def resolve_route(
    source_lang: str,
    target_lang: str,
    registry: dict[tuple[str, str], str] | None = None,
) -> TranslationPlan:
    """Resolve a direct, passthrough, or English-pivoted translation plan."""
    reg = DEFAULT_MODEL_REGISTRY if registry is None else registry
    src = normalize_lang(source_lang)
    tgt = normalize_lang(target_lang)

    if src == tgt:
        return TranslationPlan(hops=())
    if (src, tgt) in reg:
        return TranslationPlan(hops=((src, tgt),))
    if src != "en" and tgt != "en" and (src, "en") in reg and ("en", tgt) in reg:
        return TranslationPlan(hops=((src, "en"), ("en", tgt)))

    raise UnsupportedLanguagePairError(
        f"No local Opus-MT route found for '{src}' -> '{tgt}'."
    )


class _CT2PairModel:
    """Native CTranslate2 + SentencePiece runner for a single Opus-MT pair."""

    def __init__(
        self,
        model_dir: Path,
        *,
        cpu_threads: int = 0,
        compute_type: str = "int8",
        beam_size: int = 2,
    ) -> None:
        import ctranslate2
        import sentencepiece as spm

        self._beam_size = beam_size
        self._translator = ctranslate2.Translator(
            str(model_dir),
            device="cpu",
            compute_type=compute_type,
            intra_threads=cpu_threads,
        )
        self._sp_src = spm.SentencePieceProcessor(model_file=str(model_dir / "source.spm"))
        self._sp_tgt = spm.SentencePieceProcessor(model_file=str(model_dir / "target.spm"))

    def translate(self, text: str) -> str:
        tokens = self._sp_src.encode(text, out_type=str) + ["</s>"]
        result = self._translator.translate_batch(
            [tokens],
            beam_size=self._beam_size,
            max_decoding_length=256,
        )[0]
        out_tokens = result.hypotheses[0]
        if "</s>" in out_tokens:
            out_tokens = out_tokens[: out_tokens.index("</s>")]
        return self._sp_tgt.decode(out_tokens).strip()


ModelLoader = Callable[[tuple[str, str], str], object]


class LocalTranslator:
    """Extensible CTranslate2 + Opus-MT translator with on-demand local caching."""

    def __init__(
        self,
        *,
        models_dir: str | Path | None = None,
        cpu_threads: int = 0,
        compute_type: str = "int8",
        beam_size: int = 2,
        registry: dict[tuple[str, str], str] | None = None,
        model_loader: ModelLoader | None = None,
    ) -> None:
        self.models_dir = Path(models_dir) if models_dir is not None else None
        self.cpu_threads = cpu_threads
        self.compute_type = compute_type
        self.beam_size = beam_size
        self.registry = dict(DEFAULT_MODEL_REGISTRY if registry is None else registry)
        self._model_loader = model_loader
        self._loaded: dict[tuple[str, str], object] = {}

    @property
    def device(self) -> str:
        return "cpu"

    @property
    def is_loaded(self) -> bool:
        return bool(self._loaded)

    def unload(self) -> bool:
        """Release all loaded translation pair models. Returns True if any were loaded."""
        if not self._loaded:
            return False
        self._loaded.clear()
        return True

    def plan(self, source_lang: str, target_lang: str) -> TranslationPlan:
        return resolve_route(source_lang, target_lang, self.registry)

    def _download_model(self, repo_id: str) -> Path:
        from stood_dub.hf_utils import safe_snapshot_download

        kwargs: dict[str, object] = {
            "repo_id": repo_id,
            "allow_patterns": [
                "model.bin",
                "config.json",
                "shared_vocabulary.txt",
                "shared_vocabulary.json",
                "source.spm",
                "target.spm",
                "vocab.json",
            ],
        }
        if self.models_dir is not None:
            cache_dir = self.models_dir / "translation"
            cache_dir.mkdir(parents=True, exist_ok=True)
            kwargs["cache_dir"] = str(cache_dir)
        if os.environ.get("HF_HUB_OFFLINE") in ("1", "true", "True"):
            kwargs["local_files_only"] = True

        return Path(safe_snapshot_download(**kwargs))

    def _get_pair_model(self, pair: tuple[str, str]):
        if pair not in self._loaded:
            repo_id = self.registry[pair]
            if self._model_loader is not None:
                self._loaded[pair] = self._model_loader(pair, repo_id)
            else:
                model_dir = self._download_model(repo_id)
                self._loaded[pair] = _CT2PairModel(
                    model_dir,
                    cpu_threads=self.cpu_threads,
                    compute_type=self.compute_type,
                    beam_size=self.beam_size,
                )
        return self._loaded[pair]

    def translate(
        self,
        text: str,
        source_lang: str,
        target_lang: str,
        *,
        context: Sequence[str] | None = None,
    ) -> str:
        """Translate text from source_lang to target_lang using local CTranslate2 models."""
        del context  # Reserved for contextual LLM translation backends.
        cleaned = text.strip()
        if not cleaned:
            return ""

        route = self.plan(source_lang, target_lang)
        if route.is_passthrough:
            return cleaned

        sentences = split_sentences(cleaned) or [cleaned]
        tgt_norm = normalize_lang(target_lang)
        joiner = "" if tgt_norm in ("zh", "ja") else " "

        translated_parts: list[str] = []
        for sentence in sentences:
            current = sentence
            for hop in route.hops:
                model = self._get_pair_model(hop)
                current = model.translate(current)
            piece = current.strip()
            if piece:
                translated_parts.append(piece)

        return joiner.join(translated_parts).strip()

    def translate_with_timing(
        self,
        text: str,
        source_lang: str,
        target_lang: str,
        *,
        context: Sequence[str] | None = None,
    ) -> tuple[str, float]:
        t0 = time.perf_counter()
        translated = self.translate(text, source_lang, target_lang, context=context)
        return translated, time.perf_counter() - t0
