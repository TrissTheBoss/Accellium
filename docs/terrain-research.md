# Terrain noise research probe

This standalone probe compares a NumPy CPU reference with an optional OpenCL GPU kernel. It evaluates three octaves of integer value noise on square tiles. It uses synthetic inputs and runs outside Minecraft. The server has no dependency on this tool.

```sh
python -m pip install numpy
python scripts/terrain-noise.py --sizes 32,128,512 --repeats 3

python -m pip install pyopencl
python scripts/terrain-noise.py --list-devices
python scripts/terrain-noise.py --opencl --device 0 --max-buffer-mib 16 --gpu-timeout 60 --repeats 3
```

OpenCL device discovery requires a GPU driver with an OpenCL runtime. The CPU path imports only NumPy. Device indexes come from the discovery output on the same host. The CPU and GPU use identical inputs, including negative origins, coordinates crossing lattice boundaries, signed 64-bit seeds and dimension salts. Each measured result is serialized as little-endian unsigned 32-bit values and checked by SHA-256 against the CPU reference.

A GPU subprocess contains one in-order command queue and one reusable output buffer per active tile size. The effective buffer cap is the smallest of the configured budget, the device allocation limit, and one-quarter of reported device memory. This cap covers the output buffer. The driver manages its own context and compiler memory. Requests wait for readback before the next dispatch. Device errors, timeout, or any mismatch cause the tool to return the CPU measurements and an explicit fallback reason.

The JSON associates every wall-clock sample and checksum with its tile width and input case. OpenCL setup time is reported separately. Warmed GPU timings include dispatch and blocking readback. Input coordinates are computed on the device from scalar arguments. Comparing these results characterizes this fixture only. Minecraft terrain parity requires a separate study of its actual noise functions, seed semantics and supported world generation configurations.

The kernel uses the documented PyOpenCL program, kernel and buffer interfaces. [Programs and kernels](https://documen.tician.de/pyopencl/runtime_program.html) · [Device memory](https://documen.tician.de/pyopencl/runtime_memory.html)
## Native Windows results

Two consecutive native Windows trials compared the NumPy reference with the Radeon RX 6800 XT. The driver reported `gfx1030`, OpenCL 2.0 AMD-APP 3652.0. The trials used Python 3.13.14, NumPy 2.5.5, PyOpenCL 2026.1.5, and a 16 MiB output-buffer budget. They covered eight widths with four repeats per input case. All 256 measured GPU outputs matched the same-host CPU results. An independent native smoke test also matched 20 checksums at five widths against CPU output computed under WSL.

```sh
python scripts/terrain-noise.py --require-opencl --device 0 --sizes 8,16,32,64,128,256,512,1024 --repeats 4
```

| Tile width | CPU wall time, ms | OpenCL wall time, ms | GPU kernel, ms | GPU readback, ms |
| ---: | ---: | ---: | ---: | ---: |
| 32 | 0.315–0.403 | 0.194–0.218 | 0.001 | 0.002 |
| 128 | 1.390–1.399 | 0.213–0.314 | 0.001 | 0.004 |
| 512 | 42.336–42.395 | 0.396–0.444 | 0.015 | 0.108–0.116 |
| 1024 | 158.439–162.462 | 0.756–0.827 | 0.060 | 0.320–0.338 |

Ranges span the two per-trial medians. Wall time includes dispatch and blocking readback. Device event timings describe kernel execution and transfer separately. Setup took about 604–975 ms and was excluded from warmed samples. The result uses one GPU, an allocation-heavy NumPy reference, and a synthetic workload. It gives no Minecraft speedup estimate. The next comparison needs an optimized CPU reference and a numerical function representative of Minecraft terrain.

Use `--require-opencl` when a measurement must use the GPU. It writes the CPU fallback report and exits with status 1 if GPU execution or parity fails. Verified this behavior by requesting a 1024-wide tile with a 1 MiB buffer cap.

## Minecraft Perlin interpolation fixture

`--workload perlin-blend` exercises the last stage of the pinned Minecraft 26.3 Perlin calculation. The Paper patch shows `PerlinNoise.sampleAndLerp` applying three `Mth.smoothstep(float)` weights and `Mth.lerp3(float, ...)` to eight corner dot products. The pinned server bytecode confirms the float32 operation order. The CPU path reuses its NumPy working buffers. The OpenCL kernel disables floating-point contraction so intermediate results can be checked bit for bit.

The input includes three fractions and eight supplied corner values per sample. Fixtures use four seeded input cases and include exact zero and the nearest float below one along all axes. The seed and dimension salts select fixture data. Minecraft's permutation, gradient selection, real world coordinates, and dimension-specific density functions are outside this fixture.

```sh
python scripts/terrain-noise.py --workload perlin-blend --require-opencl --sizes 8,16,32,64,128,256,512 --repeats 4
```

The device cap covers 48 bytes per sample, including input and output buffers. Input generation occurs outside the timed interval. Timed GPU samples include a full input upload and blocking output readback. Driver event times and workload wall time are retained separately in the JSON.

| Tile width | CPU wall time, ms | OpenCL wall time, ms |
| ---: | ---: | ---: |
| 32 | 0.036 | 0.164–0.197 |
| 128 | 0.091–0.094 | 0.265–0.289 |
| 256 | 0.333–0.378 | 0.493–0.511 |
| 512 | 1.473–1.532 | 1.466–1.478 |

These are median ranges across two native Radeon RX 6800 XT trials. All 224 GPU output hashes matched their CPU reference. OpenCL was slower through width 256, and the 512-wide batch traded places between trials. The useful next workload is a fused stage that also computes corner dot products on-device and measures the smaller resulting input transfer.

## Fused Perlin gradient and interpolation fixture

The fused kernel uses the 16 gradient directions confirmed in the pinned Minecraft 26.3 bytecode. Each sample uploads four float32 fractions and one 32-bit word containing eight corner gradient indexes. The original Y fraction is supplied separately from the Y coordinate used in the dot products. The device computes the eight dot products, then fades and interpolates them in the same order as the earlier fixture. The comparison uses the non-contracted arithmetic path. It leaves seeded permutation lookup and coordinate generation outside the kernel and uses synthetic gradient selectors.

Use either mode on the Radeon to compare the same inputs and output. The expanded mode prepares the corner dot products before timing the GPU, so the GPU-to-GPU comparison excludes that CPU preparation cost. Each mode's CPU reference computes both stages. Both GPU wall-clock timings include input upload and blocking output readback.

```sh
python scripts/terrain-noise.py --workload perlin-gradients --require-opencl --sizes 8,32,128,256,512 --repeats 4
python scripts/terrain-noise.py --workload perlin-gradients-expanded --require-opencl --sizes 8,32,128,256,512 --repeats 4
```

| Tile width | CPU wall time, ms | Packed OpenCL, ms | Expanded OpenCL, ms |
| ---: | ---: | ---: | ---: |
| 32 | 0.226–0.233 | 0.159–0.178 | 0.215–0.220 |
| 128 | 1.524–1.731 | 0.235–0.252 | 0.386–0.434 |
| 256 | 6.345–6.864 | 0.364–0.398 | 0.639–0.649 |
| 512 | 33.073–34.280 | 1.112–1.137 | 1.672–1.817 |

The ranges span medians across both run orders on the RX 6800 XT. All 320 OpenCL hashes matched the CPU reference, and all 160 packed/expanded pairs matched. Each packed input uses 20 bytes rather than the expanded layout's 44. Including output, a 512-wide tile uses 6 MiB in packed mode and 12 MiB in expanded mode. The strict-mode fallback behaved as expected with an 8 MiB budget.

These timings establish a benefit from packing and fusing this fixture on one device. The NumPy reference is separate from the server's JVM implementation. The next comparison needs equivalent JVM timings and the pinned seeded permutation stage before estimating any benefit inside the server.

## Seeded Minecraft JVM comparison

`TerrainJvmFixture.java` constructs the pinned Minecraft 26.3 `PerlinNoise`
with `RandomSource.create(seed)`. For each point it extracts the seeded
permutation choices and float fractions, then records the result of the
actual JVM `get(x, y, z)` call. `terrain-jvm-compare.py` compares those
results bit for bit with the existing CPU calculation and, when requested,
the OpenCL kernel. Fixture generation runs on the JVM. The comparison also sends the seeded permutation table and lattice coordinates to a second OpenCL kernel, which performs the permutation lookup on the GPU.
The test uses one noise instance, a fixed Y of -4.125, and a horizontal
grid with 1/16 spacing. It does not evaluate a complete density function or
the server's chunk generation pipeline.

Supply the locally installed server jar and its dependency jars. The
following PowerShell example uses the previously prepared isolated instance
and a local JDK 25. The Minecraft jar and libraries are not part of this
repository. Install NumPy for the CPU path and PyOpenCL for the optional GPU
comparison.

```powershell
$instance = '<path-to-isolated-server-instance>'
$server = Join-Path $instance 'versions/26.3/server-26.3.jar'
$libraries = Get-ChildItem (Join-Path $instance 'libraries') -Filter '*.jar' -Recurse |
    ForEach-Object { $_.FullName }
$classes = Join-Path $env:TEMP 'accellium-terrain-jvm'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$dependencies = (@($server) + $libraries) -join ';'
javac -cp $dependencies -d $classes scripts/TerrainJvmFixture.java
$classpath = (@($classes, $server) + $libraries) -join ';'
python scripts/terrain-jvm-compare.py --classpath $classpath --device 0 --width 32 --seed -1 --x -17 --z -33
```

On Windows with the RX 6800 XT and OpenCL AMD-APP 3652.0, three 32 by 32
fixtures matched the pinned JVM bit for bit on both CPU and GPU. The
seed and origin pairs were `0, (0, 0)`, `-1, (-17, -33)`, and
`-9223372036854775808, (-30000000, 29999000)`. That is 3,072 matching
samples per backend. The GPU permutation kernel also matched all 3,072 samples. This is a parity check and does not measure JVM or
server performance. Further work needs timed equivalent JVM and GPU
workloads, device coverage, coordinate edge cases, and the actual density
pipeline before any server integration.

## Timed seeded fixture

The comparison also reports `jvm_elapsed_ns` and, with `--device`,
`seeded_gpu_elapsed_ns`. Use `--warmups` and `--repeats` to choose
between 1 and 50 runs for each. The JVM loop times coordinate calculation
and calls to `PerlinNoise.get`. The GPU loop times uploading the prepared
float fractions, lattice coordinates and permutation table, kernel dispatch,
and blocking readback. Each measured GPU output is checked against the JVM
fixture. Initialization, JVM fixture generation, GPU context creation and
GPU input preparation are outside the timed intervals. The JVM and GPU do
different amounts of preparation, so these samples alone cannot establish
an end-to-end speedup.

A Windows smoke check used seed -1, origin (-17, -33), width 32, three
warmups and three measured runs on the RX 6800 XT. All measured GPU outputs
matched the JVM. A separate CPU-only run used seed 0, width 8, one warmup
and one measured run and matched the reference. These checks establish that
both modes execute and report samples. A reproducible performance study
still needs repeated trials, appropriate warmup, and comparable preparation
costs.

## Full-coordinate research path

The comparison includes an experimental OpenCL kernel that receives the
seeded JVM permutation and offsets, then computes coordinate wrapping,
lattice positions, gradients and interpolation on the device. It requires
OpenCL double precision. The timed interval includes the permutation and
offset uploads, kernel dispatch and readback. The JVM interval includes
coordinate generation and `PerlinNoise.get`. Context creation and sampler
construction are excluded from both intervals.

The `--y` and `--scale` options select the vertical position and horizontal
coordinate scale. When the GPU worker fails, times out or returns a mismatch,
the comparison retries the diagnostic on the JVM reference and records an
`opencl_fallback` reason. Add `--require-opencl` to return a failing exit
status on fallback. No world data is changed by this tool.

`terrain-matrix.py` prepares a bounded set of seeds, positions, heights
and scales for one or more GPU indexes. It records individual reports and
failures in JSON and exits unsuccessfully if a case fails. For example, after
compiling the JVM fixture and constructing the classpath shown above:

```powershell
python scripts/terrain-matrix.py --classpath $classpath --device 0 > terrain-matrix.json
```

The results below cover selected cases for the full-coordinate kernel and
fallback. The complete matrix and server-side recovery remain to be verified.

## Two-layer noise stack

`TerrainStackFixture.java` builds a Minecraft `NoiseStack` with two seeded
Perlin instances from one `RandomSource`. The layers use frequencies 1 and
2 and float amplitudes 1 and 0.5. `terrain-stack-compare.py` compares the
stack output with the OpenCL `perlin_stack` kernel, records warmed timings,
and returns the JVM report when the GPU worker fails or returns a mismatch.
The GPU timed interval includes uploading both permutation tables and offsets
and reading the results. The JVM interval includes coordinate generation and
the stack sampling call. Each GPU run is checked against the JVM output.

Compile the second fixture into the same class directory and run the
comparison using the classpath constructed above:

```powershell
javac -cp $dependencies -d $classes scripts/TerrainStackFixture.java
python scripts/terrain-stack-compare.py --classpath $classpath --device 0 --require-opencl
python scripts/terrain-matrix.py --classpath $classpath --workload stack --device 0 > terrain-stack-matrix.json
```

This two-layer stack is a controlled sample of the pinned stack API. The
full matrix remains to be run. Minecraft's normal noise setup,
other noise types and density-function graph remain outside this fixture.

## Normal-noise fixture

`TerrainNormalFixture.java` constructs the pinned JVM implementation with
`NormalNoise.createParity(-3, 1.0, 1.0, 1.0)` and the selected random seed.
It extracts each Perlin layer's permutation, offsets, frequency and amplitude
from the resulting stack. The fixture rejects unsupported layer types and
more than 32 layers. This research-only extraction uses reflection against
the pinned Minecraft classes.

The `normal` workload in `terrain-stack-compare.py` uploads these parameters
to the `perlin_normal` OpenCL kernel. The kernel evaluates the layers and
accumulates their float results in stack order. Every GPU output is compared
bit for bit against the JVM fixture. Device errors, timeouts and mismatches
produce a JVM fallback report. The timings include GPU parameter uploads,
dispatch and readback. The JVM timing includes coordinate generation and
normal-noise evaluation. Sampler construction and GPU context setup are
outside both intervals.

Compile the fixture with the classpath constructed above and select the new
workload:

```powershell
javac -cp $dependencies -d $classes scripts/TerrainNormalFixture.java
python scripts/terrain-stack-compare.py --classpath $classpath --workload normal --device 0 --require-opencl
python scripts/terrain-matrix.py --classpath $classpath --workload normal --device 0 > terrain-normal-matrix.json
```

The fixture uses one explicit normal noise configuration. Other parameter sets, legacy generation, density-function
graphs and server integration require further work.

## Density-function checkpoint

The `density` workload constructs and compiles one Minecraft density graph
that squares a normal-noise sampler. It evaluates integer block coordinates
through the JVM density sampler. The GPU path scales the same coordinates,
evaluates the exported normal-noise layers and squares the result. The
existing comparison runner checks every output against the JVM and reports a
fallback if the GPU worker fails or returns a mismatch.

After compiling `TerrainNormalFixture.java`, the checkpoint can be run with:

```powershell
python scripts/terrain-stack-compare.py --classpath $classpath --workload density --y -4 --device 0 --require-opencl
python scripts/terrain-matrix.py --classpath $classpath --workload density --device 0 > terrain-density-matrix.json
```

This is one deliberately small graph. Other density operations, data-driven
world-generation settings and dimension-specific graphs are outside its
scope. Selected cases have been run as recorded below. Full matrix execution
and further fallback checks remain outstanding.

## GPU verification on 2026-12-11

On Windows with the Radeon RX 6800 XT and AMD-APP 3652.0, the
full-coordinate Perlin, two-layer stack, normal-noise and density workloads
each passed an initial 32 by 32 check at seed 0. Each workload also passed
two 32 by 32 cases at height -64 and scale 1, using seed -1 at (-17, -33)
and seed -9223372036854775808 at (-30000000, 29999000). Every checked GPU
sample matched its pinned JVM reference bit for bit. The additional eight
JSON reports are retained locally in `accellium-gpu-parity-2026-12-11.zip`
with SHA-256 `86c881d645abe1348b3845823f23557e417a71991ca4f81f4ebee6a2471f20cb`.

The normal-noise comparison returned a JVM fallback with exit status 0 when
GPU index 999 was requested. The same request with `--require-opencl`
returned exit status 1. This covers an unavailable device. Timeout and
deliberate mismatch recovery remain unverified.

The first fixture build exposed protected access to Minecraft's stack layer,
which was corrected using reflection. The density reference also needed game
version and registry initialization. Bootstrap logging contaminated the
binary stream, so the density fixture now writes its binary payload to a
temporary file. The corrected fixtures compiled and the four initial checks
passed. Full matrix execution, further devices, other noise configurations
and density graphs remain outstanding.

## Batched volume comparison

The `volume` workload calls the pinned Minecraft `Noise.addToVolume` on a
three-dimensional `DensityVolume`, using the actual JVM buffer as the
reference. The OpenCL candidate preserves the volume's Y-major ordering and
scales coordinates in the same order as the stack's volume path. Each
candidate batch is compared bit for bit with the JVM buffer, and the runner
reports CPU fallback on mismatch or device failure.

```powershell
javac -cp $dependencies -d $classes scripts/TerrainNormalFixture.java
python scripts/terrain-stack-compare.py --classpath $classpath --workload volume --y -4 --width 32 --height 4 --device 0 --require-opencl
python scripts/terrain-matrix.py --classpath $classpath --workload volume --device 0 > terrain-volume-matrix.json
```

On the Radeon RX 6800 XT, two 32 by 4 by 32 volumes matched the cached
Minecraft JVM bit for bit. The first used seed 0, origin (0, -4, 0), and
scale 1/16. The second used seed -9223372036854775808, origin
(-30000000, -64, 29999000), and scale 1. The density regression also passed
at seed 0. These are isolated samples using a single normal-noise
configuration. Non-unit volume steps, different horizontal and vertical
scales, other drivers, and the Paper-modified server volume implementation
have not been verified. This research path is not yet attached to the server.
