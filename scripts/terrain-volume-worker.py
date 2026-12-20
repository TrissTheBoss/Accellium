"""Verify private Fabric terrain volume requests using OpenCL."""
from pathlib import Path
import struct
import sys

import numpy as np
import pyopencl as cl


LAYOUT = np.dtype([('permutation', 'u1', 256), ('state', '<f8', 5), ('amplitude', '<f4')])


class VolumeWorker:
    def __init__(self, device_index):
        devices = [device for platform in cl.get_platforms() for device in platform.get_devices()
                   if device.type & cl.device_type.GPU]
        if not 0 <= device_index < len(devices):
            raise ValueError('GPU index unavailable')
        device = devices[device_index]
        if not device.endian_little or not device.double_fp_config:
            raise ValueError('GPU capabilities insufficient')
        self.budget = min(1024 * 1024, device.max_mem_alloc_size, device.global_mem_size // 4)
        self.context = cl.Context([device])
        self.queue = cl.CommandQueue(self.context)
        source = Path(__file__).with_name('terrain-noise.cl').read_text(encoding='utf-8')
        program = cl.Program(self.context, source).build()
        self.kernel = cl.Kernel(program, 'server_volume')

    def sample(self, path):
        with path.open('rb') as request:
            data = request.read(56 + 32 * 300 + 1)
        sx, sy, sz, ox, oy, oz, dx, dy, dz, layers = struct.unpack_from('<10i', data)
        count = sx * sy * sz
        if (min(sx, sy, sz, dx, dy, dz) <= 0 or not 256 <= count <= 131072
                or not 1 <= layers <= 32 or len(data) != 56 + layers * 300):
            raise ValueError('invalid terrain volume request')
        if count * 4 + layers * 300 > self.budget:
            raise ValueError('GPU memory budget insufficient')

        records = np.frombuffer(data, dtype=LAYOUT, count=layers, offset=56)
        buffers = [cl.Buffer(self.context, cl.mem_flags.READ_ONLY | cl.mem_flags.COPY_HOST_PTR,
                             hostbuf=np.ascontiguousarray(records[field]))
                   for field in ('state', 'permutation', 'amplitude')]
        output = np.empty(count, dtype='<f4')
        target = cl.Buffer(self.context, cl.mem_flags.WRITE_ONLY, output.nbytes)
        self.kernel(self.queue, (count,), None, np.uint32(sx), np.uint32(sy),
                    *map(np.int32, (ox, oy, oz, dx, dy, dz)), np.uint32(layers),
                    *buffers, target)
        cl.enqueue_copy(self.queue, output, target, is_blocking=True)
        return output.tobytes()


def main(args):
    if len(args) == 3 and args[0] == '--persistent':
        directory = Path(args[1])
        worker = VolumeWorker(int(args[2]))
        temporary = directory / 'response.tmp'
        response = directory / 'response'
        while signal := sys.stdin.buffer.read(1):
            if signal != b'\x01':
                raise ValueError('invalid terrain worker signal')
            temporary.write_bytes(worker.sample(directory / 'request'))
            temporary.replace(response)
    elif len(args) == 2:
        path = Path(args[0])
        path.write_bytes(VolumeWorker(int(args[1])).sample(path))
    else:
        raise ValueError('expected [--persistent] path device')


if __name__ == '__main__':
    main(sys.argv[1:])
