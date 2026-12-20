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

## Experimental Fabric server integration

Set JVM properties before the server jar argument to enable live volume verification.

```text
-Daccellium.opencl.worker=/absolute/path/to/scripts/terrain-volume-worker.py
-Daccellium.opencl.python=/absolute/path/to/python
-Daccellium.opencl.device=0
```

Keep the worker next to terrain-noise.cl and install NumPy and PyOpenCL in the selected Python environment. The worker property enables the feature on restart. The Fabric sampler computes the CPU volume and, when the verifier is idle, copies its raw bits and the sampler parameters. A single background worker compares the snapshot with the GPU output. The verifier leaves the CPU volume in place. Busy samples are skipped without queueing. The subprocess has a five-second deadline, and a mismatch or worker error disables verification until restart. JVM shutdown interrupts the worker and cleans up its subprocess and request file. Snapshotting consumes CPU time on the generation thread, and the worker still incurs GPU and process startup overhead. Production acceleration remains pending.

Set `-Daccellium.opencl.persistent=true` to test the bundled worker's
persistent mode. It starts on the first accepted request and retains one
OpenCL device context, command queue and compiled kernel until failure
or JVM shutdown. Each request still allocates only its bounded buffers.
The Java worker writes one request file in a private temporary directory
and sends one byte on the subprocess input. Python publishes the completed
response by renaming it into place. That mode uses the same one-request
limit and bitwise checks. The legacy one-shot worker interface remains
the default when the persistent flag is omitted.

### Live Fabric smoke test on 2026-12-12

Built the bootstrap on Windows with ` .\gradlew.bat :bootstrap:fabricJar --offline`. Two loopback instances used isolated worlds with seed 42. The Radeon RX 6800 XT matched the server CPU bit for bit on the first reported 1,225-sample terrain volume in both instances. The regular worker run reached readiness, force-loaded chunk (512, 512), saved and exited with status 0. Its restart used unavailable device index 999 and fell back to the CPU before force-loading chunk (1024, 1024), saving and exiting with status 0.

A separate run deliberately exited the worker after one successful request. The server logged that it had disabled OpenCL, continued generating terrain, saved, and reopened the same world on restart. Both launches exited with status 0. The regular GPU run reported 49.050 seconds to readiness. This smoke test did not control startup conditions for a performance comparison. Timeout, deliberate bit mismatch, and world-wide block comparisons remain unverified.

Raw logs are in the local temporary directories accellium-live-gpu-ogk4hri6 and accellium-live-gpu-zc5_sx7u.

### Rebuilt candidate verification on 2026-12-16

The isolated candidate used main at `de3afa89` with the local performance
and research work overlaid. The Windows Fabric bootstrap SHA-256 was
`a70e62f7908c14fddd021554c425a0a85d7dd0512860fc94e791b43375292d19`.

The same JAR ran on Windows with OpenCL off, with a worker stalled past
its deadline, with a correctly sized response filled with NaNs, and on
the Radeon RX 6800 XT. All runs saved and stopped cleanly. The two
injected failures each disabled OpenCL once, and the saved blocks and
biomes in the two sampled Overworld chunks matched the CPU-only control.
The live OpenCL run reported bitwise equality for its first 1,225-sample
volume and logged no disablement. Its saved chunks nevertheless differed
at 30 block positions, mostly aquatic vegetation and water. Three fresh
CPU-only controls matched each other and all differed from the OpenCL
save at 30 positions. The fixture used seed 17291729, disabled random
ticks before force-loading chunks (512, 512) and (513, 512), and saved
them in fixed command order. The run did not control wall-clock delays
between generation steps, so the cause of the differences remains open.

The standalone Minecraft volume fixture passed bitwise equality in six
runs on the same GPU. It used seed 0, origin (0, -64, 0), scale 1/16,
height 16, ten warmups and fifteen measured batches per run. Widths ran
in order 16, 32, 64, 64, 32, 16. The median GPU batch includes input
transfers, kernel execution and output transfer. The worker wall time
covers process launch, initialization, compilation, warmups, measured
batches and parity checks. The WSL acceptance suite was active on the
same host, so the timings are exploratory.

| Samples | JVM medians, ms | GPU medians, ms | GPU worker wall times, s |
| --- | --- | --- | --- |
| 4,096 | 0.959, 1.045 | 0.527, 0.618 | 1.177, 1.551 |
| 16,384 | 1.280, 3.731 | 0.606, 0.666 | 1.291, 1.450 |
| 65,536 | 4.612, 5.260 | 0.545, 0.577 | 1.642, 1.714 |

The raw timing arrays, fixture scripts, save comparisons and logs are
in `accellium-m5-rebuilt-verification-2026-12-16.zip` in the workspace.
SHA-256 `c4d65f774760f626cc3cefaafdcc450dcf6fdee41b7fade7e4e8444ac5f73da95`.
The process-per-request implementation still has no demonstrated
end-to-end crossover. Keep the verifier opt-in and investigate the
saved-block differences under matched timing before progressing to M6.

### Frozen-tick and read-only comparison

The follow-up used fresh loopback worlds on Windows with the same seed,
view and simulation distances, and two target chunks as the earlier trial.
The harness froze normal ticks before force-loading either target, set the
Overworld random-tick speed to zero, waited for each chunk to load in order,
flushed the save, and stopped. The saved world clock read tick 1 in every
completed CPU and GPU parity trial.

With the original JAR, the two CPU controls matched exactly. The GPU runs
differed from the CPU controls at 65 and 29 block positions and from each
other at 39. The device reported volume parity and stayed enabled in both
runs. Freezing ticks controlled simulation progress while asynchronous
generation continued.

The verifier now leaves the CPU density buffer in place after comparison.
`:bootstrap:fabricJar --offline --stacktrace` and the bootstrap archive
checker passed on the isolated checkout. The updated JAR SHA-256 was
`9193368ab325e27233ba7dbb3dac9e239815151e9b122dd08d9d858312e6bea2`.
On that JAR, the CPU control matched both earlier frozen CPU controls.
The GPU-enabled save still differed from its CPU control at 30 positions.
The timeout and deliberate-mismatch runs each disabled the worker once,
saved cleanly, and matched the CPU control in both sampled chunks. The
read-only run shows that writing GPU floats back to the CPU buffer was
unnecessary for the saved-block differences to occur.

One additional read-only pair captured `minecraft.ChunkGeneration`
events with JFR. For the 30 neighboring chunks at x=510..515 and
z=510..514, structure start and reference completion orders matched.
Biome, terrain and feature completion orders differed. The traced saves
differed at 47 block positions across the two sampled chunks. This
identifies a generation-order difference to investigate. The trace alone
cannot assign a cause to individual block changes. OpenCL remains opt-in.

The comparison scripts, block coordinates, saved metadata, raw JFR event
exports and logs are in `accellium-m5-frozen-world-verification-2026-12-16.zip`.
SHA-256 `70675b9420ed966748639578ea7e86a5ae3733929f6527fe85979e33aa042d59`.

### Generation order and biome decoration controls

Both controls reused the read-only Fabric candidate
`9193368ab325e27233ba7dbb3dac9e239815151e9b122dd08d9d858312e6bea2` and the
same fresh-world, frozen-tick fixture. Minecraft's pinned
`Util.maxAllowedExecutorThreads` honors `-Dmax.bg.threads=1`. The CPU
control finished with one background worker in its chunk event trace.
The GPU-enabled run was stopped during spawn after roughly two and a half
minutes. The partial JFR contained three completed terrain events and a
thread dump showed the generation worker waiting for the verifier
subprocess. This isolated run produced no completed save comparison.

A separate CPU/GPU pair used the normal worker limit with Minecraft's
diagnostic flags `-DMC_DEBUG_ENABLED=true` and
`-DMC_DEBUG_DISABLE_FEATURES=true`. These skip the call from
`ChunkStatusTasks.generateFeatures` to biome decoration. Both runs
reached readiness, saved and stopped, and the GPU verifier reported
bitwise volume equality. The two sampled chunks matched in every saved
block state and biome value, and contained no kelp or seagrass. With
decoration enabled, the earlier traced pair differed by 47 block
positions. In the diagnostic pair, nearby terrain and feature status
completion orders still differed. This narrows the observed difference
to biome decoration or its interaction with neighboring generation for
the sampled case. Disabling features is a diagnostic control.

The isolated delay-control JAR
`2da964cc036799097a15e0305e0ee53095bcaa4afb2128e020fc9a1cc3066304`
substituted a 350 ms sleep for the OpenCL subprocess after a sampler
acquired the existing one-request gate. It used the original CPU volume.
The first attempt omitted the worker property that enables the Mixin,
so it is retained as an inactive control. In the effective retry, the
worker property enabled the Mixin and a thread dump confirmed the
sampler was sleeping in the test branch. No OpenCL subprocess ran.

The effective CPU delay changed terrain and feature completion order and
reproduced the exact saved blocks and biomes of the earlier frozen GPU
run that differed from its CPU control at 29 block positions. The
undelayed CPU control matched the earlier CPU saves. Together with the
decoration-disabled comparison, this shows that blocking the sampler can
alter decoration in this workload. The diagnostic delay exists only in
the isolated test JAR. Keep OpenCL experimental and use a verifier that
can drop work instead of blocking generation for the next comparison.

The local archive `accellium-m5-generation-order-2026-12-16.zip` contains
the fixtures, raw chunk event exports, and save comparisons.
SHA-256 `6f373380f4e696618ca404f783458f1fa0f53d5afa4da95da4d3575063782e6c`.

### Bounded background verification

`TerrainOpenCl` reserves one request, snapshots the CPU bits and the
serialized sampler parameters, and hands those arrays to a single
background worker. The worker has no queue. Requests arriving while a
snapshot or verification is in progress are skipped. The background task
owns its arrays and never accesses the live sampler, density buffer or
world. The existing five-second subprocess deadline and bitwise
comparison remain in place.

On Windows, `:bootstrap:fabricJar --offline --stacktrace` and the
bootstrap archive check passed for candidate SHA-256
`bbdc0d4a341af6cc822bf012673a5508e91d012f6ef267177cb43ad71785a978`.
On the Radeon RX 6800 XT, two CPU/GPU pairs used the same frozen-tick
fixture with decoration enabled. The second pair ran GPU first and
captured JFR chunk-generation events. All four worlds matched in saved
block states and biome values for both sampled Overworld chunks. The
GPU reported bitwise parity in both runs. Completion order still varied
in the traced pair, even though its sampled saves matched.

A worker programmed to sleep for 60 seconds started once. The server
reached readiness, loaded both targets and completed `save-all flush`
before the verifier reported its five-second timeout. The deliberate
mismatch run also disabled verification. Both saves matched the CPU
control. A separate JVM shutdown fixture exited with an active child and
verified that neither the worker process nor its request file remained.

The local archive `accellium-m5-background-verifier-2026-12-16.zip`
contains the harnesses, logs, saved-block comparisons and JFR exports.
SHA-256 `c270aaac4a126624bc331d4773147f72d6ea6856f5e7922dd056ade2580d726d`.
The verifier remains opt-in. Repeat with broader worlds, loaders and
devices before drawing compatibility or performance conclusions.

### Two-seed vanilla world matrix

The Windows fixture reused the background verifier JAR
`bbdc0d4a341af6cc822bf012673a5508e91d012f6ef267177cb43ad71785a978`.
It generated four fresh worlds with frozen ticks, normal biome decoration
and fixed console command order. Both CPU/GPU pairs saved and reopened.
The second pair ran GPU first. Each world sampled four Overworld,
three Nether and three End chunks, using positive and negative chunk
coordinates. Persisted generation settings confirmed both seeds.
Persisted dimension gamerules confirmed random ticks were disabled.

| Seed | Chunks compared per save | First-save CPU/GPU differences | Reopened CPU/GPU differences |
| --- | ---: | ---: | ---: |
| `17291729` | 10 | 0 | 0 |
| `-9223372036854775808` | 10 | 0 | 0 |

For seed 17291729, reopening changed 127 spruce-leaf distance values
and one Nether lava block in each world. For the minimum signed-long
seed, reopening updated 64 jungle and oak leaf-distance values in each world.
The CPU and GPU saves still matched, including those changes. All
sampled block states and biomes were compared and the force-load
entries were confirmed after reopen.

The worker returned four results per seed, including three within 64
blocks in X and Z of sampled Overworld chunks. No results were recorded
near the sampled Nether or End chunks. A separate probe allowed six
seconds before and after each dimension, ran Nether and End first, and
still recorded a result only near the Overworld target. The configured
Nether and End final-density graphs in the pinned server JAR reference
old blended noise. The current verifier samples supported Perlin stacks
through `NoiseFunction.Sampler`. These save comparisons establish
coexistence for the sampled Nether and End worlds. The positive
device-backed verification is scoped to the sampled Overworld volumes.

The only OpenCL device exposed on this host was the AMD Radeon
RX 6800 XT (`gfx1030`, AMD-APP 3652.0). Cross-device validation remains
open. The local archive `accellium-m5-world-matrix-2026-12-17.zip`
contains the fixture, sample-origin records, world metadata checks,
save comparisons and logs.
SHA-256 `79235c7077262502a0d054b920fc8db24b85b3a377d416743295b1111dbe40b2`.

### Verifier overhead on a fixed Overworld route

Six fresh trials used one instrumented Fabric bootstrap
(`dc5ad54ffae8891427c210fdfccc9a139efbdef8aa3e7d2b5f1c16285a94f8b5`)
on Windows 11 build 26200, Ryzen 5 5600X, Radeon RX 6800 XT and Temurin
25.0.5.1+2. The instrumented source was built in the isolated checkout
with the pinned wrapper using `:bootstrap:fabricJar --offline --stacktrace`.
The harness ran CPU, OpenCL, OpenCL, CPU, CPU, OpenCL, with one warmup
batch and five seconds of settling per fresh world. All trials used seed
17291729, four active JVM processors, a 1 GiB initial heap, a 2 GiB
maximum heap, view distance 6 and simulation distance 4. Random ticks
were disabled and normal server ticks continued.

The timed route force-loaded eight two-by-two chunk batches at
`(8192 + 128*i, 8192)` for `i=0..7`. The console confirmed all four
chunks were loaded before removing the tickets and submitting the next
batch. The timer covered those commands and polling. It excluded
startup, warmup, the save flush and shutdown. Java process CPU time came
from Windows process accounting. Tick P99 came from JFR method traces
within the timed window. Child CPU time is the sum for verifier
subprocesses serving the route, including any completion after the
window. The counters tracked route volumes after basic size and type
checks, including calls skipped while busy. A skipped call may still
have failed the later layer eligibility checks.

| Trial | Route time, s | Server CPU, s | Tick P99, ms | Verified volumes | Busy skips | Verifier child CPU, s |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 01 CPU | 8.391 | 37.609 | 642.917 | | | |
| 02 OpenCL | 8.617 | 37.953 | 671.274 | 6 | 23,065 | 4.797 |
| 03 OpenCL | 8.279 | 36.469 | 676.755 | 6 | 23,068 | 4.859 |
| 04 CPU | 8.488 | 37.438 | 606.755 | | | |
| 05 CPU | 8.550 | 36.297 | 576.453 | | | |
| 06 OpenCL | 8.551 | 38.109 | 628.083 | 6 | 23,083 | 4.672 |

Paired OpenCL route deltas were +0.226, -0.209 and +0.001 seconds. Server
CPU time varied in both directions. OpenCL P99 was 28, 70 and 52 ms
higher in the three pairs, with eight ticks over 50 ms in every trial.
These short, synchronous console-driven bursts are specific to the
force-load workload. The three OpenCL runs verified 18 route volumes and
skipped 69,216 calls at the busy gate. There were no handoff rejections
or verifier errors. The worker processes used an additional 4.67 to
4.86 CPU seconds per route.

All 192 requested chunk saves reached full status with no logged save
errors. CPU/OpenCL pairs differed in 50 to 63 sampled block states.
CPU-only pairs differed in 8 to 63. Both comparisons included aquatic
vegetation changes. Biome values matched throughout. The live-tick
route therefore did not establish exact saved-block parity. The
instrumentation and pilot-marker correction were confined to the
diagnostic checkout and harness.

Before broadening sampling, measure a persistent verifier with a reused
OpenCL context, one outstanding request and the same CPU save checks.
The raw tick traces, counters, harness, diagnostic source and world
comparisons are in `accellium-m5-verifier-benchmark-2026-12-17.zip`.
SHA-256 `4e3bb0d32e0a2622a37c2c8a52d9fa38c973883ce6932bdc1ef30409425503de`.

### Persistent OpenCL verifier

The persistent mode adds no generation callback or pending work queue.
It reuses the verifier's existing request gate, and ends the session on
timeout, worker exit, invalid response or parity mismatch. The process
and its mailbox are cleaned up when the verifier stops. The default
one-shot protocol still accepts the original worker arguments.

The normal candidate passed `:bootstrap:fabricJar --offline --stacktrace`
and the archive structure check. Its SHA-256 was
`551eb8003064cfc2a80af4a2b4e4dc2f73cb8917c440853b83a9b309f4592e93`.
The CPU-only, one-shot, persistent, timeout, mismatch and worker-exit
fixtures all saved identical block states and biomes in the two sampled
Overworld chunks. The one-shot run returned three results from three
processes. The persistent run returned 53 results from one process.
Timeout, mismatch and exit disabled verification and removed the
session directory. Standalone JVM shutdown checks removed the worker and
its files with a request still running and with the worker idle.

The timed comparison used a single diagnostic JAR
(`cb3a1819d5c1b5740e441283f5cc90e58beb61edc56a96a0e38f2c7ad022de25`)
and the same host, JVM, seed, warmup and 32-chunk route as the earlier
force-load benchmark. The order was one-shot, persistent, persistent,
one-shot, one-shot, persistent. Both modes used the same worker logging
and Java counters. Verifier subprocess CPU covers the recorded route
requests. The persistent process initialized during warmup, so this is
a comparison of warm-server overhead.

| Trial | Route time, s | Server CPU, s | Tick P99, ms | Verified volumes | Busy skips | Verifier process CPU, s |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 01 one-shot | 10.138 | 42.125 | 717.340 | 6 | 23,079 | 6.531 |
| 02 persistent | 10.139 | 42.719 | 723.000 | 306 | 21,919 | 1.125 |
| 03 persistent | 10.034 | 43.641 | 764.802 | 336 | 21,988 | 1.109 |
| 04 one-shot | 10.179 | 41.938 | 683.525 | 6 | 23,072 | 6.563 |
| 05 one-shot | 10.191 | 43.078 | 766.543 | 6 | 23,066 | 6.688 |
| 06 persistent | 10.501 | 44.422 | 773.636 | 353 | 21,967 | 1.141 |

Each persistent trial used one process. One-shot trials used eight or
nine across startup, warmup and the route. Median route time was 10.18 s
with one-shot and 10.14 s with persistent. The paired wall-time changes
were +0.001, -0.145 and +0.310 s. The persistent pairs had higher server
CPU time and P99 (about +6, +81 and +7 ms), while every trial recorded
eight ticks over 50 ms. Median verifier CPU fell from 6.56 to 1.13 s
and the median volume count rose from 6 to 336. This workload still
skipped most offers and measured verification overhead on one device.

Every run saved all 32 target chunks at full status with no save errors.
Paired saves differed at 8, 62 and 8 block positions. One-shot repeats
differed at 0 to 65. Biome values matched throughout. The live route
still does not establish exact block parity. The frozen control retained
exact parity in the sampled chunks. The instrumentation remained in the
diagnostic checkout and the normal build was restored after the runs.

The local archive `accellium-m5-persistent-verifier-2026-12-17.zip`
contains the smoke checks, failure fixtures, traces, counters and raw
world comparisons.
SHA-256 `55313eb4dbe765c9e6fce6511c89f96d7e5b83ab7bd104c6df20399995baf618`.

### Four-client headless route

The live-tick follow-up reused the diagnostic Fabric JAR
`cb3a1819d5c1b5740e441283f5cc90e58beb61edc56a96a0e38f2c7ad022de25`
on the same Windows and RX 6800 XT host. The fixture used four
allowlisted loopback protocol clients in spectator mode, seed 17291729,
four active JVM processors, a 1 GiB initial heap and a 4 GiB maximum
heap. View and simulation distances were 10 and 6. The four parallel
lanes were separated by 512 blocks. After a 20-second settle, console
movement advanced the clients by 6.4 blocks per second for 60 seconds,
with random ticks disabled and normal server ticks running. Each
condition used a fresh world. The order was CPU-only, persistent,
persistent, CPU-only.

The Windows harness adapted the existing headless route runner to
Windows CPU time and working-set accounting. It recorded saved chunk
status, packets received by each client, JFR ticks and terrain stages,
worker responses and subprocess CPU time. The verifier counters cover
the route region including settlement. Worker responses and CPU time
in the result table are filtered to the timed window.

| Trial | Server CPU, s | Tick P99, ms | Terrain stages | Chunk packets | Worker responses | Worker CPU, s |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 01 CPU | 153.53 | 25.121 | 3,843 | 2,831 | | |
| 02 persistent | 161.84 | 22.920 | 3,881 | 2,852 | 1,856 | 5.17 |
| 03 persistent | 170.48 | 24.135 | 3,918 | 2,867 | 1,972 | 5.30 |
| 04 CPU | 147.53 | 19.105 | 3,816 | 2,822 | | |

All four trials observed 20.0 TPS, moved every client 384 blocks, and
saved all 100 sampled route chunks at full status without logged
chunk-save errors. Persistent verification used 8.31 and 22.95 additional
server CPU seconds in the matched pairs. Its P99 was 2.201 ms lower in
one pair and 5.030 ms higher in the other. Each persistent run used
one subprocess, with 2,639 and 2,745 completed region comparisons and
181,922 and 181,607 busy skips including settlement. There was one
handoff rejection in the second run, and neither run reported a parity
failure or worker disablement.

The CPU/persistent pairs differed at 907 and 513 block values across
21 and 15 sampled chunks. CPU-only repeats differed at 1,020 values
across 20 chunks. Persistent repeats differed at 1,138 values across
25 chunks. All biome values matched. Exact saved-block parity remains
unresolved for fresh live-tick routes. The separate frozen tests provide
the exact comparisons for their sampled workloads.

The local archive `accellium-m5-live-route-2026-12-17.zip` contains the
fixtures, launches, raw route traces, counters and comparison reports.
SHA-256 `dc9019da926dcfaacf0ffa1fae515c1d4d7f2b25fa476a86c1a2277e2d0e4253`.

### Batched acceleration feasibility

The CPU-only four-client profiles were read from the exact route
recordings above. A separate eight-client pair ran the pinned Arclight
artifact `ac637829a6a3b94c66b09b87a202d2f146f848019db0596ef48bec38d29dabe8`
and CPU-only Accellium candidate
`cb3a1819d5c1b5740e441283f5cc90e58beb61edc56a96a0e38f2c7ad022de25`
on the same Windows host. The classification is based on JFR Java
execution samples, with one category assigned per sample by stack.
These are sampled shares of executing stacks and do not apportion
elapsed route time or prove an end-to-end speedup.

| CPU-only profile | Java execution samples | Perlin volume path | Material rules | Aquifers | Feature decoration |
| --- | ---: | ---: | ---: | ---: | ---: |
| Accellium four-client run 1 | 4,811 | 10.8% | 29.5% | 7.1% | 10.3% |
| Accellium four-client run 2 | 4,829 | 10.0% | 30.1% | 7.0% | 11.0% |
| Pinned Arclight eight-client route | 6,433 | 9.8% | 28.7% | 7.4% | 15.6% |
| Accellium eight-client route | 6,357 | 9.2% | 29.8% | 8.0% | 15.7% |

The isolated JDK 25 fixture sampled 5 x 49 x 5 volumes on a 4/8/4
block lattice at distinct origins. A persistent OpenCL worker kept
the device context, kernel and shared noise tables resident. The
first matrix compared the file mailbox and a pipe across two seeds
and batches of 1, 8, 32 and 128 volumes. All 16 cases passed bitwise
comparison with the pinned Java reference, with 16 warmups and
40 measured batches per case.

A second fixture compiled the unwrapped arithmetic of Minecraft's
Overworld spaghetti roughness function with the pinned JVM density
compiler. It loaded the two noise definitions from the pinned server
JAR and gave them explicit seed-derived fixture random states. The GPU
kernel fused both Perlin stacks and the arithmetic into one dispatch.
The live generator's cache and full density graph were outside this
fixture. This scope permits a test of the actual arithmetic fragment
without a production generator hook.

The confirmation matrix used 128 warmups and 40 measured batches per
case and copied the returned float bits into separate Java density
buffers inside the timed interval. The GPU round trip includes Java
origin packing, pipes in both directions, transfers to and from the
device, the kernel, and final density-buffer copy. Worker initialization
was measured separately. Java wrote directly into its density buffers.
The table reports the range of medians across the two seeds on the
RX 6800 XT. All confirmation batches matched bit for bit.

| Fixture | Volumes | JVM, ms | GPU round trip, ms |
| --- | ---: | ---: | ---: |
| Perlin stack | 1 | 0.086�0.097 | 0.391�0.420 |
| Perlin stack | 3 | 0.219�0.235 | 0.397�0.439 |
| Perlin stack | 32 | 2.641�2.670 | 0.691�0.734 |
| Perlin stack | 128 | 10.627�10.896 | 1.294�1.332 |
| Cave roughness fragment | 1 | 0.074�0.075 | 0.387�0.396 |
| Cave roughness fragment | 3 | 0.190�0.191 | 0.474�0.502 |
| Cave roughness fragment | 32 | 1.620�1.741 | 0.581�0.642 |
| Cave roughness fragment | 128 | 7.175�7.255 | 1.277�1.371 |

The isolated output-selection fixture qualified known inputs against CPU
values, then used GPU output for a 32-volume batch. Injected mismatched
bits, a truncated pipe response, and a two-second timeout all selected
and recomputed the CPU result. The stack and cave fragment each passed
all four cases across 39,200 values per case. The prototype was confined
to the research fixture. Production generation remains CPU-authoritative.

The three-volume check matters for integration. The measured Perlin
volume samples in the four-client CPU recordings ran on the three
background generation workers. Blocking each caller for its result would
only expose a small set of requests at once. The observed large-batch
benefit depends on filling batches ahead of demand, with an immediate
CPU path for requests that cannot use a ready result. Even removing
the full measured Perlin volume category would address only about one
tenth of sampled execution. Material rules were the largest classified
CPU cost in both the pinned upstream and Accellium recordings.

### Eight-client generation pressure

The matched eight-client runs used the prior seed, gameplay settings
and 60-second window, with headless spectators moving 12.8 blocks/s.
Both builds held 20 TPS. P99 tick duration was 32.286 ms on pinned
Arclight and 31.489 ms on Accellium. There were 3,024 and 3,108
full-stage completions respectively, with 2,194 and 2,274 chunk
packets delivered. All 384 tracked centerline entries per build had
their matching chunk packet by the end of the window, and centerline
wait P99 was zero. One run per build provides a reference workload.
The paired save comparison found block differences in 179 of 392
sampled full chunks. Live-tick exact parity remains open.

The Accellium-only overload run used the same eight lanes at 51.2
blocks/s per client. Fixed-window JFR showed 11.689 TPS and a
3,008.201 ms tick P99. The surrounding game-time command interval
yielded about 10.6 TPS. This is a deliberately excessive teleport
workload. It completed 1,711 full stages and delivered 501 chunk
packets in the window. Of 960 checked centerline entries, 827 had no
matching packet by the end. Among the delivered entries, P99 wait
from movement command to packet was 7,096 ms. The server flushed
and stopped with no recorded chunk-save errors. Of the 960 tracked
center positions, 263 were present at full status in the final save.
That load exposed a generation and delivery backlog.

A Windows long-path error was recovered by moving the pressure
harness to a shorter fixture directory. The isolated fixture compile
was repeated with the graph source included and the output-buffer name
corrected. There were no runtime source changes in this pass.

The local archive `accellium-m5-batch-and-saturation-2026-12-17.zip`
contains the fixture source, per-batch timing arrays, selection and
fallback results, route commands, save comparisons and five scrubbed
JFR recordings. SHA-256
`0f6339cd85d96bd8bc1a0f7758698cba80deafe8d6fa2a6ad7cb2e849a20cae3`.
The raw execution-sample exports can be regenerated with JDK 25
`jfr print --json --stack-depth 64 --events jdk.ExecutionSample,minecraft.ChunkGeneration`.

### Live sampler batch supply

The December 19 diagnostic used the local Windows Fabric checkout and the
pinned Gradle 9.7.1 wrapper. It recorded requests at entry to
`NoiseFunction.Sampler.sampleVolume`, before the upstream buffer fill and
`Noise.addToVolume` call. It grouped requests by noise object identity,
exact scale bits, volume dimensions and lattice steps. A batch requires
32 distinct origins sharing that key. The entry filter matches the
verifier's inexpensive size, scale and noise class checks. Individual
Perlin layer eligibility was outside this demand trace.

The workload used eight loopback headless clients on independent lanes
at 12.8 blocks/s for a 60-second fresh-world window. The CPU produced all
terrain. The diagnostic only recorded volume metadata, with no GPU
worker configured. The initial rerun produced an empty trace because
the verifier Mixin was gated by the worker property. The diagnostic
rebuild enabled the hook for tracing independently.

The analysis checks two questions. The first is how often 32 compatible
calls occur within the following 1, 5, 10, 20 or 50 ms, using hindsight.
The second is whether the first observed call for an origin is early
enough to predict later calls at that origin. The replay learns common
keys for 10 seconds, dispatches exactly 32 pending origins at a time,
assumes a single device with a fixed 0.8 ms round trip and discards stale
predictions. A hit requires the exact predicted volume to be ready before
its measured CPU call. The replay models a lookup at the sampler and
leaves earlier chunk-scheduler prediction outside its scope.

The corrected run captured 161,420 calls over 4,612 origins and 68
compatibility keys. The previously benchmarked 5 x 49 x 5 shape accounted
for 147,584 calls (91.4%) across 32 keys. Across all shapes, zero calls
started a cluster of 32 distinct compatible origins within 50 ms, and
the narrower windows also returned zero. The same-origin replay learned
all 32 keys for the benchmarked shape and produced zero batches and
zero ready hits over 123,584 test calls. This route provides no evidence
for integrating a 32-volume batch at the sampler call site. A predictor
with access to earlier chunk scheduling would require a separate test.

For the next CPU experiment, the pinned Arclight eight-client recording
had 1,853 Java samples with material-generation frames. The largest
sampled leaf methods in that group included the compiled SequenceRule
evaluator (294), compiled ConditionRule evaluator (246) and LazyYCondition
test (167). The upstream sequence already uses an evaluator array and
returns the first non-null block state. A CPU experiment should first
isolate sequence dispatch and condition cost while preserving evaluator
order and short-circuit behavior, then check fixed-order world parity.

Local evidence is in accellium-m5-live-batch-supply-2026-12-19.zip.
It includes the pinned wrapper build log, diagnostic source, route
settings, raw demand events and the replay and CPU-profile analysis.
The corrected diagnostic JAR SHA-256 was
0f34008c38ffc12743ba003a9f33a47f3f1d33d662424b1ae4a1196babe5b537.
The diagnostic and the JFR capture ran outside the project checkout.

### CPU material-rule sequence dispatch

The pinned Minecraft 26.3 `SequenceRule.compile` creates an array of
child evaluators, then walks the array until a child yields a block
state. The experiment compiles the same four children in order and
replaces that array walk with four explicit calls. It keeps first-match
semantics and leaves the child evaluators intact. Four-child sequences
account for 7 of the 35 sequence definitions counted in the bundled
Overworld rule files. Those counts describe definitions and give no
weight to runtime invocation frequency.

The isolated Windows fixture used Temurin 25.0.5.1+2 and the Minecraft
server payload from the pinned Arclight fixture. It ran the actual
upstream sequence compiler for reference and used the upstream
condition compiler for the condition cases. Predicate data was
synthetic. Mixed input exercised all four positions and no match.
Early input selected the first child or no match. The mixed condition
case also covers a true condition whose child yields null, followed by
a successful later child. For each of 12 fresh JVMs, the fixture
compared block-state identity and the exact callback trace on 65,536
inputs, warmed both paths for 32 pairs, and recorded 20 alternating
pairs of 524,288 evaluations per side.

| Fixture | Range of candidate median time relative to upstream across three seeds |
| --- | ---: |
| Direct, mixed | 72–98% |
| Direct, early | 69–92% |
| Condition, mixed | 70–88% |
| Condition, early | 91–112% |

All fixture comparisons passed. Two of the three early-condition
cases regressed by 6.7% and 11.6%. The synthetic results show workload
sensitivity and provide no end-to-end speedup measurement.

The pinned Gradle wrapper built a diagnostic Fabric JAR. Same-JAR
off/on trials used frozen ticks and a fixed force-load order for ten
chunks per seed across the three vanilla dimensions. The diagnostic
confirmed compilation of the experimental evaluator only in the on
runs. For seed 17291729, sampled block and biome values matched
between modes at first save and after reopen. Each mode changed 128
values across its own reopen. For seed -9223372036854775808, one
Overworld chunk at (-383, 640) differed by six block states at first
save and seven after reopen. Differences involved grass, fern, oak
leaves and air. The CPU-only repeat matched the first CPU-only run at
both checkpoints. The cause of the candidate differences remains open.

The four-child specialization stays in the isolated diagnostic. Before
another candidate, record first-match positions and condition
evaluation frequency on the live workload and isolate surface output
from feature decoration in the world comparison. The first parity
launcher attempt failed on quoting and was corrected before the
matrix. The verified local archive
accellium-m5-material-sequence-2026-12-19.zip contains that failure, the
diagnostic source, build log, all 240 timing pairs and the parity matrix.

### Live material-rule matches and decoration control

The follow-up treated the earlier block differences and the hot-path
timing as separate questions. For the seed with the observed difference
(`Long.MIN_VALUE`), it reran the same diagnostic JAR with its candidate
flag off and on and used Minecraft's
`-DMC_DEBUG_ENABLED=true -DMC_DEBUG_DISABLE_FEATURES=true` control.
The flags skip biome decoration in the chunk feature stage. The
force-load order, frozen ticks, three dimensions and save/reopen
procedure matched the preceding test.

A separate diagnostic build sampled the four-child sequence path on
the 60-second eight-client fresh-generation route at 12.8 blocks/s.
It compiled children in upstream order and used the upstream-style
array walk. It recorded one in 256 invocations on average, with a
zero match index for a complete miss. Child order and first non-null
return behavior were preserved. A bitmask identified direct
`ConditionRule` children, and the analyzer counted how many of those
children were visited before the first match or miss. This measures
one condition evaluation per visited direct condition child. It
excludes predicates nested below those children and all other sequence
lengths. The diagnostic timings do not estimate speedup.

With decoration disabled, all ten sampled chunks matched at first save
and after reopen. Neither mode changed sampled values across its reopen.
The previously differing chunk contained no short grass, fern or oak
leaves in either control. This narrows the earlier mismatch to a
decoration-enabled run or an interaction with that stage. The control
does not determine the exact source of the mismatch or establish parity
with decoration enabled.

The route delivered 3,228 chunk packets, and all eight clients covered
768 blocks. The recording contained 66,153 in-window sequence samples.

| First matching child | Samples |
| --- | ---: |
| No match | 55,999 |
| First | 32 |
| Second | 9,393 |
| Third | 434 |
| Fourth | 295 |

Every sampled sequence had four direct condition children. About 85%
visited all four and the mean was 3.71 direct condition checks per
sampled sequence. First-child wins made up about 0.05% of the samples.
The synthetic early-match fixture describes a rare path on this route.
The live distribution supports benchmarking the cost of those repeated
condition checks, with the observed miss distribution and the actual
condition evaluators. It does not show improvement from the unrolled
candidate. The decoration-enabled parity mismatch remains open.

The local archive accellium-m5-live-material-rules-2026-12-19.zip
contains raw JFR demand events, launch commands, diagnostic source,
wrapper build output and the decoration-control comparison.
SHA-256 035dcc28e96e7d8abea942a0491371dcc73d099827b4fb3e5063f679d7d08ae0.
Both experiments ran outside the project checkout.

### CPU condition replay with the live match mix

The replay used the signed Minecraft 26.3 server payload from the
pinned Arclight fixture and Temurin 25.0.5.1+2. It creates a real
`MaterialRuleContext` and compiles Minecraft's water-height, floor
stone-depth, ceiling stone-depth and absolute-Y condition evaluators.
The synthetic inputs reproduce the exact five match counts recorded
on the eight-client route. They are shuffled per seed. The live
diagnostic recorded match positions and direct condition visits, so
the replay uses representative evaluator types, synthetic context
values and the measured match distribution. The bundled Overworld
rule audit also found four-child sequences with noise, biome and
referenced rules outside this fixture.

The fixture compares the upstream sequence loop, the four-call
prototype with upstream conditions, and the upstream loop with direct
predicates for these four specific settings. The last variant measures
the cost of bypassing `LazyYCondition` caching for those predicates.
All variants call the same upstream context update before each input.
The benchmark measures one or four evaluations per update to exercise
cold evaluations and cache hits. Before measuring, it checks exact
block-state identity for every input and all four repeated reads.
The initial classpath layout hit a signer mismatch. The corrected
launcher keeps fixture classes in their own package and leaves the
signed Minecraft payload intact.

| Evaluations per context update | Unrolled median time versus upstream | Direct predicates median time versus upstream |
| --- | ---: | ---: |
| 1 | 86.3–93.1% | 66.5–67.9% |
| 4 | 80.2–81.2% | 81.2–81.8% |

All six JVMs passed the identity checks. Each JVM used 30 warmup
rounds and 24 measured rounds, rotating the three paths. A round
covered eight passes over the 66,153 inputs. The cache-bypass
advantage shrank with repeated reads. These timings include context
updates and apply only to the fixture. They support profiling actual
condition types and cache hits in the live route before choosing
which predicates to specialize. Decoration-enabled parity remains
an independent requirement.

The verified local archive
accellium-m5-condition-replay-2026-12-19.zip contains sources,
the graph audit, all 144 timing rounds, and the recovered launcher
failure.
SHA-256 7c6dc464a812415db560f28f4a2652a81c253d8a98291e4206179004e1dfa20d.

### Live condition types and cache hits

The diagnostic instruments the entry to Minecraft's existing
`LazyYCondition.test` and `LazyXZCondition.test` methods. One in 1,024
calls is sampled on average. The event records the concrete evaluator
class and whether its stored epoch equals the current context epoch,
which is the upstream cache-hit branch. The method then runs normally.
The capture covers lazy evaluators regardless of sequence length.
Conditions outside those base classes are outside the sample.

The diagnostic Fabric JAR was built with the pinned Gradle wrapper.
The route used eight loopback headless clients on fresh Overworld
lanes at 12.8 blocks/s for 60 seconds. A separate analysis looked for
concrete condition compute frames in Java execution samples from the
existing pinned Arclight recording. The diagnostic event counts
describe invocation frequency and cache reuse. The execution samples
provide a separate indication of CPU cost. No timing comparison
uses the instrumented build.

The diagnostic recorded 519,751 in-window calls and the eight clients
received 3,364 chunk packets.

| Evaluator | Sampled calls | Cache hits |
| --- | ---: | ---: |
| Vertical gradient | 349,785 | 0 |
| Stone depth | 119,825 | 0 |
| Water height | 30,939 | 0 |
| Biome | 18,900 | 0 |
| Steep | 269 | 121 |
| Hole | 22 | 0 |
| Y threshold | 11 | 0 |

All 519,460 sampled Y evaluations took the miss branch. The separate
XZ cache paid off for steepness on this route. The pinned Arclight
recording had 370 lazy-condition stacks out of 6,433 Java samples.
Of the 203 lazy stacks with a concrete condition compute frame, 172
contained biome, 22 vertical gradient, seven stone depth and two
water height. The diagnostic recording had the same ranking.
These counts favor investigating biome-condition cost first. They
also make stone depth a useful low-cost control for a cache-bypass
prototype. Preserve biome lookup semantics and validate decorated
saves before advancing any candidate.

The verified archive accellium-m5-live-condition-cache-2026-12-19.zip
contains diagnostic source, the build log, raw sampled events and
both CPU summaries. The diagnostic ran outside the project checkout.

### Biome condition CPU attribution

The pinned Minecraft 26.3 bytecode calls `MaterialRuleContext.getBiome`
at bytecode index 11 in `BiomeCondition.compute` and calls
`HolderSet.contains` at index 14. The JDK 25 analyzer used those indexes
on the existing 60-second eight-client JFR recordings. Counts represent
sampled stacks, with one category assigned to each sampled biome
condition stack.

| Recording | All Java samples | Biome condition | Biome lookup | Membership |
| --- | ---: | ---: | ---: | ---: |
| Pinned Arclight | 6,433 | 172 | 167 | 5 |
| CPU-only Accellium | 6,357 | 173 | 167 | 6 |
| Accellium cache diagnostic | 5,493 | 134 | 130 | 4 |

Lookup was 97% of the attributed biome-condition stacks on pinned
Arclight, or 2.6% of all sampled Java stacks on that route. Of its
167 lookup samples, 132 had `BiomeManager.getBiome` as the top frame
and 29 had `ImposterProtoChunk.getNoiseBiome`. CPU-only Accellium
showed 162 top frames in `BiomeManager.getBiome` out of 167 lookup
samples. These shares do not apportion elapsed route time.

The material context already remembers the resolved biome until
the next Y update. A lookup experiment should measure local reuse of
the deterministic intermediate data for the eight neighboring quart
corners. Keep the final block-position-dependent selection and resolver
call intact. The small membership share makes it a low-priority
optimization target for this route. No production runtime changes were
made.

The verified archive accellium-m5-biome-attribution-2026-12-19.zip
contains the analyzer, replay command and all three stack summaries.
SHA-256 418fc995ee4b4301d28d75f3e7f230142c038d36d9230a03aff7a680799ecc37.

### Reuse between live biome lookups

A diagnostic Fabric build recorded calls to the existing biome
resolver from `MaterialRuleContext.getBiome`. It randomly selected one
in 64 contexts on average and recorded every resolver query in each
selected context. The hook reads coordinates from the already-set
position and leaves the resolver and its result in place. The pinned
Gradle wrapper built the diagnostic in an isolated worktree.

The replay uses the 60-second eight-client fresh-generation phase with
12.8 blocks/s per client. It computes the eight neighboring quart
coordinates from each block query using the pinned `BiomeManager`
coordinate transform. It counts shared corners with the immediately
previous query and models context-local LRU caches of 8, 16 and 32
corners. The replay starts each context cold in the measured window,
counts truncated context starts and verifies that recorded query
indexes are contiguous. It models reuse of corner intermediates only.
Biome selection and the final resolver invocation remain necessary.

The route completed 768 blocks per client. The in-window sample
contained 273,918 queries from 177 contexts, with no clipped starts
or missing query indexes. The preceding query shared all eight corners
on 197,567 queries (72.1%) and four on another 69,470 (25.4%).
Across all queries, 84.88% of corner requests were also present in the
immediately preceding query.

| Context-local LRU capacity | Simulated corner hit rate |
| --- | ---: |
| 8 | 72.66% |
| 16 | 85.77% |
| 32 | 88.07% |

The 16-corner policy gained 13.11 percentage points over the 8-corner
policy, while doubling to 32 gained another 2.30 points. The immediate
overlap also suggests benchmarking a direct previous-cell reuse
strategy against the 16-corner policy. The replay measures opportunity
and does not include lookup, eviction, or maintenance cost. Benchmark
the policies against the pinned JVM with exact selected quart
coordinates and resolver call counts before a decorated-world check.
No production runtime change was made.

The verified archive accellium-m5-biome-reuse-2026-12-19.zip
contains sampled queries, diagnostic and replay source, wrapper build
log, and route metrics.
SHA-256 2602b1170e10ae0a12d95e57b8f14e66d4a29e4b938ddc657ba82966a1580951.

### CPU biome cache replay benchmark

The standalone fixture replays all 273,918 recorded block queries
grouped by material context and ordered by the recorded query index.
The reference is the pinned Minecraft 26.3
`BiomeManager.getBiome(int,int,int)` implementation. The two
alternatives reuse corner offsets from the previous cell or from a
16-entry linear-scan LRU. They retain the original arithmetic,
iteration order, distance comparison and final resolver call. The
caches store no resolved biomes. They reset at each context boundary
and reuse preallocated scratch arrays inside each fixture JVM.
Context allocation and server work outside the lookup are excluded.

The resolver is a recording fixture. Before timing, the harness
requires the exact same selected quart coordinates and exactly one
resolver call per lookup for the complete trace and 900 boundary
queries, including negative positions, world borders and integer
extremes. Three fresh Temurin 25.0.5.1+2 JVMs each use a different
fixed fixture zoom seed. Every JVM rotates the three paths over
24 warmup and 24 measured rounds. Each round measures the full trace.

| Path | Median elapsed time across the three fixture seeds |
| --- | ---: |
| Upstream | 39.19–40.44 ms |
| Previous cell | 18.12–18.84 ms |
| 16-corner linear-scan LRU | 48.48–49.89 ms |

The previous-cell replay took 52–55% less time per matched seed.
The tested LRU took 20–24% longer despite its higher replay hit
rate. Exact quart coordinates and resolver call counts matched for
all recorded and boundary queries across the three fixture seeds.
This establishes a candidate for a terrain-local integration test.
The fixture excludes real biome retrieval and broader terrain work,
so the difference cannot be read as a server speedup.

Carry the previous-cell policy into an isolated same-JAR off/on
trial restricted to the material biome lookup. Check decorated
chunk save/reopen parity and measure sustained generation throughput
and chunk delivery before considering a runtime patch. The verified
archive accellium-m5-biome-cache-benchmark-2026-12-19.zip contains
the trace, fixture source and all 72 measured rounds.
SHA-256 dbe42d1c9d28a1ff99e6160457004ce484e9cea1e1991540f5bd3570f7b626d6.

### Isolated server test of previous-cell biome reuse

The local diagnostic Fabric build attaches a cache to the biome
function passed to the material context in `MaterialSystem.buildSurface`.
The flag is `-Daccellium.fixture.biomeCell=true`. Each context owns
its two fixed eight-corner buffers. A base-class biome manager uses
its original zoom seed and biome resolver, and the cache still calls
that resolver exactly once per lookup. A subclass keeps the original
function. Other biome call sites, including the direct surface setup
lookup and the carver path, keep their original code.

The same diagnostic JAR is used with the flag off and on. The parity
runner keeps biome decoration enabled, freezes ticks with the usual
force-load sequence and compares saved block states and biomes before
and after reopening. The live comparison uses the eight-client
60-second fresh route at 12.8 blocks/s. It records chunk stage
completions, packets, tick latency and CPU usage. One pair describes
this workload and cannot establish a repeatable improvement.

The decorated parity run covered ten full chunks on each of seeds
17291729 and -9223372036854775808 across the Overworld, Nether and End.
The cache-off and cache-on worlds matched on all 20 sampled chunk
positions at both checkpoints. The two modes each changed 128 sampled
values on reopen for the first seed and 64 for the second seed. The
between-mode comparison still matched. The diagnostic confirmed
that enabled generation invoked the candidate, and both modes saved
without recorded chunk-save errors.

| Eight-client live route | Cache off | Cache on |
| --- | ---: | ---: |
| TPS | 20.000 | 20.000 |
| P99 tick, ms | 30.381 | 36.488 |
| Full chunk stage completions | 3,191 | 3,147 |
| Delivered chunk packets | 2,381 | 2,306 |
| Server process CPU seconds | 204.375 | 202.703 |
| Biome-condition stacks / Java execution samples | 146 / 6,256 | 88 / 6,216 |

The cache-on route sampled less time in biome conditions and consumed
0.8% less process CPU in this pair. It also completed fewer chunks
and had higher tick P99. The pair does not establish a server-wide
benefit. Both live runs saved 392 full centerline chunks without
recorded save errors. Sampled biome values matched across those chunks.
Block states differed in 168 chunks under active ticks. The earlier
CPU route repeats already showed live block variation, and this pair
does not determine the source of the differences.

Keep the candidate isolated. Repeat in alternating order at a demand
level that exposes chunk delivery delay before attributing a speedup
or promoting the patch. The verified local archive
accellium-m5-biome-cache-server-2026-12-19.zip contains both fixture
sources, pinned wrapper build output, decorated save/reopen results,
raw tick and generation events, and the live comparison.
SHA-256 4f8295dabfc6f4ac2c05a6feae78c337f487a7999663db4db65dbf3294fb1b31.

### Repeated biome cache pressure trials

The same diagnostic JAR was reused for four fresh Overworld routes
in off/on/on/off order. Each run used eight loopback headless clients,
60 measured seconds and a fixed 32 blocks/s per client. This places
the load between the earlier 12.8 blocks/s delivery reference and the
51.2 blocks/s overload case. Decoration stayed enabled. Every half
second each client entered the next centerline chunk, for 960 requested
entries per route. The client timestamp recorder covered X chunk
positions 513 through 560, or the first 384 targets across eight lanes. The runner records whether the centerline packet
arrives by the end of the measurement window. Delivered-only wait
percentiles are reported alongside pending counts to show cases that
the percentile omits.

The comparisons use the same binary and retain raw tick and generation
events. The offline save check verifies full-status chunks at the
tracked positions and compares block states and biome values for
positions present in both worlds. It also compares repetitions of
each mode to expose active-tick variation.

| Run | TPS | Tick P99, ms | CPU seconds | Full stages | Chunk packets | Targets pending | Delivered wait P99, ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Off 1 | 13.333 | 2,297 | 201.97 | 2,104 | 778 | 206 | 7,658 |
| On 1 | 12.000 | 3,715 | 200.28 | 2,178 | 818 | 204 | 7,838 |
| On 2 | 14.250 | 1,859 | 203.84 | 2,101 | 800 | 217 | 7,536 |
| Off 2 | 7.517 | 4,304 | 198.36 | 2,186 | 778 | 233 | 9,568 |

The original pressure archive counted the 576 untracked targets as
pending in each run. The table corrects that count to use only tracked
targets. Packet totals, delivered-only waits and saved-chunk checks
use the original data.

The enabled runs delivered 22 to 40 additional chunk packets in
their paired comparisons and had fewer pending target chunks.
CPU time, tick latency and full stage completions moved in opposite
directions across the pairs. The two controls varied substantially
in TPS and tick P99. The workload demonstrates a backlog, but this
matrix does not establish a repeatable overall acceleration from
the cache. Biome-condition stack sample shares were lower in both
enabled trials.

Save checks found 446 to 483 full-status centerline chunks per
trial and no recorded save or decode errors. Biome values matched
across all common full chunks. Block states differed in 209 of 409
and 172 of 312 common chunks in the off/on pairs. The off/off
comparison also differed in 159 of 242 common chunks, and the on/on
comparison differed in 101 of 173.

Keep the cache in the diagnostic build. Use the retained pressure
recordings to attribute the multi-second ticks and distinguish CPU
generation work from server-thread waits before selecting the next
optimization target. The verified local archive
accellium-m5-biome-cache-pressure-2026-12-19.zip contains all four
commands, raw tick and generation events, route metrics, centerline
waits and save comparisons.
SHA-256 85f94f2e60567f2297dc06bc87316b47c688ed4b73ab4d0905c7c309b2de803a.

### Attribution of chunk-pressure tick stalls

The four retained pressure recordings contain 50 ticks lasting at
least 250 ms and starting during the route. Together these ticks
occupied 172.29 seconds inside the four measured windows. Server-thread
park events overlapped 5.46 seconds and GC pauses overlapped 6.27
seconds. Those event categories describe partial coverage. In particular,
a managed wait can run queued tasks and short parks can fall below the
recording threshold.

The park stacks identify a synchronous chunk dependency. Teleport
calls into supporting-block collision lookup and
`ServerChunkCache.getChunk`. Entity fluid checks also reach
`getChunk`. During the synchronous teleport lookup, sampled Java
stacks show the server thread processing full-chunk work such as
post-load entity deserialization and chunk post-processing. Generation
workers continued completing terrain and full stages during the long
ticks. These observations identify the path and downstream work but
cannot assign the remaining wall time from the original recordings.

The follow-up diagnostic adds thread CPU clocks to the main tick and
synchronous loading chunk calls. It keeps existing execution and
results intact. It records spans of at least 10 ms and counts
outermost overlapping chunk spans once. It uses the same eight-client
32 blocks/s route, with the biome cache absent. This run measures
attribution and uses an instrumented JAR.

The first diagnostic filtered to calls that request a new load.
It recorded 3.34 seconds of server-thread CPU over 40.41 seconds of
slow ticks, but captured no chunk spans inside those ticks. The
pinned source explains the coverage gap. Even when the caller
declines to request a load, a visible chunk holder can have an
incomplete generation future that the server thread waits on.
The corrected diagnostic records both values of the load flag.

In the corrected route, 12 ticks of at least 250 ms fit fully
within the measurement window. Together they occupied 39.68 seconds
of wall time and consumed 2.48 seconds of server-thread CPU. Outermost
synchronous chunk calls occupied 38.60 seconds (97.3%) and consumed
1.59 seconds of that thread's CPU. All those calls requested full
chunks with the load flag false. Teleport supporting-block lookups
accounted for 19.03 seconds of chunk-call wall time and entity fluid
lookups for 19.58 seconds. This identifies the dependency span.
The wall time outside server-thread CPU may include waiting,
descheduling or pauses, and does not apportion worker-side latency.

The next control should replay the same teleport cadence with the
route chunks already generated, then compare fresh generation under
ordinary client movement. That will show which stalls depend on the
teleport harness and which persist with normal exploration. Keep
chunk-loading, collision and fluid semantics intact meanwhile.

The verified archive accellium-m5-tick-stall-attribution-2026-12-19.zip
contains the retrospective analysis, both diagnostic recordings'
extracted events, build logs and measurement sources.
SHA-256 716a147b0380d3ae51d94f318c95906d037e76f2e8b766a1df13eae33314df07.

### Pregenerated teleport and fresh client movement controls

The controls use the same chunk-clock diagnostic JAR and eight
loopback spectators on the same lanes. The saved control uses
the original coordinate and teleport cadence at 32 blocks/s.
Preparation walks a copy of the previously generated world in
four-chunk intervals, allows chunk delivery to settle, and flushes
the save. Before replay, each of the 968 centerline chunks must
decode at full status.

The fresh movement run uses the Minecraft 26.3 serverbound position
packet at 20 Hz and offers the same 32 blocks/s, with only the initial
positioning and post-window cleanup done through the console. The
route checks final player positions against the movement target.
The comparison retains ordinary spectator movement checks, the same
headless chunk feedback and the same timing probes.

The saved teleport replay reached 20 TPS with 56.4 ms tick P99.
It had zero ticks of 250 ms or longer, zero terrain and full-stage
completions during the window, and 47.3 ms of aggregate recorded
synchronous chunk calls. It sent 10,427 chunk packets. All 384
centerline positions covered by the timestamp logger had packets
by entry. In the corresponding fresh teleport run, 235 of those
384 tracked positions were still pending at the end of the window.

The first fresh client-position run at 32 blocks/s ended in a server
watchdog failure. The watchdog stack shows
`handleMovePlayer -> Entity.snapTo -> Arclight loadChunk hook ->
ServerChunkCache.getChunk -> managedBlock` in packet processing.
The server was still processing position packets near the end of
the route. The comparison retains that failure. It does not treat
it as a completed timing window.

The fresh client-position retry at 12.8 blocks/s completed 768 blocks
per client at 20 TPS with 54.2 ms tick P99. It completed 3,251 full
chunk stages, sent 2,457 chunk packets, and had no tick of 250 ms or
longer. All 384 tracked centerline packets were available by entry.
The run recorded 216.2 ms of synchronous chunk calls in total. The
retry used the same packet cadence and the existing watchdog. Its
lower speed limits comparisons with the 32 blocks/s teleport route.

The local Arclight source injects a synchronous destination chunk
lookup at the return of `Entity.snapTo` for valid entities. The
watchdog stack reached that injection through ordinary packet
movement. The next comparison should establish whether the same
failure occurs on pinned upstream at matched settings and determine
which movement and teleport callers rely on destination loading
before testing any change to the hook.

The verified archive accellium-m5-movement-controls-2026-12-19.zip
contains prepared coverage, route commands, the watchdog stack,
completed diagnostics and the corrected delivery analysis. SHA-256
83b77efd33ef87e759090a23ca80934f03f02029e45319a636c74124ae4ddb14.

### Pinned Arclight movement comparison and caller audit

The movement fixture reused the eight spectator lanes and 20 Hz
client-position packet cadence on the prebuilt Arclight binary pinned
to commit cd5daf14e09de73358321f3b9f340b2ea75dea49. The SHA-256 pin
was checked before launch. The two fresh-world runs used 32 and
12.8 blocks/s, with the normal watchdog and no chunk-clock diagnostic
on Arclight. The Accellium comparison comes from the preceding
diagnostic runs, so conclusions apply to the observed behavior and
do not isolate an exact instrumentation cost.

The pinned source and local checkout contain the same entity
`snapTo` destination-load hook and Bukkit movement implementation.
The pinned Minecraft packet handler uses `absSnapTo` for ordinary
movement. Arclight uses `snapTo` to reset the player before
`PlayerMoveEvent` and to apply the accepted position before updating
chunk tracking and ground and fall state. Vehicle movement also uses
the hook for rider and vehicle repositioning and correction. Join
and respawn, teleport paths and valid entity placement have distinct
requirements. A call to `snapTo` alone does not establish that a
caller requires a synchronously loaded destination.

Pinned Arclight hit the normal watchdog on the 32 blocks/s fresh
route. In its captured stack, packet movement called the fall-damage
path, which called `EntityFluidInteraction.hasFluidAndLoaded` and
entered `ServerChunkCache.getChunk` and its managed wait. The pinned
Minecraft bytecode requests a FULL chunk with load=false at this
site. The Arclight fluid Mixin records lava contact and does not
introduce the request. The earlier Accellium diagnostic watchdog
sample instead reached the explicit destination lookup in the
`snapTo` hook. These are separate synchronous request sites under
chunk generation pressure.

| Completed 12.8 blocks/s route | Pinned Arclight | Accellium diagnostic |
| --- | ---: | ---: |
| TPS | 20.000 | 20.000 |
| Tick P99, ms | 26.681 | 54.151 |
| Server CPU seconds | 188.703 | 201.219 |
| Full chunk stages | 4,028 | 3,251 |
| Delivered chunk packets | 3,219 | 2,457 |
| Tracked targets pending | 0 of 384 | 0 of 384 |

Every client completed 768 blocks on both completed routes. One run
per build and the diagnostic difference limit timing comparisons.
The watchdog on pinned Arclight establishes that it can occur without
the Accellium diagnostic changes. The two stacks also mean a change
to the global snap hook alone is insufficient evidence of a fix.

The next diagnostic should measure whether each destination and
intersected collision or fluid chunk is already full when movement
reaches the synchronous lookup. Keep movement validation, event
ordering, cooldown and physics semantics intact while selecting a
narrow candidate. The verified local archive
accellium-m5-upstream-movement-2026-12-19.zip contains both upstream
commands, the watchdog stack, completed route events and caller audit.
SHA-256 2efbb377b72564fd556c4e667babfda9d7743e4d6ce1043d491a858edff8c7fa.

### Full-chunk readiness at movement lookup

A diagnostic build inspected the server-thread FULL-chunk request
entry before calling the existing lookup. It checked the recent
lookup cache, visible holder, ticket level and the existing result
through the nonblocking holder accessor. It recorded whether a
chunk was ready, absent, ticket-ineligible or eligible but unavailable
at the snapshot. It did not issue an additional request. The final
result and side effects were still supplied by the original method.

The diagnostic recorded a random one-in-256 sample independently
of elapsed time and retained requests lasting approximately 1 ms
or more. The random sample estimates call frequency and readiness
rates. Slow events show which paths accounted for recorded wall time.
Stack labels distinguish movement snap, movement fluid and collision
calls, and calls outside the movement handler. The route uses eight
headless spectators at 20 Hz. It compares a 12.8 blocks/s reference
with 19.2 blocks/s for 60 seconds each, using fresh worlds and the
normal watchdog. This probe does not estimate runtime speedup.

| Fresh client movement | 12.8 blocks/s | 19.2 blocks/s |
| --- | ---: | ---: |
| TPS | 20.000 | 20.000 |
| Tick P99, ms | 52.294 | 50.173 |
| Ticks at least 250 ms | 0 | 0 |
| Full chunk stage completions | 3,339 | 3,697 |
| Tracked targets pending | 0 of 384 | 0 of 384 |
| Tracked delivery P99, ms | 0 | 153.2 |
| Sampled movement-snap calls ready | 89 of 89 | 65 of 65 |
| Sampled movement-fluid calls ready | 78 of 78 | 96 of 96 |

Both workloads completed their planned travel and saved cleanly.
No movement-snap or movement-fluid call in either run reached the
slow-event threshold. The 12.8 blocks/s recording captured one
eligible-but-unready call outside the movement handler lasting
about 1.57 ms. No movement-collision calls appeared in the sampled
stacks, so this spectator workload does not establish collision
readiness for other player modes. Neither workload reproduced the
32 blocks/s stall regime.

The compact exporter retained caller class, readiness, load flag,
sampling flag and timing for recorded events. It reads the JFR
directly after a full stack JSON export proved unnecessarily large.
The verified archive accellium-m5-movement-readiness-2026-12-19.zip
contains the source, route inputs, compact events and summaries.
SHA-256 d18f3372459f2df514b0773dfd69f4e16499e43a0ae1a20a1bc751a4f2142478.

The next diagnostic should bracket the change from ready lookups
to sustained waits, starting at an intermediate speed between
19.2 and 32 blocks/s. Collect the first transitions to eligible
but unavailable chunks, including caller and readiness outcome,
while retaining the existing movement and watchdog behavior.

## First full-chunk waits at 25.6 blocks/s

On December 21, the same readiness diagnostic ran eight loopback
spectators at 20 Hz on a fresh isolated world for 60 seconds. Each
client reached its planned endpoint 1,536 blocks away. The server
exited with status 1 when the watchdog fired during the subsequent
`save-all flush`. The watchdog measured a 60-second tick and found the
main thread joining a future in `ChunkMap.saveAllChunks`. The terminal
tick did not finish, so completed tick events do not describe the tail
of this run. The world did not pass the save checkpoint.

The first recorded unready movement lookup started 6.804 seconds into
the movement window. The fluid check found an eligible holder whose
full chunk was unavailable and spent 232.5 ms in `getChunk(FULL, false)`.
At 7.038 seconds the destination snap found an insufficient ticket
level and spent 496.2 ms in `getChunk(FULL, true)`. The window recorded
285 slow eligible-but-unready fluid lookups totaling 29.30 seconds,
96 slow ticket-insufficient snap lookups totaling 22.51 seconds, and
14 slow eligible-but-unready snap lookups totaling 0.62 seconds.
These are sums of call durations. The terminal watchdog stack identifies
where the tick ended, while the probe identifies earlier completed waits.

At the end of the movement window, 266 of the original 384 tracked
centerline targets were pending, compared with zero at 19.2 blocks/s.
Across the expanded capture range of chunk X 512 through 608, 650 of
768 targets were pending. The 118 delivered targets had a P99 delay of
3.63 seconds relative to the offered movement timestamps. These are
client delivery measurements from an incomplete trial.

The local archive `accellium-m5-movement-readiness-2026-12-21.zip`
contains the fixture source, commands, compact events, delivery
summaries, server log and watchdog report. All 29 entries passed the
archive integrity check. SHA-256
`a228574928e7da99ce676064d3a77dacc7b5771a3a2cc8ae6b74a784b4a0b262`.
The original JFR remains in the isolated benchmark directory.

Repeat at 22.4 blocks/s and record tick boundaries, ticket progression
and completion of the full-chunk future. This would narrow the observed
transition and help explain how the movement handler and save reached
the stalled tick before any production change is considered.

## Movement waits and FULL-stage completion at 22.4 blocks/s

The December 21 trial reused the same diagnostic JAR and ran eight
loopback spectators at 20 Hz on a fresh world for 60 seconds. All
eight reached 1,344 blocks, and the save flush and shutdown succeeded.
The trial delivered 895 `tickServer` calls (14.917 TPS), with a
173.5 ms P99 method duration. It recorded 3,453 FULL stages, 6,039
terrain stages, 216.16 process CPU seconds and 2,020 chunk packets.
At window close, 41 of the common 384 targets and 43 of the full
672 targets were pending. Delivered targets in the full capture had
a 7.13-second P99 delay from the offered movement timestamps.

The first slow unready lookup started at 12.828 seconds. A destination
snap with an insufficient ticket waited 147.1 ms, then a fluid lookup
with an eligible holder waited 55.3 ms. Across the window, 160 eligible
fluid lookups took 13.35 seconds in total, 59 ticket-insufficient
snap lookups took 14.21 seconds, and 25 eligible snap lookups took
1.37 seconds. Each of these 244 calls took at least 1 ms and overlapped
the end of the same-coordinate Overworld FULL generation event.
The median gap from that event ending to the lookup returning was
18.6 microseconds, with a maximum of 142.1 microseconds. The ticket
state was sampled at lookup entry. The recording does not timestamp
ticket transitions or the holder future directly.

Reprocessing the earlier recordings with the same coordinate join
found zero slow unready movement lookups at 19.2 blocks/s and a
matching FULL event for 394 of 395 at 25.6 blocks/s. None of those
slow lookups or the 244 at 22.4 fell within a completed `tickServer`
method span. Pinned upstream bytecode shows `processPacketsAndTick`
drains scheduled packets before calling `tickServer`. This accounts
for the apparent gap between the short method P99 and low TPS in the
25.6 run. The watchdog report still locates the terminal wait in
save processing. The observed sustained movement-wait onset lies
between 19.2 and 22.4 blocks/s for these trials on one host.

The verified 34-entry local archive
`accellium-m5-movement-timeline-2026-12-21.zip` contains the fixture,
bytecode excerpt, compact event timelines, analysis and server log.
SHA-256 `c95513e51e06440f341b7ef5de2e4f063988f23c1748bc2d33dee34ef8d381b7`.
The original JFR remains in the isolated benchmark directory.

The next diagnostic should measure the scheduled packet loop and the
player-ticket-to-FULL interval on the same route. Compare pinned
Arclight and Accellium with equivalent instrumentation before choosing
a scheduling change.

## Packet drain and player ticket ordering on both builds

Four December 21 Windows trials used eight fresh-world loopback
spectators moving at 22.4 blocks/s and 20 Hz for 60 seconds. Each
client reached 1,344 blocks in each trial. Every save flush and
shutdown succeeded. The exact upstream Arclight and local Accellium
diagnostic payloads were checksum-verified. The optional Accellium
readiness probe was disabled. Both builds used the same
`PacketProcessor.processQueuedPackets` JFR method filter. The second
pair also used the same temporary ticket and future Java agent.
The packet-only pair ran upstream first, and the agent pair ran
Accellium first.

| Measurement | Pinned Arclight, packet only | Accellium, packet only | Accellium, ticket probe | Pinned Arclight, ticket probe |
| --- | ---: | ---: | ---: | ---: |
| Game-time TPS | 19.99 | 20.00 | 20.00 | 20.00 |
| Packet drain wall time, s | 11.759 | 2.996 | 1.125 | 0.967 |
| Packet drain P99, ms | 393.203 | 5.214 | 2.781 | 2.456 |
| Maximum packet drain, ms | 1975.338 | 555.356 | 31.984 | 22.343 |
| Packet drain calls at least 250 ms | 19 | 3 | 0 | 0 |
| Pending targets at window close, of 672 | 2 | 0 | 0 | 0 |
| Delivered target P99, ms | 2313.5 | 944.1 | 36.0 | 216.0 |

Game-time TPS uses the console samples bracketing the route.
Packet drain durations are clipped to the movement window.
Delivery latency is relative to offered movement timestamps.
The earlier 14.917 TPS result did not recur. Packet timing varied
substantially across runs, so these four trials do not establish a
build ranking or an effect from adding the agent.

The ticket probe recorded successful `PLAYER_LOADING` insertions and
successful returns from `GenerationChunkHolder.completeFuture` for
`FULL`. Both instrumented runs recorded 664 centerline ticket
insertions, including lead-in. Of 627 Accellium and 626 Arclight
centerline full-future completions during the movement window, 619
and 618 respectively preceded all recorded same-coordinate player
ticket insertions. The median lead was 1.203 and 1.207 seconds.
Eight completions per build lacked a ticket marker before the end
of the capture window. No completion followed a recorded insertion
at its own coordinate, so this run measured no valid same-coordinate
ticket-to-FULL delays. The probe did not identify which earlier
condition made each holder eligible.

Measure the effective holder level crossing the FULL threshold at
`ChunkMap.updateChunkScheduling`, alongside future completion and
packet drain. That marker includes eligibility propagated from nearby
tickets and can be timed before proposing changes to scheduling.

The local archive `accellium-m5-packet-ticket-comparison-2026-12-21.zip`
contains the fixture source, binary provenance, per-run commands,
compact timelines, outcomes and logs. All 60 entries passed archive
verification. SHA-256
`14fcf2fb789db5c130421880e90ca4bf32900012a3816ccda9684c94103dc898`.
The original JFR recordings are retained in the isolated benchmark
directory.

## Effective FULL eligibility before movement demand

On December 21, the pinned Arclight and local Accellium builds each ran
eight spectators at 22.4 blocks/s and 20 Hz for 60 seconds. Both
completed the 1,344-block route per client, averaged about 20
game-time TPS, saved and exited cleanly. The same read-only fixture
recorded threshold crossings at the return of
`ChunkMap.updateChunkScheduling`, where the effective level becomes
33 or better, and successful FULL future completion. A completion was
paired with the latest eligibility crossing still in force for the
same coordinate. The probe did not measure publication to the visible
chunk map.

| Measurement | Pinned Arclight | Accellium |
| --- | ---: | ---: |
| In-window FULL completions matched to eligibility | 625 of 625 | 628 of 628 |
| Other targets already FULL before the window | 47 | 44 |
| Eligibility to FULL P50, ms | 229.4 | 269.9 |
| Eligibility to FULL P99, ms | 506.8 | 786.0 |
| FULL after first sampled movement into target | 0 | 73 |
| Of those, still ineligible at the sample | 0 | 26 |
| Of those, eligible with future pending at the sample | 0 | 47 |
| Packet drain wall time, s | 1.01 | 14.79 |
| Packet drain P99, ms | 2.75 | 480.91 |
| Packet drains of at least 250 ms | 0 | 24 |
| Tracked targets pending at window end | 0 of 672 | 1 of 672 |

The first offered movement sample for each centerline chunk comes
from the client log at 500 ms cadence. This establishes ordering
relative to the sample. It cannot identify when the server started
handling the corresponding move. The 47/26 split shows both
post-eligibility completion lag and later eligibility in this
Accellium trial. Packet processing varied substantially across the
previous runs at the same speed, so the pair does not establish a
build-specific regression or the dominant cause of the earlier
watchdog failure.

Use the same eligibility markers with exact server-side movement
lookup entry and return timing in a pressure repeat. Split the lookup
delay into time before effective eligibility and time after it,
including whether the holder was already visible. Keep the watchdog
enabled and preserve the save outcome for each run.

The local archive `accellium-m5-full-eligibility-2026-12-21.zip`
contains the fixture source, commands, compact timelines, pair tables,
summaries and logs. All 37 archive entries passed verification.
SHA-256 `b25f6efe70de3650da3add3d6592ef343828a39992f5405ebf01f74eec0e5536`.
The original JFR recordings remain in the isolated benchmark directory.
