                      
"""Extract Madcar local telemetry records from a raw-IP PCAP."""

from __future__ import annotations

import argparse
import json
import math
import struct
from pathlib import Path


UDP_PORT = 5056
STATE_PREFIX = bytes.fromhex("f302fd02f40319f543")
UPDATED_STATE_SIZE = 133
MAX_RPM = 20_000.0
STATE_LAYOUT = {
    "rpm": 96,
    "brake": 88,
    "clutch": 92,
    "direction": 100,
    "fuel": 104,
    "throttle": 108,
    "gear": 112,
    "handbrake": 116,
    "steering": 120,
    "engineRunning": 124,
    "changingGear": 125,
}


def f32(payload: bytes, offset: int) -> float:
    return struct.unpack_from("<f", payload, offset)[0]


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


def quaternion_yaw(
    quat_x: float, quat_y: float, quat_z: float, quat_w: float
) -> tuple[float, float]:
    """Return direct normalized-quaternion yaw and the source norm."""
    norm = math.sqrt(
        quat_x * quat_x
        + quat_y * quat_y
        + quat_z * quat_z
        + quat_w * quat_w
    )
    if norm <= 1e-12:
        raise ValueError("zero-length quaternion")
    x, y, z, w = (
        quat_x / norm,
        quat_y / norm,
        quat_z / norm,
        quat_w / norm,
    )
    return math.atan2(
        2.0 * (w * y + z * x),
        1.0 - 2.0 * (x * x + y * y),
    ), norm


def extract(path: Path) -> list[dict]:
    records = []
    with path.open("rb") as stream:
        if stream.read(4) != b"\xd4\xc3\xb2\xa1":
            raise ValueError(f"{path} is not a little-endian PCAP")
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
            source_port, destination_port, udp_length, _ = struct.unpack(
                ">HHHH", frame[ip_header_length : ip_header_length + 8]
            )
            if destination_port != UDP_PORT:
                continue
            payload_end = ip_header_length + min(udp_length, len(frame) - ip_header_length)
            payload = frame[ip_header_length + 8 : payload_end]
            timestamp_ms = int(seconds * 1000 + micros / 1000)
            bodies = []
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
                        bodies.append(state_offset)
                search_from = marker + 1

            for body_offset in bodies:
                state_size = UPDATED_STATE_SIZE
                try:
                    x, y, z = (f32(payload, body_offset + offset) for offset in (36, 40, 44))
                    quat_x, quat_y, quat_z, quat_w = (
                        f32(payload, body_offset + offset) for offset in (48, 52, 56, 60)
                    )
                    velocity_x, velocity_y, velocity_z = (
                        f32(payload, body_offset + offset) for offset in (64, 68, 72)
                    )
                    angular_velocity_x, angular_velocity_y, angular_velocity_z = (
                        f32(payload, body_offset + offset) for offset in (76, 80, 84)
                    )
                except struct.error:
                    continue
                if not all(
                    math.isfinite(value) and abs(value) < 1e3
                    for value in (
                        x, y, z, quat_x, quat_y, quat_z, quat_w,
                        velocity_x, velocity_y, velocity_z,
                        angular_velocity_x, angular_velocity_y, angular_velocity_z,
                    )
                ):
                    continue
                quaternion_norm = math.sqrt(
                    quat_x * quat_x + quat_y * quat_y + quat_z * quat_z + quat_w * quat_w
                )
                if not 0.95 <= quaternion_norm <= 1.05:
                    continue
                try:
                    attitude_yaw, quaternion_norm = quaternion_yaw(
                        quat_x, quat_y, quat_z, quat_w
                    )
                except ValueError:
                    continue
                if max(abs(velocity_x), abs(velocity_y), abs(velocity_z)) >= 500.0:
                    continue
                row = {
                    "t": timestamp_ms,
                    "playerId": payload[body_offset + 1],
                    "x": x,
                    "y": y,
                    "z": z,
                    "rotA": quat_y,
                    "rotB": quat_w,
                    "quatX": quat_x,
                    "quatY": quat_y,
                    "quatZ": quat_z,
                    "quatW": quat_w,
                    "attitudeYawRad": attitude_yaw,
                    "quaternionNorm": quaternion_norm,
                    "velocityX": velocity_x,
                    "velocityY": velocity_y,
                    "velocityZ": velocity_z,
                    "angularVelocityX": angular_velocity_x,
                    "angularVelocityY": angular_velocity_y,
                    "angularVelocityZ": angular_velocity_z,
                    "localRotationX": angular_velocity_x,
                    "localRotationY": angular_velocity_y,
                    "localRotationZ": angular_velocity_z,
                    "sourcePort": source_port,
                    "payloadLength": len(payload),
                    "stateSize": state_size,
                }
                offsets = STATE_LAYOUT
                try:
                    row["gameClock"] = f32(payload, body_offset + 11)
                    for name in ("brake", "clutch", "fuel", "throttle", "handbrake", "steering"):
                        row[name] = f32(payload, body_offset + offsets[name])
                    direction = int.from_bytes(
                        payload[body_offset + offsets["direction"]:body_offset + offsets["direction"] + 4],
                        "little",
                        signed=True,
                    )
                    gear = int.from_bytes(
                        payload[body_offset + offsets["gear"]:body_offset + offsets["gear"] + 4],
                        "little",
                        signed=True,
                    )
                    rpm = f32(payload, body_offset + offsets["rpm"])
                except (KeyError, struct.error):
                    continue
                if (
                    not 0 <= gear <= 6
                    or direction not in (-1, 0, 1)
                    or not 0.0 <= row["gameClock"] < 100_000.0
                    or not 0.0 <= row["brake"] <= 1.0
                    or not 0.0 <= row["clutch"] <= 1.0
                    or not 0.0 <= row["fuel"] <= 1.0
                    or not 0.0 <= row["throttle"] <= 1.0
                    or not 0.0 <= row["handbrake"] <= 1.0
                    or not -1.0 <= row["steering"] <= 1.0
                    or not math.isfinite(rpm)
                    or not 0.0 <= rpm <= MAX_RPM
                ):
                    continue
                row["direction"] = direction
                row["gear"] = gear
                row["rpm"] = int(rpm)
                row["engineRunning"] = bool(payload[body_offset + offsets["engineRunning"]])
                row["changingGear"] = bool(payload[body_offset + offsets["changingGear"]])
                records.append(row)
    return records


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    records = extract(args.input)
    if len(records) < 3:
        raise SystemExit(f"Only {len(records)} telemetry records found in {args.input}")
    with args.output.open("w", encoding="utf-8") as stream:
        for record in records:
            stream.write(json.dumps(record, separators=(",", ":")) + "\n")
    print(f"{len(records)} records -> {args.output}")


if __name__ == "__main__":
    main()
