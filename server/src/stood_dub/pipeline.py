"""Modular local CPU dubbing pipeline orchestrator with detailed latency metrics."""

from __future__ import annotations

import math
import time
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Callable

import numpy as np

from stood_dub.audio import (
    STT_SAMPLE_RATE,
    TTS_SAMPLE_RATE,
    DecodedAudio,
    assemble_segments,
    decode_media,
    write_wav,
)
from stood_dub.stt import LocalTranscriber
from stood_dub.translator import LocalTranslator, normalize_lang
from stood_dub.tts import LocalVoiceCloner
from stood_dub.vad import (
    SpeakerReference,
    SpeechSegment,
    VoiceActivityDetector,
    extract_speaker_reference,
)


@dataclass(slots=True)
class SegmentMetrics:
    """Timing and text metadata for a single dubbed speech segment."""

    index: int
    start_s: float
    end_s: float
    source_text: str
    translated_text: str
    detected_lang: str
    stt_s: float
    translate_s: float
    tts_s: float
    segment_total_s: float
    output_duration_s: float


@dataclass(slots=True)
class PipelineTimings:
    """Global stage timings across a dubbing run (seconds)."""

    decode_s: float = 0.0
    vad_s: float = 0.0
    ref_extract_s: float = 0.0
    stt_total_s: float = 0.0
    translate_total_s: float = 0.0
    tts_total_s: float = 0.0
    assemble_s: float = 0.0
    total_s: float = 0.0


@dataclass(slots=True)
class SegmentLatencySummary:
    """Aggregate per-segment latency statistics."""

    count: int
    mean_s: float
    p95_s: float
    max_s: float


@dataclass(slots=True)
class DubbingResult:
    """Complete result of running the local dubbing pipeline."""

    input_path: str
    output_path: str | None
    source_lang: str
    target_lang: str
    whisper_model: str
    ref_source: str
    ref_start_s: float
    ref_end_s: float
    ref_text: str
    input_duration_s: float
    output_duration_s: float
    sample_rate: int
    audio: np.ndarray = field(repr=False)
    timings: PipelineTimings = field(default_factory=PipelineTimings)
    latency_summary: SegmentLatencySummary = field(
        default_factory=lambda: SegmentLatencySummary(0, 0.0, 0.0, 0.0)
    )
    segments: list[SegmentMetrics] = field(default_factory=list)

    def to_report_dict(self) -> dict[str, object]:
        """Serialize metrics and segment metadata (excluding raw audio) to a dict."""
        return {
            "input_path": self.input_path,
            "output_path": self.output_path,
            "source_lang": self.source_lang,
            "target_lang": self.target_lang,
            "whisper_model": self.whisper_model,
            "ref_source": self.ref_source,
            "ref_start_s": round(self.ref_start_s, 3),
            "ref_end_s": round(self.ref_end_s, 3),
            "ref_text": self.ref_text,
            "input_duration_s": round(self.input_duration_s, 3),
            "output_duration_s": round(self.output_duration_s, 3),
            "sample_rate": self.sample_rate,
            "timings": {k: round(v, 4) for k, v in asdict(self.timings).items()},
            "latency_summary": {
                "count": self.latency_summary.count,
                "mean_s": round(self.latency_summary.mean_s, 4),
                "p95_s": round(self.latency_summary.p95_s, 4),
                "max_s": round(self.latency_summary.max_s, 4),
            },
            "segments": [
                {
                    **asdict(seg),
                    "start_s": round(seg.start_s, 3),
                    "end_s": round(seg.end_s, 3),
                    "stt_s": round(seg.stt_s, 4),
                    "translate_s": round(seg.translate_s, 4),
                    "tts_s": round(seg.tts_s, 4),
                    "segment_total_s": round(seg.segment_total_s, 4),
                    "output_duration_s": round(seg.output_duration_s, 3),
                }
                for seg in self.segments
            ],
        }


def _summarize_latencies(values: list[float]) -> SegmentLatencySummary:
    if not values:
        return SegmentLatencySummary(count=0, mean_s=0.0, p95_s=0.0, max_s=0.0)
    ordered = sorted(values)
    idx_p95 = min(len(ordered) - 1, max(0, math.ceil(0.95 * len(ordered)) - 1))
    return SegmentLatencySummary(
        count=len(ordered),
        mean_s=sum(ordered) / float(len(ordered)),
        p95_s=ordered[idx_p95],
        max_s=ordered[-1],
    )


class DubbingPipeline:
    """End-to-end CPU dubbing pipeline with injectable stages for testing and Phase 14 reuse."""

    def __init__(
        self,
        *,
        vad: VoiceActivityDetector | None = None,
        transcriber: LocalTranscriber | None = None,
        translator: LocalTranslator | None = None,
        voice_cloner: LocalVoiceCloner | None = None,
        decoder: Callable[[str | Path], DecodedAudio] | None = None,
        whisper_model: str = "small",
        cpu_threads: int = 0,
        models_dir: str | Path | None = None,
        ref_min_s: float = 5.0,
        ref_max_s: float = 10.0,
    ) -> None:
        self.whisper_model = whisper_model
        self.ref_min_s = ref_min_s
        self.ref_max_s = ref_max_s
        self._decoder = decoder or (
            lambda p: decode_media(p, target_tts_rate=TTS_SAMPLE_RATE)
        )
        self.vad = vad or VoiceActivityDetector(cpu_threads=max(1, cpu_threads or 1))
        self.transcriber = transcriber or LocalTranscriber(
            model_size=whisper_model,
            cpu_threads=cpu_threads,
            models_dir=models_dir,
        )
        self.translator = translator or LocalTranslator(
            models_dir=models_dir,
            cpu_threads=cpu_threads,
        )
        self.voice_cloner = voice_cloner or LocalVoiceCloner(
            n_threads=cpu_threads,
        )

    def _prepare_speaker_reference(
        self,
        segments: list[SpeechSegment],
        *,
        source_lang: str | None,
        ref_audio_path: str | Path | None,
        ref_text: str | None,
    ) -> tuple[str, float, float, str, float, str]:
        """Return (ref_source, start_s, end_s, ref_text, elapsed_s, ref_lang)."""
        t0 = time.perf_counter()

        if ref_audio_path is not None:
            ref_decoded = self._decoder(ref_audio_path)
            transcript = (ref_text or "").strip()
            ref_lang = source_lang or ""
            if not transcript:
                tr = self.transcriber.transcribe_reference(
                    ref_decoded.samples_16k, language=source_lang
                )
                transcript = tr.text
                if not ref_lang:
                    ref_lang = tr.language
            self.voice_cloner.prepare_reference(
                ref_decoded.samples_tts,
                transcript,
                sample_rate=ref_decoded.sample_rate_tts,
                language=normalize_lang(ref_lang or "en"),
            )
            return (
                "manual",
                0.0,
                ref_decoded.duration_s,
                transcript,
                time.perf_counter() - t0,
                normalize_lang(ref_lang or "en"),
            )

        speaker_ref: SpeakerReference = extract_speaker_reference(
            segments,
            sample_rate=STT_SAMPLE_RATE,
            min_duration_s=self.ref_min_s,
            max_duration_s=self.ref_max_s,
        )
        transcript = (ref_text or "").strip()
        ref_lang = source_lang or ""
        if not transcript:
            tr = self.transcriber.transcribe_reference(
                speaker_ref.audio_16k, language=source_lang
            )
            transcript = tr.text
            if not ref_lang:
                ref_lang = tr.language

        self.voice_cloner.prepare_reference(
            speaker_ref.audio_16k,
            transcript,
            sample_rate=STT_SAMPLE_RATE,
            language=normalize_lang(ref_lang or "en"),
        )
        return (
            "auto",
            speaker_ref.start_s,
            speaker_ref.end_s,
            transcript,
            time.perf_counter() - t0,
            normalize_lang(ref_lang or "en"),
        )

    def run(
        self,
        input_path: str | Path,
        *,
        output_path: str | Path | None = None,
        source_lang: str = "auto",
        target_lang: str = "es",
        ref_audio: str | Path | None = None,
        ref_text: str | None = None,
    ) -> DubbingResult:
        """Run the full dubbing pipeline on an audio or video file."""
        overall_start = time.perf_counter()
        timings = PipelineTimings()
        src_req = None if source_lang in ("", "auto") else normalize_lang(source_lang)
        tgt_lang = normalize_lang(target_lang)

        # 1. Decode
        t0 = time.perf_counter()
        decoded = self._decoder(input_path)
        timings.decode_s = time.perf_counter() - t0

        # 2. VAD segmentation
        t0 = time.perf_counter()
        speech_segments = self.vad.detect(decoded.samples_16k, sample_rate=STT_SAMPLE_RATE)
        timings.vad_s = time.perf_counter() - t0

        if not speech_segments:
            empty_audio = np.zeros(0, dtype=np.float32)
            saved_path = str(write_wav(output_path, empty_audio, TTS_SAMPLE_RATE)) if output_path else None
            timings.total_s = time.perf_counter() - overall_start
            return DubbingResult(
                input_path=str(input_path),
                output_path=saved_path,
                source_lang=src_req or "auto",
                target_lang=tgt_lang,
                whisper_model=self.whisper_model,
                ref_source="none",
                ref_start_s=0.0,
                ref_end_s=0.0,
                ref_text="",
                input_duration_s=decoded.duration_s,
                output_duration_s=0.0,
                sample_rate=TTS_SAMPLE_RATE,
                audio=empty_audio,
                timings=timings,
            )

        # 3. Speaker reference extraction & one-shot voice encoding
        (
            ref_source,
            ref_start_s,
            ref_end_s,
            resolved_ref_text,
            ref_elapsed_s,
            detected_ref_lang,
        ) = self._prepare_speaker_reference(
            speech_segments,
            source_lang=src_req,
            ref_audio_path=ref_audio,
            ref_text=ref_text,
        )
        timings.ref_extract_s = ref_elapsed_s

        # 4–6. STT -> Translate -> TTS per segment
        placed_segments: list[tuple[float, np.ndarray]] = []
        segment_metrics: list[SegmentMetrics] = []
        sample_rate_out = self.voice_cloner.sample_rate

        for idx, seg in enumerate(speech_segments):
            seg_t0 = time.perf_counter()

            stt_res = self.transcriber.transcribe(seg.audio_16k, language=src_req)
            timings.stt_total_s += stt_res.duration_s
            seg_src_lang = normalize_lang(stt_res.language or src_req or detected_ref_lang or "en")

            if not stt_res.text:
                continue

            translated_text, tr_elapsed = self.translator.translate_with_timing(
                stt_res.text,
                seg_src_lang,
                tgt_lang,
            )
            timings.translate_total_s += tr_elapsed

            if not translated_text:
                continue

            tts_res = self.voice_cloner.synthesize(
                translated_text,
                target_lang=tgt_lang,
            )
            timings.tts_total_s += tts_res.duration_s
            sample_rate_out = tts_res.sample_rate

            seg_total = time.perf_counter() - seg_t0
            out_dur = float(tts_res.audio.size) / float(sample_rate_out) if sample_rate_out else 0.0
            placed_segments.append((seg.start_s, tts_res.audio))
            segment_metrics.append(
                SegmentMetrics(
                    index=idx,
                    start_s=seg.start_s,
                    end_s=seg.end_s,
                    source_text=stt_res.text,
                    translated_text=translated_text,
                    detected_lang=seg_src_lang,
                    stt_s=stt_res.duration_s,
                    translate_s=tr_elapsed,
                    tts_s=tts_res.duration_s,
                    segment_total_s=seg_total,
                    output_duration_s=out_dur,
                )
            )

        # 7. Assemble final timeline
        t0 = time.perf_counter()
        assembled = assemble_segments(
            placed_segments,
            sample_rate=sample_rate_out,
            total_duration_s=decoded.duration_s,
        )
        saved_path: str | None = None
        if output_path is not None:
            saved_path = str(write_wav(output_path, assembled, sample_rate_out))
        timings.assemble_s = time.perf_counter() - t0
        timings.total_s = time.perf_counter() - overall_start

        output_duration_s = (
            float(assembled.size) / float(sample_rate_out) if sample_rate_out else 0.0
        )
        latency_summary = _summarize_latencies([m.segment_total_s for m in segment_metrics])

        return DubbingResult(
            input_path=str(input_path),
            output_path=saved_path,
            source_lang=src_req or detected_ref_lang or "auto",
            target_lang=tgt_lang,
            whisper_model=self.whisper_model,
            ref_source=ref_source,
            ref_start_s=ref_start_s,
            ref_end_s=ref_end_s,
            ref_text=resolved_ref_text,
            input_duration_s=decoded.duration_s,
            output_duration_s=output_duration_s,
            sample_rate=sample_rate_out,
            audio=assembled,
            timings=timings,
            latency_summary=latency_summary,
            segments=segment_metrics,
        )

    def close(self) -> None:
        self.voice_cloner.close()
