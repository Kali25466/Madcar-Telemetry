                      
"""Extract conservatively decoded RacingNetwork events from raw-IP PCAP files."""

from __future__ import annotations

import argparse
import json
import struct
from pathlib import Path


UDP_HEADER_SIZE = 12
COMMAND_HEADER_SIZE = 12
EVENT_BODY_MIN_SIZE = 26
EVENT_SIGNATURE = bytes.fromhex(
    "f302fd03f60301f4031df5430d1d3bfb65"
)
EVENT_NAMES = {
    37: "Racing_ShowLapsSolo_master",
    38: "Racing_AddLapSolo",
    39: "Racing_StartRedLights",
    40: "Racing_GoGreenLightSC",
}


def read_i32_be(data: bytes, offset: int) -> int:
    return struct.unpack_from(">i", data, offset)[0]


def read_u16_le(data: bytes, offset: int) -> int:
    return struct.unpack_from("<H", data, offset)[0]


def extract(path: Path, port: int = 5056) -> list[dict]:
    events: list[dict] = []
    with path.open("rb") as stream:
        if stream.read(4) != b"\xd4\xc3\xb2\xa1":
            raise ValueError(f"{path} is not a little-endian PCAP")
        global_header = stream.read(20)
        if len(global_header) != 20:
            raise ValueError(f"{path} has a truncated PCAP global header")
        packet_index = 0
        while True:
            header = stream.read(16)
            if len(header) < 16:
                break
            seconds, micros, captured, _ = struct.unpack("<IIII", header)
            frame = stream.read(captured)
            packet_index += 1
            if len(frame) < captured:
                raise ValueError(
                    f"{path} packet {packet_index} is truncated "
                    f"({len(frame)} of {captured} bytes)"
                )
            if len(frame) < 28 or frame[0] >> 4 != 4 or frame[9] != 17:
                continue
            ip_header_length = (frame[0] & 0x0F) * 4
            if len(frame) < ip_header_length + 8:
                continue
            source_port, destination_port, udp_length, _ = struct.unpack(
                ">HHHH", frame[ip_header_length : ip_header_length + 8]
            )
            if port not in (source_port, destination_port):
                continue
            direction = (
                "outbound"
                if destination_port == port
                else "inbound"
                if source_port == port
                else "unknown"
            )
            if udp_length < 8:
                continue
            payload_end = ip_header_length + min(
                udp_length, len(frame) - ip_header_length
            )
            payload = frame[ip_header_length + 8 : payload_end]
            if len(payload) < UDP_HEADER_SIZE + COMMAND_HEADER_SIZE:
                continue

            command_offset = UDP_HEADER_SIZE
            while command_offset + COMMAND_HEADER_SIZE <= len(payload):
                body_length = read_i32_be(payload, command_offset + 4)
                body_start = command_offset + COMMAND_HEADER_SIZE
                body_end = body_start + body_length
                if body_length < EVENT_BODY_MIN_SIZE or body_end > len(payload):
                    break
                body = payload[body_start:body_end]
                if (
                    body[: len(EVENT_SIGNATURE)] == EVENT_SIGNATURE
                    and len(body) >= EVENT_BODY_MIN_SIZE
                ):
                    event_code = read_u16_le(body, 22)
                    if event_code in EVENT_NAMES:
                        events.append(
                            {
                                "t": int(seconds * 1000 + micros / 1000),
                                "eventCode": event_code,
                                "eventName": EVENT_NAMES[event_code],
                                "value": read_u16_le(body, 24),
                                "commandSequence": read_i32_be(
                                    payload, command_offset + 8
                                ),
                                "sourcePort": source_port,
                                "destinationPort": destination_port,
                                "direction": direction,
                                "packetIndex": packet_index,
                                "commandOffset": command_offset,
                                "payloadLength": len(payload),
                            }
                        )
                command_offset = body_end
    return events


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", nargs="+", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--port", type=int, default=5056)
    args = parser.parse_args()

    events = []
    for path in args.inputs:
        for event in extract(path, port=args.port):
            event["capture"] = str(path)
            events.append(event)

    output = args.output
    if output is None:
        for event in events:
            print(json.dumps(event, separators=(",", ":")))
    else:
        with output.open("w", encoding="utf-8") as stream:
            for event in events:
                stream.write(json.dumps(event, separators=(",", ":")) + "\n")
    print(f"{len(events)} racing events", file=__import__("sys").stderr)


if __name__ == "__main__":
    main()
