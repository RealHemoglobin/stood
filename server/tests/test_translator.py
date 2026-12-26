"""Unit tests for extensible CTranslate2 Opus-MT routing and translation."""

import pytest

from stood_dub.translator import (
    DEFAULT_MODEL_REGISTRY,
    SUPPORTED_LANGUAGES,
    LocalTranslator,
    UnsupportedLanguagePairError,
    normalize_lang,
    resolve_route,
)


class _FakePairModel:
    def __init__(self, tag: str) -> None:
        self.tag = tag

    def translate(self, text: str) -> str:
        return f"[{self.tag}:{text}]"


def test_all_nine_languages_have_en_routes() -> None:
    assert len(SUPPORTED_LANGUAGES) == 9
    for lang in SUPPORTED_LANGUAGES:
        if lang == "en":
            continue
        assert ("en", lang) in DEFAULT_MODEL_REGISTRY
        assert (lang, "en") in DEFAULT_MODEL_REGISTRY


def test_passthrough_when_source_equals_target() -> None:
    plan = resolve_route("es-ES", "es")
    assert plan.is_passthrough
    translator = LocalTranslator(model_loader=lambda pair, repo: _FakePairModel(f"{pair[0]}->{pair[1]}"))
    assert translator.translate("Hola mundo", "es-ES", "es") == "Hola mundo"


def test_direct_route_en_to_es_and_es_to_en() -> None:
    assert resolve_route("en", "es").hops == (("en", "es"),)
    assert resolve_route("es", "en").hops == (("es", "en"),)


def test_pivot_via_english_when_direct_missing() -> None:
    # ja -> ko has no direct Opus-MT model in DEFAULT_MODEL_REGISTRY
    plan = resolve_route("ja", "ko")
    assert plan.hops == (("ja", "en"), ("en", "ko"))

    loaded: list[tuple[str, str]] = []

    def loader(pair: tuple[str, str], repo_id: str):
        loaded.append(pair)
        return _FakePairModel(f"{pair[0]}->{pair[1]}")

    translator = LocalTranslator(model_loader=loader)
    out = translator.translate("こんにちは", "ja", "ko")
    assert out == "[en->ko:[ja->en:こんにちは]]"
    assert loaded == [("ja", "en"), ("en", "ko")]


def test_unsupported_language_raises() -> None:
    with pytest.raises(UnsupportedLanguagePairError):
        resolve_route("en", "xx")


def test_normalize_lang() -> None:
    assert normalize_lang("en-US") == "en"
    assert normalize_lang(" pt_BR ") == "pt"
