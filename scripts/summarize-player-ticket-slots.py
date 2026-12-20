#!/usr/bin/env python3
"""Attribute recorded player-ticket slot lifetimes in one benchmark phase."""
import argparse
from collections import Counter
from datetime import datetime
import json
import math
from pathlib import Path
import subprocess

STAGES = ("acquired", "future lookup", "future callback", "release requested", "released")


def summarize(events, start, end):
    active = {}
    complete = []
    skipped = Counter()
    for instant, key, stage in events:
        if stage == "acquired":
            if key in active:
                skipped["duplicate acquisitions"] += 1
            active[key] = {"acquired": instant}
            continue
        slot = active.get(key)
        if slot is None:
            skipped[f"unmatched {stage}"] += 1
            continue
        slot.setdefault(stage, instant)
        if stage == "released":
            del active[key]
            if start <= instant < end:
                complete.append(slot)

    if not complete:
        raise ValueError("No slot releases during the measured phase")
    complete.sort(key=lambda slot: slot["released"] - slot["acquired"])
    durations = [1000 * (slot["released"] - slot["acquired"]) for slot in complete]
    p95_index = math.ceil(0.95 * len(complete)) - 1
    print(f"releases={len(complete)} median_ms={durations[math.ceil(0.5 * len(complete)) - 1]:.3f} "
          f"p95_ms={durations[p95_index]:.3f} max_ms={durations[-1]:.3f}")
    for label, group in (("all releases", complete), ("p95 and slower", complete[p95_index:])):
        total_ms = sum((slot["released"] - slot["acquired"]) * 1000 for slot in group)
        paired = [slot for slot in group if all(stage in slot for stage in STAGES)
                  and all(slot[left] <= slot[right] for left, right in zip(STAGES, STAGES[1:]))]
        print(f"{label}: {len(paired)}/{len(group)} full ordered lifetimes, {total_ms:.3f} summed ms")
        for left, right in zip(STAGES, STAGES[1:]):
            elapsed = sum((slot[right] - slot[left]) * 1000 for slot in paired)
            print(f"  {left} -> {right}: {elapsed:.3f} summed ms")
    print("unmatched or duplicate markers (whole recording):", dict(skipped))
    print("acquisitions without a recorded release at recording end:", len(active))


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
        "accellium.PlayerTicketSlot", str(args.trial / "profile.jfr"),
    ], timeout=120))
    events = []
    for event in recording["recording"]["events"]:
        value = event["values"]
        events.append((
            datetime.fromisoformat(value["startTime"]).timestamp(),
            (value["dispatcherId"], value["chunk"]), value["stage"],
        ))
    events.sort(key=lambda row: row[0])
    summarize(events, start, end)


if __name__ == "__main__":
    main()
