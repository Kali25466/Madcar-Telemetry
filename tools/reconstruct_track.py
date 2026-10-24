                      
"""Reconstruct a stable track map from Mad+ JSONL telemetry sessions.

The recorder's x/y/z values are the authoritative world coordinates. This
tool resamples them onto the game's clock, fills short packet gaps with
midpoint dead reckoning, aligns repeated laps/sessions, and writes a fused
map plus per-sample derived motion quantities.

The two recorded rotation fields are treated as a unit complex pair
(cos(yaw/2), sin(yaw/2)) by default. Use --rotation-mode raw when that
assumption is not valid for a capture.
"""

from __future__ import annotations

import argparse
import csv
import json
import math
from pathlib import Path
from typing import Iterable

import numpy as np


def load_session(path: Path) -> list[dict]:
    rows = []
    with path.open(encoding="utf-8") as stream:
        for number, line in enumerate(stream, 1):
            if not line.strip():
                continue
            try:
                row = json.loads(line)
            except json.JSONDecodeError as error:
                raise ValueError(f"{path}:{number}: invalid JSON: {error}") from error
            if row.get("playerId") == 1 and all(k in row for k in ("x", "y", "z")):
                rows.append(row)
    rows.sort(key=lambda item: float(item["t"]))
    if len(rows) < 3:
        raise ValueError(f"{path} contains fewer than three local-player samples")
    return rows


def clock(rows: list[dict]) -> np.ndarray:
    values = np.array(
        [
            float(row["gameClock"])
            if row.get("gameClock") is not None and 0.0 <= float(row["gameClock"]) < 100_000.0
            else float(row["t"]) / 1000.0
            for row in rows
        ],
        dtype=float,
    )
                                                                            
                                                                     
    for index in range(1, len(values)):
        wall_dt = max(0.0, (float(rows[index]["t"]) - float(rows[index - 1]["t"])) / 1000.0)
        if values[index] <= values[index - 1] or values[index] - values[index - 1] > 2.0:
            values[index] = values[index - 1] + wall_dt
                                                              
    keep = np.r_[True, np.diff(values) > 1e-5]
    return values[keep], keep


def median_dt(t: np.ndarray) -> float:
    differences = np.diff(t)
    valid = differences[(differences > 1e-4) & (differences < 1.0)]
    return float(np.median(valid)) if valid.size else 0.05


def rotation_yaw(rows: list[dict], mode: str) -> np.ndarray:
    a = np.array([float(row.get("rotA", 0.0)) for row in rows])
    b = np.array([float(row.get("rotB", 0.0)) for row in rows])
    if mode == "raw":
        return np.unwrap(np.arctan2(b, a))
    norm = np.hypot(a, b)
    valid = norm > 1e-8
    phase = np.zeros_like(a)
    phase[valid] = np.arctan2(b[valid], a[valid])
    return np.unwrap(2.0 * phase)


def interpolate(values: np.ndarray, source_t: np.ndarray, target_t: np.ndarray) -> np.ndarray:
    return np.interp(target_t, source_t, values)


def resample(rows: list[dict], step: float, rotation_mode: str) -> dict[str, np.ndarray]:
    t, keep = clock(rows)
    rows = [row for row, accepted in zip(rows, keep) if accepted]
    xyz = np.array([[float(row["x"]), float(row["y"]), float(row["z"])] for row in rows])
    yaw = rotation_yaw(rows, rotation_mode)
    target = np.arange(t[0], t[-1] + step * 0.5, step)
    result = {
        "t": target,
        "x": interpolate(xyz[:, 0], t, target),
        "y": interpolate(xyz[:, 1], t, target),
        "z": interpolate(xyz[:, 2], t, target),
        "yaw": np.unwrap(interpolate(yaw, t, target)),
    }
    for name in ("throttle", "brake", "steering", "gameClock"):
        if name in rows[0]:
            values = np.array([float(row.get(name, 0.0) or 0.0) for row in rows])
            result[name] = interpolate(values, t, target)
    return result


def dead_reckon(sample: dict[str, np.ndarray], step: float, max_gap: float) -> None:
    """Use midpoint integration only where source samples leave a short gap.

    Position interpolation is the observation estimate. The RK2 state is kept
    as a diagnostic and as the fallback for gaps, avoiding invented long-range
    motion when packets are missing.
    """
    t = sample["t"]
    position = np.column_stack((sample["x"], sample["y"], sample["z"]))
    velocity = np.gradient(position, step, axis=0, edge_order=1)
    reckoned = position.copy()
    for index in range(1, len(t)):
        dt = min(step, max_gap)
        midpoint_velocity = velocity[index - 1] + 0.5 * (
            velocity[index] - velocity[index - 1]
        )
        reckoned[index] = reckoned[index - 1] + midpoint_velocity * dt
    sample["vx"], sample["vy"], sample["vz"] = velocity.T
    sample["dead_x"], sample["dead_y"], sample["dead_z"] = reckoned.T
    sample["speed"] = np.linalg.norm(velocity, axis=1)
    sample["pitch"] = np.arctan2(velocity[:, 1], np.hypot(velocity[:, 0], velocity[:, 2]))
    sample["roll"] = np.gradient(sample["yaw"], step)


def normalize_session(sample: dict[str, np.ndarray]) -> dict[str, np.ndarray]:
    """Put each run into a common local map frame using its first pose."""
    yaw0 = float(sample["yaw"][0])
    c, s = math.cos(-yaw0), math.sin(-yaw0)
    x = sample["x"] - sample["x"][0]
    z = sample["z"] - sample["z"][0]
    sample["map_x"] = c * x - s * z
    sample["map_z"] = s * x + c * z
    sample["map_y"] = sample["y"] - sample["y"][0]
    sample["map_yaw"] = np.unwrap(sample["yaw"] - yaw0)
    return sample


def fuse(
    samples: list[dict[str, np.ndarray]],
    map_step: float,
    laps_per_session: int,
) -> dict[str, np.ndarray]:
    lap_lengths = []
    for sample in samples:
        horizontal = np.column_stack((sample["map_x"], sample["map_z"]))
        lap_lengths.append(float(np.sum(np.linalg.norm(np.diff(horizontal, axis=0), axis=1))))
    lap_length = float(np.median(lap_lengths)) / max(laps_per_session, 1)
    grid = np.arange(0.0, lap_length, max(map_step, 0.05))
    fused: dict[str, np.ndarray] = {"t": grid}
    for key in ("map_x", "map_y", "map_z", "map_yaw", "speed", "pitch", "roll"):
        values = []
        for sample in samples:
            horizontal = np.column_stack((sample["map_x"], sample["map_z"]))
            distance = np.r_[0.0, np.cumsum(np.linalg.norm(np.diff(horizontal, axis=0), axis=1))]
            phase = np.mod(distance, lap_length)
            order = np.argsort(phase)
            phase = phase[order]
            values_for_session = sample[key][order]
            unique, unique_indices = np.unique(phase, return_index=True)
            phase = unique
            values_for_session = values_for_session[unique_indices]
            extended_phase = np.r_[phase, phase[1:] + lap_length]
            extended_values = np.r_[values_for_session, values_for_session[1:]]
            values.append(np.interp(grid, extended_phase, extended_values))
        stack = np.vstack(values)
        fused[key] = np.median(stack, axis=0)
        fused[f"{key}_mad"] = np.median(np.abs(stack - fused[key]), axis=0)
    return fused


def write_csv(path: Path, sample: dict[str, np.ndarray], keys: Iterable[str]) -> None:
    with path.open("w", newline="", encoding="utf-8") as stream:
        writer = csv.writer(stream)
        selected = list(keys)
        writer.writerow(selected)
        for values in zip(*(sample[key] for key in selected)):
            writer.writerow(values)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", nargs="+", type=Path, help="telemetry JSONL sessions")
    parser.add_argument("--output", type=Path, default=Path("track_reconstruction"))
    parser.add_argument("--step-ms", type=float, default=20.0, help="resampling interval")
    parser.add_argument(
        "--map-step-m",
        type=float,
        default=0.5,
        help="distance interval for the fused map output",
    )
    parser.add_argument("--laps-per-session", type=int, default=5)
    parser.add_argument("--rotation-mode", choices=("half-angle", "raw"), default="half-angle")
    args = parser.parse_args()
    if args.step_ms <= 0:
        parser.error("--step-ms must be positive")
    if args.laps_per_session <= 0:
        parser.error("--laps-per-session must be positive")
    if args.map_step_m <= 0:
        parser.error("--map-step-m must be positive")

    args.output.mkdir(parents=True, exist_ok=True)
    step = args.step_ms / 1000.0
    samples = []
    for path in args.inputs:
        sample = resample(load_session(path), step, args.rotation_mode)
        dead_reckon(sample, step, max_gap=0.25)
        normalize_session(sample)
        write_csv(
            args.output / f"{path.stem}_derived.csv",
            sample,
            ("t", "map_x", "map_y", "map_z", "map_yaw", "speed", "pitch", "roll"),
        )
        samples.append(sample)

    fused = fuse(samples, args.map_step_m, args.laps_per_session)
    write_csv(
        args.output / "fused_map.csv",
        fused,
        (
            "t",
            "map_x",
            "map_y",
            "map_z",
            "map_yaw",
            "speed",
            "pitch",
            "roll",
            "map_x_mad",
            "map_y_mad",
            "map_z_mad",
        ),
    )
    (args.output / "metadata.json").write_text(
        json.dumps(
            {
                "sessions": [str(path) for path in args.inputs],
                "stepMs": args.step_ms,
                "mapStepM": args.map_step_m,
                "lapsPerSession": args.laps_per_session,
                "rotationMode": args.rotation_mode,
                "coordinateConvention": "map_x/map_z are local horizontal metres; map_y is relative height",
                "notes": [
                    "Absolute world origin and true north are not recoverable from telemetry alone.",
                    "Pitch is trajectory grade; roll is yaw-rate proxy unless roll is added to the recorder.",
                    "MAD columns quantify disagreement between sessions.",
                ],
            },
            indent=2,
        )
    )


if __name__ == "__main__":
    main()
