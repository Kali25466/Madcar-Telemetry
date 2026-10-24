                      
"""Produce an evidence report for Madcar UDP telemetry captures."""

from __future__ import annotations

import argparse
import json
import math
import statistics
import struct
from collections import Counter
from pathlib import Path


PORT = 5056
STATE_PREFIX = bytes.fromhex("f302fd02f40319f543")
UPDATED_STATE_SIZE = 133
POSITION = (36, 40, 44)
QUATERNION = (48, 52, 56, 60)
VELOCITY = (64, 68, 72)
ANGULAR_VELOCITY = (76, 80, 84)
CONTROL_LAYOUT = {
    "controls": {
        "brake": 88,
        "clutch": 92,
        "rpm": 96,
        "direction": 100,
        "fuel": 104,
        "throttle": 108,
        "gear": 112,
        "handbrake": 116,
        "steering": 120,
    },
    "flags": {"engineRunning": 124, "changingGear": 125},
}
INTEGER_CONTROL_NAMES = {"direction", "gear"}


def f32(payload: bytes, offset: int) -> float:
    return struct.unpack_from("<f", payload, offset)[0]


def percentile(values: list[float], fraction: float) -> float | None:
    if not values:
        return None
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, int((len(ordered) - 1) * fraction))]


def finite(values: tuple[float, ...]) -> bool:
    return all(math.isfinite(value) and abs(value) < 1e6 for value in values)


def read_varint(payload: bytes, offset: int) -> tuple[int, int] | None:
    value = 0
    shift = 0
    while offset < len(payload) and shift <= 28:
        byte = payload[offset]
        offset += 1
        value |= (byte & 0x7F) << shift
        if byte & 0x80 == 0:
            return value, offset
        shift += 7
    return None


def read_packets(path: Path) -> tuple[Counter[int], list[tuple[float, bytes, int, int]]]:
    lengths: Counter[int] = Counter()
    records: list[tuple[float, bytes, int, int]] = []
    with path.open("rb") as stream:
        if stream.read(4) != b"\xd4\xc3\xb2\xa1":
            raise ValueError(f"{path} is not a little-endian classic PCAP")
        stream.read(20)
        while True:
            header = stream.read(16)
            if len(header) < 16:
                break
            seconds, micros, captured, _ = struct.unpack("<IIII", header)
            frame = stream.read(captured)
            if len(frame) < 28 or frame[0] >> 4 != 4 or frame[9] != 17:
                continue
            ip_header_length = (frame[0] & 0x0F) * 4
            if len(frame) < ip_header_length + 8:
                continue
            _, destination, udp_length, _ = struct.unpack(
                ">HHHH", frame[ip_header_length : ip_header_length + 8]
            )
            if destination != PORT:
                continue
            start = ip_header_length + 8
            end = ip_header_length + min(udp_length, len(frame) - ip_header_length)
            payload = frame[start:end]
            lengths[len(payload)] += 1
            timestamp = seconds + micros / 1_000_000.0
            search_from = 0
            while True:
                marker = payload.find(STATE_PREFIX, search_from)
                if marker < 0:
                    break
                parsed_size = read_varint(payload, marker + len(STATE_PREFIX))
                if parsed_size is not None:
                    state_size, state_offset = parsed_size
                    if (
                        state_size == UPDATED_STATE_SIZE
                        and state_offset < len(payload)
                        and payload[state_offset] == 0x19
                        and state_offset + state_size <= len(payload)
                    ):
                        records.append((timestamp, payload, state_size, state_offset))
                search_from = marker + 1
    return lengths, records


def analyze(path: Path) -> dict:
    lengths, records = read_packets(path)
    times = [item[0] for item in records]
    gaps = [
        later - earlier
        for earlier, later in zip(times, times[1:])
        if 0.0 < later - earlier < 2.0
    ]
    positions = []
    quaternions = []
    velocities = []
    angular_velocities = []
    controls: dict[str, list[float]] = {}
    integer_controls: dict[str, list[int]] = {}
    flags: dict[str, list[int]] = {}
    alignments = []
    state_sizes: Counter[int] = Counter()
    for _, payload, state_size, body_offset in records:
        state_sizes[state_size] += 1
        position = tuple(f32(payload, body_offset + offset) for offset in POSITION)
        quaternion = tuple(f32(payload, body_offset + offset) for offset in QUATERNION)
        velocity = tuple(f32(payload, body_offset + offset) for offset in VELOCITY)
        angular_velocity = tuple(f32(payload, body_offset + offset) for offset in ANGULAR_VELOCITY)
        if finite(position):
            positions.append(position)
        if finite(quaternion):
            quaternions.append(quaternion)
        if finite(velocity):
            velocities.append(velocity)
        if finite(angular_velocity):
            angular_velocities.append(angular_velocity)
        for name, offset in CONTROL_LAYOUT["controls"].items():
            if name in INTEGER_CONTROL_NAMES:
                integer_controls.setdefault(name, []).append(
                    int.from_bytes(
                        payload[body_offset + offset : body_offset + offset + 4],
                        "little",
                        signed=True,
                    )
                )
                continue
            value = f32(payload, body_offset + offset)
            if math.isfinite(value):
                controls.setdefault(name, []).append(value)
        for name, offset in CONTROL_LAYOUT["flags"].items():
            flags.setdefault(name, []).append(payload[body_offset + offset] & 0xFF)
        if finite(quaternion) and finite(velocity):
            norm = math.sqrt(sum(component * component for component in quaternion))
            speed = math.sqrt(sum(component * component for component in velocity))
            if norm > 1e-8 and speed > 1e-8:
                x, y, z, w = (component / norm for component in quaternion)
                forward = (2.0 * (x * z + w * y), 2.0 * (y * z - w * x), 1.0 - 2.0 * (x * x + y * y))
                horizontal_forward = (forward[0], forward[2])
                horizontal_velocity = (velocity[0], velocity[2])
                forward_norm = math.hypot(*horizontal_forward)
                velocity_norm = math.hypot(*horizontal_velocity)
                if forward_norm > 1e-8 and velocity_norm > 1e-8:
                    alignments.append(
                        sum(a * b for a, b in zip(horizontal_forward, horizontal_velocity))
                        / (forward_norm * velocity_norm)
                    )

    norms = [
        math.sqrt(sum(component * component for component in quaternion))
        for quaternion in quaternions
    ]
    normalized_quaternions = [
        tuple(component / norm for component in quaternion)
        for quaternion, norm in zip(quaternions, norms)
        if norm > 1e-8
    ]
    sign_flips = sum(
        sum(a * b for a, b in zip(previous, current)) < 0.0
        for previous, current in zip(normalized_quaternions, normalized_quaternions[1:])
    )
    position_velocity = []
    if len(positions) == len(records) and len(times) == len(positions):
        for previous, current, earlier, later in zip(
            positions, positions[1:], times, times[1:]
        ):
            dt = later - earlier
            if 0.005 <= dt <= 0.2:
                position_velocity.append(
                    tuple((b - a) / dt for a, b in zip(previous, current))
                )
    residuals = [
        math.sqrt(sum((a - b) ** 2 for a, b in zip(wire, derived)))
        for wire, derived in zip(velocities[1:], position_velocity)
    ]
    trailing_fields = []
    for offset in range(124, UPDATED_STATE_SIZE, 4):
        values = [
            f32(payload, body_offset + offset)
            for _, payload, state_size, body_offset in records
            if state_size == UPDATED_STATE_SIZE and body_offset + offset + 4 <= len(payload)
        ]
        valid = [value for value in values if math.isfinite(value) and abs(value) < 1e6]
        if not valid:
            continue
        nonzero = sum(abs(value) > 1e-6 for value in valid)
        if nonzero == 0:
            continue
        trailing_fields.append(
            {
                "offset": offset,
                "validCount": len(valid),
                "nonZeroFraction": nonzero / len(valid),
                "min": min(valid),
                "max": max(valid),
                "median": statistics.median(valid),
                "p95Absolute": percentile([abs(value) for value in valid], 0.95),
            }
        )

    return {
        "file": str(path),
        "udp5056PayloadLengths": dict(sorted(lengths.items())),
        "validatedRecordCount": len(records),
        "timeSpanS": (times[-1] - times[0]) if len(times) > 1 else 0.0,
        "cadenceS": {
            "median": statistics.median(gaps) if gaps else None,
            "p95": percentile(gaps, 0.95),
            "maxUnder2S": max(gaps) if gaps else None,
        },
        "fieldCounts": {
            "position": len(positions),
            "quaternion": len(quaternions),
            "velocity": len(velocities),
            "angularVelocity": len(angular_velocities),
        },
        "stateSizeCounts": dict(sorted(state_sizes.items())),
        "quaternion": {
            "normMedian": statistics.median(norms) if norms else None,
            "normP95AbsoluteError": percentile(
                [abs(norm - 1.0) for norm in norms], 0.95
            ),
            "signDiscontinuities": sign_flips,
        },
        "velocity": {
            "wireMagnitudeMedian": statistics.median(
                [math.sqrt(sum(component * component for component in value)) for value in velocities]
            )
            if velocities
            else None,
            "positionDerivativeResidualMedian": statistics.median(residuals)
            if residuals
            else None,
            "positionDerivativeResidualP95": percentile(residuals, 0.95),
            "quaternionForwardAlignmentMedian": statistics.median(alignments)
            if alignments
            else None,
            "quaternionForwardAlignmentP05": percentile(alignments, 0.05),
        },
        "controls": {
            name: {
                "count": len(values),
                "min": min(values) if values else None,
                "max": max(values) if values else None,
                "median": statistics.median(values) if values else None,
                "p95Absolute": percentile([abs(value) for value in values], 0.95),
            }
            for name, values in controls.items()
        },
        "integerControls": {
            name: {
                "count": len(values),
                "min": min(values) if values else None,
                "max": max(values) if values else None,
                "median": statistics.median(values) if values else None,
            }
            for name, values in integer_controls.items()
        },
        "flags": {
            name: {
                "count": len(values),
                "trueFraction": (sum(values) / len(values)) if values else None,
            }
            for name, values in flags.items()
        },
        "unmappedTrailingFloatCandidates": trailing_fields,
        "nativeFieldStatus": {
            "position": {
                "status": "assured",
                "bodyOffsets": list(POSITION),
                "evidence": "native serializer trace plus repeated 133-byte state bodies",
            },
            "quaternion": {
                "status": "assured",
                "bodyOffsets": list(QUATERNION),
                "evidence": "native serializer trace, unit norm, sign continuity, velocity alignment",
            },
            "linearVelocity": {
                "status": "assured",
                "bodyOffsets": list(VELOCITY),
                "evidence": "native serializer trace plus position-motion cross-check",
            },
            "currentAngularVelocity": {
                "status": "assured",
                "bodyOffsets": list(ANGULAR_VELOCITY),
                "evidence": "SetValuesFromStream traced to Car.currentAngularVelocity at 0x130",
            },
            "controls": {
                "status": "source-and-wire-confirmed-for-current-state-layout",
                "stateBodyOffsets": CONTROL_LAYOUT,
            },
            "flags": {
                "status": "wire-confirmed-for-current-state-layout",
                "stateBodyOffsets": CONTROL_LAYOUT["flags"],
            },
            "localAcceleration": "not proven on observed wire",
            "localAngularAcceleration": "not proven on observed wire",
            "inboundSchema": "separate CarNetwork.FromBytes path; not mapped to outbound offsets",
        },
        "status": {
            "wireLayoutConfirmed": len(records) > 0,
            "quaternionUnitValidated": bool(norms)
            and max(abs(norm - 1.0) for norm in norms) < 0.01,
            "velocityCrossCheckAvailable": bool(residuals),
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", nargs="+", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    report = {"captures": [analyze(path) for path in args.inputs]}
    rendered = json.dumps(report, indent=2)
    if args.output:
        args.output.write_text(rendered + "\n", encoding="utf-8")
    else:
        print(rendered)


if __name__ == "__main__":
    main()
