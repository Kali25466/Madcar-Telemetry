                      
"""
madcar_pcap_extractor.py
=========================
Forensic / telemetry extraction tool for Madcar Racing (or any similarly
structured Unity/Photon-style racing title) PCAPdroid captures.

WHAT IT DOES
------------
1. Ingests one or more .pcap files (raw-IP, PCAPdroid-style captures work
   out of the box; standard Ethernet captures work too).
2. Buckets every packet into bidirectional flows (5-tuple, protocol
   collapsed to a single "conversation" key regardless of direction).
3. Identifies the dominant UDP flow (highest packet count / fixed-length
   payloads carrying a little-endian int32 "message type" field) as the
   real-time simulation channel, and specifically decodes every embedded
   **type == 7** ("race flow" / per-vehicle physics state) record using a
   self-calibrating byte-signature scan (see `TelemetryRecord` /
   `find_telemetry_records`). This does NOT hardcode a single fixed offset
   per packet — it locates each record by its quaternion unit-norm
   signature, so it transparently handles both single-vehicle packets and
   larger multi-vehicle / batched packets of varying length.
4. Extracts every printable ASCII/UTF-8 run from every OTHER flow (chat,
   lobby, matchmaking, presence, telemetry-adjacent side channels), and
   separately fingerprints TLS ClientHello SNI hostnames so encrypted
   (HTTPS) flows are still identified by service, even though their
   payload can't be read.
5. Emits a full audit trail:
     - telemetry.csv       (one row per decoded vehicle-state record)
     - telemetry.jsonl      (same data, line-delimited JSON, all raw fields)
     - text_extractions.csv (every printable string run found in non-main
                              flows, tagged with flow / direction / offset)
     - flows.csv             (every conversation seen, with byte/packet
                              counts, guessed protocol, guessed role)
     - audit_report.md       (human-readable summary tying it all together)

FIELD LAYOUT (type 7 / race-flow record, 84 bytes, all little-endian)
-----------------------------------------------------------------------
    offset  +0   position.x        float32
            +4   position.y        float32
            +8   position.z        float32
            +12  rotation.x        float32   (quaternion)
            +16  rotation.y        float32
            +20  rotation.z        float32
            +24  rotation.w        float32
            +28  velocity.x        float32
            +32  velocity.y        float32
            +36  velocity.z        float32
            +40  angularVel.x      float32
            +44  angularVel.y      float32
            +48  angularVel.z      float32
            +52  brake             float32   (0..1)
            +56  clutch            float32   (0..1)
            +60  direction         int32     (gear direction, observed: 1)
            +64  fuel              float32   (0..1)
            +68  throttle          float32   (0..1)
            +72  gear              int32
            +76  handbrake         float32   (0..1)
            +80  steering          float32   (-1..1)
    -> total 84 bytes.

This layout was empirically calibrated against the supplied capture by
scanning every byte offset in the dominant UDP flow for a 4-float group
whose sum of squares clusters at 1.0 (the quaternion identity), then
validating the neighbouring fields (speed magnitudes, 0..1 pedal ranges,
integer gear/direction values) for physical plausibility. The calibration
routine (`calibrate_offsets`) is included below and re-runs automatically
against whatever capture you feed the script, so if a future Madcar
build shifts the layout by a few bytes, the tool re-derives it instead of
silently producing garbage.

USAGE
-----
    pip install scapy --break-system-packages
    python3 madcar_pcap_extractor.py capture1.pcap capture2.pcap -o out_dir/

    Optional flags:
      --no-calibrate      skip auto-calibration, use the layout above as-is
      --main-flow IP:PORT force the telemetry flow instead of auto-detecting
      --min-str-len N      minimum run length for text extraction (default 5)
      --decrypt-key HEX    optional key for explicit payload decryption
      --decrypt-algorithm  none, xor, aes-ctr, aes-cbc, or aes-gcm
      --decrypt-iv HEX     IV/nonce for the selected AES mode

Author: generated for Maximillian's Apex Engine / Madcar telemetry tooling.
"""

import argparse
import collections
import csv
import hashlib
import json
import os
import re
import struct
import sys
import unicodedata
import zlib
from dataclasses import dataclass, field, asdict
from typing import Optional

try:
    from scapy.all import rdpcap, IP, TCP, UDP, Raw
except ImportError:
    sys.exit("This script requires scapy: pip install scapy --break-system-packages")


                                                                            
                                                                      
                                                                         
                                       
                                                                            

RACE_FLOW_MSG_TYPE = 7                                                                  
TYPE_FIELD_OFFSET = 12                                                                   
RECORD_SIZE = 84                                                
QUAT_REL_OFFSET = 12                                                        
FIELD_NAMES = [
    "pos_x", "pos_y", "pos_z",
    "quat_x", "quat_y", "quat_z", "quat_w",
    "vel_x", "vel_y", "vel_z",
    "angvel_x", "angvel_y", "angvel_z",
    "brake", "clutch", "direction", "fuel", "throttle", "gear",
    "handbrake", "steering",
]
FIELD_TYPES = (
    ["f"] * 13 +
    ["f", "f", "i", "f", "f", "i", "f", "f"]
)
assert len(FIELD_NAMES) == len(FIELD_TYPES) == RECORD_SIZE // 4

PRINTABLE_RE = re.compile(rb'[\x20-\x7e]{%d,}' % 5)
DEFAULT_MIN_TEXT_LEN = 5
CHAT_RELAY_PHRASES = (
    "safety car",
    "red flag",
    "sc ending",
    "ctrl",
    "green",
)


                                                                            
              
                                                                            

@dataclass
class TelemetryRecord:
    ts: float
    src: str
    dst: str
    sport: int
    dport: int
    pkt_len: int
    offset_in_payload: int
    entity_index: int
    quat_norm_sq: float
    values: dict = field(default_factory=dict)

    def to_row(self):
        row = {
            "timestamp": self.ts,
            "src": self.src,
            "dst": self.dst,
            "sport": self.sport,
            "dport": self.dport,
            "pkt_len": self.pkt_len,
            "offset_in_payload": self.offset_in_payload,
            "entity_index_in_packet": self.entity_index,
            "quat_norm_sq": round(self.quat_norm_sq, 6),
        }
        row.update(self.values)
        return row


@dataclass
class FlowStats:
    proto: str
    a: str
    b: str
    pkt_count: int = 0
    byte_count: int = 0
    first_ts: Optional[float] = None
    last_ts: Optional[float] = None
    guessed_role: str = ""
    notes: set = field(default_factory=set)


                                                                            
         
                                                                            

def f32(data, off):
    return struct.unpack_from('<f', data, off)[0]


def i32(data, off):
    return struct.unpack_from('<i', data, off)[0]


def flow_key(pkt):
    """Undirected 5-tuple key so both directions of a conversation collapse
    together; returns (proto, sorted_endpoint_a, sorted_endpoint_b) plus the
    packet's actual (src,sport,dst,dport) for direction-aware use."""
    if TCP in pkt:
        proto = "TCP"
        sport, dport = pkt[TCP].sport, pkt[TCP].dport
    elif UDP in pkt:
        proto = "UDP"
        sport, dport = pkt[UDP].sport, pkt[UDP].dport
    else:
        return None
    a = (pkt[IP].src, sport)
    b = (pkt[IP].dst, dport)
    ep_a, ep_b = sorted([a, b])
    return (proto, ep_a, ep_b), (pkt[IP].src, sport, pkt[IP].dst, dport)


def load_packets(paths):
    all_pkts = []
    for p in paths:
        print(f"[+] Reading {p} ...", file=sys.stderr)
        pkts = rdpcap(p)
        print(f"    {len(pkts)} packets", file=sys.stderr)
        all_pkts.extend(pkts)
    return all_pkts


                                                                            
                                                                           
                                                                    
                                                                         
                                                                            

def classify_telemetry_flows(pkts, min_samples=5, min_ratio=0.3):
    """Two-pass flow classification: rather than assuming a single dominant
    UDP flow is 'the' telemetry channel (which breaks the moment a game
    reconnects to a different server mid-capture, or a multi-session
    capture is fed in), sample every UDP flow's payloads and check what
    fraction carry the type==7 marker at TYPE_FIELD_OFFSET. Any flow that
    clears the ratio threshold is treated as a race-flow channel. This
    means multiple concurrent/sequential sessions against different
    server IPs are all picked up correctly. Returns a set of flow keys
    (the undirected ('UDP', ep_a, ep_b) tuples used elsewhere)."""
    samples = collections.defaultdict(list)
    for p in pkts:
        if IP in p and UDP in p and Raw in p:
            fk = flow_key(p)
            if not fk:
                continue
            key, _ = fk
            if len(samples[key]) < 400:                              
                samples[key].append(bytes(p[Raw].load))

    telemetry_flows = set()
    for key, payloads in samples.items():
        hits, total = 0, 0
        for d in payloads:
            if len(d) < TYPE_FIELD_OFFSET + 4:
                continue
            total += 1
            try:
                if i32(d, TYPE_FIELD_OFFSET) == RACE_FLOW_MSG_TYPE:
                    hits += 1
            except struct.error:
                continue
        if total >= min_samples and hits / total >= min_ratio:
            telemetry_flows.add(key)
    return telemetry_flows


def calibrate_offsets(pkts, telemetry_flow_keys):
    """Scan the most common fixed payload length across ALL detected
    telemetry flows for a 4-float run whose sum of squares clusters near
    1.0 (quaternion identity). Returns (quat_offset, record_size_guess)
    or None if it can't confidently calibrate (falls back to hardcoded
    defaults)."""
    payloads = []
    for p in pkts:
        if IP in p and UDP in p and Raw in p:
            fk = flow_key(p)
            if fk and fk[0] in telemetry_flow_keys:
                payloads.append(bytes(p[Raw].load))
    if not payloads:
        return None

    len_counts = collections.Counter(len(x) for x in payloads)
    common_len, _ = len_counts.most_common(1)[0]
    sample = [x for x in payloads if len(x) == common_len][:300]
    if len(sample) < 20:
        return None

    best_offset, best_score = None, 0
    for o in range(0, common_len - 16):
        ok = 0
        for d in sample:
            x, y, z, w = f32(d, o), f32(d, o + 4), f32(d, o + 8), f32(d, o + 12)
            s = x * x + y * y + z * z + w * w
            if 0.9 < s < 1.1:
                ok += 1
        if ok > best_score:
            best_score, best_offset = ok, o

    if best_offset is not None and best_score / len(sample) > 0.75:
        return best_offset, common_len
    return None


                                                                            
                                         
                                                                            

def decode_record(data, rec_start):
    """Decode one 84-byte vehicle-state record starting at rec_start.
    Returns dict of named fields, or None if out of bounds."""
    if rec_start < 0 or rec_start + RECORD_SIZE > len(data):
        return None
    vals = {}
    for i, (name, typ) in enumerate(zip(FIELD_NAMES, FIELD_TYPES)):
        off = rec_start + i * 4
        vals[name] = f32(data, off) if typ == "f" else i32(data, off)
    return vals


def find_telemetry_records(data, ts, src, dst, sport, dport, quat_rel=QUAT_REL_OFFSET,
                            record_size=RECORD_SIZE):
    """Generic, self-validating scan: find every quaternion-signature
    (unit-norm 4-float group) in this payload and, for each, decode the
    surrounding fixed-size record. Greedy non-overlapping so a single
    packet containing several batched vehicle states (multiplayer ghosts,
    other cars) yields one record per vehicle instead of just the first.
    """
    records = []
    n = len(data)
    o = 0
    entity_idx = 0
    while o <= n - 16:
        x, y, z, w = f32(data, o), f32(data, o + 4), f32(data, o + 8), f32(data, o + 12)
        s = x * x + y * y + z * z + w * w
        if 0.95 < s < 1.05:
            rec_start = o - quat_rel
            vals = decode_record(data, rec_start)
            if vals is not None and _plausible(vals):
                records.append(TelemetryRecord(
                    ts=ts, src=src, dst=dst, sport=sport, dport=dport,
                    pkt_len=n, offset_in_payload=rec_start,
                    entity_index=entity_idx, quat_norm_sq=s, values=vals,
                ))
                entity_idx += 1
                o += record_size                                              
                continue
        o += 1
    return records


def _plausible(vals):
    """Extra sanity filter beyond the quaternion norm check, to reject
    coincidental false positives: pedal/control fields should sit in a
    sane range and speed should be sub-relativistic for a car."""
    for k in ("brake", "clutch", "fuel", "throttle", "handbrake"):
        if not (-0.05 <= vals[k] <= 1.05):
            return False
    if not (-1.2 <= vals["steering"] <= 1.2):
        return False
    speed = (vals["vel_x"]**2 + vals["vel_y"]**2 + vals["vel_z"]**2) ** 0.5
    if speed > 400:                                                    
        return False
    if abs(vals["gear"]) > 12 or abs(vals["direction"]) > 4:
        return False
    return True


                                                                            
                                                                             
                                                                            

def extract_sni(data):
    """Best-effort parse of a TLS ClientHello to pull the SNI hostname.
    Returns hostname string or None. Tolerant of malformed/partial capture
    (PCAPdroid often truncates at snaplen)."""
    try:
        if len(data) < 6 or data[0] != 0x16:                    
            return None
        pos = 5                          
        if data[pos] != 0x01:               
            return None
        pos += 4                    
        pos += 2 + 32                    
        sess_len = data[pos]
        pos += 1 + sess_len
        cs_len = struct.unpack_from('>H', data, pos)[0]
        pos += 2 + cs_len
        comp_len = data[pos]
        pos += 1 + comp_len
        if pos + 2 > len(data):
            return None
        ext_total_len = struct.unpack_from('>H', data, pos)[0]
        pos += 2
        end = pos + ext_total_len
        while pos + 4 <= min(end, len(data)):
            ext_type, ext_len = struct.unpack_from('>HH', data, pos)
            pos += 4
            if ext_type == 0x00:               
                                                             
                name_len = struct.unpack_from('>H', data, pos + 3)[0]
                start = pos + 5
                return data[start:start + name_len].decode('ascii', 'ignore')
            pos += ext_len
    except (struct.error, IndexError):
        return None
    return None


                                                                            
                                                
                                                                            

def guess_role(proto, port_a, port_b, is_telemetry=False):
    if is_telemetry:
        return "Simulation / race-flow channel (type-7 telemetry, auto-detected)"
    ports = {port_a, port_b}
    if 443 in ports:
        return "TLS/HTTPS (encrypted - SNI only)"
    if 5055 in ports or 5058 in ports:
        return "Realtime lobby/relay (Photon-style, port 5055/5058)"
    if 53 in ports:
        return "DNS"
    return f"{proto} (unclassified)"


def extract_text_runs(data, min_len=5):
    """Recover text from common wire encodings without treating binary as text.

    The result retains the encoding and byte offset so an analyst can distinguish
    a real UTF-32LE chat/name field from an incidental printable byte run.
    """
    results = []
    specs = (
        ("ascii", 1, re.compile(rb'[\x20-\x7e]{%d,}' % min_len)),
        ("utf-8", 1, None),
        ("utf-16le", 2, None),
        ("utf-16be", 2, None),
        ("utf-32le", 4, None),
        ("utf-32be", 4, None),
    )
    for encoding, step, pattern in specs:
        if pattern is not None:
            matches = ((m.start(), m.group()) for m in pattern.finditer(data))
        else:
            matches = _unicode_runs(data, encoding, min_len)
        for offset, raw in matches:
            try:
                text = raw.decode(encoding, "strict").rstrip("\x00")
            except (UnicodeDecodeError, ValueError):
                continue
            text = unicodedata.normalize("NFC", text).strip()
            if len(text) < min_len or not _is_useful_text(text):
                continue
            results.append({"offset": offset, "encoding": encoding, "text": text})
    return _dedupe_text_records(results)


def _unicode_runs(data, encoding, min_len):
    width = 2 if encoding.startswith("utf-16") else 4
    endian = "little" if encoding.endswith("le") else "big"
    for start in range(0, len(data) - width + 1):
        if start:
            try:
                previous = chr(int.from_bytes(
                    data[start - width:start], endian))
            except (ValueError, OverflowError):
                continue
            if previous.isprintable() and previous != "\x00" and ord(previous) < 128:
                continue
        pos = start
        chars = []
        while pos + width <= len(data):
            unit = data[pos:pos + width]
            try:
                codepoint = int.from_bytes(unit, endian)
                char = chr(codepoint)
            except (ValueError, OverflowError):
                break
            if not chars and encoding.startswith("utf-32") and codepoint > 0x7f:
                break
            if char == "\x00":
                break
            if not (char.isprintable() or char in "\r\n\t"):
                break
            chars.append(char)
            pos += width
        if len(chars) >= min_len:
            yield start, data[start:pos]


def _is_useful_text(text):
    ascii_like = sum(ord(ch) < 128 for ch in text) / len(text)
    return (
        any(ch.isalnum() for ch in text)
        and sum(ch.isprintable() for ch in text) / len(text) >= 0.85
        and (ascii_like >= 0.5 or any(ch.isspace() for ch in text))
    )


def _dedupe_text_records(records):
    seen = set()
    out = []
    for record in records:
        key = (record["encoding"], record["text"])
        if key not in seen:
            seen.add(key)
            out.append(record)
    return out


def match_chat_relay(text):
    """Return the configured race-control phrase only for an exact match."""
    normalized = " ".join(unicodedata.normalize("NFC", text).casefold().split())
    for phrase in CHAT_RELAY_PHRASES:
        if normalized == phrase:
            return phrase
    return ""


def decrypt_payload(data, algorithm="none", key=None, iv=None):
    """Apply only an explicitly requested transform.

    No key inference is attempted: ciphertext cannot be safely decrypted from a
    PCAP without the session key/nonce. AES support uses the optional
    ``cryptography`` package and fails loudly if it is unavailable.
    """
    if algorithm == "none":
        return data, None
    if not key:
        raise ValueError(f"{algorithm} requires --decrypt-key")
    if algorithm == "xor":
        if not key:
            raise ValueError("xor requires a non-empty key")
        return bytes(b ^ key[i % len(key)] for i, b in enumerate(data)), "xor"
    try:
        from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
    except ImportError as exc:
        raise RuntimeError(
            "AES decryption requires cryptography; install it with "
            "'pip install cryptography'"
        ) from exc
    if algorithm in ("aes-ctr", "aes-cbc") and not iv:
        raise ValueError(f"{algorithm} requires --decrypt-iv")
    if algorithm == "aes-ctr":
        mode = modes.CTR(iv)
    elif algorithm == "aes-cbc":
        mode = modes.CBC(iv)
    elif algorithm == "aes-gcm":
        if not iv:
            raise ValueError("aes-gcm requires --decrypt-iv (nonce)")
        if len(data) < 16:
            raise ValueError("aes-gcm payload is shorter than its authentication tag")
        data, tag = data[:-16], data[-16:]
        mode = modes.GCM(iv, tag)
    else:
        raise ValueError(f"unsupported decrypt algorithm: {algorithm}")
    decryptor = Cipher(algorithms.AES(key), mode).decryptor()
    plaintext = decryptor.update(data) + decryptor.finalize()
    if algorithm == "aes-cbc":
        if not plaintext:
            return plaintext, algorithm
        pad = plaintext[-1]
        if 1 <= pad <= 16 and plaintext.endswith(bytes([pad]) * pad):
            plaintext = plaintext[:-pad]
    return plaintext, algorithm


def decompress_layers(data):
    """Best-effort zlib/gzip recovery; returns (payload, transforms)."""
    transforms = []
    current = data
    for _ in range(3):
        try:
            candidate = zlib.decompress(current, 15 + 32)
        except zlib.error:
            break
        if not candidate or candidate == current:
            break
        current = candidate
        transforms.append("zlib/gzip")
    return current, transforms


def inspect_payload(data, min_len, algorithm="none", key=None, iv=None):
    plaintext, decrypt_transform = decrypt_payload(data, algorithm, key, iv)
    expanded, compression = decompress_layers(plaintext)
    text = extract_text_runs(expanded, min_len)
    return {
        "raw_length": len(data),
        "decoded_length": len(expanded),
        "sha256": hashlib.sha256(data).hexdigest(),
        "transforms": ([decrypt_transform] if decrypt_transform else []) + compression,
        "text": text,
        "decoded_payload": expanded,
    }


                                                                            
             
                                                                            

def main():
    ap = argparse.ArgumentParser(description=__doc__,
                                  formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("pcaps", nargs="+", help="One or more .pcap files")
    ap.add_argument("-o", "--outdir", default="madcar_extraction_out",
                     help="Output directory (default: ./madcar_extraction_out)")
    ap.add_argument("--no-calibrate", action="store_true",
                     help="Skip auto-calibration, use hardcoded layout")
    ap.add_argument("--main-flow", default=None,
                     help="Force telemetry flow as IP1:PORT1-IP2:PORT2 instead of auto-detect")
    ap.add_argument("--min-str-len", type=int, default=5,
                     help="Minimum printable run length for text extraction (default: 5)")
    ap.add_argument("--decrypt-key", default=None,
                    help="Explicit decryption key as hexadecimal bytes")
    ap.add_argument("--decrypt-algorithm", choices=("none", "xor", "aes-ctr",
                                                     "aes-cbc", "aes-gcm"),
                    default="none",
                    help="Explicit payload decryption algorithm (default: none)")
    ap.add_argument("--decrypt-iv", default=None,
                    help="AES IV/nonce as hexadecimal bytes")
    args = ap.parse_args()

    os.makedirs(args.outdir, exist_ok=True)
    pkts = load_packets(args.pcaps)
    try:
        decrypt_key = bytes.fromhex(args.decrypt_key) if args.decrypt_key else None
        decrypt_iv = bytes.fromhex(args.decrypt_iv) if args.decrypt_iv else None
    except ValueError as exc:
        ap.error(f"decryption key/IV must be hexadecimal: {exc}")

                                                                         
                                                                       
                                                                         
                                                                         
    if args.main_flow:
        ip1, rest = args.main_flow.split(":", 1)
        port1, rest2 = rest.split("-", 1)
        ip2, port2 = rest2.split(":")
        forced = ("UDP",) + tuple(sorted([(ip1, int(port1)), (ip2, int(port2))]))
        telemetry_flow_keys = {forced}
    else:
        telemetry_flow_keys = classify_telemetry_flows(pkts)

    for key in telemetry_flow_keys:
        _, ep_a, ep_b = key
        print(f"[+] Telemetry flow detected: {ep_a[0]}:{ep_a[1]} <-> {ep_b[0]}:{ep_b[1]}",
              file=sys.stderr)
    if not telemetry_flow_keys:
        print("[!] No telemetry flow auto-detected.", file=sys.stderr)

    quat_rel, record_size = QUAT_REL_OFFSET, RECORD_SIZE
    if telemetry_flow_keys and not args.no_calibrate:
        calib = calibrate_offsets(pkts, telemetry_flow_keys)
        if calib:
            quat_rel, common_len = calib
            print(f"[+] Calibrated quaternion offset = {quat_rel} "
                  f"(dominant payload length {common_len})", file=sys.stderr)
        else:
            print("[!] Calibration inconclusive, using default offsets", file=sys.stderr)

                                                                          
    flows = {}
    for p in pkts:
        if IP not in p:
            continue
        fk = flow_key(p)
        if fk is None:
            continue
        key, (s, sp, d, dp) = fk
        proto, ep_a, ep_b = key
        stat = flows.get(key)
        if stat is None:
            stat = FlowStats(proto=proto, a=f"{ep_a[0]}:{ep_a[1]}", b=f"{ep_b[0]}:{ep_b[1]}")
            stat.guessed_role = guess_role(proto, ep_a[1], ep_b[1],
                                            is_telemetry=key in telemetry_flow_keys)
            if key in telemetry_flow_keys:
                stat.notes.add("AUTO-DETECTED TELEMETRY / RACE-FLOW CHANNEL (type 7)")
            flows[key] = stat
        stat.pkt_count += 1
        plen = len(bytes(p[Raw].load)) if Raw in p else 0
        stat.byte_count += plen
        ts = float(p.time)
        if stat.first_ts is None or ts < stat.first_ts:
            stat.first_ts = ts
        if stat.last_ts is None or ts > stat.last_ts:
            stat.last_ts = ts

                                                                        
    telemetry_records = []
    text_rows = []
    packet_rows = []
    sni_by_flow = collections.defaultdict(set)

    for p in pkts:
        if IP not in p or Raw not in p:
            continue
        data = bytes(p[Raw].load)
        ts = float(p.time)
        inspected = inspect_payload(
            data, args.min_str_len, args.decrypt_algorithm, decrypt_key, decrypt_iv)
        packet_row = {
            "timestamp": ts,
            "proto": "UDP" if UDP in p else "TCP",
            "src": "",
            "dst": "",
            "payload_length": len(data),
            "sha256": inspected["sha256"],
            "transforms": ",".join(inspected["transforms"]),
            "decoded_length": inspected["decoded_length"],
            "message_type": "",
            "text_count": len(inspected["text"]),
        }

        if UDP in p:
            s, sp, d, dp = p[IP].src, p[UDP].sport, p[IP].dst, p[UDP].dport
            fk = flow_key(p)
            key = fk[0] if fk else None
            packet_row["src"], packet_row["dst"] = f"{s}:{sp}", f"{d}:{dp}"
            is_telemetry = key in telemetry_flow_keys
            decoded_data = inspected["decoded_payload"]
            if len(decoded_data) >= TYPE_FIELD_OFFSET + 4:
                packet_row["message_type"] = i32(decoded_data, TYPE_FIELD_OFFSET)
            if is_telemetry:
                                                                         
                if len(decoded_data) >= TYPE_FIELD_OFFSET + 4:
                    try:
                        msg_type = i32(decoded_data, TYPE_FIELD_OFFSET)
                    except struct.error:
                        msg_type = None
                    if msg_type == RACE_FLOW_MSG_TYPE:
                        recs = find_telemetry_records(
                            decoded_data, ts, s, d, sp, dp,
                            quat_rel=quat_rel, record_size=record_size)
                        telemetry_records.extend(recs)
                if inspected["transforms"]:
                    for run in inspected["text"]:
                        text_rows.append({
                            "timestamp": ts, "proto": "UDP",
                            "src": f"{s}:{sp}", "dst": f"{d}:{dp}",
                            "flow_role": flows[key].guessed_role if key in flows else "",
                            "offset": run["offset"], "encoding": run["encoding"],
                            "text": run["text"],
                        })
                else:
                                                                        
                                                                            
                                                                            
                                                                              
                    for run in inspected["text"]:
                        if run["encoding"] != "utf-32le":
                            continue
                        text_rows.append({
                            "timestamp": ts, "proto": "UDP",
                            "src": f"{s}:{sp}", "dst": f"{d}:{dp}",
                            "flow_role": flows[key].guessed_role if key in flows else "",
                            "offset": run["offset"], "encoding": run["encoding"],
                            "text": run["text"],
                        })
            else:
                for run in inspected["text"]:
                    text_rows.append({
                        "timestamp": ts, "proto": "UDP",
                        "src": f"{s}:{sp}", "dst": f"{d}:{dp}",
                        "flow_role": flows[key].guessed_role if key in flows else "",
                        "offset": run["offset"], "encoding": run["encoding"],
                        "text": run["text"],
                    })

        elif TCP in p:
            s, sp, d, dp = p[IP].src, p[TCP].sport, p[IP].dst, p[TCP].dport
            key = ("TCP",) + tuple(sorted([(s, sp), (d, dp)]))
            packet_row["src"], packet_row["dst"] = f"{s}:{sp}", f"{d}:{dp}"
            if dp == 443 or sp == 443:
                sni = extract_sni(data)
                if sni:
                    sni_by_flow[key].add(sni)
                    if key in flows:
                        flows[key].notes.add(f"SNI: {sni}")
                                                                                   
                for run in inspected["text"]:
                    if len(run["text"]) >= 8 and not run["text"].isupper():
                        text_rows.append({
                            "timestamp": ts, "proto": "TCP",
                            "src": f"{s}:{sp}", "dst": f"{d}:{dp}",
                            "flow_role": flows[key].guessed_role if key in flows else "",
                            "offset": run["offset"], "encoding": run["encoding"],
                            "text": run["text"],
                        })
            else:
                for run in inspected["text"]:
                    text_rows.append({
                        "timestamp": ts, "proto": "TCP",
                        "src": f"{s}:{sp}", "dst": f"{d}:{dp}",
                        "flow_role": flows[key].guessed_role if key in flows else "",
                        "offset": run["offset"], "encoding": run["encoding"],
                        "text": run["text"],
                    })
        packet_rows.append(packet_row)

                                                                          
    for row in text_rows:
        row["matched_relay"] = match_chat_relay(row["text"])

    tele_csv = os.path.join(args.outdir, "telemetry.csv")
    tele_jsonl = os.path.join(args.outdir, "telemetry.jsonl")
    if telemetry_records:
        rows = [r.to_row() for r in telemetry_records]
        fieldnames = list(rows[0].keys())
        with open(tele_csv, "w", newline="") as f:
            w = csv.DictWriter(f, fieldnames=fieldnames)
            w.writeheader()
            w.writerows(rows)
        with open(tele_jsonl, "w") as f:
            for row in rows:
                f.write(json.dumps(row) + "\n")
        print(f"[+] Wrote {len(rows)} telemetry records -> {tele_csv}", file=sys.stderr)
    else:
        print("[!] No type-7 telemetry records decoded.", file=sys.stderr)

    text_csv = os.path.join(args.outdir, "text_extractions.csv")
                                                                                    
    seen = set()
    dedup_rows = []
    for row in text_rows:
        sig = (row["src"], row["dst"], row["encoding"], row["text"])
        if sig in seen:
            continue
        seen.add(sig)
        dedup_rows.append(row)
    with open(text_csv, "w", newline="") as f:
        fieldnames = ["timestamp", "proto", "src", "dst", "flow_role",
                      "offset", "encoding", "text", "matched_relay"]
        w = csv.DictWriter(f, fieldnames=fieldnames)
        w.writeheader()
        w.writerows(dedup_rows)
    print(f"[+] Wrote {len(dedup_rows)} unique text runs -> {text_csv}", file=sys.stderr)

    relay_rows = [row for row in text_rows if row["matched_relay"]]
    relay_csv = os.path.join(args.outdir, "chat_relays.csv")
    with open(relay_csv, "w", newline="") as f:
        fieldnames = ["timestamp", "proto", "src", "dst", "flow_role",
                      "offset", "encoding", "text", "matched_relay"]
        w = csv.DictWriter(f, fieldnames=fieldnames)
        w.writeheader()
        w.writerows(relay_rows)
    print(f"[+] Wrote {len(relay_rows)} exact race-control relays -> {relay_csv}",
          file=sys.stderr)

    packet_csv = os.path.join(args.outdir, "packet_evidence.csv")
    with open(packet_csv, "w", newline="") as f:
        fieldnames = ["timestamp", "proto", "src", "dst", "payload_length",
                      "sha256", "transforms", "decoded_length",
                      "message_type", "text_count"]
        w = csv.DictWriter(f, fieldnames=fieldnames)
        w.writeheader()
        w.writerows(packet_rows)
    print(f"[+] Wrote {len(packet_rows)} packet evidence rows -> {packet_csv}", file=sys.stderr)

    packet_jsonl = os.path.join(args.outdir, "packet_evidence.jsonl")
    with open(packet_jsonl, "w") as f:
        for row in packet_rows:
            f.write(json.dumps(row) + "\n")

    flows_csv = os.path.join(args.outdir, "flows.csv")
    with open(flows_csv, "w", newline="") as f:
        fieldnames = ["proto", "endpoint_a", "endpoint_b", "packets", "bytes",
                      "first_seen", "last_seen", "guessed_role", "notes"]
        w = csv.DictWriter(f, fieldnames=fieldnames)
        w.writeheader()
        for stat in sorted(flows.values(), key=lambda s: -s.byte_count):
            w.writerow({
                "proto": stat.proto, "endpoint_a": stat.a, "endpoint_b": stat.b,
                "packets": stat.pkt_count, "bytes": stat.byte_count,
                "first_seen": stat.first_ts, "last_seen": stat.last_ts,
                "guessed_role": stat.guessed_role,
                "notes": "; ".join(sorted(stat.notes)),
            })
    print(f"[+] Wrote {len(flows)} flows -> {flows_csv}", file=sys.stderr)

    write_audit_report(args, flows, telemetry_records, dedup_rows,
                        os.path.join(args.outdir, "audit_report.md"))


def write_audit_report(args, flows, telemetry_records, text_rows, path):
    lines = []
    lines.append("# Madcar PCAP Extraction — Audit Report")
    lines.append("")
    lines.append(f"**Source captures:** {', '.join(args.pcaps)}")
    lines.append(f"**Total flows observed:** {len(flows)}")
    lines.append("")

    lines.append("## Flow Inventory")
    lines.append("")
    lines.append("| Protocol | Endpoint A | Endpoint B | Packets | Bytes | Role |")
    lines.append("|---|---|---|---|---|---|")
    for stat in sorted(flows.values(), key=lambda s: -s.byte_count)[:40]:
        lines.append(f"| {stat.proto} | {stat.a} | {stat.b} | {stat.pkt_count} | "
                      f"{stat.byte_count} | {stat.guessed_role} |")
    if len(flows) > 40:
        lines.append(f"\n_...and {len(flows) - 40} more flows, see flows.csv for the full list._")
    lines.append("")

    lines.append("## Telemetry (type 7 / race-flow) Summary")
    lines.append("")
    if telemetry_records:
        speeds = [
            (r.values["vel_x"]**2 + r.values["vel_y"]**2 + r.values["vel_z"]**2) ** 0.5
            for r in telemetry_records
        ]
        gears = collections.Counter(r.values["gear"] for r in telemetry_records)
        lines.append(f"- Decoded **{len(telemetry_records)}** vehicle-state records")
        lines.append(f"- Speed range: {min(speeds):.2f} – {max(speeds):.2f} m/s "
                      f"({min(speeds)*3.6:.1f} – {max(speeds)*3.6:.1f} km/h)")
        lines.append(f"- Gear distribution: {dict(sorted(gears.items()))}")
        multi = sum(1 for r in telemetry_records if r.entity_index > 0)
        lines.append(f"- Records that were a *second+ entity* packed into the same "
                      f"UDP datagram (multiplayer ghosts/other cars): {multi}")
        lines.append("")
        lines.append("Full field-by-field data: `telemetry.csv` / `telemetry.jsonl`")
    else:
        lines.append("_No type-7 records were found — check that the main simulation "
                      "flow was correctly identified (see flows.csv / --main-flow)._")
    lines.append("")

    lines.append("## Text / Chat / Side-channel Extraction")
    lines.append("")
    lines.append(f"- **{len(text_rows)}** unique printable strings recovered from "
                  f"non-telemetry flows.")
    by_flow_role = collections.Counter(r["flow_role"] for r in text_rows)
    for role, count in by_flow_role.most_common():
        lines.append(f"  - {role or 'unclassified'}: {count}")
    lines.append("")
    lines.append("Sample of the most interesting (non-TLS-handshake) strings:")
    lines.append("")
    interesting = [r for r in text_rows if "TLS" not in r["flow_role"]][:40]
    for r in interesting:
        txt = r["text"]
        if len(txt) > 100:
            txt = txt[:100] + "…"
        lines.append(f"- `{r['src']} -> {r['dst']}` ({r['flow_role']}): `{txt}`")
    lines.append("")
    lines.append("Full list: `text_extractions.csv`; packet-level evidence: "
                 "`packet_evidence.csv` / `packet_evidence.jsonl`")
    lines.append("")

    lines.append("## Notes / Caveats")
    lines.append("")
    lines.append("- Telemetry decoding is signature-based (quaternion unit-norm scan), "
                  "not a fixed-offset parser, so it self-adapts to multi-vehicle / "
                  "batched packets and is resilient to minor protocol-version drift.")
    lines.append("- `direction` and `gear` are decoded as int32 (observed values: "
                  "direction≈1, gear in a small integer range) — everything else in "
                  "the 84-byte record is float32.")
    lines.append("- Flows on port 5055/5058 look like a Photon-style relay/lobby "
                  "protocol; embedded strings there (player names, timestamps) are "
                  "recovered opportunistically since the framing around them is binary.")
    lines.append("- Port 443 flows are TLS — payload is unreadable by design; only the "
                  "ClientHello SNI hostname is extracted, which is enough to fingerprint "
                  "the backend service (Unity Cloud, analytics, CDN, etc.).")
    lines.append("- Unicode text is reconstructed from ASCII, UTF-16LE/BE, and "
                  "UTF-32LE/BE runs with offsets and encodings retained.")
    lines.append("- Decryption is deliberately key-driven. Use `--decrypt-key` with "
                  "`--decrypt-algorithm` and, for AES, `--decrypt-iv`; the tool does "
                  "not guess keys or label high-entropy bytes as recovered plaintext.")

    with open(path, "w") as f:
        f.write("\n".join(lines))
    print(f"[+] Wrote audit report -> {path}", file=sys.stderr)


if __name__ == "__main__":
    main()
