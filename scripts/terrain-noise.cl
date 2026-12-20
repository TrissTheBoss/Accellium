uint lattice(uint x, uint z, uint seed) {
    uint h = seed ^ (x * 0x9e3779b1U) ^ (z * 0x85ebca77U);
    h = (h ^ (h >> 16)) * 0x7feb352dU;
    h = (h ^ (h >> 15)) * 0x846ca68bU;
    return (h ^ (h >> 16)) & 65535U;
}

uint blend(uint a, uint b, uint weight, uint step) {
    return (a * (step - weight) + b * weight) / step;
}

__kernel void terrain(uint width, int origin_x, int origin_z, uint seed,
                      __global uint *output) {
    uint i = (uint)get_global_id(0);
    uint x = (uint)(origin_x + (int)(i % width) + 1073741824);
    uint z = (uint)(origin_z + (int)(i / width) + 1073741824);
    uint value = 0;
    for (uint step = 32; step >= 8; step >>= 1) {
        uint cell_x = x / step, cell_z = z / step;
        uint a = blend(lattice(cell_x, cell_z, seed), lattice(cell_x + 1, cell_z, seed), x % step, step);
        uint b = blend(lattice(cell_x, cell_z + 1, seed), lattice(cell_x + 1, cell_z + 1, seed), x % step, step);
        value += blend(a, b, z % step, step) * (step / 8);
        seed ^= 0x27d4eb2dU;
    }
    output[i] = value;
}
#pragma OPENCL FP_CONTRACT OFF

float fade(float t) {
    return (t * t * t) * (t * (t * 6.0f - 15.0f) + 10.0f);
}

float interpolate(float a, float b, float weight) {
    return a + weight * (b - a);
}

__kernel void perlin_blend(__global const float *input, __global float *output) {
    size_t i = get_global_id(0);
    size_t n = get_global_size(0);
    float x = fade(input[i]);
    float y = fade(input[n + i]);
    float z = fade(input[2 * n + i]);
    float a = interpolate(input[3 * n + i], input[4 * n + i], x);
    float b = interpolate(input[5 * n + i], input[6 * n + i], x);
    float c = interpolate(input[7 * n + i], input[8 * n + i], x);
    float d = interpolate(input[9 * n + i], input[10 * n + i], x);
    output[i] = interpolate(interpolate(a, b, y), interpolate(c, d, y), z);
}

__constant char gradient_directions[16][3] = {
    {1, 1, 0}, {-1, 1, 0}, {1, -1, 0}, {-1, -1, 0},
    {1, 0, 1}, {-1, 0, 1}, {1, 0, -1}, {-1, 0, -1},
    {0, 1, 1}, {0, -1, 1}, {0, 1, -1}, {0, -1, -1},
    {1, 1, 0}, {0, -1, 1}, {-1, 1, 0}, {0, -1, -1}
};

float perlin_gradient_sample(float x, float y, float z, float fade_y, uint packed) {
    fade_y = fade(fade_y);
    float corners[8];
    for (uint corner = 0; corner < 8; ++corner) {
        uint index = (packed >> (4 * corner)) & 15u;
        float dx = (corner & 1u) ? x - 1.0f : x;
        float dy = (corner & 2u) ? y - 1.0f : y;
        float dz = (corner & 4u) ? z - 1.0f : z;
        corners[corner] = (float)gradient_directions[index][0] * dx
                        + (float)gradient_directions[index][1] * dy
                        + (float)gradient_directions[index][2] * dz;
    }
    float fade_x = fade(x);
    float a = interpolate(corners[0], corners[1], fade_x);
    float b = interpolate(corners[2], corners[3], fade_x);
    float c = interpolate(corners[4], corners[5], fade_x);
    float d = interpolate(corners[6], corners[7], fade_x);
    return interpolate(interpolate(a, b, fade_y), interpolate(c, d, fade_y), fade(z));
}

__kernel void perlin_gradients(__global const uint *input, __global float *output) {
    size_t i = get_global_id(0);
    size_t n = get_global_size(0);
    output[i] = perlin_gradient_sample(as_float(input[i]), as_float(input[n + i]),
        as_float(input[2 * n + i]), as_float(input[3 * n + i]), input[4 * n + i]);
}

__kernel void perlin_seeded(__global const uint *input, __global const uchar *permutation,
                            __global float *output) {
    size_t i = get_global_id(0);
    size_t n = get_global_size(0);
    uint cell_x = input[4 * n + i];
    uint cell_y = input[5 * n + i];
    uint cell_z = input[6 * n + i];
    uint packed = 0;
    for (uint corner = 0; corner < 8; ++corner) {
        uint x = (cell_x + (corner & 1u)) & 255u;
        uint y = (cell_y + ((corner >> 1) & 1u)) & 255u;
        uint z = (cell_z + ((corner >> 2) & 1u)) & 255u;
        uint first = permutation[x];
        uint second = permutation[(first + y) & 255u];
        uint gradient = permutation[(second + z) & 255u] & 15u;
        packed |= gradient << (4 * corner);
    }
    output[i] = perlin_gradient_sample(as_float(input[i]), as_float(input[n + i]),
        as_float(input[2 * n + i]), as_float(input[3 * n + i]), packed);
}
#ifdef cl_khr_fp64
#pragma OPENCL EXTENSION cl_khr_fp64 : enable

double minecraft_wrap(double value) {
    const double half_round_off = 0x1.fffffffffffffp23;
    if (value >= -half_round_off && value < half_round_off) {
        return value;
    }
    return value - floor(value / 33554432.0 + 0.5) * 33554432.0;
}

float perlin_at(double x, double y, double z, __global const double *offsets,
                __global const uchar *permutation) {
    x = minecraft_wrap(x) + offsets[0];
    y = minecraft_wrap(y) + offsets[1];
    z = minecraft_wrap(z) + offsets[2];
    int cell_x = (int)floor(x);
    int cell_y = (int)floor(y);
    int cell_z = (int)floor(z);
    uint packed = 0;
    for (uint corner = 0; corner < 8; ++corner) {
        uint px = ((uint)cell_x + (corner & 1u)) & 255u;
        uint py = ((uint)cell_y + ((corner >> 1) & 1u)) & 255u;
        uint pz = ((uint)cell_z + ((corner >> 2) & 1u)) & 255u;
        uint first = permutation[px];
        uint second = permutation[(first + py) & 255u];
        packed |= ((uint)permutation[(second + pz) & 255u] & 15u) << (4 * corner);
    }
    float fx = (float)(x - (double)cell_x);
    float fy = (float)(y - (double)cell_y);
    float fz = (float)(z - (double)cell_z);
    return perlin_gradient_sample(fx, fy, fz, fy, packed);
}

__kernel void perlin_coordinates(uint width, int origin_x, int origin_z, double origin_y, double scale,
                                 __global const double *offsets,
                                 __global const uchar *permutation, __global float *output) {
    size_t i = get_global_id(0);
    double x = ((double)origin_x + (double)(i % width)) * scale;
    double z = ((double)origin_z + (double)(i / width)) * scale;
    output[i] = perlin_at(x, origin_y, z, offsets, permutation);
}

__kernel void perlin_stack(uint width, int origin_x, int origin_z, double origin_y, double scale,
                           __global const double *offsets, __global const uchar *permutations,
                           __global float *output) {
    size_t i = get_global_id(0);
    double x = ((double)origin_x + (double)(i % width)) * scale;
    double z = ((double)origin_z + (double)(i / width)) * scale;
    float sum = 0.0f;
    sum += perlin_at(x, origin_y, z, offsets, permutations);
    sum += 0.5f * perlin_at(x * 2.0, origin_y * 2.0, z * 2.0,
                            offsets + 3, permutations + 256);
    output[i] = sum;
}

__kernel void perlin_normal(uint width, int origin_x, int origin_z, double origin_y, double scale,
                            uint layer_count, __global const double *offsets,
                            __global const uchar *permutations, __global const double *frequencies,
                            __global const float *amplitudes, uint mode, uint height, __global float *output) {
    size_t i = get_global_id(0);
    size_t horizontal = mode == 2 ? i / height : i;
    double block_x = (double)origin_x + (double)(horizontal % width);
    double block_z = (double)origin_z + (double)(horizontal / width);
    double block_y = origin_y + (mode == 2 ? (double)(i % height) : 0.0);
    double x = block_x * scale;
    double z = block_z * scale;
    float sum = 0.0f;
    double y = mode ? block_y * scale : block_y;
    for (uint layer = 0; layer < layer_count; ++layer) {
        double frequency = frequencies[layer];
        double layer_x = mode == 2 ? block_x * (scale * frequency) : x * frequency;
        double layer_y = mode == 2 ? block_y * (scale * frequency) : y * frequency;
        double layer_z = mode == 2 ? block_z * (scale * frequency) : z * frequency;
        float value = perlin_at(layer_x, layer_y, layer_z,
                                offsets + 3 * layer, permutations + 256 * layer);
        sum += amplitudes[layer] * value;
    }
    output[i] = mode == 1 ? sum * sum : sum;
}
#endif
#ifdef cl_khr_fp64
__kernel void server_volume(uint sx, uint sy, int ox, int oy, int oz, int dx, int dy, int dz,
                            uint layers, __global const double *params,
                            __global const uchar *perms, __global const float *amps,
                            __global float *output) {
    size_t i = get_global_id(0);
    uint column = (uint)(i / sy);
    double x = (int)((uint)ox + (column % sx) * (uint)dx);
    double y = (int)((uint)oy + (uint)(i % sy) * (uint)dy);
    double z = (int)((uint)oz + (column / sx) * (uint)dz);
    float result = 0.0f;
    for (uint layer = 0; layer < layers; ++layer) {
        __global const double *state = params + 5 * layer;
        result += amps[layer] * perlin_at(x * state[3], y * state[4], z * state[3],
                                         state, perms + 256 * layer);
    }
    output[i] = result;
}
#endif
