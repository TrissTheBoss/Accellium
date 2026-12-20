#!/usr/bin/env python3
"""Compare isolated terrain workloads on CPU and optional OpenCL."""
import argparse
import hashlib
import json
import platform
from pathlib import Path
import statistics
import subprocess
import sys
import time

CASES = (
    (0, 0, 0, 0),
    (-17, -33, -1, 1),
    (31, -1, -(2**63), 2),
    (-30_000_000, 29_999_000, 2**63 - 1, 0),
)
BIAS = 1 << 30
MAX_WIDTH = 2048
KERNEL = Path(__file__).with_name('terrain-noise.cl')


def seed_word(seed, dimension):
    return (seed ^ (seed >> 32) ^ (dimension * 0x9e3779b1)) & 0xffffffff


def cpu_terrain(np, width, x, z, seed):
    def lattice(cx, cz, key):
        hashed = key ^ (cx * np.uint32(0x9e3779b1)) ^ (cz * np.uint32(0x85ebca77))
        hashed = (hashed ^ (hashed >> 16)) * np.uint32(0x7feb352d)
        hashed = (hashed ^ (hashed >> 15)) * np.uint32(0x846ca68b)
        return (hashed ^ (hashed >> 16)) & np.uint32(65535)

    def blend(a, b, weight, step):
        return (a * (step - weight) + b * weight) // step

    columns = np.arange(x + BIAS, x + BIAS + width, dtype=np.uint32)[None, :]
    rows = np.arange(z + BIAS, z + BIAS + width, dtype=np.uint32)[:, None]
    output = np.zeros((width, width), dtype='<u4')
    for step in (32, 16, 8):
        cx, cz = columns // step, rows // step
        wx, wz = columns % step, rows % step
        key = np.uint32(seed)
        a = blend(lattice(cx, cz, key), lattice(cx + 1, cz, key), wx, step)
        b = blend(lattice(cx, cz + 1, key), lattice(cx + 1, cz + 1, key), wx, step)
        output += blend(a, b, wz, step) * (step // 8)
        seed ^= 0x27d4eb2d
    return output


def blend_fixture(np, width, case):
    x, z, seed, dimension = case
    key = hashlib.sha256(f'{x}:{z}:{seed}:{dimension}'.encode('ascii')).digest()
    rng = np.random.Generator(np.random.PCG64(int.from_bytes(key[:16], 'little')))
    samples = width * width
    data = rng.random((11, samples), dtype=np.float32)
    data[3:] *= np.float32(4)
    data[3:] -= np.float32(2)
    data[:3, ::16] = 0
    data[:3, 1::16] = np.nextafter(np.float32(1), np.float32(0))
    return (data.astype('<f4', copy=False),)


def cpu_blend_factory(np, width):
    samples = width * width
    weights = np.empty((3, samples), dtype=np.float32)
    scratch = np.empty(samples, dtype=np.float32)
    lanes = np.empty((4, samples), dtype=np.float32)

    def interpolate(target, a, b, weight):
        np.subtract(b, a, out=target)
        np.multiply(target, weight, out=target)
        np.add(a, target, out=target)

    def compute(data):
        fractions = data[:3]
        # The quintic uses t*t*t as a separate product, as the scalar kernel does.
        for axis in range(3):
            t = fractions[axis]
            np.multiply(t, t, out=scratch)
            np.multiply(scratch, t, out=scratch)
            np.multiply(t, 6, out=weights[axis])
            weights[axis] -= 15
            weights[axis] *= t
            weights[axis] += 10
            weights[axis] *= scratch
        for lane in range(4):
            interpolate(lanes[lane], data[3 + lane * 2], data[4 + lane * 2], weights[0])
        interpolate(scratch, lanes[0], lanes[1], weights[1])
        interpolate(lanes[0], lanes[2], lanes[3], weights[1])
        interpolate(lanes[1], scratch, lanes[0], weights[2])
        return lanes[1].astype('<f4', copy=False), ()
    return compute


# GradientNoise.GRADIENT order from the pinned Minecraft 26.3 server.
GRADIENTS = (
    (1, 1, 0), (-1, 1, 0), (1, -1, 0), (-1, -1, 0),
    (1, 0, 1), (-1, 0, 1), (1, 0, -1), (-1, 0, -1),
    (0, 1, 1), (0, -1, 1), (0, 1, -1), (0, -1, -1),
    (1, 1, 0), (0, -1, 1), (-1, 1, 0), (0, -1, -1),
)


def gradient_fixture(np, width, case):
    key = hashlib.sha256(repr(case).encode('ascii')).digest()
    rng = np.random.Generator(np.random.PCG64(int.from_bytes(key[:16], 'little')))
    count = width * width
    data = np.empty((5, count), dtype='<u4')
    fractions = data[:4].view('<f4')
    fractions[:] = rng.random((4, count), dtype=np.float32)
    fractions[:3, ::16] = 0
    fractions[:3, 1::16] = np.nextafter(np.float32(1), np.float32(0))
    data[4] = rng.integers(0, 2**32, size=count, dtype=np.uint32)
    return (data,)


def gradient_corners_factory(np, width):
    count = width * width
    table = np.asarray(GRADIENTS, dtype=np.float32).T.copy()
    expanded = np.empty((11, count), dtype='<f4')
    offsets = np.empty((3, count), dtype=np.float32)
    indexes = np.empty(count, dtype=np.uint32)
    term = np.empty(count, dtype=np.float32)

    def prepare(data):
        fractions = data[:4].view('<f4')
        expanded[0] = fractions[0]
        expanded[1] = fractions[3]
        expanded[2] = fractions[2]
        np.subtract(fractions[:3], np.float32(1), out=offsets)
        for corner in range(8):
            np.right_shift(data[4], 4 * corner, out=indexes)
            indexes[:] &= 15
            target = expanded[3 + corner]
            np.take(table[0], indexes, out=target, mode='clip')
            np.multiply(target, offsets[0] if corner & 1 else fractions[0], out=target)
            for axis in (1, 2):
                np.take(table[axis], indexes, out=term, mode='clip')
                np.multiply(term, offsets[axis] if corner & (1 << axis) else fractions[axis], out=term)
                np.add(target, term, out=target)
        return expanded
    return prepare


def cpu_gradients_factory(np, width):
    expand = gradient_corners_factory(np, width)
    blend = cpu_blend_factory(np, width)
    return lambda data: blend(expand(data))


def expanded_gradient_fixture(np, width, case):
    packed, = gradient_fixture(np, width, case)
    return (gradient_corners_factory(np, width)(packed),)


def value_fixture(_width, case):
    x, z, seed, dimension = case
    return x, z, seed_word(seed, dimension)


def gpu_devices(cl):
    devices = []
    for platform in cl.get_platforms():
        try:
            devices.extend(platform.get_devices(device_type=cl.device_type.GPU))
        except cl.Error as error:
            if error.code != cl.status_code.DEVICE_NOT_FOUND:
                raise
    return devices


def device_info(device):
    return dict(name=device.name.strip(), vendor=device.vendor.strip(),
                platform=device.platform.name.strip(), driver=device.driver_version.strip(),
                global_mem_bytes=device.global_mem_size, max_alloc_bytes=device.max_mem_alloc_size,
                compute_units=device.max_compute_units, opencl_version=device.version)


def measure(factory, prepare, sizes, repeats):
    series = []
    for width in sizes:
        compute = factory(width)
        compute(*prepare(width, CASES[0]))
        runs = []
        for ordinal in range(repeats * len(CASES)):
            case_index = ordinal % len(CASES)
            inputs = prepare(width, CASES[case_index])
            start = time.perf_counter_ns()
            output, events = compute(*inputs)
            elapsed = time.perf_counter_ns() - start
            digest = hashlib.sha256(memoryview(output).cast('B')).hexdigest()
            sample = dict(case=case_index, elapsed_ns=elapsed, sha256=digest)
            if events:
                sample.update({f'{name}_ns': event.profile.end - event.profile.start
                               for name, event in events})
            runs.append(sample)
        series.append(dict(width=width, runs=runs))
        del compute, output, events
    return series


def opencl_worker(np, args, sizes):
    import pyopencl as cl

    devices = gpu_devices(cl)
    if args.list_devices:
        return [dict(index=index, **device_info(device)) for index, device in enumerate(devices)]
    if not 0 <= args.device < len(devices):
        raise ValueError(f'GPU index {args.device} unavailable ({len(devices)} found)')
    device = devices[args.device]
    if not device.endian_little:
        raise ValueError('the kernel output format requires a little-endian device')
    budget = min(args.max_buffer_mib * 2**20, device.max_mem_alloc_size, device.global_mem_size // 4)
    blend = args.workload != 'value-noise'
    fused = args.workload == 'perlin-gradients'
    input_words = 5 if fused else (11 if blend else 0)
    bytes_per_sample = 4 * (input_words + 1)
    if any(width * width * bytes_per_sample > budget for width in sizes):
        raise ValueError(f'workload exceeds the effective GPU buffer budget of {budget} bytes')

    start = time.perf_counter_ns()
    context = cl.Context([device])
    queue = cl.CommandQueue(context, properties=cl.command_queue_properties.PROFILING_ENABLE)
    source = KERNEL.read_bytes()
    program = cl.Program(context, source.decode('utf-8')).build()
    if fused:
        kernel = program.perlin_gradients
    else:
        kernel = program.perlin_blend if blend else program.terrain
    setup_ns = time.perf_counter_ns() - start

    def factory(width):
        output = np.empty(width * width, dtype='<f4' if blend else '<u4')
        buffer = cl.Buffer(context, cl.mem_flags.WRITE_ONLY, output.nbytes)

        if blend:
            input_buffer = cl.Buffer(context, cl.mem_flags.READ_ONLY, input_words * output.nbytes)

            def compute_blend(data):
                upload = cl.enqueue_copy(queue, input_buffer, data, is_blocking=False)
                execution = kernel(queue, (width * width,), None, input_buffer, buffer)
                readback = cl.enqueue_copy(queue, output, buffer, is_blocking=True)
                return output, (('upload', upload), ('kernel', execution), ('readback', readback))
            return compute_blend

        def compute(x, z, seed):
            execution = kernel(queue, (width * width,), None, np.uint32(width), np.int32(x),
                               np.int32(z), np.uint32(seed), buffer)
            readback = cl.enqueue_copy(queue, output, buffer, is_blocking=True)
            return output, (('kernel', execution), ('readback', readback))
        return compute

    fixtures = {'perlin-blend': blend_fixture, 'perlin-gradients': gradient_fixture,
                'perlin-gradients-expanded': expanded_gradient_fixture}
    fixture = fixtures.get(args.workload)
    prepare = (lambda width, case: fixture(np, width, case)) if fixture else value_fixture
    return dict(device=device_info(device), budget_bytes=budget, setup_ns=setup_ns,
                pyopencl=cl.VERSION_TEXT, kernel_sha256=hashlib.sha256(source).hexdigest(),
                series=measure(factory, prepare, sizes, args.repeats))


def check_parity(cpu, gpu):
    if len(cpu) != len(gpu):
        raise ValueError('OpenCL returned an incomplete series')
    for reference, candidate in zip(cpu, gpu):
        if reference['width'] != candidate['width']:
            raise ValueError('OpenCL returned an unexpected batch size')
        expected = [(run['case'], run['sha256']) for run in reference['runs']]
        actual = [(run['case'], run['sha256']) for run in candidate['runs']]
        if expected != actual:
            raise ValueError(f'CPU/OpenCL parity failed at width {reference["width"]}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--workload', choices=('value-noise', 'perlin-blend', 'perlin-gradients', 'perlin-gradients-expanded'), default='value-noise')
    parser.add_argument('--opencl', action='store_true', help='enable the optional GPU comparison')
    parser.add_argument('--require-opencl', action='store_true',
                        help='enable OpenCL and return a failure status on fallback')
    parser.add_argument('--list-devices', action='store_true', help='list available OpenCL GPUs')
    parser.add_argument('--device', type=int, default=0, help='index from --list-devices')
    parser.add_argument('--sizes', default='32,128,512', help='comma-separated tile widths')
    parser.add_argument('--repeats', type=int, default=2, help='runs per seed and origin')
    parser.add_argument('--max-buffer-mib', type=int, default=16)
    parser.add_argument('--gpu-timeout', type=int, default=60, help='seconds for the GPU subprocess')
    parser.add_argument('--worker', action='store_true', help=argparse.SUPPRESS)
    args = parser.parse_args()
    if args.list_devices and args.require_opencl:
        parser.error('--require-opencl compares results and cannot be used with --list-devices')
    args.opencl = args.opencl or args.require_opencl
    try:
        sizes = tuple(map(int, args.sizes.split(',')))
    except ValueError:
        parser.error('sizes must contain integers')
    max_width = 512 if args.workload != 'value-noise' else MAX_WIDTH
    if not 1 <= len(sizes) <= 8 or len(set(sizes)) != len(sizes) or any(
        not 1 <= width <= max_width for width in sizes
    ):
        parser.error(f'supply 1 to 8 distinct widths between 1 and {max_width}')
    if not 1 <= args.repeats <= 10 or not 1 <= args.max_buffer_mib <= 64 or not 1 <= args.gpu_timeout <= 600:
        parser.error('repeats, buffer limit or GPU timeout is outside the supported range')
    try:
        import numpy as np
    except ImportError:
        parser.exit(2, 'The terrain research tool requires NumPy.\n')

    if args.worker:
        try:
            print(json.dumps(opencl_worker(np, args, sizes)))
        except Exception as error:
            parser.exit(1, f'{type(error).__name__}: {error}\n')
        return

    if args.list_devices or args.opencl:
        try:
            worker = subprocess.run([sys.executable, __file__, *sys.argv[1:], '--worker'],
                                    capture_output=True, text=True, timeout=args.gpu_timeout)
            if worker.returncode:
                raise RuntimeError(worker.stderr.strip()[-1000:] or f'worker exit {worker.returncode}')
            gpu = json.loads(worker.stdout)
        except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as error:
            gpu = None
            failure = str(error)
        if args.list_devices:
            if gpu is None:
                parser.exit(1, f'OpenCL discovery failed: {failure}\n')
            print(json.dumps(gpu, indent=2))
            return

    if args.workload == 'perlin-blend':
        cpu = measure(lambda width: cpu_blend_factory(np, width),
                      lambda width, case: blend_fixture(np, width, case), sizes, args.repeats)
        workload = 'perlin-blend-float32-v1'
    elif args.workload.startswith('perlin-gradients'):
        cpu = measure(lambda width: cpu_gradients_factory(np, width),
                      lambda width, case: gradient_fixture(np, width, case), sizes, args.repeats)
        workload = f'{args.workload}-float32-v1'
    else:
        cpu = measure(lambda width: lambda x, z, seed: (cpu_terrain(np, width, x, z, seed), ()),
                      value_fixture, sizes, args.repeats)
        workload = 'integer-value-noise-2d-v1'
    report = dict(schema=2, workload=workload, numpy=np.__version__,
                  python=platform.python_version(), system=platform.system(),
                  release=platform.release(), machine=platform.machine(),
                  sizes=sizes, repeats_per_case=args.repeats,
                  cases=[dict(x=x, z=z, seed=seed, dimension_salt=dim) for x, z, seed, dim in CASES],
                  backend='cpu', cpu=cpu)
    if args.opencl:
        report['opencl_request'] = dict(device_index=args.device, max_buffer_mib=args.max_buffer_mib,
                                        timeout_seconds=args.gpu_timeout)
    if args.opencl and gpu is not None:
        try:
            check_parity(cpu, gpu['series'])
        except ValueError as error:
            failure = str(error)
        else:
            report.update(backend='opencl', opencl=gpu,
                          cpu_to_opencl_median_ratio=[
                              dict(width=c['width'], ratio=statistics.median(r['elapsed_ns'] for r in c['runs'])
                                   / statistics.median(r['elapsed_ns'] for r in g['runs']))
                              for c, g in zip(cpu, gpu['series'])
                          ])
    if args.opencl and report['backend'] == 'cpu':
        report['opencl_fallback'] = failure
    print(json.dumps(report, indent=2))
    return int(args.require_opencl and report['backend'] != 'opencl')


if __name__ == '__main__':
    sys.exit(main())