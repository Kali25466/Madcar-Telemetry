                      
"""Plot reconstructed Madcar map coordinates and height profile."""

from __future__ import annotations

import argparse
import csv
from pathlib import Path

import matplotlib.pyplot as plt


def read_csv(path: Path) -> dict[str, list[float]]:
    with path.open(encoding="utf-8", newline="") as stream:
        rows = list(csv.DictReader(stream))
    return {key: [float(row[key]) for row in rows] for key in rows[0]}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path, help="fused_map.csv from reconstruct_track.py")
    parser.add_argument("--output", type=Path, default=Path("track_map.png"))
    args = parser.parse_args()
    data = read_csv(args.input)

    figure = plt.figure(figsize=(15, 10), constrained_layout=True)
    grid = figure.add_gridspec(2, 2)
    top = figure.add_subplot(grid[0, 0])
    height = figure.add_subplot(grid[0, 1])
    attitude = figure.add_subplot(grid[1, :])

    top.plot(data["map_x"], data["map_z"], color="#16a085", linewidth=2)
    top.set_title("Fused 2D track map")
    top.set_xlabel("map X (m)")
    top.set_ylabel("map Z (m)")
    top.axis("equal")
    top.grid(True, alpha=0.25)

    height.plot(data["map_x"], data["map_y"], color="#8e44ad", linewidth=1.5)
    height.set_title("Height profile")
    height.set_xlabel("map X (m)")
    height.set_ylabel("relative height (m)")
    height.grid(True, alpha=0.25)

    attitude.plot(data["t"], data["pitch"], label="pitch / grade")
    attitude.plot(data["t"], data["roll"], label="yaw-rate / roll proxy")
    attitude.set_title("Derived attitude diagnostics")
    attitude.set_xlabel("normalized time (s)")
    attitude.set_ylabel("radians")
    attitude.legend()
    attitude.grid(True, alpha=0.25)

    figure.savefig(args.output, dpi=180)
    print(args.output)


if __name__ == "__main__":
    main()
