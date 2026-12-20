# Performance engineering plan

The first acceptance scope is the authenticated two-client Fabric route. The broader M4 investigation remains open. Use the [tracker](PERFORMANCE_TRACKER.md) for task status, the [benchmark report](docs/benchmark.md) for methods and results, and [terrain research](docs/terrain-research.md) for GPU experiments.

## Source and build provenance

| Component | Pin |
| --- | --- |
| Accellium audit checkout | perf/fabric-baseline, HEAD 9232d973ef9f0245014e56b05fb52f733c84ff6a, with local edits |
| Arclight CelestialSpring | cd5daf14e09de73358321f3b9f340b2ea75dea49 |
| Minecraft, Fabric Loader and Fabric API | 26.3, 0.20.1 and 0.165.2+26.3 |
| Paper API and source gitlink | 26.3.build.245-stable and cd1c3b630424e7db58eeaf48d70be0c1f97d1383 |
| Accellium Java toolchain and wrapper | Java 25 and Gradle 9.7.1 |

The source pins come from Git refs, the Paper gitlink, the Gradle catalog, root build and wrapper properties. Standalone Paper build 273 is a benchmark peer with a different source revision. The benchmark report records the released alpha.2 revision and binary digests. Preserve the candidate JAR digests recorded in the artifacts. The dirty worktree contains spawn, configuration lifecycle, palette, Perlin and GPU changes. A reproducible source-to-binary mapping for the dirty candidate remains open. The outer preparation workspace has an older roadmap.

## M4 evidence and scope

| Requirement | Disposition |
| --- | --- |
| Baseline and before/after | Pinned Arclight and alpha.2 have repeated short console workloads. The authenticated three-build route had one trial per build. Two default candidate trials passed route targets. Repeat matched upstream and candidate runs before attributing a speedup. |
| Allocation | Palette re-encoding led the sampled allocation profile. Spawn guard and single-value palette work are present. Verify each patch independently. Scratch reduced isolated block palette allocation by about 80%, with higher elapsed time. |
| Cache efficiency | Experimental Perlin table matched the documented fixture. Scratch and Perlin remain opt-in. Combined flags have one route trial per mode and cannot establish individual effects. |
| CPU and workers | Terrain appeared on worker stacks and force-load calls parked the server thread. Measure queue delays, worker utilization and contention under controlled replay and fresh generation. Trace plugin chunk-state callers separately. |
| Memory | RSS, after-GC heap and sampled allocations were measured on short runs. Retaining paths, steady-state growth and constrained-host behavior remain open. |
| Compatibility | Two-client packet delivery and Bukkit spawn cancellation passed in a diagnostic run. A prior login timeout is preserved. Broader lifecycle, inventory, scheduling, tracking, mod/plugin and Paper API coverage remains open. |
| World integrity | Packed bytes, saves and reopen passed in the documented scope. Expand to modded/custom generation, dimensions, failure recovery and authoritative world comparisons. |

## Ranked first investigations

1. **Palette serialization and replay GC.** Sampled allocation and replay spikes justify a controlled per-patch comparison. Require packed-byte parity, save/reopen, and a route benefit before expanding scratch reuse.
2. **Hybrid spawn event allocation.** Isolate the existing guard. Verify dynamic listener changes, cancellation, event metadata and main-thread dispatch before attributing gains.
3. **Chunk waits and worker pressure.** Separate server-side force-load waits, generation queue time and disk stalls. The Bukkit chunk generation state APIs already have synchronous and asynchronous bridges. Measure their callers before changing either contract.
4. **Terrain volume CPU and OpenCL crossover.** Terrain is prominent in fresh generation. Establish eligible batch coverage, independent CPU and GPU timings, transfer overhead and authoritative world parity. Preserve custom generator and CPU fallback behavior.
5. **Hopper transfer overhead.** Start with a hopper-heavy fixture. The existing Mixin already handles Bukkit transfer events and slot filtering. Require sided inventory, plugin-modified items, cancellation, cooldown, comparator and loss/duplication checks before changing it.

Rank by measured workload share, frequency, end-to-end benefit and confidence. Weigh complexity, maintenance, upstream overlap, world integrity, compatibility and GPU impact. Use Amdahl's law to cap projected gains. Consider 3% end-to-end, 10% in a significant subsystem, 5% retained memory, 10% allocation, or a clear tail-latency improvement. Adjust for measured variance. GPU broader adoption targets 20% end-to-end throughput and requires world parity.

## Benchmark and compatibility gates

Use pinned binaries and JVM, identical seeds and restored snapshots, isolated worlds, warmups, alternating order and five independent trials where practical. Retain raw data and failed runs. Record hardware, limits, flags and mod/plugin identities. Capture tick percentiles, CPU, RSS, heap, allocation, GC, queue/wait times, network, storage and generation throughput. GPU trials also need transfer, kernel, queue, memory and fallback metrics. Report per-trial variation and workload equivalence.

Extend the existing idle, entity, forced-generation and multiplayer routes with survival, hopper/redstone, tracking, teleport, autosave, long-running memory, constrained hosting and hybrid mod/plugin scenarios. Verify event ordering and cancellation, scheduler ownership, item and entity state, chunk lifecycle, saves and restarts, dimensions, datapacks and custom generators. Test mod combinations one at a time first.

Keep GPU computation opt-in and limited to pure numerical work. World mutation, plugin/mod callbacks and persistence stay on CPU. Keep queues, host memory and VRAM bounded. Require cancellation, timeout, invalid-result rejection, device-loss recovery and safe shutdown before any broader integration. Test CPU-only startup, driver absence and multiple vendors where available.

## Audit checks

- The local Fabric bootstrap SHA-256 is `d31acfb0874deb719f254c347333be931a87236bc85ad52380b6b17de514b4a6`, matching the documented block-only candidate. This identifies the binary. The exact worktree snapshot used for its build still needs capture.
- The two-client three-build archive and M4 repeat/compatibility archive SHA-256 values match the benchmark report. The compatibility archive's summary begins with an incomplete marker, while the separate retry metrics report `complete: true`. Keep both records and use per-run metrics to interpret completion.
- The local Java binary reports Temurin 25.0.5.1+2. No new server build or gameplay trial was used for this audit.
- See the [project comparison](docs/performance/optimization-research.md) for initial upstream screening.


## PERF-BASE-01 follow-up

The [pinned candidate comparison](docs/benchmark.md#pinned-default-candidate-comparison) adds four matched console trials with 16 measured windows. The candidate had lower sampled allocation during forced generation, overlapping generation CPU and final P99, and higher saved-chunk proxy CPU in both repeats. The source receipt links the working runtime files to the contemporaneous sources archive. A rebuild and repeated matched authenticated route remain open.


## M4.0–M4.2 follow-up

The [repeated eight-client saved-world baseline](docs/benchmark.md#m40m42-baseline-and-allocation-follow-up)
establishes the comparison for this workload. Treat the observed P99 spread
as run-to-run variability. All ticks over 50 ms overlapped recorded GC.
Palette serialization, chunk NBT and lighting snapshot allocation have
higher investigation priority than packet preparation under this workload.
A lighting change must preserve the published section-map snapshot and
pass block-light and sky-light parity, chunk-boundary and restart checks.

The [matched simulation fixture](docs/benchmark.md#matched-simulation-and-restart-fixture)
verified sided furnace operations, default hopper cooldown, comparator
refresh, scheduled lamp behavior, entity movement and reopen on both
builds. Existing activation ranges, section queries and Bukkit hooks
already cover parts of the proposed simulation work. A new simulation
optimization needs a representative profile and additional correctness
cases for the affected behavior.
