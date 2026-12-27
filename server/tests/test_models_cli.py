"""Offline unit tests for the `stood-dub-models` CLI helper."""

from __future__ import annotations

import json

from stood_dub.models_cli import (
    EXIT_BAD_ARGS,
    EXIT_ERROR,
    EXIT_HF_AUTH_REQUIRED,
    EXIT_OK,
    NEUTTS_REPO,
    run_models_cli,
)


def test_check_only_json_output(capsys):
    code = run_models_cli(["--check-only", "--json", "--whisper-model", "base"])
    assert code == EXIT_OK
    out = capsys.readouterr().out
    data = json.loads(out)
    assert data["ok"] is True
    assert data["models"]["whisper"]["model_size"] == "base"
    assert data["models"]["tts"]["repo_id"] == NEUTTS_REPO
    assert data["models"]["translation"][0]["pair"] == "en->es"
    assert isinstance(data["cpu_count"], int) and data["cpu_count"] >= 1


def test_download_all_default_stages():
    calls: list[tuple[str, object]] = []

    def fake_tts(repo_id: str) -> str:
        calls.append(("tts", repo_id))
        return "/tmp/tts"

    def fake_whisper(model_size: str, models_dir) -> str:
        calls.append(("whisper", model_size))
        return f"Systran/faster-whisper-{model_size}"

    def fake_tr(repo_id: str, models_dir) -> str:
        calls.append(("tr", repo_id))
        return "/tmp/tr"

    code = run_models_cli(
        ["--whisper-model", "small", "--lang-pair", "en:es"],
        download_tts=fake_tts,
        download_whisper=fake_whisper,
        download_translation=fake_tr,
    )
    assert code == EXIT_OK
    assert calls == [
        ("tts", NEUTTS_REPO),
        ("whisper", "small"),
        ("tr", "michaelfeil/ct2fast-opus-mt-en-es"),
    ]


def test_download_skips_flags():
    calls: list[str] = []

    code = run_models_cli(
        ["--skip-tts", "--skip-whisper", "--no-translation-pair"],
        download_tts=lambda repo: calls.append("tts") or "",
        download_whisper=lambda size, d: calls.append("whisper") or "",
        download_translation=lambda repo, d: calls.append("tr") or "",
    )
    assert code == EXIT_OK
    assert calls == []


def test_hf_auth_error_returns_specific_exit_code(capsys):
    class GatedRepoError(RuntimeError):
        pass

    def failing_tts(repo_id: str) -> str:
        raise GatedRepoError("401 Client Error: Access to model neuphonic/neutts-mini-1 is restricted.")

    code = run_models_cli(
        ["--skip-whisper", "--no-translation-pair"],
        download_tts=failing_tts,
    )
    assert code == EXIT_HF_AUTH_REQUIRED
    err = capsys.readouterr().err
    assert "huggingface.co/neuphonic/neutts-mini-1" in err
    assert "HF_TOKEN" in err


def test_invalid_lang_pair_returns_bad_args():
    code = run_models_cli(["--lang-pair", "invalidpair"])
    assert code == EXIT_BAD_ARGS


def test_download_error_returns_generic_error():
    def boom(size: str, models_dir) -> str:
        raise RuntimeError("network timeout")

    code = run_models_cli(
        ["--skip-tts", "--no-translation-pair"],
        download_whisper=boom,
    )
    assert code == EXIT_ERROR


def test_bundled_neutts_dir_is_detected_and_skips_hf_download(tmp_path, monkeypatch, capsys):
    from stood_dub.tts import LocalVoiceCloner, NEUTTS_REQUIRED_FILES, resolve_neutts_model_dir

    neutts_dir = tmp_path / "models" / "neutts"
    neutts_dir.mkdir(parents=True)
    for fname in NEUTTS_REQUIRED_FILES:
        (neutts_dir / fname).write_bytes(b"gguf")

    monkeypatch.setenv("STOOD_DUB_NEUTTS_DIR", str(neutts_dir))
    assert resolve_neutts_model_dir() == neutts_dir

    cloner = LocalVoiceCloner()
    assert cloner.resolve_backbone_source() == str(neutts_dir)

    code = run_models_cli(["--check-only", "--json"])
    assert code == EXIT_OK
    report = json.loads(capsys.readouterr().out)
    assert report["models"]["tts"]["cached"] is True
    assert report["models"]["tts"]["bundled"] is True
    assert report["models"]["tts"]["local_dir"] == str(neutts_dir)

    code_dl = run_models_cli(["--skip-whisper", "--no-translation-pair", "--json"])
    assert code_dl == EXIT_OK
    dl_report = json.loads(capsys.readouterr().out)
    assert dl_report["ok"] is True
    assert dl_report["downloaded"]["tts"] == str(neutts_dir)


def test_gpu_profile_check_and_anonymous_download(capsys):
    for profile, expected_tr in (
        ("gpu-balanced", "Qwen/Qwen3-4B-GGUF"),
        ("gpu-quality", "Qwen/Qwen2.5-7B-Instruct-GGUF"),
    ):
        code = run_models_cli(["--profile", profile, "--check", "--json"])
        assert code == EXIT_OK
        report = json.loads(capsys.readouterr().out)
        assert report["ok"] is True
        assert report["profile"] == profile
        assert report["hf_token_required"] is False
        assert report["models"]["translator"]["repo_id"] == expected_tr
        assert report["models"]["tts"]["repo_id"] == NEUTTS_REPO
        assert set(report["models"].keys()) == {"stt", "translator", "tts"}

    calls: list[tuple[str, str]] = []

    def fake_gpu_dl(repo_id: str, *, stage: str, allow_patterns, models_dir):
        calls.append((stage, repo_id))
        return f"/fake/{stage}"

    def fake_tts_dl(repo_id: str):
        calls.append(("tts", repo_id))
        return "/fake/tts"

    code_dl = run_models_cli(
        ["--profile", "gpu-quality", "--json"],
        download_gpu_repo=fake_gpu_dl,
        download_tts=fake_tts_dl,
    )
    assert code_dl == EXIT_OK
    dl_data = json.loads(capsys.readouterr().out)
    assert dl_data["ok"] is True
    assert [c[0] for c in calls] == ["stt", "translator", "tts"]
    assert dl_data["downloaded"]["translator"] == "Qwen/Qwen2.5-7B-Instruct-GGUF"
