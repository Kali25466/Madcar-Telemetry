                      
"""Create a deterministic evidence report for telemetry and race captures."""

from __future__ import annotations

import argparse
import json
from collections import Counter
from pathlib import Path

from photon_race_events import extract as extract_events
from telemetry_forensics import analyze as analyze_telemetry


def race_evidence(events: list[dict]) -> dict:
    by_code = Counter(event["eventCode"] for event in events)
    directions = Counter(event["direction"] for event in events)
    lap_values = [
        event["value"] for event in events if event["eventCode"] == 38
    ]
    monotonic = all(
        later >= earlier for earlier, later in zip(lap_values, lap_values[1:])
    )
    return {
        "eventCount": len(events),
        "eventCodes": dict(sorted(by_code.items())),
        "directions": dict(sorted(directions.items())),
        "lapEventValues": lap_values,
        "lapEventValuesMonotonic": monotonic if lap_values else None,
        "authoritativeEvidence": bool(lap_values),
        "status": (
            "race_events_observed"
            if events
            else "no_validated_race_events_observed"
        ),
    }


def audit(path: Path, port: int) -> dict:
    telemetry = analyze_telemetry(path)
    events = extract_events(path, port=port)
    return {
        "file": str(path),
        "telemetry": telemetry,
        "raceEvidence": race_evidence(events),
        "interpretation": {
            "captureMode": (
                "race_evidence_present"
                if events
                else "undetermined_without_race_events"
            ),
            "lapCountPolicy": (
                "event_values_are_authoritative_evidence; "
                "geometric_counts remain derived"
                if events
                else "do_not_emit_authoritative_lap_count"
            ),
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", nargs="+", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--port", type=int, default=5056)
    args = parser.parse_args()

    report = {
        "schemaVersion": 1,
        "telemetryPort": args.port,
        "captures": [audit(path, args.port) for path in args.inputs],
    }
    with args.output.open("w", encoding="utf-8") as stream:
        json.dump(report, stream, indent=2, sort_keys=True)
        stream.write("\n")

    total_events = sum(
        item["raceEvidence"]["eventCount"] for item in report["captures"]
    )
    print(
        f"audited {len(report['captures'])} captures; "
        f"{total_events} validated racing events"
    )


if __name__ == "__main__":
    main()
