#!/usr/bin/env python3
"""Run the seeded terrain comparison over a bounded compatibility matrix."""
import argparse
import json
from pathlib import Path
import platform
import subprocess
import sys
import time

COMPARISONS = {
    'perlin': Path(__file__).with_name('terrain-jvm-compare.py'),
    'stack': Path(__file__).with_name('terrain-stack-compare.py'),
    'normal': Path(__file__).with_name('terrain-stack-compare.py'),
    'density': Path(__file__).with_name('terrain-stack-compare.py'),
    'volume': Path(__file__).with_name('terrain-stack-compare.py'),
}
SEEDS = (0, -1, -(2**63), 2**63 - 1)
ORIGINS = ((0, 0), (-17, -33), (-30_000_000, 29_999_000),
           (16_777_215, -16_777_216))
HEIGHTS = (-64.0, -4.125, 320.0)
SCALES = (0.0625, 1.0)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--classpath', required=True)
    parser.add_argument('--workload', choices=tuple(COMPARISONS), default='perlin')
    parser.add_argument('--java', default='java')
    parser.add_argument('--device', type=int, action='append', required=True,
                        help='OpenCL GPU index, repeat to cover multiple devices')
    parser.add_argument('--width', type=int, default=16)
    parser.add_argument('--warmups', type=int, default=5)
    parser.add_argument('--repeats', type=int, default=5)
    parser.add_argument('--timeout', type=int, default=120,
                        help='maximum seconds for each case')
    args = parser.parse_args()
    if not 1 <= len(args.device) <= 8 or len(set(args.device)) != len(args.device):
        parser.error('specify between 1 and 8 distinct device indexes')
    if not 1 <= args.width <= 512 or not 1 <= args.timeout <= 600:
        parser.error('width must be 1 to 512 and timeout must be 1 to 600')
    if not 1 <= args.warmups <= 50 or not 1 <= args.repeats <= 50:
        parser.error('warmups and repeats must be 1 to 50')

    results = []
    for device in args.device:
        for seed in SEEDS:
            for x, z in ORIGINS:
                heights = (-64.0, -4.0, 320.0) if args.workload in ('density', 'volume') else HEIGHTS
                for y in heights:
                    for scale in SCALES:
                        case = dict(device=device, seed=seed, x=x, y=y, z=z, scale=scale)
                        command = [
                            sys.executable, str(COMPARISONS[args.workload]), '--classpath', args.classpath,
                            '--java', args.java, '--device', str(device), '--require-opencl',
                            '--seed', str(seed), '--x', str(x), '--y', str(y), '--z', str(z),
                            '--scale', str(scale), '--width', str(args.width),
                            '--warmups', str(args.warmups), '--repeats', str(args.repeats),
                            '--timeout', str(args.timeout),
                        ]
                        if args.workload in ('normal', 'density', 'volume'):
                            command.extend(('--workload', args.workload))
                        try:
                            process = subprocess.run(command, capture_output=True, text=True,
                                                     timeout=args.timeout * 3 + 10)
                            case['exit_code'] = process.returncode
                            if process.stdout:
                                case['report'] = json.loads(process.stdout)
                            if process.stderr:
                                case['stderr'] = process.stderr[-2000:]
                        except (OSError, ValueError, subprocess.TimeoutExpired) as error:
                            case['error'] = str(error)
                        results.append(case)
    failed = sum('error' in case or case.get('exit_code') != 0 for case in results)
    print(json.dumps(dict(schema=1, python=platform.python_version(), system=platform.system(),
                          timestamp_utc=time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime()),
                          workload=args.workload, width=args.width, warmups=args.warmups, repeats=args.repeats,
                          failed_cases=failed, cases=results), indent=2))
    return int(failed != 0)


if __name__ == '__main__':
    sys.exit(main())
