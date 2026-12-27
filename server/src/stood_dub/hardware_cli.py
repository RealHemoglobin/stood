"""CLI diagnostic tool (`stood-dub-hardware`) reporting detected hardware and profiles."""

from __future__ import annotations

import argparse
import json
import sys
from typing import Sequence

from stood_dub.hardware import detect_hardware
from stood_dub.profiles import get_default_profile_registry


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="stood-dub-hardware",
        description="Inspect local CPU, RAM, GPU/VRAM and recommended Stood Dub profile.",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="Emit stable JSON output suitable for scripts and installers.",
    )
    parser.add_argument(
        "--pretty",
        action="store_true",
        help="Pretty-print human-readable output (default when --json is omitted).",
    )
    parser.add_argument(
        "--refresh",
        action="store_true",
        help="Bypass cache and probe hardware directly.",
    )
    return parser


def _format_human(payload: dict) -> str:
    hw = payload["hardware"]
    cpu = hw["cpu"]
    mem = hw["memory"]
    gpus = hw["gpus"]
    lines = [
        "Stood Dub — Hardware Report",
        f"  OS:           {hw['os']}",
        f"  CPU:          {cpu['model']} ({cpu['cores']} cores, {cpu['architecture']})",
        f"  RAM:          {mem['total_gb']:.2f} GiB total"
        + (f" ({mem['available_gb']:.2f} GiB available)" if mem["available_gb"] is not None else ""),
        f"  CUDA:         {'yes' if hw['cuda_available'] else 'no'}",
    ]
    if gpus:
        lines.append("  GPUs:")
        for gpu in gpus:
            vram = f"{gpu['vram_total_mb']} MiB" if gpu["vram_total_mb"] is not None else "unknown VRAM"
            cuda_tag = "CUDA" if gpu["cuda_supported"] else "no CUDA"
            lines.append(f"    - {gpu['name']} [{gpu['vendor']}, {cuda_tag}, {vram}]")
    else:
        lines.append("  GPUs:         none detected")

    lines.append("")
    lines.append(f"Recommended profile: {payload['recommended_profile']}")
    lines.append(f"Reason: {payload['recommendation_reason']}")
    lines.append("")
    lines.append("Available profiles:")
    for profile in payload["profiles"]:
        status = "available" if profile["available"] else "unavailable"
        lat = profile["expected_latency_s"]
        lines.append(
            f"  - {profile['id']} ({status}) | VRAM >= {profile['requirements']['min_vram_gb']} GB "
            f"| latency ~{lat['min']}-{lat['max']} s"
        )
        if not profile["available"] and profile.get("unavailable_reason"):
            lines.append(f"      {profile['unavailable_reason']}")
    return "\n".join(lines)


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    report = detect_hardware(force_refresh=args.refresh)
    registry = get_default_profile_registry()

    payload = {
        "hardware": report.to_dict(),
        "recommended_profile": report.recommended_profile,
        "recommendation_reason": report.recommendation_reason,
        "profiles": registry.describe_all(),
    }

    if args.json:
        print(json.dumps(payload, indent=2, ensure_ascii=False))
    else:
        print(_format_human(payload))
    return 0


if __name__ == "__main__":
    sys.exit(main())
