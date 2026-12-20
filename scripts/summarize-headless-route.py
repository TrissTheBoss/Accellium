#!/usr/bin/env python3
"""Summarize measured windows from the headless route runner."""
import argparse
from collections import Counter
from datetime import datetime
import json
import math
from pathlib import Path
import statistics
import subprocess

from runpy import run_path

tick_tools = run_path(str(Path(__file__).with_name("summarize-ticks.py")))
summarize_ticks = tick_tools["summarize"]
duration_seconds = tick_tools["duration_seconds"]

EVENTS = (
    "jdk.MethodTrace", "jdk.GCPhasePause", "jdk.GCHeapSummary",
    "jdk.ObjectAllocationSample", "jdk.ExecutionSample", "jdk.ThreadPark",
    "jdk.FileRead", "jdk.FileWrite", "minecraft.ChunkGeneration",
)


def event_time(event):
    return datetime.fromisoformat(event["values"]["startTime"]).timestamp()


def stack_category(values):
    stack = values.get("stackTrace")
    if not stack:
        return "<no stack>"
    for frame in stack["frames"]:
        method = frame["method"]
        owner = method["type"]["name"].replace("/", ".")
        if owner.startswith(("net.minecraft.", "io.izzel.", "org.bukkit.", "io.netty.", "io.papermc.")):
            return owner + "." + method["name"]
    return "<outside server packages>"


def summary(directory, jfr):
    metrics = json.loads((directory / "metrics.json").read_text())
    if not metrics["complete"] or not metrics.get("headless"):
        raise ValueError(f"{directory} has no complete headless trial")
    events = []
    summaries = {phase: [] for phase in metrics["phases"]}
    command = [jfr, "print", "--json", "--stack-depth", "12", "--events",
               ",".join(EVENTS), str(directory / "profile.jfr")]
    with subprocess.Popen(command, stdout=subprocess.PIPE, text=True) as process:
        event_lines = []
        for line in process.stdout:
            if line.strip() == '"events": [{':
                event_lines = ["{"]
            elif event_lines:
                if line.rstrip() in ("    }, {", "    }]"):
                    event = json.loads("".join(event_lines) + "}")
                    event_lines = ["{"] if line.rstrip() == "    }, {" else []
                    if event["type"] in ("jdk.MethodTrace", "jdk.GCPhasePause"):
                        events.append(event)
                    values = event["values"]
                    timestamp = event_time(event)
                    for phase, data in metrics["phases"].items():
                        if data["start_epoch"] <= timestamp < data["start_epoch"] + metrics["duration_seconds"]:
                            kind = event["type"]
                            stack = stack_category(values) if "stackTrace" in values else None
                            thread = (values.get("eventThread") or {}).get("javaName")
                            summaries[phase].append((kind, stack, thread, values.get("weight"),
                                                     values.get("when"), values.get("heapUsed"),
                                                     values.get("duration"),
                                                     values.get("bytesRead", values.get("bytesWritten", 0))))
                else:
                    event_lines.append(line)
        if process.wait():
            raise subprocess.CalledProcessError(process.returncode, command)
    first_tick = min(event_time(event) for event in events if event["type"] == "jdk.MethodTrace")
    duration = metrics["duration_seconds"]
    phases = {}
    for phase, data in metrics["phases"].items():
        start = data["start_epoch"]
        window = summaries[phase]
        ticks = summarize_ticks(events, start - first_tick, duration)
        by_type = Counter(record[0] for record in window)
        heap = []
        sample_stacks = Counter()
        allocation = Counter()
        wait_stacks = Counter()
        wait_seconds = Counter()
        file_io_seconds = Counter()
        file_io_bytes = Counter()
        for kind, stack, thread, weight, when, used, elapsed, bytes_transferred in window:
            if kind == "jdk.GCHeapSummary" and when == "After GC":
                heap.append(used)
            elif kind == "jdk.ExecutionSample":
                sample_stacks[stack] += 1
            elif kind == "jdk.ObjectAllocationSample":
                allocation[stack] += weight
            elif kind == "jdk.ThreadPark" and thread == "Server thread":
                wait_stacks[stack] += 1
                wait_seconds[stack] += duration_seconds(elapsed)
            elif kind in ("jdk.FileRead", "jdk.FileWrite"):
                file_io_seconds[kind] += duration_seconds(elapsed)
                file_io_bytes[kind] += bytes_transferred
        trace_ms = sorted(
            duration_seconds(event["values"]["duration"]) * 1000
            for event in events
            if event["type"] == "jdk.MethodTrace" and start <= event_time(event) < start + duration
        )
        ticks["duration_ms"]["mean"] = statistics.mean(trace_ms)
        if len(trace_ms) >= 1000:
            ticks["duration_ms"]["p99.9"] = trace_ms[math.ceil(0.999 * len(trace_ms)) - 1]
        samples = data["samples"]
        first, last = samples[0], samples[-1]
        phases[phase] = {
            "ticks": ticks,
            "average_cores": (last[1] - first[1]) / metrics["clock_ticks"] / (last[0] - first[0]),
            "median_rss_bytes": statistics.median(row[2] for row in samples),
            "peak_rss_bytes": max(row[2] for row in samples),
            "after_gc_heap_bytes": heap,
            "sampled_allocation_bytes_per_second": allocation.total() / duration,
            "top_sampled_allocation_stacks_bytes": allocation.most_common(12),
            "top_execution_sample_stacks": sample_stacks.most_common(12),
            "top_main_thread_park_stacks": wait_stacks.most_common(12),
            "main_thread_park_seconds_by_stack": wait_seconds.most_common(12),
            "recorded_file_io_seconds": dict(file_io_seconds),
            "recorded_file_io_bytes": dict(file_io_bytes),
            "event_counts": dict(by_type),
            "client_packets": data["client_packets"],
        }
    return {"binary_sha256": metrics["binary_sha256"], "phases": phases}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jfr", default="jfr")
    parser.add_argument("trials", nargs="+", type=Path)
    args = parser.parse_args()
    result = {trial.name: summary(trial, args.jfr) for trial in args.trials}
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
