#!/usr/bin/env python3
"""Measure spatial and temporal overlap around entity-ticking range futures."""
import argparse
from collections import Counter, defaultdict
from datetime import datetime
import json
import math
from pathlib import Path
import re
import subprocess

DURATION = re.compile(r"PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?")
KINDS = ("load", "terrain", "light stages")


def duration(value):
    match = DURATION.fullmatch(value)
    if not match:
        raise ValueError(f"Unknown JFR duration {value}")
    hours, minutes, seconds = (float(part or 0) for part in match.groups())
    return hours * 3600 + minutes * 60 + seconds


def dimension(value):
    return value.rsplit(" / ", 1)[-1].removesuffix("]")


def union(intervals):
    total = 0.0
    end = float("-inf")
    for left, right in sorted(intervals):
        total += max(0.0, right - max(left, end))
        end = max(end, right)
    return total


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trial", type=Path)
    parser.add_argument("phase")
    parser.add_argument("--jfr", default="jfr")
    args = parser.parse_args()
    metrics = json.loads((args.trial / "metrics.json").read_text())
    start = metrics["phases"][args.phase]["start_epoch"]
    end = start + metrics["duration_seconds"]
    recording = json.loads(subprocess.check_output([
        args.jfr, "print", "--json", "--stack-depth", "0", "--events",
        "accellium.ChunkReadinessDependency,minecraft.ChunkGeneration",
        str(args.trial / "profile.jfr"),
    ], timeout=120))
    ranges = []
    indexed = defaultdict(list)
    window_counts = Counter()
    for event in recording["recording"]["events"]:
        value = event["values"]
        length = duration(value["duration"])
        left = datetime.fromisoformat(value["startTime"]).timestamp()
        right = left + length
        if event["type"] == "accellium.ChunkReadinessDependency":
            level = dimension(value["dimension"])
            x, z = value["chunkX"], value["chunkZ"]
            if value["stage"] == "entity range":
                if start <= right < end and level == "minecraft:overworld":
                    ranges.append((length, left, right, level, x, z, value["radius"], value["exceptional"]))
                continue
            kind = "load"
        else:
            level = value["level"]
            x, z = value["chunkPosX"], value["chunkPosZ"]
            status = value["status"]
            if status == "minecraft:terrain":
                kind = "terrain"
            elif status in ("minecraft:initialize_light", "minecraft:light"):
                kind = "light stages"
            else:
                continue
        indexed[level, x, z].append((left, right, kind))
        if level == "minecraft:overworld" and left < end and right > start:
            window_counts[kind] += 1
    if not ranges:
        raise ValueError("No overworld entity range completions in the measured window")
    ranges.sort()
    p95_index = math.ceil(0.95 * len(ranges)) - 1
    print("ranges", len(ranges), "exceptional", sum(row[-1] for row in ranges),
          "p95_ms", round(ranges[p95_index][0] * 1000, 3))
    print("overworld events overlapping the measured window", dict(window_counts))
    for label, selection in (("all", ranges), ("p95 and slower", ranges[p95_index:])):
        total = 0.0
        covered = Counter()
        for length, left, right, level, x, z, radius, exceptional in selection:
            total += length
            overlaps = defaultdict(list)
            for nx in range(x - radius, x + radius + 1):
                for nz in range(z - radius, z + radius + 1):
                    for op_start, op_end, kind in indexed[level, nx, nz]:
                        a, b = max(op_start, left), min(op_end, right)
                        if a < b:
                            overlaps[kind].append((a, b))
            for kind in KINDS:
                covered[kind] += union(overlaps[kind])
            covered["any"] += union(item for intervals in overlaps.values() for item in intervals)
        print(label, "range_count", len(selection), "range_ms", round(total * 1000, 3),
              "overlap_ms", {kind: round(value * 1000, 3) for kind, value in covered.items()})


if __name__ == "__main__":
    main()
