#!/usr/bin/env python3
"""Compare the terrain research kernels with the locally supplied Minecraft JVM."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import sys

import numpy as np

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('terrain_noise', HERE / 'terrain-noise.py')
terrain = importlib.util.module_from_spec(spec)
spec.loader.exec_module(terrain)


def compare(data, width, device):
    count = width * width
    if len(data) != (count * 36 + 256):
        raise ValueError(f'JVM fixture has {len(data)} bytes, expected {(count * 36 + 256)}')
    words = np.frombuffer(data, dtype='<u4', count=9 * count).reshape(9, count)
    permutation = np.frombuffer(data, dtype=np.uint8, count=256, offset=36 * count).copy()
    inputs = words[:5].copy()
    expected = words[5].copy()
    actual, _ = terrain.cpu_gradients_factory(np, width)(inputs)
    cpu = actual.view('<u4')
    report = {
        'width': width,
        'expected_sha256': hashlib.sha256(expected.tobytes()).hexdigest(),
        'cpu_sha256': hashlib.sha256(cpu.tobytes()).hexdigest(),
        'cpu_mismatches': int(np.count_nonzero(cpu != expected)),
    }
    if device is not None:
        import pyopencl as cl
        devices = terrain.gpu_devices(cl)
        if not 0 <= device < len(devices):
            raise ValueError(f'GPU index {device} unavailable ({len(devices)} found)')
        selected = devices[device]
        budget = min(16 * 2**20, selected.max_mem_alloc_size, selected.global_mem_size // 4)
        if count * 52 + 256 > budget:
            raise ValueError(f'fixture exceeds GPU buffer budget of {budget} bytes')
        if not selected.endian_little:
            raise ValueError('the fixture requires a little-endian device')
        context = cl.Context([selected])
        queue = cl.CommandQueue(context)
        program = cl.Program(context, terrain.KERNEL.read_text(encoding='utf-8')).build()
        source = cl.Buffer(context, cl.mem_flags.READ_ONLY | cl.mem_flags.COPY_HOST_PTR, hostbuf=inputs)
        output = np.empty(count, dtype='<u4')
        target = cl.Buffer(context, cl.mem_flags.WRITE_ONLY, output.nbytes)
        program.perlin_gradients(queue, (count,), None, source, target)
        cl.enqueue_copy(queue, output, target, is_blocking=True)
        report.update(device=terrain.device_info(selected),
                      gpu_sha256=hashlib.sha256(output.tobytes()).hexdigest(),
                      gpu_mismatches=int(np.count_nonzero(output != expected)))
        seeded_inputs = np.concatenate((words[:4], words[6:9])).copy()
        seeded_source = cl.Buffer(context, cl.mem_flags.READ_ONLY | cl.mem_flags.COPY_HOST_PTR,
                                  hostbuf=seeded_inputs)
        permutation_buffer = cl.Buffer(context, cl.mem_flags.READ_ONLY | cl.mem_flags.COPY_HOST_PTR,
                                       hostbuf=permutation)
        program.perlin_seeded(queue, (count,), None, seeded_source, permutation_buffer, target)
        cl.enqueue_copy(queue, output, target, is_blocking=True)
        report.update(seeded_gpu_sha256=hashlib.sha256(output.tobytes()).hexdigest(),
                      seeded_gpu_mismatches=int(np.count_nonzero(output != expected)))
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--classpath', required=True, help='compiled fixture, server and libraries')
    parser.add_argument('--java', default='java')
    parser.add_argument('--width', type=int, default=32)
    parser.add_argument('--seed', type=int, default=0)
    parser.add_argument('--x', type=int, default=0)
    parser.add_argument('--z', type=int, default=0)
    parser.add_argument('--device', type=int, help='compare with this OpenCL GPU index')
    parser.add_argument('--timeout', type=int, default=60)
    parser.add_argument('--worker', action='store_true', help=argparse.SUPPRESS)
    args = parser.parse_args()
    if not 1 <= args.width <= 512 or not 1 <= args.timeout <= 600:
        parser.error('width must be 1 to 512 and timeout must be 1 to 600 seconds')
    if args.worker:
        data = sys.stdin.buffer.read(args.width * args.width * 36 + 257)
        print(json.dumps(compare(data, args.width, args.device)))
        return 0
    try:
        fixture = subprocess.run(
            [args.java, '-cp', args.classpath, 'TerrainJvmFixture', str(args.seed),
             str(args.width), str(args.x), str(args.z)],
            capture_output=True, timeout=args.timeout, check=True,
        )
        worker = subprocess.run(
            [sys.executable, __file__, *sys.argv[1:], '--worker'], input=fixture.stdout,
            capture_output=True, timeout=args.timeout, check=True,
        )
        report = json.loads(worker.stdout)
    except (OSError, subprocess.SubprocessError, ValueError) as error:
        detail = getattr(error, 'stderr', b'')
        if detail:
            detail = detail.decode('utf-8', errors='replace')[-2000:]
        parser.exit(1, f'Comparison failed: {error}\n{detail}\n')
    report.update(seed=args.seed, x=args.x, z=args.z)
    print(json.dumps(report, indent=2))
    return int(report['cpu_mismatches'] != 0 or report.get('gpu_mismatches', 0) != 0 or
               report.get('seeded_gpu_mismatches', 0) != 0)


if __name__ == '__main__':
    sys.exit(main())