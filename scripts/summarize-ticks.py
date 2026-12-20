#!/usr/bin/env python3
"""Summarize Minecraft tick duration and spacing from a JFR method trace."""
import argparse
from collections import Counter
from datetime import datetime
import json
import math
from pathlib import Path
import re
import subprocess

DURATION = re.compile(r'PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?')


def duration_seconds(value):
    match = DURATION.fullmatch(value)
    if not match or not any(match.groups()):
        raise ValueError(f'Unsupported JFR duration {value!r}')
    hours, minutes, seconds = (float(part or 0) for part in match.groups())
    return hours * 3600 + minutes * 60 + seconds


def summarize(events, skip, seconds, *, chunk_packets=False):
    ticks = []
    gc_pauses = []
    for event in events:
        item = event['values']
        start = datetime.fromisoformat(item['startTime']).timestamp()
        if event['type'] == 'jdk.GCPhasePause':
            gc_pauses.append((start, start + duration_seconds(item['duration'])))
        elif event['type'] == 'jdk.MethodTrace':
            method = item['method']
            if (method['name'] == 'tickServer'
                    and method['type']['name'].replace('/', '.') == 'net.minecraft.server.MinecraftServer'
                    and (item['eventThread'] or {}).get('javaName') == 'Server thread'):
                ticks.append((start, duration_seconds(item['duration'])))

    if not ticks:
        raise ValueError('Recording has no MinecraftServer.tickServer method traces')
    ticks.sort()
    begin = ticks[0][0] + skip
    end = begin + seconds if seconds is not None else math.inf
    window = [(start, duration) for start, duration in ticks if begin <= start < end]
    if len(window) < 2:
        raise ValueError('Select a window with at least two recorded ticks')

    durations = sorted(duration * 1000 for _, duration in window)
    gaps = [(right[0] - left[0]) * 1000 for left, right in zip(window, window[1:])]
    slow = [(start, start + duration) for start, duration in window if duration > 0.05]
    elapsed = window[-1][0] - window[0][0]
    if elapsed <= 0:
        raise ValueError('Tick start timestamps did not advance')
    result = {
        'tick_count': len(window),
        'first_to_last_tick_s': round(elapsed, 6),
        'observed_tps': round((len(window) - 1) / elapsed, 3),
        'duration_ms': {
            **{f'p{p}': round(durations[math.ceil(p * len(durations) / 100) - 1], 3)
               for p in (50, 95, 99)},
            'max': round(durations[-1], 3),
        },
        'longest_start_gap_ms': round(max(gaps), 3),
        'ticks_over_50_ms': len(slow),
        'slow_ticks_overlapping_recorded_gc': sum(
            any(gc_start < end and gc_end > start for gc_start, gc_end in gc_pauses)
            for start, end in slow
        ),
        'start_gaps_over_100_ms': sum(gap > 100 for gap in gaps),
    }

    if chunk_packets:
        by_connection = Counter()
        packet_events = 0
        for event in events:
            if event['type'] != 'minecraft.PacketSent':
                continue
            packet_events += 1
            item = event['values']
            if (item['packetId'] == 'minecraft:level_chunk_with_light'
                    and begin <= datetime.fromisoformat(item['startTime']).timestamp() < end):
                by_connection[item['remoteAddress']] += 1
        if not packet_events:
            raise ValueError('Recording has no minecraft.PacketSent events. Enable packet tracing when recording.')
        result['chunk_packets_sent'] = by_connection.total()
        result['chunk_packets_sent_per_connection'] = sorted(by_connection.values(), reverse=True)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('recording', type=Path)
    parser.add_argument('--jfr', default='jfr', help='path to the JDK jfr executable')
    parser.add_argument('--skip', type=float, default=0, help='seconds after the first traced tick')
    parser.add_argument('--seconds', type=float, help='length of the window after --skip')
    parser.add_argument('--chunk-packets', action='store_true', help='count sent chunk packets by connection')
    args = parser.parse_args()
    if not math.isfinite(args.skip) or args.skip < 0:
        parser.error('--skip must be finite and nonnegative')
    if args.seconds is not None and (not math.isfinite(args.seconds) or args.seconds <= 0):
        parser.error('--seconds must be finite and positive')
    event_types = 'jdk.MethodTrace,jdk.GCPhasePause'
    if args.chunk_packets:
        event_types += ',minecraft.PacketSent'
    try:
        raw = subprocess.check_output(
            [args.jfr, 'print', '--json', '--stack-depth', '0',
             '--events', event_types, str(args.recording)],
            timeout=60,
        )
        events = json.loads(raw)['recording']['events']
        result = summarize(events, args.skip, args.seconds, chunk_packets=args.chunk_packets)
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        parser.exit(1, f'{error}\n')
    print(json.dumps(result, indent=2))


if __name__ == '__main__':
    main()