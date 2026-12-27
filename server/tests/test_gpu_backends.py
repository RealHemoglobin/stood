"""Unit tests for GPU backends (mocked, runnable in CI without GPU or CUDA extras)."""

from __future__ import annotations

import types

import numpy as np

from stood_dub.backends import STTBackend, TranslatorBackend
from stood_dub.gpu_stt import GPU_STT_BALANCED_REPO, GPUTranscriber, resolve_gpu_stt_snapshot
from stood_dub.gpu_translator import (
    GPU_TRANSLATOR_BALANCED_REPO,
    GPU_TRANSLATOR_QUALITY_REPO,
    GPUContextualTranslator,
    clean_llm_translation,
    resolve_gguf_model_path,
)


def test_gpu_backends_implement_protocols() -> None:
    stt = GPUTranscriber(model_repo=GPU_STT_BALANCED_REPO)
    translator = GPUContextualTranslator(model_repo=GPU_TRANSLATOR_QUALITY_REPO)

    assert isinstance(stt, STTBackend)
    assert isinstance(translator, TranslatorBackend)

    assert stt.device == "cuda" and not stt.is_loaded
    assert translator.device == "cuda" and not translator.is_loaded


def test_clean_llm_translation_strips_think_and_quotes() -> None:
    assert clean_llm_translation("<think>some reasoning\nmore</think>\nHola mundo.") == "Hola mundo."
    assert clean_llm_translation("<think>\n\n</think>  \"Buenos días\"  ") == "Buenos días"
    assert clean_llm_translation("“Qué tal”") == "Qué tal"
    assert clean_llm_translation("<think>unclosed reasoning") == ""


def test_gpu_stt_transcribe_and_unload(monkeypatch) -> None:
    released: list[bool] = []
    monkeypatch.setattr("stood_dub.gpu_stt.release_cuda_memory", lambda: released.append(True))

    class _FakeSeg:
        def __init__(self, text: str) -> None:
            self.text = text

    class _FakeInfo:
        language = "en"
        language_probability = 0.99

    class _FakeWhisper:
        def transcribe(self, audio, *, language=None, beam_size=5, vad_filter=False, condition_on_previous_text=False):
            return [_FakeSeg("Hello"), _FakeSeg("world.")], _FakeInfo()

    stt = GPUTranscriber(
        model_repo=GPU_STT_BALANCED_REPO,
        snapshot_resolver=lambda repo, d: "/fake/stt",
        model_factory=lambda path: _FakeWhisper(),
    )
    res = stt.transcribe(np.zeros(1600, dtype=np.float32), language="en")
    assert res.text == "Hello world."
    assert res.language == "en"
    assert stt.is_loaded is True

    assert stt.unload() is True
    assert stt.is_loaded is False
    assert released == [True]
    assert stt.unload() is False


def test_gpu_translator_context_window_and_unload(monkeypatch) -> None:
    released: list[bool] = []
    monkeypatch.setattr("stood_dub.gpu_translator.release_cuda_memory", lambda: released.append(True))
    captured_messages: list[list[dict[str, str]]] = []
    closed: list[bool] = []

    class _FakeLlama:
        def create_chat_completion(self, *, messages, temperature, max_tokens):
            captured_messages.append(messages)
            return {
                "choices": [
                    {"message": {"content": "<think>plan</think>\"Hola, amiga.\""}}
                ]
            }

        def close(self) -> None:
            closed.append(True)

    tr = GPUContextualTranslator(
        model_repo=GPU_TRANSLATOR_BALANCED_REPO,
        max_context_items=3,
        model_resolver=lambda repo, d: "/fake/model.gguf",
        model_factory=lambda path: _FakeLlama(),
    )
    out = tr.translate(
        "Hello, friend.",
        "en",
        "es",
        context=["L1", "L2", "L3", "L4"],
    )
    assert out == "Hola, amiga."
    assert "/no_think" in captured_messages[0][0]["content"]
    user_msg = captured_messages[0][1]["content"]
    assert "L1" not in user_msg
    assert "L2" in user_msg and "L3" in user_msg and "L4" in user_msg

    assert tr.unload() is True
    assert closed == [True]
    assert released == [True]
    assert tr.is_loaded is False


def test_gpu_resolvers_enforce_token_false(monkeypatch) -> None:
    calls: list[dict[str, object]] = []

    def fake_snapshot_download(**kwargs):
        calls.append({"fn": "snapshot_download", **kwargs})
        return "/fake/snapshot"

    def fake_hf_hub_download(**kwargs):
        calls.append({"fn": "hf_hub_download", **kwargs})
        return f"/fake/{kwargs['filename']}"

    fake_hub = types.SimpleNamespace(
        snapshot_download=fake_snapshot_download,
        hf_hub_download=fake_hf_hub_download,
    )
    monkeypatch.setitem(__import__("sys").modules, "huggingface_hub", fake_hub)

    assert resolve_gpu_stt_snapshot(GPU_STT_BALANCED_REPO) == "/fake/snapshot"
    assert resolve_gguf_model_path(GPU_TRANSLATOR_BALANCED_REPO).endswith("Qwen3-4B-Q4_K_M.gguf")
    assert resolve_gguf_model_path(GPU_TRANSLATOR_QUALITY_REPO).endswith("00001-of-00002.gguf")

    assert len(calls) >= 4
    for call in calls:
        assert call["token"] is False
