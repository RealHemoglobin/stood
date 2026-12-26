"""Automated WebSocket streaming & soak-test client (`stood-dub-client`)."""

from __future__ import annotations

import argparse
import asyncio
import json
import math
import sys
import time
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Sequence
from urllib.parse import urlparse, urlunparse

import numpy as np

from stood_dub.audio import STT_SAMPLE_RATE, TTS_SAMPLE_RATE, decode_media, write_wav
from stood_dub.streaming_vad import float32_to_pcm16_bytes, pcm16_bytes_to_float32


@dataclass(slots=True)
class LatencyStats:
    count: int = 0
    mean_s: float = 0.0
    p50_s: float = 0.0
    p95_s: float = 0.0
    max_s: float = 0.0


@dataclass(slots=True)
class SoakReport:
    url: str
    input_path: str
    source_lang: str
    target_lang: str
    duration_requested_s: float
    duration_elapsed_s: float
    realtime: bool
    chunk_ms: int
    chunks_sent: int = 0
    bytes_sent: int = 0
    reference_ready_events: int = 0
    reference_ready_at_s: float | None = None
    segments_received: int = 0
    audio_frames_received: int = 0
    bytes_received: int = 0
    queue_drops: int = 0
    errors: list[str] = field(default_factory=list)
    latency_s: LatencyStats = field(default_factory=LatencyStats)
    rss_initial_mb: float | None = None
    rss_peak_mb: float | None = None
    rss_final_mb: float | None = None
    rss_delta_mb: float | None = None
    rss_samples: list[dict[str, float]] = field(default_factory=list)
    output_path: str | None = None

    def to_dict(self) -> dict[str, object]:
        return asdict(self)


def _summarize(values: list[float]) -> LatencyStats:
    if not values:
        return LatencyStats()
    ordered = sorted(values)
    n = len(ordered)
    p50_idx = min(n - 1, max(0, math.ceil(0.50 * n) - 1))
    p95_idx = min(n - 1, max(0, math.ceil(0.95 * n) - 1))
    return LatencyStats(
        count=n,
        mean_s=round(sum(ordered) / float(n), 4),
        p50_s=round(ordered[p50_idx], 4),
        p95_s=round(ordered[p95_idx], 4),
        max_s=round(ordered[-1], 4),
    )


def _health_url_from_ws(ws_url: str) -> str:
    parsed = urlparse(ws_url)
    scheme = "https" if parsed.scheme == "wss" else "http"
    return urlunparse((scheme, parsed.netloc, "/health", "", "", ""))


def _fetch_rss_mb(health_url: str) -> float | None:
    import urllib.request

    try:
        with urllib.request.urlopen(health_url, timeout=3.0) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            val = data.get("rss_mb")
            return float(val) if val is not None else None
    except Exception:
        return None


async def run_stream_client(
    input_path: str | Path,
    *,
    ws_url: str = "ws://127.0.0.1:8765/ws/dub",
    source_lang: str = "en",
    target_lang: str = "es",
    duration_s: float = 60.0,
    chunk_ms: int = 100,
    realtime: bool = True,
    health_interval_s: float = 10.0,
    output_path: str | Path | None = None,
) -> SoakReport:
    """Stream an audio/video file in a loop over WebSocket and collect stability metrics."""
    import websockets

    decoded = decode_media(input_path, target_tts_rate=TTS_SAMPLE_RATE)
    pcm_all = float32_to_pcm16_bytes(decoded.samples_16k)
    bytes_per_sample = 2
    chunk_samples = max(1, int(round(STT_SAMPLE_RATE * (chunk_ms / 1000.0))))
    chunk_bytes = chunk_samples * bytes_per_sample

    # Append a tiny pause between loops so Silero VAD sees a clean phrase boundary.
    loop_gap = bytes(int(round(0.6 * STT_SAMPLE_RATE)) * bytes_per_sample)
    loop_stream = pcm_all + loop_gap

    health_url = _health_url_from_ws(ws_url)
    report = SoakReport(
        url=ws_url,
        input_path=str(input_path),
        source_lang=source_lang,
        target_lang=target_lang,
        duration_requested_s=duration_s,
        duration_elapsed_s=0.0,
        realtime=realtime,
        chunk_ms=chunk_ms,
        output_path=str(output_path) if output_path else None,
    )

    latencies: list[float] = []
    out_audio_chunks: list[np.ndarray] = []
    out_sample_rate = TTS_SAMPLE_RATE
    rss_values: list[float] = []

    def sample_rss(elapsed: float) -> None:
        rss = _fetch_rss_mb(health_url)
        if rss is not None:
            rss_values.append(rss)
            report.rss_samples.append({"t_s": round(elapsed, 2), "rss_mb": round(rss, 2)})

    t_start = time.monotonic()
    sample_rss(0.0)
    if rss_values:
        report.rss_initial_mb = rss_values[0]

    stop_receiving = asyncio.Event()
    last_rss_time = t_start

    async with websockets.connect(
        ws_url,
        max_size=16 * 1024 * 1024,
        ping_interval=20,
        ping_timeout=20,
    ) as ws:
        await ws.send(
            json.dumps({
                "type": "start",
                "source_lang": source_lang,
                "target_lang": target_lang,
            })
        )

        async def receiver() -> None:
            nonlocal out_sample_rate
            try:
                async for msg in ws:
                    if isinstance(msg, bytes):
                        report.audio_frames_received += 1
                        report.bytes_received += len(msg)
                        if output_path is not None:
                            out_audio_chunks.append(pcm16_bytes_to_float32(msg))
                        continue

                    try:
                        data = json.loads(msg)
                    except Exception as exc:
                        report.errors.append(f"invalid_json: {exc}")
                        continue

                    mtype = data.get("type")
                    if mtype == "ready":
                        out_sample_rate = int(data.get("output_sample_rate", out_sample_rate))
                    elif mtype == "reference_ready":
                        report.reference_ready_events += 1
                        if report.reference_ready_at_s is None:
                            report.reference_ready_at_s = round(time.monotonic() - t_start, 3)
                    elif mtype == "segment":
                        report.segments_received += 1
                        if "total_s" in data:
                            latencies.append(float(data["total_s"]))
                        if "sample_rate" in data:
                            out_sample_rate = int(data["sample_rate"])
                        print(
                            f"  [seg {data.get('segment_index')}] "
                            f"total={data.get('total_s', 0):.3f}s "
                            f"(stt={data.get('stt_s', 0):.3f}s "
                            f"tr={data.get('translate_s', 0):.3f}s "
                            f"tts={data.get('tts_s', 0):.3f}s) | "
                            f"{data.get('source_text', '')!r} -> {data.get('translated_text', '')!r}",
                            flush=True,
                        )
                    elif mtype == "status":
                        state = data.get("state")
                        if state == "queue_drop":
                            report.queue_drops += 1
                        elif state == "stopped":
                            break
                    elif mtype == "error":
                        report.errors.append(f"{data.get('code')}: {data.get('message')}")
            except websockets.ConnectionClosed:
                if not stop_receiving.is_set():
                    report.errors.append("connection_closed_unexpectedly")

        recv_task = asyncio.create_task(receiver())

        cursor = 0
        next_deadline = time.monotonic()
        chunk_interval_s = chunk_ms / 1000.0
        try:
            while (time.monotonic() - t_start) < duration_s:
                if cursor >= len(loop_stream):
                    cursor = 0
                end = cursor + chunk_bytes
                if end <= len(loop_stream):
                    payload = loop_stream[cursor:end]
                    cursor = end
                else:
                    wrap = end - len(loop_stream)
                    payload = loop_stream[cursor:] + loop_stream[:wrap]
                    cursor = wrap

                await ws.send(payload)
                report.chunks_sent += 1
                report.bytes_sent += len(payload)

                now = time.monotonic()
                if now - last_rss_time >= health_interval_s:
                    sample_rss(now - t_start)
                    last_rss_time = now

                if realtime:
                    next_deadline += chunk_interval_s
                    sleep_for = next_deadline - time.monotonic()
                    if sleep_for > 0:
                        await asyncio.sleep(sleep_for)
                    else:
                        await asyncio.sleep(0)
                else:
                    await asyncio.sleep(0)

            stop_receiving.set()
            await ws.send(json.dumps({"type": "flush", "wait": True}))
            await asyncio.sleep(0.5)
            await ws.send(json.dumps({"type": "stop"}))
            await asyncio.wait_for(recv_task, timeout=15.0)
        except asyncio.TimeoutError:
            recv_task.cancel()
        finally:
            if not recv_task.done():
                recv_task.cancel()
                try:
                    await recv_task
                except (asyncio.CancelledError, Exception):
                    pass

    elapsed = time.monotonic() - t_start
    report.duration_elapsed_s = round(elapsed, 3)
    sample_rss(elapsed)

    report.latency_s = _summarize(latencies)
    if rss_values:
        report.rss_peak_mb = round(max(rss_values), 2)
        report.rss_final_mb = round(rss_values[-1], 2)
        if report.rss_initial_mb is not None:
            report.rss_delta_mb = round(report.rss_final_mb - report.rss_initial_mb, 2)

    if output_path is not None and out_audio_chunks:
        gap_out = np.zeros(int(round(0.05 * out_sample_rate)), dtype=np.float32)
        joined: list[np.ndarray] = []
        for idx, arr in enumerate(out_audio_chunks):
            if idx > 0 and arr.size > 0:
                joined.append(gap_out)
            if arr.size > 0:
                joined.append(arr)
        if joined:
            write_wav(output_path, np.concatenate(joined, axis=0), out_sample_rate)

    return report


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="stood-dub-client",
        description="Automated WebSocket streaming & soak-test client for Stood Dub server.",
    )
    parser.add_argument("input_path", help="Audio or video file to stream in a loop.")
    parser.add_argument(
        "--url",
        default="ws://127.0.0.1:8765/ws/dub",
        help="WebSocket endpoint URL (default: ws://127.0.0.1:8765/ws/dub).",
    )
    parser.add_argument("--source-lang", default="en", help="Source language (default: en).")
    parser.add_argument("--target-lang", default="es", help="Target language (default: es).")
    parser.add_argument(
        "--duration",
        type=float,
        default=60.0,
        help="Total stream duration in seconds (default: 60; use 600 for 10m soak test).",
    )
    parser.add_argument(
        "--chunk-ms",
        type=int,
        default=100,
        help="PCM16 chunk duration in ms (default: 100).",
    )
    parser.add_argument(
        "--realtime",
        action=argparse.BooleanOptionalAction,
        default=True,
        help="Pace sending at 1x real time (default: enabled).",
    )
    parser.add_argument(
        "--health-interval",
        type=float,
        default=10.0,
        help="Interval in seconds between GET /health RSS samples (default: 10).",
    )
    parser.add_argument(
        "--output",
        default=None,
        help="Optional WAV output path to concatenate received dubbed audio.",
    )
    parser.add_argument(
        "--report-json",
        default=None,
        help="Optional JSON report path with latencies, queue drops, and RSS samples.",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    print(
        f"Streaming '{args.input_path}' -> {args.url} "
        f"({args.source_lang}->{args.target_lang}, duration={args.duration}s, "
        f"realtime={args.realtime})",
        flush=True,
    )
    report = asyncio.run(
        run_stream_client(
            args.input_path,
            ws_url=args.url,
            source_lang=args.source_lang,
            target_lang=args.target_lang,
            duration_s=args.duration,
            chunk_ms=args.chunk_ms,
            realtime=args.realtime,
            health_interval_s=args.health_interval,
            output_path=args.output,
        )
    )

    if args.report_json:
        out = Path(args.report_json)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(json.dumps(report.to_dict(), indent=2, ensure_ascii=False), encoding="utf-8")

    print("\n--- Stream Stability Summary ---")
    print(f"Elapsed:       {report.duration_elapsed_s:.2f} s")
    print(f"Chunks sent:   {report.chunks_sent} ({report.bytes_sent} bytes)")
    print(f"Ref ready at:  {report.reference_ready_at_s} s (events={report.reference_ready_events})")
    print(f"Segments recv: {report.segments_received} ({report.bytes_received} bytes)")
    print(
        f"Latency (s):   mean={report.latency_s.mean_s:.3f} "
        f"p50={report.latency_s.p50_s:.3f} "
        f"p95={report.latency_s.p95_s:.3f} "
        f"max={report.latency_s.max_s:.3f}"
    )
    print(f"Queue drops:   {report.queue_drops}")
    print(f"Errors:        {len(report.errors)}")
    if report.rss_initial_mb is not None:
        print(
            f"Server RSS:    initial={report.rss_initial_mb:.1f} MiB, "
            f"peak={report.rss_peak_mb:.1f} MiB, "
            f"final={report.rss_final_mb:.1f} MiB "
            f"(delta={report.rss_delta_mb:+.1f} MiB)"
        )
    if args.output:
        print(f"Saved WAV:     {args.output}")
    if args.report_json:
        print(f"Saved report:  {args.report_json}")

    return 0 if not report.errors else 1


if __name__ == "__main__":
    sys.exit(main())
