"""Unit tests for the stood-dub CLI parser, execution, and JSON report export."""

import json
from pathlib import Path

import numpy as np

from stood_dub.audio import DecodedAudio, STT_SAMPLE_RATE, TTS_SAMPLE_RATE
from stood_dub.cli import build_parser, main
from stood_dub.pipeline import DubbingPipeline
from stood_dub.stt import TranscriptionResult
from stood_dub.tts import SynthesisResult
from stood_dub.vad import SpeechSegment


class _StubVAD:
    def detect(self, audio_16k, sample_rate=STT_SAMPLE_RATE):
        return [SpeechSegment(0.0, 5.2, np.ones(int(STT_SAMPLE_RATE * 5.2), dtype=np.float32) * 0.2)]


class _StubSTT:
    def transcribe_reference(self, audio_16k, *, language=None):
        return TranscriptionResult("Hello world", "en", 0.99, 0.1)

    def transcribe(self, audio_16k, *, language=None):
        return TranscriptionResult("Hello world", "en", 0.99, 0.1)


class _StubTranslator:
    def translate_with_timing(self, text, source_lang, target_lang):
        return "Hola mundo", 0.02


class _StubCloner:
    sample_rate = TTS_SAMPLE_RATE

    def prepare_reference(self, *args, **kwargs):
        return "speaker_ref", 0.1

    def synthesize(self, text, *, target_lang=None, speaker=None):
        return SynthesisResult(np.zeros(TTS_SAMPLE_RATE, dtype=np.float32), TTS_SAMPLE_RATE, 0.2)

    def close(self):
        pass


def test_cli_parser_defaults_and_options() -> None:
    parser = build_parser()
    args = parser.parse_args(
        [
            "clip.mp4",
            "--output",
            "out/es.wav",
            "--source-lang",
            "en",
            "--target-lang",
            "es",
            "--whisper-model",
            "small",
            "--ref-audio",
            "ref.wav",
            "--ref-text",
            "Hi there",
            "--report-json",
            "out/report.json",
            "--cpu-threads",
            "4",
            "--models-dir",
            "/tmp/models",
        ]
    )
    assert args.input_path == Path("clip.mp4")
    assert args.output == Path("out/es.wav")
    assert args.source_lang == "en"
    assert args.target_lang == "es"
    assert args.whisper_model == "small"
    assert args.ref_audio == Path("ref.wav")
    assert args.ref_text == "Hi there"
    assert args.report_json == Path("out/report.json")
    assert args.cpu_threads == 4
    assert args.models_dir == Path("/tmp/models")


def test_cli_main_exports_json_report(tmp_path: Path, capsys) -> None:
    out_wav = tmp_path / "dub.wav"
    report_path = tmp_path / "report.json"

    def factory(_args):
        return DubbingPipeline(
            vad=_StubVAD(),
            transcriber=_StubSTT(),
            translator=_StubTranslator(),
            voice_cloner=_StubCloner(),
            decoder=lambda _p: DecodedAudio(
                samples_16k=np.zeros(STT_SAMPLE_RATE * 6, dtype=np.float32),
                sample_rate_16k=STT_SAMPLE_RATE,
                samples_tts=np.zeros(TTS_SAMPLE_RATE * 6, dtype=np.float32),
                sample_rate_tts=TTS_SAMPLE_RATE,
                duration_s=6.0,
                source_sample_rate=TTS_SAMPLE_RATE,
            ),
        )

    code = main(
        [
            "input.wav",
            "--output",
            str(out_wav),
            "--source-lang",
            "en",
            "--target-lang",
            "es",
            "--report-json",
            str(report_path),
        ],
        pipeline_factory=factory,
    )
    assert code == 0
    assert out_wav.exists()
    assert report_path.exists()

    payload = json.loads(report_path.read_text(encoding="utf-8"))
    assert payload["source_lang"] == "en"
    assert payload["target_lang"] == "es"
    assert payload["latency_summary"]["count"] == 1
    assert payload["segments"][0]["translated_text"] == "Hola mundo"

    stdout = capsys.readouterr().out
    assert "Stood Dub Report" in stdout
    assert "decode" in stdout
    assert "tts" in stdout
