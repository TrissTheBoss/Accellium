#!/usr/bin/env python3
"""Compare Minecraft noise stacks with isolated OpenCL kernels."""
import argparse
import hashlib
import importlib.util
import json
import math
from pathlib import Path
import subprocess
import sys
import tempfile
import time

import numpy as np

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('terrain_noise', HERE / 'terrain-noise.py')
terrain = importlib.util.module_from_spec(spec)
spec.loader.exec_module(terrain)


def compare_gpu(data, args):
    import pyopencl as cl

    count = args.width * args.width * (args.height if args.workload == 'volume' else 1)
    header = count * 4
    if args.workload in ('normal', 'density', 'volume'):
        if len(data) < header + 4:
            raise ValueError('incomplete JVM normal-noise fixture')
        layers = int.from_bytes(data[header:header + 4], 'little')
        if not 1 <= layers <= 32 or len(data) != header + 4 + layers * 292:
            raise ValueError('invalid JVM normal-noise layers')
        header += 4
        stride = 292
    else:
        layers = 2
        stride = 280
        if len(data) != header + layers * stride:
            raise ValueError('incomplete JVM stack fixture')
    expected = np.frombuffer(data, dtype='<u4', count=count)
    permutation = np.empty(layers * 256, dtype=np.uint8)
    offsets = np.empty(layers * 3, dtype='<f8')
    frequencies = np.empty(layers, dtype='<f8')
    amplitudes = np.empty(layers, dtype='<f4')
    for layer in range(layers):
        start = header + layer * stride
        permutation[layer * 256:(layer + 1) * 256] = np.frombuffer(
            data, dtype=np.uint8, count=256, offset=start)
        offsets[layer * 3:(layer + 1) * 3] = np.frombuffer(
            data, dtype='<f8', count=3, offset=start + 256)
        if args.workload in ('normal', 'density', 'volume'):
            frequencies[layer] = np.frombuffer(data, dtype='<f8', count=1, offset=start + 280)[0]
            amplitudes[layer] = np.frombuffer(data, dtype='<f4', count=1, offset=start + 288)[0]
    devices = terrain.gpu_devices(cl)
    if not 0 <= args.device < len(devices):
        raise ValueError(f'GPU index {args.device} unavailable')
    device = devices[args.device]
    budget = min(16 * 2**20, device.max_mem_alloc_size, device.global_mem_size // 4)
    if count * 4 + layers * 292 > budget:
        raise ValueError(f'fixture exceeds GPU buffer budget of {budget} bytes')
    if not device.endian_little or not device.double_fp_config:
        raise ValueError('the kernel requires little-endian OpenCL float64 support')
    context = cl.Context([device])
    queue = cl.CommandQueue(context)
    program = cl.Program(context, terrain.KERNEL.read_text(encoding='utf-8')).build()
    kernel = program.perlin_normal if args.workload in ('normal', 'density', 'volume') else program.perlin_stack
    perm_buffer = cl.Buffer(context, cl.mem_flags.READ_ONLY, permutation.nbytes)
    offset_buffer = cl.Buffer(context, cl.mem_flags.READ_ONLY, offsets.nbytes)
    if args.workload in ('normal', 'density', 'volume'):
        frequency_buffer = cl.Buffer(context, cl.mem_flags.READ_ONLY, frequencies.nbytes)
        amplitude_buffer = cl.Buffer(context, cl.mem_flags.READ_ONLY, amplitudes.nbytes)
    output = np.empty(count, dtype='<u4')
    target = cl.Buffer(context, cl.mem_flags.WRITE_ONLY, output.nbytes)
    timings = []
    for run in range(-args.warmups, args.repeats):
        start = time.perf_counter_ns()
        cl.enqueue_copy(queue, perm_buffer, permutation, is_blocking=False)
        cl.enqueue_copy(queue, offset_buffer, offsets, is_blocking=False)
        if args.workload in ('normal', 'density', 'volume'):
            cl.enqueue_copy(queue, frequency_buffer, frequencies, is_blocking=False)
            cl.enqueue_copy(queue, amplitude_buffer, amplitudes, is_blocking=False)
            kernel(queue, (count,), None, np.uint32(args.width), np.int32(args.x),
                   np.int32(args.z), np.float64(args.y), np.float64(args.scale),
                   np.uint32(layers), offset_buffer, perm_buffer, frequency_buffer,
                   amplitude_buffer, np.uint32({'normal': 0, 'density': 1, 'volume': 2}[args.workload]),
                   np.uint32(args.height if args.workload == 'volume' else 1), target)
        else:
            kernel(queue, (count,), None, np.uint32(args.width), np.int32(args.x),
                   np.int32(args.z), np.float64(args.y), np.float64(args.scale),
                   offset_buffer, perm_buffer, target)
        cl.enqueue_copy(queue, output, target, is_blocking=True)
        elapsed = time.perf_counter_ns() - start
        mismatches = int(np.count_nonzero(output != expected))
        if mismatches:
            raise ValueError(f'GPU parity failed in run {run} for {mismatches} samples')
        if run >= 0:
            timings.append(elapsed)
    return dict(device=terrain.device_info(device), gpu_elapsed_ns=timings,
                gpu_sha256=hashlib.sha256(output.tobytes()).hexdigest())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--classpath', required=True)
    parser.add_argument('--workload', choices=('stack', 'normal', 'density', 'volume'), default='stack')
    parser.add_argument('--java', default='java')
    parser.add_argument('--device', type=int)
    parser.add_argument('--require-opencl', action='store_true')
    parser.add_argument('--seed', type=int, default=0)
    parser.add_argument('--width', type=int, default=32)
    parser.add_argument('--height', type=int, default=4)
    parser.add_argument('--x', type=int, default=0)
    parser.add_argument('--y', type=float, default=-4.125)
    parser.add_argument('--z', type=int, default=0)
    parser.add_argument('--scale', type=float, default=0.0625)
    parser.add_argument('--warmups', type=int, default=5)
    parser.add_argument('--repeats', type=int, default=5)
    parser.add_argument('--timeout', type=int, default=60)
    parser.add_argument('--worker', action='store_true', help=argparse.SUPPRESS)
    args = parser.parse_args()
    if not 1 <= args.height <= 32 or args.width * args.width * args.height > 4000000:
        parser.error('height must be 1 to 32 and volume size at most 4000000')
    if args.require_opencl and args.device is None:
        parser.error('--require-opencl requires --device')
    if not 1 <= args.width <= 512 or not 1 <= args.warmups <= 50 or not 1 <= args.repeats <= 50:
        parser.error('width must be 1 to 512 and warmups and repeats must be 1 to 50')
    if (not 1 <= args.timeout <= 600 or not math.isfinite(args.y) or abs(args.y) > 30000000
            or not math.isfinite(args.scale) or not 0 < args.scale <= 16):
        parser.error('invalid timeout, y coordinate or scale')
    if args.workload in ('density', 'volume') and (not args.y.is_integer() or
            args.x + args.width - 1 > 2147483647 or args.z + args.width - 1 > 2147483647):
        parser.error('density workload requires integral y and valid integer block positions')
    if args.worker:
        data = sys.stdin.buffer.read(args.width * args.width * (args.height if args.workload == 'volume' else 1) * 4 + 4 + 32 * 292 + 1)
        print(json.dumps(compare_gpu(data, args)))
        return 0
    try:
        with tempfile.TemporaryDirectory(prefix='accellium-density-') as directory:
            output_path = Path(directory) / 'fixture.bin'
            fixture_args = ([args.workload, str(output_path)] if args.workload in ('density', 'volume') else [])
            if args.workload == 'volume':
                fixture_args.append(str(args.height))
            fixture = subprocess.run(
                [args.java, '-cp', args.classpath,
                 'TerrainNormalFixture' if args.workload in ('normal', 'density', 'volume') else 'TerrainStackFixture', str(args.seed),
                 str(args.width), str(args.x), str(args.z), str(args.warmups), str(args.repeats),
                 str(args.y), str(args.scale), *fixture_args], capture_output=True, timeout=args.timeout, check=True)
            fixture_data = output_path.read_bytes() if args.workload in ('density', 'volume') else fixture.stdout
        count = args.width * args.width * (args.height if args.workload == 'volume' else 1)
        if args.workload in ('normal', 'density', 'volume'):
            header = count * 4
            if len(fixture_data) < header + 4:
                raise ValueError('incomplete JVM normal-noise fixture')
            layers = int.from_bytes(fixture_data[header:header + 4], 'little')
            if not 1 <= layers <= 32 or len(fixture_data) != header + 4 + layers * 292:
                raise ValueError('invalid JVM normal-noise layers')
        elif len(fixture_data) != count * 4 + 560:
            raise ValueError('incomplete JVM stack fixture')
        jvm_timings = json.loads(fixture.stderr.decode('utf-8').splitlines()[-1])
        if len(jvm_timings) != args.repeats:
            raise ValueError('unexpected JVM timing count')
        report = dict(workload=args.workload, backend='jvm', seed=args.seed, width=args.width,
                      height=args.height if args.workload == 'volume' else 1, x=args.x, y=args.y,
                      z=args.z, scale=args.scale, warmups=args.warmups, repeats=args.repeats,
                      jvm_elapsed_ns=jvm_timings,
                      jvm_sha256=hashlib.sha256(fixture_data[:count * 4]).hexdigest())
        if args.device is not None:
            try:
                worker = subprocess.run([sys.executable, __file__, *sys.argv[1:], '--worker'],
                                        input=fixture_data, capture_output=True,
                                        timeout=args.timeout, check=True)
                report.update(json.loads(worker.stdout))
                report['backend'] = 'opencl'
            except (OSError, subprocess.SubprocessError, ValueError) as error:
                detail = getattr(error, 'stderr', b'')
                report['opencl_fallback'] = (detail.decode('utf-8', errors='replace')[-2000:]
                                             if detail else str(error))
    except (IndexError, OSError, subprocess.SubprocessError, ValueError) as error:
        detail = getattr(error, 'stderr', b'')
        if detail:
            detail = detail.decode('utf-8', errors='replace')[-2000:]
        parser.exit(1, f'Comparison failed: {error}\n{detail}\n')
    print(json.dumps(report, indent=2))
    return int(args.require_opencl and report['backend'] != 'opencl')


if __name__ == '__main__':
    sys.exit(main())
