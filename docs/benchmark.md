# Fabric performance baseline

Compare Arclight CelestialSpring `cd5daf14e09de73358321f3b9f340b2ea75dea49` and Accellium Asterfall `v0.1.0-alpha.1` on one Linux host. The runner verifies both JAR SHA-256 digests and prints their manifests. It runs each server twice in Arclight, Accellium, Accellium, Arclight order.

## Set up the benchmark

1. Download the [pinned Arclight nightly](https://files.hypoglycemia.icu/v1/files/arclight/branches/CelestialSpring/versions-snapshot/1.1.0-SNAPSHOT-cd5daf1/fabric) into a dedicated scratch directory as `arclight.jar`. Download the Fabric JAR from the [Asterfall release](https://github.com/TrissTheBoss/Accellium/releases/tag/v0.1.0-alpha.1) into the same directory as `accellium.jar`.
2. Create an `instance` subdirectory owned by the Linux `nobody` account. With Java 25, launch the Arclight JAR from this directory as that account to populate the dependency cache and generate `eula.txt`. Have the administrator review and accept the Minecraft EULA for this instance. Leave the instance free of optional mods, plugins, and custom configuration.
3. Record `lscpu`, `uname -a`, `free -m`, Python and Java versions, and the filesystem. Use the same host, dependency cache, JDK, and server settings for both builds. Use a Java executable accessible to `nobody`.

```sh
sudo python3 scripts/benchmark-fabric.py /path/to/benchmark /path/to/java --pilot --warmup 10 --duration 8
sudo python3 scripts/benchmark-fabric.py /path/to/benchmark /path/to/java
```

The runner writes to its dedicated instance and requires root to launch the server as `nobody`. It binds the Minecraft server to loopback, keeps online authentication enabled, disables RCON, query, and empty-server pausing, allocates a 1–2 GiB heap, and exposes four processors to the JVM. Each trial gets a fresh world directory with seed `17291729`, view distance 6, and simulation distance 4. Trial names are single-use, so retain completed and failed logs and pass a fresh `--series` name when repeating a run.

## Workloads and measurements

Each run warms up for 30 seconds after readiness and records four sequential 24-second windows.

| Workload | Operations |
| --- | --- |
| Idle | Server runs with no players. |
| Exploration proxy | Cycle through previously generated and saved coordinates with forced chunk tickets. |
| Chunk generation | Move forced chunk tickets between fresh, widely separated coordinates. |
| Entities | Keep 16 chunks loaded and spawn 64 tagged cows on a fixed grid. Verify the count before measuring. |

CPU time and RSS come from Linux `/proc` at one-second intervals. CPU core equivalents measure CPU seconds per wall-clock second. The server console records vanilla tick queries and game time at both edges of each window. Observed TPS is the game-time delta divided by elapsed wall time. The runner rejects a window if game time fails to advance. The final tick query describes the latest 100 ticks. Java Flight Recorder captures allocation samples and heap events. Unified JVM logs capture garbage collection and safepoints. Keep per-trial `commands.json`, `metrics.json`, `server.log`, `gc.log`, and `profile.jfr` together.

The exploration workload approximates chunk loading with server-side tickets and does not measure player movement, packet handling, or concurrent sessions. These short single-host trials are a first baseline. Report both repeats, any failed commands or workloads, and environmental variation alongside the raw results.

## First measured series

The `active` series ran on December 11, 2026 on a Ryzen 5 5600X under Ubuntu WSL 2, using Temurin 25.0.5.1+2 and the WSL ext4 filesystem. It recorded 16 workload windows. All four servers shut down cleanly, each entity check counted 64 cows, and each world persisted all 12 exploration and 24 generation chunk coordinates.

| Workload | CPU cores, Arclight / Asterfall | Median RSS MiB, Arclight / Asterfall | Final P99 tick time ms, Arclight / Asterfall |
| --- | --- | --- | --- |
| Idle | 0.016–0.028 / 0.016–0.018 | 1269–1275 / 1257–1269 | 0.2–0.3 / 0.2–0.2 |
| Exploration proxy | 0.165–0.219 / 0.161–0.163 | 1440–1482 / 1424–1445 | 17.8–23.6 / 15.1–18.2 |
| Chunk generation | 0.716–0.962 / 0.733–0.748 | 1448–1503 / 1441–1529 | 283.9–292.1 / 269.7–270.5 |
| Entities | 0.029–0.044 / 0.034–0.039 | 1458–1516 / 1449–1536 | 0.7–1.2 / 0.7–1.0 |

Each range spans the two repeats. Observed throughput was 20.00–20.03 TPS across the measured windows. Chunk generation drew the most CPU in every trial and had the highest final-window P99. In that phase, each trial recorded six GC events. Total GC pauses ranged from 60.5 to 116.5 ms, and the per-trial median after-GC heap was 299–308 MiB. Weighted JFR allocation samples estimated 91–96 MiB/s across the four generation runs.

The two short repeats per build establish a starting point for profiling. The final Arclight run took 20.78 seconds to reach readiness, compared with 15.11–15.82 seconds for the other three runs. Several run-to-run ranges overlap, and there is no evidence here of a repeatable overall performance gain. The generation spikes warrant profiling on longer runs with actual clients and sustained exploration.

The initial pilot caught an entity setup timing issue and a console format mismatch. The first timed attempt exposed a game-time parser mismatch. The next series was stopped after game-time samples showed that the empty server had paused. The `active` series used the corrected parser and set `pause-when-empty-seconds=-1`. The raw archive includes the logs for the earlier attempts and the four accepted runs, along with per-second samples, JVM recordings, environment details and the analysis script.

## Chunk-generation profile follow-up

Aligned the four `active` JFR recordings with the timestamped `forceload` commands and `/proc` measurement windows in the raw archive. The table counts JFR execution samples. A sample with noise-generation code anywhere in its stack can also include other work, and sample counts do not measure exclusive CPU time.

| Trial | Generation worker samples with noise-generation frames | Server-thread samples with force-load frames | Longest GC pause |
| --- | --- | --- | --- |
| Arclight 01 | 583 / 790 | 5 / 15 | 14.0 ms |
| Asterfall 02 | 587 / 799 | 3 / 20 | 12.7 ms |
| Asterfall 03 | 569 / 792 | 3 / 16 | 13.1 ms |
| Arclight 04 | 785 / 1086 | 1 / 37 | 33.4 ms |

All 12 sampled force-load command stacks occurred within one second of sending a force-load request. Both builds showed synchronous `ServerChunkCache.getChunk` calls and server-thread parks along that path. Generation workers also spent substantial time in the terrain generator. Gradient noise, aquifers, biome lookup, and material rules appeared frequently. No recorded GC pause approached the 270–292 ms P99 tick values. The baseline JFR recordings contain periodic tick averages and sampled stacks, so they cannot assign every slow tick to an individual chunk request or stage.

A separate Asterfall probe enabled `minecraft.ChunkGeneration` with a zero threshold. It recorded 2,081 stage events and saved and stopped cleanly. The four targeted chunks each recorded a terrain stage. Terrain had a median elapsed stage time of 298.82 ms and a maximum of 335.13 ms. Those durations include elapsed worker scheduling time and come from a single forced-load batch. They establish that per-stage recording works and identify terrain as a candidate for further investigation.

Generate the targeted JFR configuration with the same Java installation used by the server.

```sh
"$JAVA_HOME/bin/jfr" configure --input "$JAVA_HOME/lib/jfr/profile.jfc" \
  --output client-profile.jfc '+minecraft.ChunkGeneration#enabled=true' \
  '+minecraft.ChunkGeneration#threshold=0ms' \
  '+minecraft.ChunkGeneration#stackTrace=false' 'jdk.ThreadPark#threshold=5ms'
```

The client follow-up uses an authenticated Minecraft Java 26.3 client on loopback. Compare straight spectator flight through a fresh route with a replay after saving and allowing the route to unload. Hold server, seed, coordinates, client settings, and timing constant. Record actual displacement, terrain stages and tick latency. Evaluate terrain noise for GPU offload only after establishing how much of a player-visible stall is attributable to terrain work.

### Authenticated flight results

One signed-in Minecraft Java 26.3 client flew east from `(8192.5, 196, 8192.5)` over loopback. The server used the existing benchmark seed and settings. Each 45-second measurement followed a 20-second settle after teleporting to the start. Between passes the player returned to spawn, the server flushed saves, and the runner waited 40 seconds before returning to the route. Both servers saved and stopped cleanly.

| Build and pass | Eastward distance | CPU cores | Terrain-stage events | Final 100-tick P99 |
| --- | ---: | ---: | ---: | ---: |
| Asterfall fresh | 466.0 blocks | 0.582 | 603 | 5.6 ms |
| Asterfall replay | 479.6 blocks | 0.164 | 0 | 5.0 ms |
| Arclight fresh | 478.5 blocks | 0.645 | 629 | 6.2 ms |
| Arclight replay | 480.1 blocks | 0.195 | 27 | 5.6 ms |

All four passes averaged 20.0 TPS. Neither flight showed a server-thread park of at least 5 ms with `ServerChunkCache.getChunk` on its captured stack. Fresh flight drove more CPU work on both builds, and the sampled tick observations were substantially shorter than in the forced-load benchmark. The JFR tick events are periodic averages and each end-of-pass query covers only 100 ticks, so the flight data cannot rule out individual stalls elsewhere in the run.

This was one short pass per build and condition, with the client sharing the host. Arclight drifted 3.7 blocks south of its recorded start during the fresh pass, and its replay still generated 27 terrain stages. Route coverage and the generated terrain differed slightly, so the CPU and latency figures do not establish a build-to-build advantage. A sustained, fixed-input client route with more load and full-window tick timing is the next test before selecting a GPU workload.

## Extended client test with per-tick recording

JFR's `jdk.MethodTrace` recorded elapsed time inside `MinecraftServer.tickServer(BooleanSupplier)` for the two pinned binaries. Starting from the chunk-stage configuration above, select the single method and record every duration with stack capture disabled. The benchmark also measures the intervals between tick starts to expose delays outside the method. [OpenJDK JFR method tracing](https://openjdk.org/jeps/520)

```sh
"$JAVA_HOME/bin/jfr" configure --input client-profile.jfc \
  --output full-tick.jfc \
  'method-trace=net.minecraft.server.MinecraftServer::tickServer' \
  'jdk.MethodTrace#stackTrace=false' 'jdk.MethodTrace#threshold=0ms'
```

A forced-load probe for each binary confirmed the event name, method, and server thread before the extended flight. The client ran at 10 chunks of server view distance and 6 chunks of simulation distance. Each measurement used 90 seconds of flight after 30 seconds settling at the starting coordinates; replay followed a save and 55 seconds away from the route. Flight was controlled by a player holding forward. The analyzer cross-checks the trace count against game time and retains that comparison in the summary; console query timestamps and process samples have slightly different boundaries.

Each of the four windows captured 1,800 individual ticks. The independently timed game-time queries enclosed 1,803 ticks in each window. Observed throughput was 20.0 TPS throughout. All 7,200 recorded ticks completed within 50 ms.

| Build and pass | CPU cores | Terrain stages | Per-tick P99 | Longest tick | Longest gap between tick starts |
| --- | ---: | ---: | ---: | ---: | ---: |
| Asterfall fresh | 0.767 | 1883 | 5.92 ms | 17.43 ms | 57.59 ms |
| Asterfall replay | 0.277 | 214 | 4.08 ms | 43.38 ms | 70.90 ms |
| Arclight fresh | 0.689 | 1740 | 6.30 ms | 22.54 ms | 63.59 ms |
| Arclight replay | 0.202 | 0 | 4.13 ms | 34.35 ms | 50.50 ms |

The forced-load benchmark's large tick spikes did not recur in the extended client windows. Terrain generation increased CPU use in the fresh passes. One client at this distance left substantial tick budget in both builds, which limits what this test can establish about GPU offload for player-facing latency.

These were manually flown single passes. Asterfall's fresh pass drifted 75.4 blocks in Z from its starting coordinates and its replay followed a straight path, generating 214 additional terrain stages. Arclight's replay generated none. Those differences prevent a controlled build-to-build CPU comparison. JFR instrumentation overhead was not separately measured. A fixed-input route and concurrent exploration are the next steps for determining whether the terrain worker cost becomes a player-visible bottleneck under sustained load.

## Concurrent exploration with two authenticated clients

Compared the published Asterfall `v0.1.0-alpha.2` JAR with pinned Arclight using two signed-in Minecraft Java 26.3 clients on the Windows host. The server ran in WSL 2 on loopback with online authentication and an allowlist. Server view distance was 10 and simulation distance was 6. The clients stayed idle while the server moved each player in a minecart using fixed horizontal velocity updates, with the routes separated by 512 blocks. The fixture did not teleport the players during the timed windows. Each build ran one 60-second fresh pass and one replay after a save and 45 seconds away from the routes.

The first spectator-camera attempt and the second mount attempt were discarded because the recorded player positions did not advance. The successful fixture waited for the starting chunks before mounting the players with the native `ride` command. Its measured eastward displacements were 385.2–385.5 blocks in every window, with no Z-axis drift. The raw archive includes the failed logs, the successful runner and the JFR recordings.

| Build and pass | CPU cores | Terrain stages | Per-tick P99 | Longest tick | Ticks over 50 ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Asterfall fresh | 1.126 | 1356 | 20.08 ms | 37.75 ms | 0 |
| Asterfall replay | 0.377 | 0 | 12.97 ms | 60.11 ms | 1 |
| Arclight fresh | 1.146 | 1354 | 17.69 ms | 34.29 ms | 0 |
| Arclight replay | 0.416 | 10 | 13.88 ms | 51.70 ms | 1 |

All four windows captured 1,200 ticks and averaged 20.0 TPS. Fresh terrain increased server CPU use and P99 tick time in both builds. Asterfall's longest fresh interval between tick starts was 93.33 ms, even though its longest tick body was 37.75 ms. Both replay ticks over 50 ms overlapped recorded GC pauses. The controlled route exercised real client chunk streaming while including fixture overhead and avoiding manual input. One pass per build and condition, shared client/server hardware, and ten new terrain stages in the Arclight replay limit build-to-build conclusions. Both servers saved, stopped cleanly, and restored the original benchmark server settings.

Summarize a Java 25 tick recording with `python scripts/summarize-ticks.py profile.jfr --skip 30 --seconds 60`. The optional time window starts relative to the first traced tick. The JSON reports tick duration percentiles, spacing between tick starts and overlap with recorded GC pauses.
For a new opt-in recording, put the options below before `-jar` on Java 25. Set the settings path to the checked-in JFR file and use a writable output path. Use the same settings for each build under comparison.

```text
-XX:StartFlightRecording=settings=/path/to/scripts/tick-trace.jfc,filename=profile.jfr,dumponexit=true,maxsize=256m
```

The recording is bounded by size and may discard the oldest chunks. For a full-window report, verify recording coverage against the workload interval. Timing instrumentation is opt-in and its overhead is workload-dependent.
## Automated single-client flight on 2026-12-11

A signed-in Minecraft Java 26.3 client joined Asterfall alpha.2 over loopback.
The server moved the player by minecart for one 60-second fresh-terrain pass
and one replay, with a save and 45-second unload wait between passes.
Each pass covered 385.2 blocks east with no Z-axis displacement. Server
view distance was 10 and simulation distance was 6.

| Pass | Tick count | TPS | Per-tick P99 | Longest tick | Ticks over 50 ms | Terrain stages | CPU cores |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Fresh | 1,200 | 20.0 | 9.072 ms | 28.964 ms | 0 | 687 | 0.546 |
| Replay | 1,200 | 20.0 | 6.009 ms | 35.967 ms | 0 | 0 | 0.212 |

The server saved and stopped cleanly. The flight used the published alpha.2
server and provides an additional CPU-only client baseline. The GPU research
kernels run outside the server, so the flight does not measure GPU chunk
generation. The retained local archive `accellium-player-flight-2026-12-11.tar.gz`
contains the runner, metrics, server and GC logs, JFR recording and analysis.
Its SHA-256 is `386377486c98ac56e4d9315758a002dc88cc420175cb852188e75adb2743d792`.


## Asterfall alpha.2, Arclight and Paper

Use a separate scratch directory with the same Arclight nightly, the published
Asterfall alpha.2 JAR as `accellium.jar`, and the Paper 26.3 build 273 JAR as
`paper.jar`. Prepare the isolated `instance` and administrator-accepted EULA
as above. The published Asterfall JAR is built from `de3afa896e29d1cbee7eb3e52bbf873a53817cba`.
Paper build 273 identifies its source as `f9a9898347343ac23a52f51fa1ac31180b560177`.

```sh
sudo python3 scripts/benchmark-fabric.py /path/to/benchmark /path/to/java \
  --series alpha2-paper273 \
  --accellium-sha256 29b21411bbbd51b78926cdce4d9736673c31136f2b288224b0b7f7f9d8e94964 \
  --paper-sha256 2279e4e07120679c8847eee24565b37494b8189b7fd9f33767a3757f2f041364
```

The runner validates all three binaries, then runs Arclight, Asterfall, Paper,
Paper, Asterfall, and Arclight. It stores each binary digest and the trial
order with the measurements. Paper prepares its own runtime in each trial
directory. Its first-run preparation is included in startup time, while the
Arclight-based servers use a populated runtime cache. Compare the workload
windows after readiness and warmup. Keep the four workloads and retention
instructions above for each repeat.


### Results on December 12, 2026

All six trials completed on the Ryzen 5 5600X under Ubuntu WSL 2 with
Temurin 25.0.5.1+2 and ext4. The seed, heap, processor limit, warmup and
workload settings above applied to all three builds. Each trial verified 64
tagged cows, saved 12 exploration and 24 generation chunk coordinates, and
shut down cleanly.

The ranges span two repeats per build. P99 comes from the final 100-tick
console sample. Throughput, CPU and RSS cover the full 24-second window.

| Workload | CPU cores, Asterfall / Arclight / Paper | Final P99 (ms), Asterfall / Arclight / Paper |
| --- | --- | --- |
| Idle | 0.017–0.021 / 0.019–0.020 / 0.028–0.031 | 0.3–0.4 / 0.4–0.6 / 0.3–0.4 |
| Exploration proxy | 0.170–0.182 / 0.193–0.198 / 0.125–0.138 | 17.7–17.9 / 16.3–17.1 / 9.3–10.6 |
| Forced generation | 0.727–0.760 / 0.744–0.790 / 0.521–0.536 | 247.4–298.7 / 249.7–264.1 / 338.3–357.4 |
| Entities | 0.026–0.031 / 0.031–0.039 / 0.038–0.040 | 0.8–1.3 / 0.8–1.0 / 0.7 |

Forced generation kept Asterfall and Arclight at 20.00 TPS to two decimal
places. Paper measured 19.08 TPS in both repeats and used less CPU. Median
RSS during that workload was 1,473–1,479 MiB on Asterfall, 1,449–1,539 MiB
on Arclight and 1,506–1,540 MiB on Paper. JFR allocation samples estimated
92.5–106.2 MiB/s on Asterfall, 92.1–105.3 MiB/s on Arclight and
41.5–41.7 MiB/s on Paper. The totals include the entire server process
during the workload. Defaults specific to each server, including its
generation worker settings, remained in use.

Forced generation produced the highest tail latency across the tested
workloads. Asterfall and Arclight results overlap for that phase. Paper
showed a different tradeoff between CPU use and tick latency, and had
the lowest CPU use and tail latency in the saved-chunk proxy. The
short, single-host test used console tickets with no connected players,
so these results leave overall speed and relative client exploration
performance undetermined. Asterfall alpha.2 ran on CPU in this series.

The local archive `accellium-three-server-baseline-2026-12-12.tar.gz`
contains all 24 windows, console commands and logs, GC logs, JFR recordings,
binary digests, host details, and the runner and analyzer.
Its SHA-256 is `e0e49f6fd6107b95fa90b2673d5677680620ee489d8aae2145119c33950994fd`.


## Longer server-controlled two-client route

Use a dedicated Linux benchmark instance with Java 25, an
administrator-accepted EULA, and a whitelist containing exactly the two
signed-in players. Use the same binary pins as the three-server comparison.
The runner binds to loopback with online authentication, replaces the
instance's server properties for the run, and restores their original
bytes on exit. Each invocation requires a new output directory for its
world and recording. Run the builds serially on the same host.

```sh
sudo python3 scripts/benchmark-client-route.py \
  /path/to/instance /path/to/new-trial /path/to/java /path/to/server.jar \
  scripts/tick-trace.jfc --sha256 SERVER_SHA256 \
  --players PlayerOne PlayerTwo --seconds 120
```

Join once per trial after the runner prints `READY`. Both players can
leave their controls idle. The server drives two minecarts on parallel
routes 512 blocks apart, saves and lets the chunks unload for 45 seconds,
then runs the same route again. The default has two 120-second windows.
Each trial retains the command timeline, positions, game-time boundaries,
CPU and RSS samples, server and GC logs, and a bounded JFR recording.
Failed trials retain their metrics with `complete: false`.

Check that both players advance along the same route in each build,
compare fresh and replay terrain events, and cross-check JFR tick
coverage with the game-time samples before comparing performance.


### Three-server route results on December 12, 2026

Asterfall alpha.2, pinned Arclight and Paper 26.3 build 273 ran serially on
the same Ryzen 5 5600X WSL 2 host with Temurin 25.0.5.1+2. Both Minecraft
Java 26.3 clients authenticated on the Windows host. The server moved
each player 770.6–771.1 blocks east per pass. All six 120-second windows
recorded 2,400 individual ticks at 20.00 TPS. Console game-time queries
enclosed 2,401–2,402 ticks, including the window boundaries. All three
servers flushed world saves after each pass and shut down cleanly.

| Build and pass | CPU cores | P99 tick (ms) | Max tick (ms) | Ticks over 50 ms | Terrain stages |
| --- | ---: | ---: | ---: | ---: | ---: |
| Asterfall fresh | 1.202 | 23.491 | 62.281 | 1 | 2,918 |
| Asterfall replay | 0.381 | 11.740 | 95.668 | 4 | 0 |
| Arclight fresh | 1.385 | 23.802 | 71.364 | 4 | 2,991 |
| Arclight replay | 0.385 | 13.433 | 73.620 | 6 | 0 |
| Paper fresh | 0.696 | 11.105 | 32.353 | 0 | 3,085 |
| Paper replay | 0.185 | 6.235 | 26.490 | 0 | 0 |

Asterfall used 13.2% less CPU than Arclight during this fresh pass with
similar P99 tick time and 2.4% fewer recorded terrain stages. Paper used
less CPU and had lower P99 in both passes. Fourteen of the fifteen ticks
over 50 ms overlapped recorded GC pauses, including every Asterfall tick
over 50 ms. Both hybrid builds showed one replay gap over 100 ms between
tick starts. Terrain generation increased CPU use on all three builds,
and replay tail spikes indicate that GC and allocation deserve separate
profiling before selecting a terrain optimization.

This is one trial per build with fixed build order, server defaults and
shared client/server hardware. Route distances matched closely, with some
variation in the number of generated terrain stages. The results describe
this workload. GPU offload was disabled.

The local archive `accellium-three-server-client-route-2026-12-12.tar.gz`
contains the six windows, command timelines, console and GC logs, JFR
recordings, exact binary digests, runner and analyzer. SHA-256
`0949732a215783488087b39e328905d6404da689eedac910e2e61a4ccd82cea1`.


## Asterfall performance targets

These are Milestone 4 acceptance targets for the authenticated two-client
route. Use the same host, Java 25 build, seed, heap and processor limits,
view distance of 10, simulation distance of 6, and two 120-second windows
as the December 12 baseline. The server drives both players. Save and allow
the same unload interval before replaying the route.

| Metric | Asterfall alpha.2 baseline | Target |
| --- | ---: | ---: |
| Fresh-terrain P99 tick duration | 23.491 ms | < 15 ms |
| Replay P99 tick duration | 11.740 ms | < 10 ms |
| Fresh-terrain mean server CPU | 1.202 cores | < 1.0 core |
| Replay mean server CPU | 0.381 cores | < 1.0 core |

Measure P99 over all traced server ticks in each timed window. Calculate
mean server CPU as process CPU seconds divided by elapsed wall-clock
seconds. Verify the three targets together across repeated trials and
report each fresh and replay result. Cross-check tick coverage against
game time, verify both players cover the route, and record generated
terrain stages and delivered chunks so the comparison accounts for the
work done. Verify saves and the relevant plugin and mod compatibility
checks before accepting an optimization.


### Natural-spawn allocation candidate

Execution samples from the pinned Arclight and Asterfall two-client
recordings show nearest-player lookups under natural spawn attempts on
both builds. Asterfall recorded 84 replay samples with
`EntityGetter.getNearestPlayer` at the top of the stack, out of 938 replay
execution samples with stacks. This identifies a spawn path to investigate.
The recordings lack allocation samples, so they cannot quantify the
allocation cost of Bukkit spawn events.

The candidate skips constructing `PreCreatureSpawnEvent` and converting
the spawn position and type when the event has no registered handlers.
The existing event dispatch, cancellation, abort, and native validity
checks still execute in their original order when applicable.

`gradlew.bat :bootstrap:fabricJar --offline` succeeded. An isolated WSL
smoke test using the resulting candidate started the server, generated
a fresh distant chunk, saved, stopped cleanly, reopened the same world,
generated another distant chunk, and saved and stopped again. This
exercises the runtime and world save path. A controlled route comparison
and a natural-spawn listener test remain open.

For an allocation diagnostic run, generate a recording configuration
with the same Java 25 JDK and use the output as the route runner's JFR
settings argument. Use the same diagnostic settings for both builds.

```sh
"$JAVA_HOME/bin/jfr" configure --input scripts/tick-trace.jfc \
  --output allocation-route.jfc \
  '+jdk.ObjectAllocationSample#enabled=true' \
  '+jdk.ObjectAllocationSample#throttle=150/s' \
  '+jdk.ObjectAllocationSample#stackTrace=true' \
  '+jdk.GCHeapSummary#enabled=true' \
  '+jdk.ThreadPark#enabled=true' \
  '+jdk.ThreadPark#threshold=10ms' \
  '+jdk.ThreadPark#stackTrace=true'
```

Compare weighted allocation stacks and thread parks within the same
fresh and replay windows. Repeat acceptance measurements with the
original tick settings to account for the diagnostic overhead.


### Allocation diagnostic results

Asterfall alpha.2 and the first candidate each completed fresh and replay
with the same allocation recording settings. All four windows captured
2,400 ticks at 20 TPS. The routes covered 770.6–770.9 blocks per player.
Fresh terrain stage counts were 2,772 on alpha.2 and 2,775 on the candidate,
with zero on replay. Both builds saved and shut down cleanly.

| Build | Fresh P99 | Replay P99 | Fresh CPU cores | Replay CPU cores |
| --- | ---: | ---: | ---: | ---: |
| Published alpha.2 | 16.481 ms | 9.631 ms | 1.008 | 0.340 |
| First candidate | 15.486 ms | 9.653 ms | 0.985 | 0.318 |

The first candidate cleared both CPU limits and the replay P99 target
in this diagnostic run. Fresh P99 remained 0.486 ms above the target.
The candidate contains other development changes, and one pass per
condition with diagnostic instrumentation cannot isolate a speedup
from the spawn-event guard. Milestone acceptance remains open.

Palette re-encoding was the largest weighted allocation stack across all
four windows. The published replay profile also identified Bukkit
location allocations under natural spawning. The candidate replay
profile identified repeated callback allocations in
`NaturalSpawner.spawnForChunk`. A follow-up change retains one predicate
and one completion callback per spawn state, which still reads and updates
the same density state. The table covers the first candidate, before
the callback change.

The complete recordings, analysis, launch settings and smoke logs are
in `accellium-allocation-route-2026-12-12.tar.gz`. SHA-256
`7d2459bc23fb384fd085b9b0f310700cd3793ad95d40b2099a4181bb82a3543f`.


The callback build passed the offline Fabric package checks. A separate
WSL startup, forced generation, save, and shutdown passed. The exported
runtime bytecode confirmed the spawn-state constructor initializes both
callbacks and the per-chunk spawn loop retrieves them. Authenticated
performance and listener compatibility for this build remain to be tested.


### Single-value chunk palette candidate

The Fabric candidate skips the temporary index array when saving a vanilla
single-value palette backed by zero-bit storage and the disk configuration
also uses zero bits. The normal pack method still writes the palette entry,
applies its lock, and builds the packed result. Mixed palettes continue
through the standard re-encoding path.

`gradlew.bat :bootstrap:fabricJar --offline` passed. An isolated WSL smoke
test generated a distant chunk and saved a section containing two distinct
blocks and an all-air section. The previous callback build reopened the
same world, verified both placed blocks and air, and resaved it. Both
servers stopped cleanly. The candidate's exported class contained the
palette hook. The smoke logs are in `/var/tmp/asterfall-palette-3s_bkstc`.
The candidate SHA-256 is
`f4286fb3c974d0854aae2be469a42711a0d239b7bacd96b9384e89a6e9adf9c3`.
Allocation impact, authenticated timing, and broader mod compatibility
remain open.


### Milestone 4 acceptance attempt

The palette candidate (SHA-256
`f4286fb3c974d0854aae2be469a42711a0d239b7bacd96b9384e89a6e9adf9c3`)
ran two authenticated trials with the original tick-trace settings.
Each 120-second window captured 2,400 ticks at 20 TPS. Both players
covered 770.6–770.9 blocks per pass. Both trials flushed saves and
stopped cleanly.

| Trial | Fresh P99 | Replay P99 | Fresh CPU cores | Replay CPU cores | Fresh terrain stages |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 21.273 ms | 12.380 ms | 1.2270 | 0.3613 | 2,965 |
| 2 | 17.854 ms | 11.213 ms | 1.1155 | 0.3643 | 2,762 |

Both trials missed fresh and replay P99 and fresh CPU. Replay met the CPU
target and recorded zero new terrain stages. Tick-start spacing exceeded
100 ms once in each replay, even though no replay tick body exceeded
50 ms. All five fresh tick bodies over 50 ms overlapped GC pauses.
The tests captured route positions and terrain stage counts. Per-player
chunk delivery counts and live listener compatibility remain open.

`GradientNoise.permute` was the top fresh execution-sample frame in
both trials (376 of 4,128 and 394 of 3,710 samples with stacks).
`EntityGetter.getNearestPlayer` was the top replay frame (89 of 895
and 71 of 861). Sample counts identify where to investigate and do
not measure savings from a specific patch.

The local archive `accellium-m4-candidate-acceptance-2026-12-12.tar.gz`
contains the four windows, raw recordings, logs, scripts and exact
candidate pin. SHA-256
`3ea58f6e957c49fe760e17075384d2a966ee574fac831d9ae1cf3875ba8ea7ef`.


### CPU-only sampler and chunk delivery follow-up

The CPU-only Fabric launch now omits the experimental OpenCL verification
injection. An isolated Java 25 smoke check generated and saved chunks
and stopped cleanly with no sampler class transformed by that mixin.
An opt-in launch with a missing worker transformed the sampler, reported
CPU fallback, saved, and stopped cleanly. The offline Fabric build
passed. The new build needs a repeated authenticated timing comparison.

For a separate chunk delivery check, enable sent-packet events in the
route recording settings.

```sh
"$JAVA_HOME/bin/jfr" configure --input scripts/tick-trace.jfc \
  --output delivery-route.jfc \
  '+minecraft.PacketSent#enabled=true' \
  '+minecraft.PacketSent#stackTrace=false'
```

With a recording made using those settings, use
`summarize-ticks.py --chunk-packets` and the same fresh or replay timing
window. The analyzer counts chunk-with-light packets sent per observed
connection and omits connection addresses from its output. These counts
measure server sends. Use identical recording settings in comparisons
and keep the packet-enabled runs separate when checking timing overhead.


### Perlin volume lookup candidate

The acceptance stack samples attributed the bulk of
`GradientNoise.permute` samples to `permuteToGrad` inside the Perlin and
Smeared Perlin volume fillers. The Fabric candidate precomputes the 256
native gradient references per sampler and uses one indexed lookup per
volume gradient. It uses the original path for derived sampler classes
and leaves scalar gradient math and interpolation unchanged.

Enable it with `-Daccellium.cpu.perlinGradientTable=true` before `-jar`.
The setting is off by default. The Fabric package built successfully
with `gradlew.bat :bootstrap:fabricJar --offline`. With the same JAR,
two isolated Java 25 servers ran a temporary fixture with the table
off and on. Both produced the same SHA-256 over 196,608 raw float
samples across four seeds, four origins including distant coordinates,
three scales, and both sampler types. Both also generated a distant
chunk, flushed a save, and stopped cleanly.

The candidate JAR SHA-256 is
`0569845af281fe49bda9409865f4dfb19228dadc54f46791155661076e5ec36a`.
The fixture and logs are in `accellium-perlin-table-parity-2026-12-12.tar.gz`
(SHA-256 `969d6d158e555e48c3d802389302312efdc487e97692bc0d6b0bf1e485220940`).
The first harness attempt stopped after the baseline digest because
its Python regex result was indexed incorrectly. The corrected run
completed both modes. Timing, full-world parity, and mod combinations
still need separate runs.


#### Isolated gradient-table timing

Four serial Fabric launches used candidate SHA-256
`0569845af281fe49bda9409865f4dfb19228dadc54f46791155661076e5ec36a`
on the Ryzen 5 5600X WSL 2 host with Temurin 25.0.5.1+2.
The table was disabled, enabled, enabled, then disabled. For each
sampler, the startup fixture warmed up for eight batches and recorded
seven batches of 512 fills. Each fill reset and reused an 8,192-entry
buffer. The fixture cycled through 64 fixed volumes at a fixed seed
and checked raw output before recording timings.

| Launch | Perlin median per batch | Smeared Perlin median per batch |
| --- | ---: | ---: |
| Disabled 1 | 43.773 ms | 57.847 ms |
| Enabled 1 | 42.793 ms | 57.925 ms |
| Enabled 2 | 43.079 ms | 57.471 ms |
| Disabled 2 | 46.290 ms | 59.999 ms |

Both enabled Perlin medians were below both disabled medians, with
run-to-run variation of comparable size. Smeared Perlin results
overlapped. The tests matched all batch checksums and all four
servers saved and stopped cleanly. The table stays opt-in. The isolated
startup fixture does not establish a route-level CPU or P99 gain.

`accellium-perlin-table-timing-2026-12-12.tar.gz` contains all 56 batch
times, the fixture and runner, and the four server logs. SHA-256
`b0909fa06b0cedc4447aa9eb4ab48c828d8ce4dbb612dc6b8865e27dd4d9171a`.


### Block palette scratch candidate

The opt-in Fabric candidate reuses one 4,096-entry integer array per
packing thread for mixed block palettes. The packed result retains its
own native long array. Nested packing and unsupported storage use the
native re-encoding path. Enable with
`-Daccellium.cpu.paletteScratch=true` before `-jar`.

The offline Fabric build passed. A Fabric fixture ran four serial
launches with the block-only candidate disabled, enabled, enabled, and
disabled. Each passed exact packed-byte parity and decoded every
tested block and biome value. It also checked that a packed result
remained readable after another pack. The servers saved and stopped
cleanly. The startup fixture timed seven batches of 512 packs per
section type after eight warmup batches and measured allocation on the
packing thread with the JVM thread allocation counter.

| Block-state packing | Disabled | Enabled |
| --- | ---: | ---: |
| Median allocated bytes per pack | 20,344–20,376 | 3,981–4,008 |
| Median elapsed time per 512 packs | 9.081–9.415 ms | 8.407–10.069 ms |

Block-state allocation fell by about 80%. Isolated elapsed times
overlapped. An earlier version reused biome arrays as well. It saved
about 208 bytes per biome pack and increased fixture time from
1.062–1.119 ms to 2.507–3.236 ms per batch. The current candidate keeps
native biome packing.

The block-only candidate SHA-256 is
`d31acfb0874deb719f254c347333be931a87236bc85ad52380b6b17de514b4a6`.
The raw logs for both variants, fixture source and timestamps are in
`accellium-palette-scratch-2026-12-12.tar.gz` (SHA-256
`505cf2ee5f4a60f0c89f7a59b305753d434ceea09f4701d9ca85a49a5171a458`).


#### Two-client comparison with both CPU flags

The same block-only candidate ran a two-client route with both
`accellium.cpu.paletteScratch` and `accellium.cpu.perlinGradientTable`
enabled, followed by a fresh isolated control with both disabled. All
four 120-second windows captured 2,400 ticks at 20 TPS. Players
covered 770.5–770.9 blocks per pass. Fresh recorded 2,772 terrain stages
with both flags enabled and 2,770 with both disabled. Replay recorded
zero in both runs. Both runs flushed saves and stopped cleanly.

| Mode | Fresh P99 | Replay P99 | Fresh CPU cores | Replay CPU cores |
| --- | ---: | ---: | ---: | ---: |
| Both flags enabled | 13.695 ms | 8.914 ms | 0.9378 | 0.3033 |
| Both flags disabled | 13.602 ms | 9.390 ms | 0.9330 | 0.3018 |

Both modes met all numerical targets during this session. With one
pass per mode and fixed order, this comparison leaves the effect of
each flag undetermined. Keep both flags opt-in and repeat the default
configuration to confirm that the result holds. Packet delivery counts
and targeted plugin-listener compatibility remain open.

`accellium-m4-combined-cpu-route-2026-12-12.tar.gz` contains the exact
JAR pin and flag receipt in the logs, raw timings, settings, and
analyzer. SHA-256
`84cc91fafd4fa25dbd72f1da48934c7d355176acc77d94b407a47c78d4962982`.


#### Repeated default configuration

The same candidate JAR ran a second authenticated default-mode trial,
with both CPU flags disabled and the original tick-trace settings.
It recorded 2,400 ticks per pass at 20 TPS. The independently timed
game-time queries enclosed 2,401 ticks per pass. The route covered
770.7–770.9 blocks per player in both passes. Fresh recorded 2,775
terrain stages and replay recorded zero. The server flushed both
saves and stopped cleanly.

| Default trial | Fresh P99 | Replay P99 | Fresh CPU cores | Replay CPU cores |
| --- | ---: | ---: | ---: | ---: |
| Previous control | 13.602 ms | 9.390 ms | 0.9330 | 0.3018 |
| Repeat | 13.591 ms | 9.449 ms | 0.9602 | 0.3173 |

Both default trials met the numerical exit criteria. The separate
listener and packet test loaded its Bukkit fixture, then timed out
at the login gate before either client joined. That attempt provides
startup and shutdown evidence. Live listener cancellation and packet
counts still require a completed compatibility pass.


### Milestone 4 compatibility and closeout

The separate compatibility retry used the same default Fabric candidate
with a temporary Bukkit listener and packet-enabled JFR. Two accounts
completed fresh and replay passes of 60 seconds each, covering
385.4–385.7 blocks per player. Each window recorded 1,200 ticks at
20 TPS. The server flushed both saves and stopped cleanly.

The fixture reported 795,119 natural-spawn events. A MONITOR listener
observed cancellation, abort, reason, entity type, and world metadata
on all of them. The fixture reported no off-main-thread dispatch.
Its chunk listener counted 5,064 callbacks across the whole run,
including setup and returns to spawn.

| Timed pass | Chunk packets sent by the server, per connection |
| --- | --- |
| Fresh | 539 and 539 |
| Replay | 552 and 541 |

These packet counts cover the compatibility windows. The two
120-second default acceptance trials used the original timing profile
and checked equivalent route distances and terrain-stage counts.
The compatibility run added a plugin and packet tracing and averaged
1.015 CPU cores during its fresh minute. Its timings describe that
diagnostic workload separately from the acceptance trials.

Together with the packed-byte, save and reopen checks, the repeated
default acceptance trials and the live compatibility run complete
Milestone 4 for the tested Fabric route. Experimental optimization
flags stay opt-in. Broader compatibility and performance claims
remain subject to separate testing.

The default repeat and compatibility retry, fixture source, recordings
and settings are in `accellium-m4-default-and-compatibility-2026-12-12.tar.gz`.
SHA-256 `bd743a2988e92e8f2a1791a9410dad10806959fa01dd028ae30937497773b06b`.
The original compatibility timeout is retained in
`accellium-m4-default-repeat-2026-12-12.tar.gz`.

## Pinned default-candidate comparison

The December 12, 2026 `perf-base-01` series compared pinned Arclight and the
default block-only candidate on the Ryzen 5 5600X under Ubuntu WSL 2,
Temurin 25.0.5.1+2 and ext4. The runner verified both JAR digests.
It ran Arclight, Accellium, Accellium, Arclight, with a new seed-17291729
world each time, 30 seconds of warmup and four 24-second windows per trial.
It used the existing benchmark cache and administrator-accepted EULA in
a new isolated benchmark directory. The Perlin, palette scratch and
OpenCL opt-in properties were absent.

```sh
sudo python3 scripts/benchmark-fabric.py /path/to/benchmark /path/to/java \
  --series perf-base-01 \
  --accellium-sha256 d31acfb0874deb719f254c347333be931a87236bc85ad52380b6b17de514b4a6
```

| Workload | CPU cores, Arclight / Accellium | Final 100-tick P99 ms, Arclight / Accellium |
| --- | --- | --- |
| Idle | 0.020–0.035 / 0.025–0.029 | 0.4–0.6 / 0.3–3.2 |
| Saved-chunk proxy | 0.205–0.250 / 0.260–0.265 | 21.5–24.9 / 25.0–28.7 |
| Forced generation | 0.784–1.008 / 0.938–1.000 | 263.2–364.8 / 345.9–349.8 |
| Entities | 0.035–0.046 / 0.042–0.045 | 0.8–1.4 / 1.2–1.7 |

Each range spans two independent trials. All measured windows ran at
20.00–20.03 TPS. All four trials verified 64 tagged cows, shut down
cleanly, and persisted all 12 saved-chunk proxy and 24 forced-generation
coordinates. The region check verifies saved slots. It does not compare
chunk contents or reopen the worlds.

During forced generation, weighted JFR allocation samples estimated
96.15–104.59 MiB/s on Arclight and 74.17–85.83 MiB/s on the candidate.
Median RSS was 1,467.4–1,470.3 MiB and 1,482.4–1,528.9 MiB, respectively.
CPU and P99 ranges overlapped. Both candidate saved-chunk proxy trials
used more CPU than either Arclight trial. These short console workloads
justify investigating allocation and replay cost. They do not establish
a general speedup or isolate any one patch. The authenticated two-client
acceptance remains a separate workload.

The bootstrap manifests report `cd5daf1` for Arclight and `9232d973` for
Accellium. All 13 changed Java/resource files matched the contemporaneous
Fabric source archive after line-ending normalization. Its SHA-256 is
`68f2e0ca44c7bbe659f517b43f847e381d7b1e72133100e3a2e4159114d31e40`.
Compiled palette, terrain, and spawn classes were present in the
candidate's embedded archive. This is a source receipt for the working
copy. Rebuilding the candidate from that receipt remains unverified.

The local archive `accellium-perf-base-01-2026-12-12.tar.gz` contains the
runtime source receipt, runner, analyzer, environment, commands, metrics,
GC logs and JFR recordings. SHA-256
`4cb47a40281e48bf6685453d95b8963a1e12247dc8d414f23ec2798313441dfc`.

## Single-value palette isolation

The rebuilt Fabric candidate keeps the existing single-value palette fast
path enabled by default. Launch with `-Daccellium.cpu.singleValuePalette=false`
before `-jar` to disable just that Mixin. The pinned Paper source has a
separate Moonrise packing implementation with its own zero-storage path.

`gradlew.bat :bootstrap:fabricJar --offline` passed. The test binary
SHA-256 was
`f72b5ff1467ae08659709a64183c2021fd48c6a3eb81993256de56f3a709f195`.
The Fabric fixture verified actual Mixin presence, packed and unpacked
six palette cardinalities for block and biome strategies, and produced
identical digests in both modes. The disabled launch reopened the world
saved by the enabled launch and verified two distinct placed blocks and
an air section. Both launches saved and exited cleanly.

| Uniform packing fixture | Disabled bytes/pack | Enabled bytes/pack | Disabled / enabled median ms per 512 packs |
| --- | ---: | ---: | --- |
| Block section | 16,928 | 528 | 3.491 / 0.549 |
| Biome section | 768 | 528 | 0.417 / 0.461 |

The fixture used one launch per mode, eight warmup batches and seven
measured batches. The allocation counter includes fixture work inside
the loop. Timings describe the isolated test.

The same JAR ran four console workload trials in disabled, enabled,
enabled, disabled order on Ubuntu WSL 2 with Temurin 25.0.5.1+2.
All trials used fresh worlds, seed 17291729, 30 seconds of warmup and
24-second windows. JFR JVM records verified the mode. All trials checked
64 tagged cows and 36 persisted chunk slots and stopped cleanly.

| Workload | Estimated process allocation MiB/s, disabled / enabled | CPU cores, disabled / enabled | Final 100-tick P99 ms, disabled / enabled |
| --- | --- | --- | --- |
| Saved-chunk proxy | 35.21–40.18 / 29.49–30.37 | 0.213–0.242 / 0.214–0.233 | 16.9–20.7 / 21.4–29.7 |
| Forced generation | 90.65–91.24 / 73.93–74.64 | 0.743–0.806 / 0.799–0.863 | 279.2–291.6 / 305.7–306.2 |

The mean forced-generation allocation estimate was 18.3% lower with the
fast path. Weighted samples with a palette packing frame also fell, from
7.56–7.84 to 4.59–4.71 MiB/s in the saved-chunk proxy and from 7.01–9.16
to 2.95–6.74 MiB/s in forced generation. CPU ranges overlapped. Both
enabled runs had higher final-sample P99 in both workloads. Full-window
tick traces and paired authenticated trials are needed to determine
whether the tail-latency signal persists and whether chunk waits account
for it. Keep the existing default and the rollback property while that
verification is open.

The local archive `accellium-perf-mem-01-2026-12-12.tar.gz` contains the
fixtures, reproduction scripts, logs, metrics and recordings. From the
staged isolation directory, run `python3 palette-test.py` and
`python3 palette-benchmark.py` with the pinned candidate and fixture JARs.
Archive SHA-256
`e88c96d4a00c24f8fd776dfb5e5d07116b1d0d6b1448d2578975662cd4337095`.


### Full-window palette follow-up

The same candidate JAR ran four fresh-world console trials in disabled,
enabled, enabled, disabled order. The workload and JVM settings matched
the previous console comparison. This run combined the JFR profile with
`scripts/tick-trace.jfc` and set `jdk.ThreadPark#threshold=2ms`. Each
24-second window recorded 480 server ticks. All runs confirmed 64 tagged
cows and 36 persisted chunk slots and stopped cleanly.

| Mode and trial order | Saved-chunk proxy P99 ms | Forced generation P99 ms | Forced generation max ms | Forced generation CPU cores |
| --- | ---: | ---: | ---: | ---: |
| Disabled 1 | 18.036 | 283.446 | 901.744 | 0.783 |
| Enabled 2 | 17.962 | 260.713 | 868.038 | 0.695 |
| Enabled 3 | 17.560 | 256.582 | 883.821 | 0.746 |
| Disabled 4 | 27.868 | 263.920 | 834.451 | 0.726 |

The higher console P99 observed in the previous 100-tick snapshots did
not recur in the full-window comparison. Forced generation still had
six ticks over 50 ms per trial, one near each forced-load batch. Those
six ticks accounted for 2.31–2.46 seconds per trial. Recorded server-thread
parks with `ServerChunkCache.getChunk` on the stack accounted for
22–34 ms per trial, and recorded GC overlap accounted for 21–33 ms.
Parks below 2 ms were outside capture. Sparse execution samples included
force-load and managed-block frames but did not resolve the remaining
time. The console numbers describe the forced-load proxy.

The same JAR then ran one authenticated pair, enabled first and disabled
second, with fresh isolated worlds, the original 10/6 view and simulation
distances and two 120-second windows per mode. The trace settings matched
the original route profile with JVM argument recording added to verify
the palette flag. Both clients covered 770.5–770.9 blocks per pass.
Every window recorded 2,400 ticks at 20 TPS. Both servers flushed their
saves and stopped cleanly.

| Palette mode | Fresh P99 ms | Replay P99 ms | Fresh CPU cores | Replay CPU cores | Fresh / replay terrain stages |
| --- | ---: | ---: | ---: | ---: | ---: |
| Enabled | 15.825 | 9.722 | 0.9673 | 0.3080 | 2,773 / 0 |
| Disabled | 13.781 | 10.873 | 0.9797 | 0.3322 | 2,772 / 0 |

Enabled missed the 15 ms fresh P99 target. Disabled missed the 10 ms
replay target. Both stayed below one CPU core in both phases. All replay
ticks over 50 ms overlapped recorded GC pauses, two with the fast path
enabled and seven with it disabled. One pair leaves launch-order and
host variation unresolved. Keep the existing default and rollback
property pending a counterbalanced route repeat.

The local archive `accellium-palette-tick-trace-2026-12-12.tar.gz`
contains the runner, settings, phase metrics, anonymized logs, JFR
recordings with environment and system property events removed, and
analyzers. Recompute the summaries with
`python3 analyze.py . /path/to/jfr` and
`python3 authenticated/analyze-route.py authenticated /path/to/jfr`.
The original isolated console worlds are required for
`analyze.py --verify-world`.
Archive SHA-256
`9c0901b6cab4dd457c63fc26c9ebf07e7cc58fa443b07c567c7c42bccc89553a`.


## Natural-spawn listener guard isolation

The existing guard skips constructing `PreCreatureSpawnEvent` when its
handler list is empty. The pinned Paper `HandlerList` invalidates the
baked listener array on registration and removal. The guard checks that
array at each spawn attempt. Launch with
`-Daccellium.cpu.skipUnobservedSpawnEvents=false` before `-jar` to
restore unconditional event construction for comparison. The switch is
read once when the transformed class initializes and defaults to enabled.

The diagnostic JAR used the earlier pinned Fabric candidate
`f72b5ff1467ae08659709a64183c2021fd48c6a3eb81993256de56f3a709f195`
with only the directly compiled `NaturalSpawnerMixin.class` replaced
inside its embedded Fabric JAR. Diagnostic SHA-256
`6e3819e6a382fe5e099cec0e2c33dbc7633bc4a3895d64522a4dfab4d65d3348`.

The isolated Bukkit fixture ran on the primary server thread in Ubuntu
WSL 2 with Temurin 25.0.5.1+2. It temporarily added a mock player only
to the disposable flat world's player list, without opening a client
connection. It called the live `NaturalSpawner.spawnCategoryForPosition`
method at a fixed location and random seed, with a predicate that rejects
all spawns. Each separate JVM warmed up with 8,192 calls, then measured
the thread's allocated bytes across another 8,192 no-listener calls.

| Pair and order | Disabled bytes | Enabled bytes | Reduction |
| --- | ---: | ---: | ---: |
| Enabled then disabled | 28,444,656 | 18,834,768 | 33.78% |
| Disabled then enabled | 28,176,232 | 23,343,552 | 17.15% |

Each run counted 1,830 spawn predicate calls before registration and again
after removal. With listeners registered at runtime, the fixture observed
87,797 cancellations and 8,192 early aborts in separate passes. Its
MONITOR listener verified cancellation, abort state, spawn reason, type
and world. The fixture checked primary-thread dispatch, and all four
launches verified the saved block and stopped cleanly. The allocation
counter covers all work on the measured thread during the call loop.
These figures describe the headless fixture. Authenticated route
allocation and latency remain open.

The local archive `accellium-spawn-guard-headless-2026-12-12.tar.gz`
contains the fixture, Mixin source, runner, raw logs, and summaries.
Archive SHA-256
`b9f840d7cd95bdf29f2a58d845d13e64e504f4bec159e8cdcfc1e39e68e717f8`.


The changed Mixin compiled with `javac -proc:none -g` against the pinned
server and cached dependencies. The regular Gradle 9.7.1 Fabric packaging
task remains unverified. Online dependency requests stalled. The final
offline retry recovered the pinned Forge installer and universal JARs,
then failed resolving the shared build's Forge configuration, including
`net.minecraftforge:bootstrap-dev:2.1.8` and
`net.minecraftforge:fmlcore:26.3-66.1.5`.

### Milestone 4 headless route

The regular Windows build completed with `.gradlew.bat :bootstrap:fabricJar`
and verified Paper source pin `cd1c3b630424e7db58eeaf48d70be0c1f97d1383`.
The Fabric bootstrap SHA-256 was
`1d54cc4f0fa002473e6ecf4ffb4d85a0328329aa0ce15081835ee7a25c8f01b9`.
A fresh copy of the natural-spawn fixture passed with both guard settings.
Across 8,192 invocations the main thread allocated 13,911,576 bytes with the
guard and 28,685,568 bytes with it disabled. Each launch observed 1,830
predicate calls, 87,797 cancellations and 8,192 early aborts. The second launch
verified the first launch's saved block. This is a fixture allocation measurement.

The loopback runner uses two Minecraft 26.3 protocol clients with fixed
offline identities, an isolated whitelist and an administrator-accepted EULA
from the benchmark instance. It waits for the server to tick before connecting.
Early attempts on Arclight and Accellium reached Fabric's startup connection
gate after the server logged `Done`. A trace of the upstream channel close
identified `rejectConnectionsDuringStartup`. The vanilla control also exposed
the 26.3 teleport response fields, which are now encoded by the client.

The headless route moves each spectator east by 3.2 blocks every half second.
Its two lanes are separated by 512 blocks at Y=300. The server saves between
the fresh and replay passes, leaves the route for 45 seconds, and runs the same
positions again. The test records received chunk batches and chunks per client.
The full authenticated benchmark uses creative players on minecarts and has
separate latency acceptance. The headless client does not render chunks or
exercise account authentication or encryption.

The regular build smoke used 30-second windows with the pinned Temurin
25.0.5.1+2 JVM, four active processors, a 1–2 GiB G1 heap, seed 17291729,
view distance 10 and simulation distance 6:

| Window | Traced ticks / TPS | Tick P99 | Server CPU | Chunks received by the two clients |
| --- | ---: | ---: | ---: | --- |
| Fresh | 600 / 20.0 | 17.005 ms | 1.032 cores | 266, 268 |
| Replay | 600 / 20.0 | 8.537 ms | 0.324 cores | 276, 276 |

Both clients moved 192 blocks per pass. The server flushed both passes and
stopped cleanly. The JFR fresh window contained 6,096 chunk-generation stage
events. The replay window had zero. Terrain noise and biome sampling led
fresh execution samples. Palette re-encoding appeared in both allocation
profiles, and the replay's one tick over 50 ms overlapped a GC pause. A
short-run change in RSS or after-GC heap does not identify retaining paths.

The runner is `scripts/benchmark-client-route.py` with `--headless`,
`--players BenchOne BenchTwo`, a new output directory, the JAR checksum,
the pinned Java binary and `scripts/tick-trace.jfc`. For headless runs create a
whitelist with UUIDs returned by
`benchmark_headless_client.offline_uuid(name)`. Use a disposable loopback
instance with cached dependencies and writable world storage. The runner
restores the instance properties on exit. Summarize finished trials with
`scripts/summarize-headless-route.py --jfr /path/to/jfr /path/to/trial`.

### Simulation, plugin behavior, and reopen

The regular Fabric candidate ran the Bukkit `M4SimulationFixture` alongside
the Fabric smoke mod on seed 17291729 with the same Java, processor and
heap settings as the route. Two loopback clients stayed in the spawn area.
The Fabric mod initialized, the plugin enabled and disabled, and the same
plugin verified the saved inventories on a separate server start.

The fixture placed 256 hoppers between barrel pairs, seeding 4,096 items
and running for 400 ticks. It checked ordinary transfers, event-modified
items, cancellation, delivery counts, item conservation, and primary-thread
event dispatch. There were 7,264 destination transfer attempts, including
4,704 cancellations and 1,280 conversions. Both clients received 473
chunk packets and observed 113 and 114 entity-add packets respectively.
The scheduled callback verified a fresh chunk using the asynchronous
generation-state API and generated that chunk synchronously on the server
thread. In this one run the async state check including scheduler handoff
took 2 ms and the synchronous generation call took 397 ms. The latter
includes generation work on a virgin chunk and cannot be attributed to
the state API's disk read.

This fixture exercises the supported Paper chunk-state APIs exposed by
Arclight. The full asynchronous chunk loading API is unsupported by this
pinned implementation. Sided inventories, comparator timing, item pickup,
third-party transfer APIs, custom generators and failure recovery remain
separate compatibility cases.

The fixture source is `scripts/M4SimulationFixture.java`. Compile it on
Java 25 against the built Paper API JAR and its compile-time dependency
classpath (including Guava, Adventure and JetBrains annotations).
Package the class and this `plugin.yml` at the JAR root:

```yaml
name: M4SimulationFixture
version: 1.0
main: M4SimulationFixture
api-version: '26.3'
```

Place the JAR in the disposable instance's `plugins` directory and run
`scripts/benchmark-m4-simulation.py INSTANCE OUTPUT JAR JAVA JFR_SETTINGS
--sha256 DIGEST`. The output directory must be new. The runner restores the
instance's original properties and whitelist on exit.


The JFR window from 22:22:47 to 22:23:04 (local server time) excludes
fixture placement and the final synchronous generation check. With both
players' spawn-area terrain still loading, it contained 3,939 allocation
samples and 1,219 execution samples. `DensityBuffer` accounted for about
1.13 GB of 4.48 GB estimated allocation weight. The search-to wrapper
and event handler accounted for about 2.1 MB combined. Terrain noise,
chunk filling and random-source setup led execution samples.
Hopper events passed the compatibility checks. The measured contribution
of search-event allocation in this workload does not justify changing
transfer semantics. A hopper-only warmed workload would be needed to
quantify a change in isolation.

Minecraft already has `DensityBufferPool` and scoped buffers. The pool
reuses similarly sized buffers and evicts by age. Attribute constructor
samples to pooled and unpooled callers before considering another reuse
layer. The earlier palette scratch experiment remains opt-in because
saving allocation did not improve isolated packing time.

The saved-region comparison decodes block and biome palettes and requires
all 98 sampled route chunks to be present at full status with matching
coordinates. Identical Accellium builds on the same live route differed
in 39 chunks, with 1,758 block-state differences and zero biome differences.
The most frequent changes involved diorite, granite, and andesite.
The upstream/candidate pair also differed, in 37 chunks. These live
saves establish that same-build variation exists. Use controlled packed
palette parity and the simulation's save/reopen checks for change-specific
integrity, and retain the decoded differences as a diagnostic.


### Repeated pinned Arclight and regular Accellium comparison

The measured order was Arclight, Accellium, Accellium, Arclight. Each
launch used a fresh isolated world, two clients, a 20-second position
warmup before each 120-second window and a 45-second gap after the fresh
save. The host was an AMD Ryzen 5 5600X under Ubuntu WSL 2. Java reported
four active processors and used a 1–2 GiB heap. The recording combined
JFR's `profile` settings with `scripts/tick-trace.jfc`. This comparison
used the pinned Arclight digest
`ac637829a6a3b94c66b09b87a202d2f146f848019db0596ef48bec38d29dabe8`
and the regular Accellium digest recorded above. The shader and GPU
worker, Perlin table and palette scratch experiments were disabled.
Both server players traveled 768 blocks in every window.

| Trial | Fresh ticks / TPS | Fresh P99 | Fresh cores | Replay P99 | Replay cores | Fresh chunks per client |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| 01 Arclight | 2347 / 19.558 | 33.395 ms | 1.9162 | 7.389 ms | 0.2571 | 1142, 1092 |
| 02 Accellium | 2400 / 19.997 | 9.834 ms | 0.8539 | 7.204 ms | 0.2614 | 1097, 1095 |
| 03 Accellium | 2400 / 20.000 | 10.730 ms | 0.9010 | 6.837 ms | 0.2590 | 1096, 1095 |
| 04 Arclight | 2400 / 20.000 | 12.080 ms | 0.9423 | 7.357 ms | 0.2662 | 1094, 1092 |

All replay passes traced 2,400 ticks at 20 TPS and both clients received
1,104 chunks per pass. The candidate met the existing numeric targets
in both full-length headless trials. Upstream fresh results varied
widely. The reverse-order comparison supports a smaller fresh-route
gain than the initial pair. Replay CPU overlapped. These are build-level
results from the loopback teleport route. They cannot assign the fresh
difference to one optimization or predict the signed-in minecart route.
Use `bash scripts/benchmark-m4-series.sh` with the cache, new output root,
Java binary, baseline JAR and SHA-256, and candidate JAR and SHA-256.


### Feature switches and constrained memory

| Accellium trial | Fresh P99 | Fresh cores | Replay P99 | Replay cores |
| --- | ---: | ---: | ---: | ---: |
| 05 palette fast path disabled | 11.955 ms | 0.9073 | 7.200 ms | 0.2668 |
| 06 spawn-event guard disabled | 19.970 ms | 1.1620 | 10.032 ms | 0.3450 |
| 07 spawn-event guard disabled | 22.106 ms | 1.5965 | 10.821 ms | 0.3719 |
| 08 palette fast path disabled | 21.955 ms | 1.5081 | 11.268 ms | 0.3797 |
| 09 low advertised chunk rate | 18.354 ms | 1.4902 | 10.514 ms | 0.3712 |

All ten launches completed. Each feature switch changed one setting on
the same binary. The later trials ran after the default pair, and fresh
packet counts differed across runs. Treat the route measurements as
directional evidence. The spectator route did not quantify actual
natural-spawn attempts. The isolated spawn fixture measures the guard
directly. The regular JAR's separate enabled/disabled palette fixture
matched packed digest
`c1a6ac9e56adf019fc3a8f7285d392d38a3e4a8c77dbf112539bd1d1fe58f3a3`
and verified the saved mixed blocks and air section on reopen.
The default palette and spawn settings retain that fixture coverage.

Trial 09 advertised 0.1 chunks per tick from the second client. The
first and second clients received 1,162 and 1,211 fresh chunks, and
1,104 and 1,154 replay chunks. This run verified delivery with different
advertised rates. Both clients received comparable volumes, so socket
backpressure requires a reader-delayed test.

The constrained run bound the JVM and two clients to two logical CPUs
and set the JVM heap to 512 MiB–1 GiB. One JVM completed a 30-second
fresh pass and four 30-second replays, saving and leaving the route
between passes. Every window traced 600 ticks. Fresh P99 was 26.551 ms.
Replay P99 was 19.540, 8.347, 8.997 and 8.853 ms. Median replay RSS was
1,507–1,518 MiB. Median heap use after recorded GC was 607, 543, 533 and
483 MiB across replays. The measured heap decreased while RSS leveled
off over this workload. Multi-hour stability and retained-object paths
require a longer test.

The local evidence archive
`accellium-m4-headless-2026-12-13.tar.gz` has SHA-256
`d71ae199706542cf5c38e5664042ffc336831daa6abde29f2af89e20736006e0`.
It includes the route metrics, sanitized JFR recordings, source receipt,
controlled fixtures, and individual mod logs.


### Slow socket reader

Minecraft's chunk sender resets the accumulated quota to one when an
acknowledgment clears the outstanding batches. That accounts for the
delivery observed with prompt acknowledgments and a low advertised rate.
The first socket-delay attempt paused for 300 ms after each received
chunk during warmup as well as measurement. The server timed out that
client before replay. Both the failed run and its server log are retained.

The retry used a 64 KiB receive-buffer request and a 180 ms delay after
each chunk in the two measured 30-second windows. Both clients
completed the 192-block fresh and replay routes. The normal reader
received 273 fresh and 276 replay chunks. The delayed reader received
153 and 154. The server sustained 20 TPS with fresh and replay P99s
of 10.478 and 6.347 ms and used 0.877 and 0.259 cores respectively.
This validates the two-client loopback case at that load. Wider
multiplayer scalability and authenticated packet interception remain
separate test cases.

The retry can be repeated with `--headless --seconds 30 --chunk-delays 0 0.18`.
The local `accellium-m4-slow-client-2026-12-13.tar.gz` archive contains
both attempts and the retry profile. SHA-256
`2ad4db19ea799445391bc008263c75d205cc6ba4e84b946d917c62973ad0904a`.


### Current build with signed-in clients

Each server completed one 120-second fresh pass and one 120-second
saved-chunk replay with the same two signed-in Minecraft Java 26.3
clients. The run order was Accellium, pinned Arclight, then Paper.
All six windows traced 2,400 ticks at 20 TPS. Each client traveled
770.5–770.9 blocks per pass. The server and both clients ran on the
same host. Each server saved both passes and shut down cleanly.

| Server | Fresh P99 | Fresh CPU cores | Fresh median RSS | Replay P99 | Replay CPU cores | Replay median RSS |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Accellium | 14.827 ms | 0.954 | 1,644 MiB | 9.406 ms | 0.309 | 2,616 MiB |
| Pinned Arclight | 14.779 ms | 0.976 | 1,796 MiB | 9.435 ms | 0.316 | 2,473 MiB |
| Paper 26.3 build 273 | 11.035 ms | 0.664 | 1,609 MiB | 5.846 ms | 0.171 | 1,791 MiB |

Accellium met the fresh P99 target of 15 ms, replay P99 target of 10 ms,
and both CPU targets of less than one core. Tick P99 was close to
Arclight in both passes. Paper used less CPU and had lower P99 in both
passes. The fresh recording counted 2,769, 2,772 and 3,018 terrain-stage
events respectively. All replay windows recorded zero terrain-stage
events. The fixed build order and single trial per build limit
inferences about repeatable differences.

The Accellium and Arclight binaries matched the hashes from the
headless comparison. Paper SHA-256 was
`2279e4e07120679c8847eee24565b37494b8189b7fd9f33767a3757f2f041364`.
The local archive `accellium-m4-real-clients-2026-12-13.tar.gz` includes
anonymized logs and metrics, sanitized recordings, and the analyzer.
Archive SHA-256
`8d8ba589cad2a495e94b0ddb2956fbabb0500689a978d0a5c2622818491068b1`.


### CPU terrain density-buffer reuse

The two pinned upstream recordings attributed 2.95–3.12 GB of weighted
allocation to the ore-vein outputs and 2.24–2.59 GB to misses in the
vanilla scoped pool. The two Accellium recordings attributed
2.73–3.57 GB to ore-vein outputs. The two eager sampling calls in each
ore rule allocate independent buffers that the compiled evaluator
retains until the surface pass ends. The shipped Overworld graph
contains both copper and iron rules, which can retain four outputs.

The Fabric experiment uses a scoped lease for the built-in material
rule graph. It verifies known rule and condition types before borrowing.
Buffers are exact-size, cleared before reuse and returned in a finally
block after the surface pass. The shared cache holds at most eight
buffers of 131,072 floats each (4 MiB of idle array payload), with
at most four leases per active surface pass. Unsupported graphs and
sizes use the original allocation path. The default is disabled.
Enable the experiment with `-Daccellium.cpu.surfaceDensityScratch=true`.

An early guard limited graph validation to 512 visits and skipped the
shipped 571-node graph. That build preserved terrain parity but did
not exercise reuse. Its evidence is retained in
`accellium-surface-density-2026-12-13.tar.gz`.
The verified build allows up to 8,192 visits and a depth of 64.

The pinned Gradle wrapper built the final artifact with
`.gradlew.bat :bootstrap:fabricJar --offline`. The Fabric JAR digest
was `bc06acbf206fceab05e4334d66f79ef928d427a3d1e08484233ce98e14c09abf`.
Four CPU-only Ubuntu WSL 2 launches used the same JAR, Java 25.0.5.1+2,
four active JVM processors, and a 1–2 GiB heap. The order was off, on,
on, off. Each run generated 64 chunks per dimension at the TERRAIN
stage, before feature decoration, using coordinates of both signs.

| Seed | Scratch | DensityBuffer sample weight | Ore output and scratch miss weight | Generation calls, total elapsed |
| --- | --- | ---: | ---: | ---: |
| 17291729 | Off | 90.07 MB | 63.26 MB | 5.174 s |
| 17291729 | On | 38.47 MB | 6.42 MB | 5.471 s |
| -42 | Off | 77.20 MB | 41.54 MB | 4.527 s |
| -42 | On | 55.40 MB | 27.47 MB | 4.592 s |

The block-state and biome digests matched for every seed and dimension
with the switch off and on, covering 256 paired chunks across the
Overworld and Nether. All launches completed and stopped cleanly.
Total weighted density-buffer allocation fell by 57% and 28% in the
two pairs. These are sampling estimates rather than exact allocated
bytes. Generation was slower in both enabled runs. The measured result
supports an allocation experiment and leaves default enablement open.
Whole-server CPU benefit, custom world generation and the remaining
vanilla pool misses require separate evidence.

The local archive `accellium-surface-density-verified-2026-12-13.tar.gz`
contains the fixture source, run script, raw profiles, parity logs and
allocation summary. Its SHA-256 is
`0f430aedff98292b50d6392486fcb9d7f3ab988724c8d2e6fa82b48fccb6f51a`.
Reproduce allocation grouping with
`java scripts/TerrainBufferSites.java <recording.jfr>...`.


### Chunk waits, queue delay, and replay retention

Reanalysis of the two pinned Arclight and two default Accellium
120-second windows used `scripts/ChunkReplayProfile.java`. In the
two Accellium replays, the captured main-thread parks added up to
111.55–111.65 seconds of normal tick pacing. Main-thread execution
samples did include synchronous chunk lookups (5 and 8 samples out of
252 and 274). The recordings contained no parks attributed to those
lookups in either Accellium replay. Parks below the recording threshold
are outside this attribution.

The two forced-load controls recorded 22.27 and 32.24 ms of synchronous
chunk parks per 24-second generation window. Synchronous chunk stacks
also appeared in 4 of 9 and 3 of 10 main-thread Java samples from those
windows. These sparse samples illustrate why parked time alone cannot
account for a slow force-load tick. In the Accellium replay windows,
recorded chunk-region header writes accounted for 3.11–3.96 seconds
of summed file-operation duration, and other chunk-region writes
accounted for 4.05–4.90 seconds. These are elapsed file operations
across worker threads, which can overlap. They do not measure main-thread
stall time or the disk device's service time.

#### Queue diagnostic

The opt-in Fabric diagnostic emits `accellium.ChunkTaskQueueDelay`
from submission until the task begins executing. Enable the Mixin with
`-Daccellium.profile.chunkQueue=true` and enable the event in the JFR
configuration. Its 2 ms threshold omits shorter delays, and canceled
tasks that never start emit no event. The measured interval combines
dispatcher, priority queue, and executor waits. The diagnostic build
passed `.gradlew.bat :bootstrap:fabricJar --offline` and had SHA-256
`39dce6d3f0c8a1e14d296a4ca1f940a6f4f56bfb98fb10ee85ac5b1a481c40a1`.
One two-client 30-second fresh and replay pair completed, with 192
blocks traveled per client and clean saves and shutdown.

| Window | Recorded tasks | Median delay | P95 delay | Maximum delay |
| --- | ---: | ---: | ---: | ---: |
| Fresh | 4,623 | 12.94 ms | 506.79 ms | 816.07 ms |
| Replay | 543 | 28.42 ms | 102.96 ms | 199.08 ms |

There were 679 fresh terrain-stage events and zero replay terrain-stage
events. The queue results identify a long fresh-generation tail in
this diagnostic workload. They do not identify which queue contributes
the delay or establish worker starvation. Keep scheduler behavior and
save ordering in place pending that attribution.

#### Nine-pass constrained replay

A separate run used the M4 benchmark binary, CPU affinity 0–1,
512 MiB initial heap and 1 GiB maximum heap, with Native Memory Tracking
enabled. One JVM completed a fresh route and eight 30-second replays
with 45-second cooldowns. Both clients traveled 192 blocks in all nine
windows. The isolated save contained all 26 sampled full-status route
chunks at the expected coordinates.

The first replay's median RSS was 1,516.6 MiB, rising to 1,533.2 MiB
in the last replay. After-GC medians across the eight replays ranged
from 440.0 to 550.0 MiB and ended at 440.0 MiB. Cooldown after-GC medians
varied from 574.5 to 744.3 MiB. The exit native-memory report showed
1,416.4 MiB committed by HotSpot, of which 1,024.0 MiB was Java heap.
HotSpot commitment and process RSS measure different things.
The constrained fresh window showed 51.717 ms P99. Replay P99 ranged
from 6.806 to 16.810 ms. This was an instrumented memory stress run.

The shutdown recording contained 53 old-object samples, of which 25
had GC roots. A separate live dump in the queue run's cooldown contained
126 samples, of which 40 had GC roots. Two sampled paths crossed a
chunk palette strategy and Minecraft's shared block-state ID map.
These samples do not establish dominant retainers, leaked chunks, or
multi-hour memory stability.

Evidence archives:
- `accellium-chunk-retention-2026-12-13.tar.gz`, SHA-256
  `489e1d10d90e905fd9ca706ba9ee4ebba88a25076f74fb5f8d67a51ab12b3abe`.
- `accellium-chunk-queue-2026-12-13.tar.gz`, SHA-256
  `c26770c62d96365659116c8f0408e8747226a441384cbd550fdd74d9c6d998d0`.



### Multiplayer scaling and slow receivers

The pinned Arclight and Accellium Fabric builds ran 30-second routes
with 2, 4 and 8 headless clients on the same loopback host. Each
spectator traveled 192 blocks along a separate lane. The fixture used
seed 17291729, 512-block lane spacing, view distance 10, simulation
distance 6, Temurin 25.0.5.1, four JVM active processors, a 1 GiB initial
heap and a 4 GiB maximum heap. The queue probe was disabled for the
build comparison. Run trials sequentially. The 4 GiB heap ceiling
differs from the earlier two-client queue run.

| Clients | Accellium fresh P99 / CPU cores | Arclight fresh P99 / CPU cores | Fresh chunks per client, Accellium / Arclight |
| ---: | ---: | ---: | ---: |
| 2 | 18.042 ms / 1.371 | 18.371 ms / 1.278 | 268–313 / 266–269 |
| 4 | 26.489 ms / 3.278 | 29.199 ms / 3.281 | 405–427 / 424–472 |
| 8 | 37.983 ms / 3.354 | 34.346 ms / 3.130 | 142–156 / 141–170 |

Both builds stayed near 20 TPS. The eight-client fresh route produced
a longer P99 and delivered fewer chunks per client than the four-client
route. Its initial return pass still recorded 1,834 terrain-stage events
on Accellium and 1,793 on Arclight, so that pass measures mixed generation
and saved-chunk loading. The four-client Accellium return pass also
recorded four terrain-stage events and the two-client pass recorded eight.

The runner's `--saved-world` option copies a disposable world to a new
trial directory before starting the server. With `--prepare-replay`, it
visits each route chunk, waits for chunk delivery to settle, and flushes
the save before measuring. The measured JFR window determines how much
generation still occurs. Per-client wire counts include the Minecraft
frame length and compressed frame payload, sampled at the reader. These
counts measure bytes delivered to the fixture and exclude transport headers.
The slow-reader trial applies a 180 ms pause after each chunk frame for
Bench08 during the measured window. The fixture uses offline loopback
sessions and sparse spectator lanes.


#### Queue delay under fresh generation

The probe remained opt-in. The table counts recorded waits of at least
2 ms for tasks that began executing during the 30-second fresh window.
Tasks canceled before execution are absent. The in-window column also
requires submission during that window, so tasks still queued at the
end are outside that column.

| Clients | Recorded tasks | P95 for all starts | Prior-window submissions | P95 for in-window submissions | Maximum for in-window submissions |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 2 | 4,771 | 458 ms | 0 | 458 ms | 855 ms |
| 4 | 18,110 | 8,252 ms | 765 | 391 ms | 27,452 ms |
| 8 | 13,513 | 18,782 ms | 685 | 233 ms | 24,948 ms |

At four and eight clients, tasks submitted before measurement
contributed to the long all-starts tail. The lower P95 among tasks
both submitted and started in the eight-client window cannot establish
shorter overall waits because work that starts later is excluded.
The probe spans dispatcher, priority queue and executor waits. This
result supports measuring backlog and wait attribution before adjusting
worker or queue policy.


#### Matched saved-world replay

Both builds started fresh JVMs on separate copies of the world prepared
with eight clients. Every client traveled the full route. CPU figures
are process CPU seconds per second. Wire rates are aggregate MiB/s.

| Clients | Accellium P99 / CPU cores | Arclight P99 / CPU cores | Chunks per client, Accellium / Arclight | Wire MiB/s, Accellium / Arclight |
| ---: | ---: | ---: | ---: | ---: |
| 2 | 9.381 ms / 0.375 | 9.905 ms / 0.396 | 276 / 276 | 0.080 / 0.080 |
| 4 | 14.288 ms / 0.541 | 16.177 ms / 0.614 | 265–276 / 276 | 0.148 / 0.151 |
| 8 | 52.489 ms / 1.599 | 39.514 ms / 1.670 | 263–273 / 263–269 | 0.359 / 0.357 |

Each eight-client recording had 600 ticks and zero terrain-stage
events. Accellium had seven ticks over 50 ms, and Arclight had six.
Every one of those ticks overlapped a recorded GC pause. P95 was
19.980 ms on Accellium and 21.174 ms on Arclight. The eight-client
result warrants repeated allocation and GC profiling under a matched
heap before attributing P99 to network work. The eight-client Accellium
profile sampled five Java encoding stacks, ten native outbound
compression stacks and eight Java entity-tracking stacks.
Sample groups can overlap and the counts do not measure category CPU time.
Each result is a single 30-second window. This workload leaves dense
entity tracking, encrypted connections and plugin packet hooks for
separate trials.


#### Saved-world slow reader

| Build | P99 | CPU cores | Bench08 chunks | Other clients' chunks | Wire MiB/s |
| --- | ---: | ---: | ---: | ---: | ---: |
| Accellium | 35.185 ms | 1.652 | 154 | 263–268 | 0.330 |
| Arclight | 59.770 ms | 1.635 | 154 | 263–274 | 0.334 |

Both builds averaged about 20 TPS and all clients completed the route.
The other seven clients retained similar chunk delivery to their
unthrottled controls. The first Arclight fresh/return slow-reader run
completed both routes, but its final save acknowledgment arrived after
24 seconds and exceeded the original 15-second harness deadline. The
server finished saving and shut down. The replay runner allows 90
seconds for an explicit save. The timed-out route remains in the raw
evidence.


#### Queue delay on the prepared world

| Clients | Recorded tasks | Median wait | P95 wait | Maximum wait |
| ---: | ---: | ---: | ---: | ---: |
| 2 | 612 | 26 ms | 103 ms | 200 ms |
| 4 | 1,183 | 108 ms | 308 ms | 405 ms |
| 8 | 4,664 | 9 ms | 1,153 ms | 1,652 ms |

All recorded waits in this table began and ended inside the window.
The queue probe recorded a longer P95 at each higher client count.
The probe-on eight-client replay had 37.780 ms tick P99 and all four
ticks over 50 ms overlapped GC pauses. Treat probe-on trials as
diagnostics and compare default builds using the probe-off trials.


The Arclight retry completed the route, save and shutdown. During
fresh generation, Bench08 received 153 chunks on Accellium and 162 on
Arclight. The other seven received 189–218 and 195–212, respectively.
The matched prepared-world comparisons and probes recorded zero
generation-stage events. All 23 completed trials saved the expected
26, 52 or 104 full-status lane chunks at the sampled coordinates.

The local archive `accellium-multiplayer-scaling-2026-12-13.tar.gz`
contains the exact route runners and settings, per-client counts,
save verification, logs and 24 JFR recordings with environment and
system property events removed. It includes the incomplete harness
attempt. Its SHA-256 is
`9375d2ce7d62efe698fba5919ca3025e8b8b39a0807a556b9976cce4da75d74a`.
The server trials ran sequentially. Some preliminary profile reads
from completed trials shared the host with later server runs.


### M4.0–M4.2 baseline and allocation follow-up

Five matched eight-client replays per build used restored copies of the
same prepared world, the previous pinned Arclight and Accellium JARs,
Temurin 25.0.5.1, four active processors, and a 1 GiB initial and 4 GiB
maximum heap. Each fresh JVM had a 20-second settle and a 30-second
measurement window. Build order alternated by pair. Each client covered
192 blocks. No generation-stage events were recorded in these windows.

| Build | P95 median (range), ms | P99 median (range), ms | Median CPU cores | Median RSS MiB |
| --- | ---: | ---: | ---: | ---: |
| Accellium | 21.760 (19.353–24.564) | 49.950 (42.063–76.748) | 1.607 | 3,426.6 |
| Arclight | 22.148 (20.515–25.388) | 69.090 (35.825–105.376) | 1.642 | 3,477.9 |

Accellium had lower P99 in three of five pairs. Both builds stayed near
20 TPS and delivered comparable chunk counts. Each build recorded 33
ticks exceeding 50 ms and all 66 overlapped a GC pause. The difference
in the original single pair did not reproduce consistently.

| Allocation sample group | Accellium median weighted MiB | Arclight median weighted MiB |
| --- | ---: | ---: |
| Whole window | 11,965 | 13,607 |
| Lighting section-map copies | 4,980 | 4,664 |
| Chunk serialization and parsing | 4,439 | 6,161 |
| Palette re-encoding | 1,236 | 3,060 |
| Chunk packet preparation | 69 | 63 |

These are JFR ObjectAllocationSample weights across the measured
window. Groups overlap. The estimated whole-window allocation was
lower on Accellium in all five matched pairs. This build-level result
complements the same-JAR palette isolation elsewhere in this report.
The pinned server's lighting code copies the updating map, disables
the copied map's cache and publishes it as visible section data when
sections change. Reusing the mutable map or sharing its cache could
change snapshot semantics. A lighting replacement remains a separate
experiment requiring lighting, packet, and save parity. The profiles
give no reason to prioritize packet preparation over these allocation
paths.


#### Matched simulation and restart fixture

Both pinned builds passed the expanded `M4SimulationFixture` with the
Fabric smoke mod installed and two loopback clients. Each run placed
256 barrel/hopper/barrel columns, transferred furnace input vertically
and fuel horizontally, checked an eight-tick minimum interval on the
default hopper settings, and verified comparator updates as a barrel
filled and emptied. A redstone lamp remained lit immediately after
power removal and switched off after its scheduled update. The fixture
then ran a covered arena with 32 zombies and one villager for 400 ticks,
checked zombie movement, saved, and verified the persisted inventories,
redstone state and 33 tagged mobs on a fresh server start.

Both runs saw 7,264 destination transfer attempts, 4,704 cancellations
and 1,280 conversions. These observations cover the fixture's Bukkit
event contract, item accounting and the tested vanilla sides. External
transfer APIs, custom slot rules and broader redstone ordering require
separate fixtures.

| Window and build | Server-thread Java samples | Hoppers | Spatial and collisions | AI and pathfinding | Scheduled blocks and redstone |
| --- | ---: | ---: | ---: | ---: | ---: |
| Inventory, Accellium | 187 | 22 | 42 | 16 | 25 |
| Inventory, Arclight | 192 | 19 | 31 | 17 | 19 |
| Arena, Accellium | 76 | 4 | 11 | 15 | 5 |
| Arena, Arclight | 83 | 1 | 8 | 12 | 5 |

Stack categories can overlap. The inventory window includes idle
clients and spawn-area activity. The arena retains the inventory
fixture. These single runs confirm paths are exercised and do not
establish subsystem speedups. Keep the existing hopper event handling,
entity section indices and activation logic on the evidence available.
A villager trading hall, fluids and random ticks, and large redstone
networks remain distinct workloads.


#### Same-JAR eight-client palette scratch isolation

The same Accellium JAR and prepared world ran in off/on/on/off order.
Only `-Daccellium.cpu.paletteScratch=true` differed between settings.
All four routes completed and each save contained all 104 sampled
full-status lane chunks.

| Setting | Replay P99, ms | Weighted total allocation, MiB | Weighted palette re-encoding, MiB | RSS medians, MiB |
| --- | ---: | ---: | ---: | ---: |
| Off | 45.138, 68.023 | 12,285, 12,434 | 1,235, 1,330 | 3,394, 3,600 |
| On | 34.503, 34.662 | 11,149, 11,185 | 28, 18 | 3,340, 3,867 |

Both enabled runs had lower P99 and lower weighted allocation. The
setting remains opt-in pending fresh-world and authenticated validation.
The observed RSS varies across launches. The sample weights measure
transient allocation and do not establish lower retained heap.

The local archive `accellium-m40-m42-2026-12-13.tar.gz` contains 18
sanitized recordings, fixture sources, run commands, checks and raw
measurements. Its SHA-256 is
`0b9a019f6b26eccc6b03d14a0c7c5d0befc4cf2b3c8eea12bca084252aba8cbd`.
The server trials ran serially. Some preliminary analyses from finished
trials shared the host with later runs.


The supplemental live-save comparison found block-state differences in
10 and 12 of 104 chunks in the off/on pairs. The off/off and on/on
controls differed in 9 and 12 chunks, respectively. All observed
changes involved kelp, water, grass and dirt, or amethyst growth. No
biome values differed. These live comparisons include random ticks
and cannot establish packed-byte parity. The supplemental archive
`accellium-m41-palette-save-comparison-2026-12-13.tar.gz` contains the
full comparison counts. Its SHA-256 is
`d1a49d8b2aaf33d464d85839d2d8edf177047091c2f3295a9580b4115bd7a5fe`.


#### Two-hour saved-chunk endurance

One Accellium JVM ran 32 three-minute replays with two loopback
spectators, a 512 MiB initial heap, a 2 GiB maximum heap, four active
processors, and 45-second cooldowns. The runner preloaded and flushed
the longer route. The span from first measurement to final measurement
was 130.03 minutes, including cooldowns and position warmups. Each
client traveled 1,152 blocks in every replay. The JVM saved and
stopped cleanly, and the complete 146 sampled route chunks persisted
at full status.

Median process RSS across the first five per-window medians was
2,631.9 MiB. Across the final five it was 2,627.5 MiB. Median post-GC
heap in the first and final 20 minutes was 769.5 and 766.5 MiB.
These observations cover the tested replay workload and process
lifetime. They do not measure retained heap by root or establish
plugin lifecycle memory stability.

The local archive `accellium-m41-endurance-2026-12-13.tar.gz` contains
the route and retention scripts, RSS samples, GC log, rolling JFR
recording, and verified chunk coordinates. Its SHA-256 is
`7bdd0a830e49861a2f58bc0f8e2a0b3586eb222b7f074be12c25f466629ea03f`.
The save verification initially scanned its staging directory as if
it were a world. The archived manifest contains only the actual
endurance world's 146 verified coordinates.


#### Same-JAR fresh-generation palette scratch check

Four fresh-only eight-client trials used the same route, JAR, JVM
and seed as the earlier eight-client fresh controls. The completed
run order was on/off/off/on. Clients closed after measurement so the
runner could verify the final save independently. The initial attempt
completed both routes, but a client disconnected during the 35-second
final save and the harness marked it incomplete. Its logs and measured
route counters are retained in the archive.

| Setting | Fresh P99, ms | Weighted allocation, MiB | Terrain-stage events | Chunks per client |
| --- | ---: | ---: | ---: | ---: |
| On | 36.888 | 11,016 | 2,010 | 138–160 |
| Off | 114.114 | 9,419 | 1,652 | 108–129 |
| Off | 34.783 | 11,216 | 1,990 | 137–153 |
| On | 49.371 | 11,978 | 2,071 | 146–176 |

All four completed at about 20 TPS with 104 full-status saved route
chunks per trial. Terrain progress and tail latency varied between
launches. The fresh runs do not reproduce the saved-world allocation
and latency benefit. Keep palette scratch opt-in. The local archive
`accellium-m41-palette-fresh-2026-12-13.tar.gz` contains four sanitized
recordings and the incomplete attempt's logs. Its SHA-256 is
`f9b58480ec494b68dce74d5c129ec0af447cda2cc307ea1fce039239e20c7a5a`.


### Chunk queue handoff attribution

The opt-in `accellium.ChunkTaskQueueDelay` event now timestamps three
intervals. The first runs from task submission to dispatch into the
chunk priority queue. The second runs from entry into that queue to
handoff to the task executor. The third runs from handoff to the
start of the task. The first and third include nearby dispatch code.
The probe wraps the original runnable and keeps its ordering and task
executor. Enable it with `-Daccellium.profile.chunkQueue=true` and
the queue JFR configuration.

`scripts/ChunkReplayProfile.java` reports handoff coverage, tasks
submitted before the measured window, and the sum of each interval
for all recorded starts and for the P95-and-slower group. The total
delay threshold is 2 ms. Tasks canceled before execution and tasks
that have yet to start are outside the sample. Summed waits overlap
across tasks and do not measure main-thread stalls.

The pinned dispatcher pops a chunk batch, sends its runnables to the
executor and queues another poll after that batch's futures complete.
The throttling dispatcher can also defer a pop until a chunk slot
becomes available. The middle interval can therefore include priority
ordering, previous-batch completion and throttling. Its duration
alone cannot distinguish their contributions.


The pinned Gradle wrapper built the Fabric diagnostic JAR using the
regular Gradle home. The two alternate offline caches lacked build
dependencies. The JAR SHA-256 was
`8a3aecee92afe4bf1e7ed9b66cb9789402f53f737a94cd1935ade84df50264ab`.
Each route ran for 30 seconds with the prior seed, four active JVM
processors, and a 4 GiB maximum heap. All clients traveled 192 blocks
and all 338 sampled route chunks persisted at full status across
the four trials. The same-JAR eight-client probe-off control emitted
no queue events. Both saved-world probe runs recorded zero terrain
stages. The updated analyzer also read the earlier unsplit queue
recording.

| Probe window | Recorded starts | Total delay P95 | Slow group submitted before the window | Middle interval share of summed slow-group wait |
| --- | ---: | ---: | ---: | ---: |
| 2 clients, saved | 669 | 107 ms | 0 of 34 | 99.4% |
| 8 clients, saved | 4,415 | 1,118 ms | 0 of 221 | 99.7% |
| 8 clients, fresh | 17,068 | 16,693 ms | 799 of 854 | 99.97% |

All recorded starts captured both handoffs. Most of the measured tail
accumulated between entry into the priority queue and handoff to the
executor. The fresh tail was dominated by work submitted before the
measurement window. These runs support tracing poll eligibility and
chunk batch completion before changing executor sizing or task order.
The single probe-on and probe-off trials do not quantify probe overhead.

The local archive `accellium-m43-queue-handoffs-2026-12-14.tar.gz`
contains four sanitized JFR recordings, source, settings, and save
verification. SHA-256
`403f4df4ddad01acced149e21413f34c7c862a5ba52f2218259a479863f2f08a`.


### Player-ticket throttle attribution

The follow-up diagnostic records the time between batch continuation
registration and successful completion, and the interval from a
throttling dispatcher declining to pop with work available until its
next poll. The latter includes any delay in scheduling the next poll.
It records completed intervals. The analyzer joins these intervals
to task waits by dispatcher and reports overlap, allowing both event
types to overlap without double-counting their union. It cannot
assign the remaining interval to priority ordering or determine how
long the same tasks would have waited with a different slot limit.

| 30-second probe window | Queue delay P95 | Slow starts | Queue wait overlapping deferred polls | Queue wait overlapping pending batch completion |
| --- | ---: | ---: | ---: | ---: |
| 2 clients, saved | 202 ms | 31 | 89.4% | 9.9% |
| 8 clients, saved | 1,246 ms | 365 | 91.5% | 8.2% |
| 8 clients, fresh | 18,746 ms | 722 | 96.6% | 1.5% |

The percentages use summed priority-queue wait for starts at P95 or
slower. All starts in those groups came from the player-ticket
throttler. The pinned DistanceManager constructs it with a limit of
four in-flight chunk positions. A deferred poll identifies the gate
at the time of polling. The result supports profiling what keeps each
position in flight before adjusting admission or priority.

The Fabric wrapper build passed. All four routes completed and saved
338 sampled full-status lane chunks in total. The same-JAR probe-off
control emitted none of the three diagnostic event types. There was
one trial per condition, so the control is a functional check.

Reproduce with `scripts/chunk-queue.jfc`, the existing opt-in JVM
property, and `scripts/ChunkDispatchProfile.java` with the recording
and the measured start and end as ISO instants. The candidate SHA-256
was `05b2f69304fd8c811d0a237a96becc5da809b8b76310bd9922ca2505430ea32c`.
The local archive `accellium-m43-dispatch-batches-2026-12-14.tar.gz`
contains four sanitized recordings and reproduction scripts. Its
SHA-256 is `983179fe1ef41d96afda2fc24fd1c76ab90da0bd1ddc0c62498bf13b13988fa2`.


### Player-ticket slot lifetime

The opt-in `accellium.PlayerTicketSlot` recording timestamps actual
additions to and removals from the dispatcher's in-flight position
set. The readiness markers come from the pinned DistanceManager's
lookup of the entity-ticking chunk future, its completion callback,
and the main-thread runnable that requests release. Those timings
include the work and handoffs between markers. The callback marker
does not inspect the future's result.

Run the fixture with `scripts/chunk-queue.jfc` and
`-Daccellium.profile.chunkQueue=true`. Summarize one phase with
`python3 scripts/summarize-player-ticket-slots.py TRIAL PHASE --jfr JFR`.
The analysis matches markers by dispatcher and chunk position and
includes slots released during the measured window. It reports incomplete
and unmatched observations separately. Summed intervals measure
occupancy across slots and can overlap in wall-clock time.


| Probe window | Recorded releases | Slot lifetime P95 | Fully traced slow slots | Share of their summed occupancy between future lookup and callback |
| --- | ---: | ---: | ---: | ---: |
| 2 clients, saved | 504 | 39.6 ms | 26 of 26 | 98.7% |
| 8 clients, saved | 1,869 | 97.0 ms | 94 of 94 | 99.1% |
| 8 clients, fresh | 1,189 | 239.5 ms | 60 of 60 | 98.8% |

All measured releases had complete, ordered markers. Each eight-client
recording had four callback and four release-request markers without a
matching active slot somewhere in the full recording. Neither had an
unmatched acquisition at exit. The next attribution target is the
entity-ticking future dependencies, including chunk loading,
generation, lighting and main-thread completion.

The Fabric wrapper build and all four trials passed. All clients
completed their routes and the save verifier found all 338 expected
full-status lane chunks. The probe-off JFR contained no diagnostic
events. The candidate SHA-256 was
`e9068ad9e73c08a11c7e018a46bbdf32c1fe823483733f0406731410b2d5bc32`.
The local archive `accellium-m43-ticket-slots-2026-12-14.tar.gz`
contains four sanitized recordings and reproduction scripts. Its
SHA-256 is `c2b902ef0ad0c55b27feb68c6d806c01ed96e30401b31b76176347d6978ea785`.


### M4.3 chunk-readiness closeout

The pinned entity-ticking path requests a radius-two range. The
range future sequences the requested statuses of up to 25 holders,
then maps the result to the center chunk. The new opt-in JFR probe
observes that range future and the load pipeline futures. The loader
interval includes the region read, parsing, point-of-interest
prefetch, and downstream main-thread work. The probe returns the
original futures, and the admission limit stays at four.

The readiness analyzer uses measured completions in the Overworld.
For each range it unions the time covered by load-pipeline, terrain,
and light-stage events at chunk positions within the radius. The
intersection is spatial and temporal, rather than a dependency graph.
The sample excludes operations outside that radius and unrecorded
callbacks. Light-stage time can include scheduling and waiting.
Ranges can overlap, so their summed milliseconds exceed the sample
wall time. The `exceptional` field detects exceptions, while a
normal future can still carry an unloaded result.

The comparison uses two loopback spectators on distinct 192-block
lanes, one fresh pass and one replay per build, with 30-second
measurement windows. It uses seed 17291729, view distance 10,
simulation distance 6, Temurin 25.0.5.1, four active processors,
a 1 GiB initial heap and a 4 GiB cap. The three builds run serially
in Arclight, Paper, Accellium order with diagnostics off. Each
build starts in its own world, with its normal defaults outside
the matched settings. CPU is process CPU seconds per second.


| Eight-client diagnostic | Range completions | Range P95 | Overlap in slowest ranges |
| --- | ---: | ---: | --- |
| Prepared saved world | 2,385 | 194.664 ms | No overlap with tracked load, terrain or light stages in the radius |
| Fresh terrain | 849 | 333.226 ms | Nearby light stages overlapped 1,468 ms of 19,512 summed ms, or 7.5% |

Both recordings finished with zero acquisitions lacking a recorded
release. Matching the intervals did not identify a dominant removable
operation. The pinned pipeline can wait on child futures and worker or
main-thread work outside the events measured here. No scheduling,
storage, or admission change was selected. This closes the scoped
M4.3 investigation with an evidence-backed defer decision for runtime
changes. It does not establish cancellation parity for every plugin
or load path.

A separate Accellium JVM reopened a copy of the fresh diagnostic
world, completed all eight routes, saved and stopped. The saved
coordinates of all 104 sampled route chunks passed the full-status
check. That restart still recorded 1,380 terrain stages, so its
timings describe a mixed workload.

| Build | Fresh P99, ms | Replay P99, ms | Fresh / replay CPU cores | Fresh chunks per client |
| --- | ---: | ---: | ---: | --- |
| Accellium | 17.382 | 9.099 | 1.330 / 0.351 | 309 / 268 |
| Pinned Arclight | 11.335 | 10.424 | 1.190 / 0.395 | 276 / 320 |
| Paper 26.3 build 273 | 9.618 | 5.938 | 1.206 / 0.142 | 417 / 417 |

Every comparison averaged 20 TPS. Each client covered 192 blocks
and received 276 chunks in the replay. The three replays recorded
zero terrain stages, and all 26 sampled route chunks per build
persisted at full status. Fresh terrain-stage counts were 739,
794, and 1,151 in table order. Paper had the lowest tick P99 in
both windows and delivered more chunks in its fresh window. Accellium
used less CPU and had a lower P99 than Arclight during this replay.
Each result represents one short run in fixed order.

The Fabric wrapper build passed after correcting the initial
ChunkPos field access to use the pinned accessors. The Accellium
JAR SHA-256 was
`f2883fdb8252becb7e09dd770d6b31732b2e6629e50eb9d0f41f8a98d968b85b`.
The local archive `accellium-m43-closeout.tar.gz` contains six
sanitized recordings, scripts, and save verification. Its SHA-256
is `f3a41b36d2fb20e8a7ceb465408b639ee9a6fa52df54bb5955c462986b73a634`.


#### Cancellation, disconnect and restart acceptance

The standalone queue fixture used the pinned Minecraft 26.3 server
classes with the registries initialized. It submitted two tasks,
released one chunk with queue clearing enabled, and released the other
with queue clearing disabled. The queue returned only the retained task
and was empty after it ran. The first fixture launch failed during
registry initialization. Bootstrapping Minecraft before creating the
queue fixed the fixture and the rerun passed.

On the M4.3 Accellium candidate, two headless clients completed the
fresh route. One teleported to a distant ungenerated destination and
disconnected. The remaining client received chunks after moving again.
The disconnected client rejoined and received chunks. JFR recorded 13
acquisitions and 13 releases near the abandoned destination, with zero
outstanding acquisitions at recording end. Those live markers account
for slot recovery. The standalone fixture verifies queue cancellation.

The server flushed the save and stopped. A new JVM with diagnostics
disabled reopened a copy of the saved world, completed both routes,
and saved and stopped again. Both saves contained all 26 sampled
full-status lane chunks. Together with the preceding comparison and
readiness profiles, this completes M4.3 for the tested scope.
The evidence supports retaining the pinned scheduling and storage
behavior. Cap tuning, request deduplication, and changes to worker
pools, compression, or storage require a measured target and separate
compatibility checks.

The local archive `accellium-m43-withdrawal.tar.gz` contains both
fixtures, sanitized recordings, and the verification results. Its
SHA-256 is `f9cdddfb57a6806d1490687551ad7e7614f41ed55daad9b267741a004b591df0`.

### M4.4 dense entity tracking

Two headless spectators followed parallel 192-block routes eight blocks apart
on copies of the prepared Minecraft 26.3 world. Each fresh JVM used Temurin
25.0.5.1, four active processors, a 1 GiB initial heap, and a 4 GiB maximum
heap. The server summoned 256 tagged armor stands near the middle of the
route and moved them vertically by 0.125 blocks every half second. The
fixture adds the same console-command overhead on both builds. A 20-second
settle preceded each 30-second measurement. Run order was Arclight, Accellium,
Accellium, Arclight.

| Build and repeat | TPS | P99 tick, ms | Mean CPU cores | Median RSS, MiB | Wire MiB/s, both clients |
| --- | ---: | ---: | ---: | ---: | ---: |
| Arclight 1 | 20.00 | 17.021 | 0.354 | 1416.3 | 0.092 |
| Accellium 1 | 20.00 | 12.849 | 0.383 | 1458.8 | 0.092 |
| Accellium 2 | 20.00 | 16.648 | 0.353 | 1477.0 | 0.092 |
| Arclight 2 | 20.00 | 16.765 | 0.385 | 1414.2 | 0.092 |

All eight client runs received 276 chunks each. The verifier decoded all
13 persisted route chunks in each of the five isolated worlds. Accellium
used 43-63 MiB more median RSS than the Arclight range. The CPU ranges
overlapped and the second Accellium P99 was close to both Arclight repeats.
JFR recorded 2-5 tracking samples and 4-9 outbound compression samples
per run across Java and native sample groups. These counts give no basis for
changing flush behavior, packet reuse, compression, or tracking.

A fifth trial, using Accellium, used a Bukkit fixture that checked the main thread in
`PlayerTrackEntityEvent` and vetoed pairing for one player. The permitted
client received an Add Entity packet for each of the 256 tagged entities.
The vetoed client received zero Add Entity packets for those same IDs.
The fixture covers pairing and the event's thread semantics. The earlier signed-in and slow-reader comparisons are documented above.

The local evidence archive `accellium-m44-dense-tracking.tar.gz` includes
runner settings, build digests, fixture source, per-trial metrics, scrubbed
JFRs, server and GC logs, and the verifier. Its SHA-256 is
`b901e974f27c03e350f0d0df80e03e5842286ab0316e3ab6c20d2b7ddf039794`.

#### Eight-client tracking, cipher cost, and plugin checks

The same 256-entity fixture ran with eight headless spectators, one lane
per client at eight-block spacing. Four fresh JVM trials used a common
saved-world input. That input left the edges of the denser route
incompletely generated, and all four measured windows recorded 36 terrain
events. The last two trials preloaded the exact eight lanes, waited for
chunk traffic to settle, and flushed the save before measuring. The
windows were 30 seconds with the same JVM settings as the two-client trial.

| Trial | TPS | P99 tick, ms | CPU cores | Median RSS, MiB | Terrain events |
| --- | ---: | ---: | ---: | ---: | ---: |
| arclight-dense8-1 | 20.000 | 45.269 | 0.807 | 1534.8 | 36 |
| accellium-dense8-1 | 20.000 | 42.818 | 0.800 | 1529.9 | 36 |
| accellium-dense8-2 | 20.000 | 40.132 | 0.721 | 1558.6 | 36 |
| arclight-dense8-2 | 20.000 | 43.185 | 0.752 | 1548.7 | 36 |
| accellium-dense8-saved | 20.000 | 40.503 | 0.446 | 1613.2 | 0 |
| arclight-dense8-saved | 20.000 | 39.486 | 0.430 | 1555.1 | 0 |

Every measured client completed the 192-block route. The verifier decoded
52 saved route chunks per eight-client world. The fixtures include console
commands to move the armor stands and clients. The measurements support
keeping the current packet encoder, compression, flushing, and tracking
behavior for this workload.

The cipher fixture ran the Minecraft 26.3 CipherEncoder and CipherDecoder
with Crypt.getCipher and the pinned Netty 4.2.16.Final libraries. Eight
independent embedded channel pairs round-tripped 64-, 1,024-, and 8,192-byte
payloads in rotation. After warmup, each run verified 96,000 records and
296,960,000 payload bytes. The encrypted repeats took 11.18 and 11.37
thread-CPU seconds for both cipher directions and round-trip validation
(25.33 and 24.90 MiB per CPU second). The plaintext controls took 0.044
and 0.078 thread-CPU seconds. These timings isolate the handler cost with
synthetic data. The [signed-in comparison](#current-build-with-signed-in-clients)
covers two authenticated clients. An authenticated high-concurrency
workload remains outside this measurement.

[PacketEvents 2.14.0](https://modrinth.com/project/HYKaKraK/version/m78nFxYg)
enabled and completed the two-client route. A separate PacketEvents fixture
intercepted outgoing system chat and cancelled it for one of the two
clients. The allowed receiver saw all three markers, and the
vetoed receiver saw zero. Both completed the route. GrimAC
2.3.75-bc0b51b enabled with its bundled PacketEvents, registered packet
listeners and tick schedulers, and both clients completed the route.
This is anti-cheat startup and packet-flow coverage on a headless spectator
fixture. Detection accuracy, other plugins, and different client mixes are
outside the fixture.

Krypton bundles networking and tracker changes. VMP uses nearby-player
area maps and its own chunk sender. The pinned Paper connection patch
co-locates the compression transition with the event-loop send and gates
explicit flushing. Its chunk tracker preserves configurable ranges and
the tracking event. The measured workload and the plugin veto checks give
no basis for porting changes that affect delivery or visibility.
[Sources for the upstream comparison](performance/optimization-research.md)

The local evidence archive `accellium-m44-closeout.tar.gz` contains the
runners, fixture source, artifact hashes, measurements, logs, scrubbed
JFRs, and verification output. Its SHA-256 is `f834dcfce3e7d799a2cbf38ef3221a8fc1a334f88333df7f3570b6bf0e794675`.

### M4.5 hybrid overhead attribution

Reanalyzed the pinned Arclight and Accellium JFRs from two existing
workloads. The eight-client dense replay used the fully prepared route with
zero terrain events and 30-second measurement windows. The simulation
used the fixture's timestamped inventory phase, during which 256 hopper
columns ran with an active Bukkit transfer listener. Both simulation runs
had 7,264 destination transfer attempts, 4,704 cancellations and 1,280
conversions. The fixture had already passed its save and reopen checks.

| Workload and build | Server-thread Java samples | Craft wrapper stack samples | Weighted allocation through inventory-owner block states |
| --- | ---: | ---: | ---: |
| Dense replay, Accellium | 77 | 0 | 0 MiB sampled |
| Dense replay, Arclight | 77 | 0 | 0 MiB sampled |
| Inventory, Accellium | 187 | 19 | 93.81 MiB |
| Inventory, Arclight | 192 | 10 | 110.06 MiB |

JFR allocation weights estimate bytes allocated along sampled stacks.
Categories overlap, and zero samples do not establish zero cost. Stack
matches include callees reached through a wrapper or bridge. The
inventory-owner totals count stacks containing `getOwnerInventory` and
the `CraftBlockEntityState` constructor. Direct fixture stacks through
that constructor accounted for 1.48 and 2.78 MiB. Bukkit dispatch appeared
in at most one server-thread Java sample per window. Much of the Fabric
callback allocation signal in the inventory window came from packet-type
class initialization.

Arclight's block entity owner lookup obtains a CraftBlock state snapshot.
The pinned Paper owner API also defaults to snapshots. Switching the shared
lookup to a live state could change what plugins observe. The next
measurement needs the same hopper workload with no transfer listeners,
with passive listeners, and with listeners that cancel or replace items.
The current profiles establish where to measure. They do not quantify a
no-listener fast path, general Mixin injection cost, or lifecycle retention.

The local `accellium-m45-attribution.tar.gz` contains the classifier,
measurement bounds, and per-site output. SHA-256
`32c3713aeb70c9b3f8f23c97c39e7fef1a97a14a683f686304012ae6181d47f4`.

#### Hopper transfer listener matrix

The same fixture JAR ran on pinned Accellium and Arclight under Temurin
25.0.5.1 with four active processors, a 1 GiB initial heap, and a 2 GiB
maximum heap. Each fresh JVM started from the same world seed. Each
400-tick window began after the fixture placed 256 hopper columns and
16 cobblestone items per column. Two headless loopback clients joined
during startup. No additional Fabric mods were installed. Each trial
saved, restarted, and checked inventory totals, item types, comparator
and lamp state, and sided furnace transfers. The run order was
Accellium, Arclight, Arclight, Accellium, Accellium, Arclight.

| Trial | Transfer callbacks | Cancelled | Replaced | Owner lookup allocation, MiB | Inventory search allocation, MiB | Owner CPU samples / server CPU samples |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| accellium-none | 0 | 0 | 0 | 78.2 | 2.8 | 9/183 |
| arclight-none | 0 | 0 | 0 | 75.8 | 3.9 | 9/152 |
| arclight-passive | 4096 | 0 | 0 | 56.0 | 2.2 | 10/190 |
| accellium-passive | 4096 | 0 | 0 | 117.0 | 6.2 | 12/175 |
| accellium-active | 7264 | 4704 | 1280 | 90.3 | 2.7 | 12/203 |
| arclight-active | 7264 | 4704 | 1280 | 82.6 | 3.3 | 15/191 |

The no-listener and passive modes both delivered 4,096 items to the
destination barrels. The no-listener fixture checked that the transfer
handler list contained zero listeners. The passive fixture checked
main-thread callbacks and the eight-tick minimum transfer interval. The
active fixture changed the transfer workload by cancelling and replacing
items. Its allocation figures describe that workload. Weighted JFR
estimates include allocations on each matching server-thread stack, and
the single run per build and mode gives no precision estimate.

Accellium also passed a dynamic listener check. The fixture observed
items moving before registration, received 1280 callbacks while
registered, then observed continued transfers and zero new callbacks
after removal. That run passed the same save and reopen checks.

The original wider fixture passed its inventory check on the first
Accellium run, then failed its zombie-movement assertion. The focused
fixture ends after the hopper, furnace, redstone, and inventory checks.
The initial logs are included in the archive.

Owner lookups persisted with zero registered listeners on both builds.
The established transfer path constructs a Bukkit event and obtains both
inventories before dispatch. It also clones and converts the moved stack.
A fast path needs parity for item components, aliasing, custom containers,
and thread checks before it can skip that path. The current matrix covers
vanilla containers and basic item replacement. It supplies the baseline
for that experiment.

The local `accellium-m45-listener-matrix.tar.gz` contains fixture source,
pinned build hashes, per-run logs, scrubbed JFRs, and the analyzer. SHA-256
`7a0ef81cf6ef125370795d135e355dc448bc873fcd5b9d4d3ac998cd99661701`.

#### Hopper item components and container compatibility

Four additional trials used the same pinned Accellium and Arclight builds,
with zero or one passive transfer listener. Each trial transferred 4,096
component-bearing cobblestone items through 256 hopper columns. A separate
hopper moved 16 more into a 54-slot double chest. Every delivered stack
matched the expected material, custom name, lore and plugin persistent
data. The same checks passed after a server restart. The passive listeners
observed 4,096 callbacks across the barrel grid on each build.

Two additional passive trials exercised `HopperInventorySearchEvent`.
A listener redirected one hopper into a nine-slot inventory created by
the plugin. Accellium observed 16 redirects and Arclight
observed 16. All 16 items reached that inventory with
their components intact. The physical target stayed empty. The fixture
copied those items into a separate barrel before saving and validated that
copy on restart.

The pinned Minecraft `ItemStack.copy()` preserves item type, count,
its component map and pop time. Arclight's existing Bukkit conversion
path makes two defensive copies on an unmodified successful transfer.
These trials establish the expected results for a candidate. They cover
vanilla containers and a Bukkit-created inventory. A candidate still
needs to pass the same fixture and preserve isolation from later stack
mutation and behavior in third-party Fabric containers.

The local archive `accellium-m45-component-parity.tar.gz` contains both
fixture sources, runner and pinned digests, logs, and scrubbed recordings.
SHA-256 `19be480ab84d15d8f0b6b25d32f0b5ca1bcc6a838a6c5aced134f5bb8831f051`.

#### Opt-in hopper transfer fast path

`-Daccellium.cpu.hopperTransferFastPath=true` enables the experiment before
`-jar`. It defaults to false. It applies to exact vanilla hopper and barrel
block entity classes on Fabric's main thread when the transfer handler list
is empty. It reads the live handler list, retains both defensive NMS stack
copies, and keeps the original insertion operation and cooldown handling.
Other container classes continue through the existing Bukkit path.

The pinned Gradle wrapper built the Fabric candidate with
`.\gradlew.bat :bootstrap:fabricJar`. The first offline attempt failed
because its selected Gradle cache lacked dependencies. The regular build
passed with the complete cache. The candidate bootstrap SHA-256 was
`ee1bc7bbdc57a0d7b3c4306bff0e1dc78bf90d1374239f1f5376f671c12112b5`.

Four same-JAR trials ran in disabled, enabled, enabled, disabled order.
Each trial used 256 component-bearing hopper columns, a separate double
chest, and two loopback clients with zero transfer listeners. Each
400-tick window recorded server-thread JFR allocation samples. All four
trials verified item counts, names, lore, persistent data, furnace sides,
redstone state, and save/reopen.

| Trial | Server-thread weighted allocation, MiB | Inventory-owner weighted allocation, MiB | Owner Java samples / server Java samples |
| --- | ---: | ---: | ---: |
| disabled-1 | 983.9 | 132.6 | 37/348 |
| enabled-1 | 871.2 | 0.0 | 0/273 |
| enabled-2 | 838.2 | 0.5 | 0/249 |
| disabled-2 | 965.8 | 131.9 | 33/307 |

The owner lookup allocation weight was lower in both enabled trials. The estimates represent sampled stack weights during a short
synthetic workload. They do not establish an overall tick-rate or GC gain.

Three further runs kept the flag enabled. The active listener verified
4,704 cancellations and 1,280 replacements. The dynamic listener saw
1,280 callbacks while registered and transfers continued after it was
removed. The redirected-inventory fixture delivered all 16 tagged items
while keeping the physical destination empty. All three passed reopen.
Third-party Fabric containers and authenticated survival gameplay remain
outside the tested workload. The experimental setting remains opt-in.

Local evidence is in `accellium-m45-hopper-fast-path.tar.gz`.
SHA-256 `226a39e3228d71c4539d61602e6a08d2b150de880aa644a983cca60c5b853658`.

#### M4.5 closeout

The spawn guard and opt-in hopper transfer fast path are the changes
supported by this milestone's measurements. Both preserve live listener
queries. The hopper path is off by default and its fast branch applies to
exact vanilla hopper and barrel classes on Fabric's main thread. The
same-JAR fixture verified the allocation improvement, item accounting,
components, cancellation, replacement, dynamic registration, redirection,
and save/reopen.

| Remaining investigation | Disposition |
| --- | --- |
| Mixin injections and bridge lookups | The matched replay and inventory recordings include broad Arclight bridge and Mixin stack groups. Those counts include downstream work. There is no isolated injection-cost estimate. Inventory-owner snapshots were isolated and addressed by the opt-in candidate. |
| Event construction, dispatch and repeated listener queries | The spawn and hopper fixtures verify the selected guards. The pinned HandlerList keeps an array snapshot and invalidates it on registration and removal. Bukkit dispatch appeared in at most one server-thread Java sample per screened baseline window. A separate cache would require invalidation and ordering evidence. |
| Bukkit and CraftBukkit wrappers, registry, ItemStack, NBT and components | Hopper owner snapshots were the largest attributable wrapper path in the inventory screen. Registry conversion appeared in two Arclight inventory CPU samples. Component and container fixtures passed for the candidate. Keep the existing defensive copies and registry and component conversion semantics. |
| Fabric callbacks and capability lookups | Fabric callback stack matches included packet-type initialization. The Fabric living-drops bridge dispatches into Arclight's entity event handler, and Fabric level load/unload and channel registrations serve distinct lifecycle contracts. The tested stacks did not establish redundant callback work. Larger mod-specific transfer and capability workloads remain separate coverage. |
| Scheduler, permissions, configuration, logging and reflection | The screened baseline windows each recorded at most one server-thread sample in each of these matched groups. The permissions path delegates to the current Fabric permission provider, and permission forwarding consults compatibility configuration. The samples give no basis for caching decisions or changing scheduler behavior. |
| Plugin lifecycle memory retention | Both servers stopped the probe's active repeating task and removed its join listener on disable. The probe cleared its 8 MiB payload in onDisable and a weak reference cleared after a requested collection. This checks registered-resource cleanup and the tracked payload. Plugin class-loader unloading and long-running retention under a production modpack remain outside this fixture. |

The lifecycle probe ran alongside the same passive 256-hopper check on the
verified Accellium candidate and pinned Arclight under Temurin 25.0.5.1.
Each used two headless loopback clients, four active processors, a 1 GiB
initial heap and a 2 GiB maximum heap. The initial fixture registered a
second hopper listener and failed the workload's required listener count.
Both successful checks used a separate join listener and passed inventory,
scheduler, and save/reopen verification.

The M4.6 acceptance scope carries authenticated survival, representative
third-party containers and combined workloads. The local closeout archive
`accellium-m45-closeout.tar.gz` contains the lifecycle fixture, exact
artifact hashes, logs, scrubbed recordings and baseline attribution output.
SHA-256 `bf6803a919cb26537a6b5dd2d76f1339f05179fe039a9944dd4474ca66efd083`.

### M4.6 current-build headless acceptance

The current Accellium candidate and pinned Arclight ran on a Ryzen 5
5600X under Ubuntu WSL 2, Temurin 25.0.5.1, four active processors,
1 GiB initial heap and 4 GiB maximum heap. The headless server used seed
17291729, view distance 10 and simulation distance 6. Five eight-client
trials used copies of the same prepared world. The fresh pair used
two clients and clean worlds. In each trial a 20-second settle preceded a
30-second window on a parallel 192-block route. Arclight ran first for
each workload. The two Accellium replay pairs used default, combined,
combined, default order. Combined enabled `accellium.cpu.paletteScratch`
and `accellium.cpu.hopperTransferFastPath`. The current default keeps the
single-value palette path and the unobserved spawn event guard.

| Trial | TPS | P99 tick, ms | CPU cores | Median RSS, MiB | Chunks per client | Terrain events |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| arclight-default | 20.002 | 75.291 | 1.594 | 3446.9 | 263-268 | 0 |
| accellium-default-1 | 20.000 | 36.109 | 1.652 | 3372.0 | 263-268 | 0 |
| accellium-combined-1 | 20.000 | 44.342 | 1.591 | 3310.1 | 263-268 | 0 |
| accellium-combined-2 | 20.000 | 50.796 | 1.581 | 3542.4 | 263-268 | 0 |
| accellium-default-2 | 19.919 | 119.338 | 1.788 | 3625.7 | 263-268 | 0 |
| arclight-fresh | 20.000 | 16.394 | 1.067 | 1547.2 | 269-269 | 687 |
| accellium-fresh | 20.000 | 21.668 | 1.388 | 1497.6 | 263-263 | 637 |

The replay route includes chunk delivery and no controlled hopper workload. Its timings describe
the combined JVM configuration during chunk delivery and cannot attribute
a gain to the hopper change. A separate combined-flags run exercised the
256-column hopper and item-component fixture with two headless clients.
Item accounting, sided furnace transfers, comparator/lamp updates,
plugin inventory redirection, save and reopen checks passed. The passive
transfer listener exercised the event path. The earlier opt-in hopper
fixture isolates the no-listener branch.

All clients completed the tested routes. Log review subsequently found
36 chunk-save errors in each initial Accellium replay and 12 in its fresh
run. The original harness considered these trials complete because the
server exited successfully. Treat the timings as diagnostics. See the
[save regression and strict rerun](#chunk-save-regression-and-strict-rerun)
for the corrected acceptance evidence. The verifier decoded full
status at each route coordinate and compared persisted block-state and
biome values across the matched worlds. The initial replay comparisons
differed only in kelp, kelp plant and water blocks. The fresh comparison
also differed in stone variants and leaves. These initial comparisons
therefore did not establish exact parity. The follow-up disables random
ticks and adds a same-build Arclight fresh-generation repeat.

| Pair | Route chunks compared | Chunks with changed block or biome values |
| --- | ---: | ---: |
| accellium-default-1-vs-accellium-combined-1 | 104 | 10 |
| accellium-default-2-vs-accellium-combined-2 | 104 | 10 |
| arclight-default-vs-accellium-default-1 | 104 | 9 |
| arclight-fresh-vs-accellium-fresh | 26 | 12 |

| Original Milestone 4 requirement | Evidence and disposition |
| --- | --- |
| Verified allocation improvements | Keep the [single-value palette path](#single-value-palette-isolation) and [spawn guard](#natural-spawn-listener-guard-isolation) in the current default. Keep [palette scratch](#same-jar-eight-client-palette-scratch-isolation) and the [Fabric hopper fast path](#opt-in-hopper-transfer-fast-path) opt-in for their measured scopes. |
| Cache efficiency | Scratch lowers weighted saved replay allocation in the isolated comparison. Fresh trials did not verify a benefit. The [Perlin gradient lookup](#isolated-gradient-table-timing) remains opt-in research. [Terrain density scratch](#cpu-terrain-density-buffer-reuse) reduced allocation but increased generation time in its fixture, so it remains off by default. |
| Worker management and measured CPU bottlenecks | [Chunk queue and player-ticket attribution](#m43-chunk-readiness-closeout) identified slot lifetime and child-work waits. No scheduling or storage change had an attributable target. Keep the existing worker policy. [Networking](#eight-client-tracking-cipher-cost-and-plugin-checks) and [hybrid overhead](#m45-closeout) profiles document targeted changes and cases where the evidence did not support a runtime change. |
| Memory consumption | Replay allocation, GC and RSS are recorded separately. The [130-minute endurance run](#two-hour-saved-chunk-endurance) and [plugin disable cleanup](#m45-closeout) cover retention in their fixtures. Modpack retention remains open. |
| Compatibility and world integrity | Current headless route, item-component and save/reopen checks supplement the earlier [signed-in comparison](#current-build-with-signed-in-clients), plugin compatibility, and restart evidence. The latest candidate still needs signed-in survival, representative Fabric containers, and broader dimension and generator coverage. |
| Before/after and combined interactions | Earlier isolated and same-JAR tests establish which changes account for allocation gains. The current matrix tests the two opt-ins together, with a second compatibility workload for saved inventories. General fresh-world or higher-player-count gains still require repeatable evidence. |
| CPU-only and GPU-enabled performance | This acceptance matrix is CPU-only. [Live OpenCL verification](terrain-research.md#live-fabric-smoke-test-on-2026-12-12) previously matched CPU values on an RX 6800 XT and exercised CPU fallback. It computes both paths, so the smoke timing cannot establish production acceleration. A current-build matched GPU comparison and world-level parity are M5/M6 research items. |

The local evidence archive `accellium-m46-headless-acceptance.tar.gz`
includes settings, raw measurements, saved parity reports and scrubbed
recordings. SHA-256 `e7f63d52b925802d4de516bb951952cb096ef566650c9da22489af55855956e8`.

#### Chunk save regression and strict rerun

The current-build matrix exposed a null viewer list during the Bukkit
inventory cleanup hook in `ServerLevel.unload`. The exception escaped
through `ChunkMap.scheduleUnload` during save and shutdown. Upstream
Arclight reported zero chunk-save errors in the matched initial runs.
The fix skips inventory close processing for absent or empty viewer
lists, retaining the defensive copy and the original close operation
for existing viewers. The route runner now marks a recorded chunk save
error as incomplete and fails even when the process exits with code zero.

The pinned Fabric wrapper build passed. Its bootstrap SHA-256 was
`8c20d4236de4959ac971cf7d1263c075f6bcd7b4ba959ff144d952015fb07585`. Three reruns used the same route settings with the Overworld
random-tick rule set to zero and verified in persisted dimension data.

| Trial | TPS | P99 tick, ms | CPU cores | Median RSS, MiB | Chunk-save errors |
| --- | ---: | ---: | ---: | ---: | ---: |
| repaired-default | 20.000 | 79.674 | 1.691 | 3608.3 | 0 |
| repaired-combined | 20.000 | 31.256 | 1.560 | 3606.1 | 0 |
| repaired-fresh | 20.000 | 11.433 | 1.005 | 1500.9 | 0 |

| Comparison | Full route chunks decoded per world | Chunks with changes | Changed block/biome values |
| --- | ---: | ---: | ---: |
| prepared-vs-repaired-default | 104 | 0 | 0 |
| prepared-vs-repaired-combined | 104 | 0 | 0 |
| repaired-default-vs-combined | 104 | 0 | 0 |
| upstream-fresh-repeat | 26 | 12 | 815 |
| upstream-vs-repaired-fresh | 26 | 13 | 1034 |
| upstream-repeat-vs-repaired-fresh | 26 | 5 | 219 |

Both repaired saved-world runs matched all 104 sampled route chunks in
the untouched prepared input. This controls the kelp differences from
the initial runs. The fresh-generation comparison remains unsuitable
as an exact parity gate. Two runs of the identical pinned Arclight build
also produced different block states with random ticks disabled. The
fresh repaired candidate passed the strict save and full-status checks.
A fixed-order generation fixture is still required to attribute
fresh-world block differences.

The scoped headless rerun passed the save gate. Signed-in survival,
broader dimension and generator coverage and representative third-party
containers remain open before broader acceptance.

Local recovery evidence is in `accellium-m46-save-recovery.tar.gz`.
SHA-256 `3e06d84d565772a640c6f6e61c577246490cb0c8ca427c732a71f734e6f8f5e8`.

#### Fixed-order fresh world parity

Two fresh Arclight worlds and one fresh world from the repaired Accellium
bootstrap used Minecraft 26.3, the same seed 17291729, four active CPU
threads, Temurin 25.0.5.1, a 1 GiB initial heap and a 2 GiB maximum
heap. The console drove generation without clients. The harness disabled
random ticks per dimension, force-loaded one target at a time in the
same order, waited for the server to report it loaded, then flushed and
stopped. The verifier checked the persisted gamerules, full chunk status,
every stored block state and every stored biome for each sampled chunk.

| World setup | Dimension | Sampled chunks per world | Arclight control mismatches | Accellium mismatches against Arclight |
| --- | --- | ---: | ---: | ---: |
| Standard seed | Overworld | 6 | 0 | 0 |
| Standard seed | Nether | 3 | 0 | 0 |
| Standard seed | End | 3 | 0 | 0 |
| Custom flat preset | Overworld | 4 | one Arclight run | 0 |

The custom flat preset set the Plains biome and used one bedrock layer,
four deepslate layers and one moss layer. The fixture verified all
configured layer blocks in each sampled chunk. Accellium reopened both
worlds, reported persisted force-load entries in the tested dimensions,
flushed and stopped without chunk-save failures. After restart, one
Nether position changed from air to falling lava directly beneath existing
falling lava. The identical Arclight restart produced the same change.
All 12 standard-world chunks matched the restarted Arclight control, and
all four custom-flat chunks matched the original Arclight save.

This fixture establishes exact parity for the sampled fixed-order
workload. The earlier multiplayer fresh-route variability remains in the
record. Signed-in survival and third-party Fabric containers are separate
acceptance checks.

Local evidence is in `accellium-m46-ordered-world-parity.tar.gz`.
SHA-256 `6cca978687bcb83aadcb75dea5946601a5a6973ce4599275282d7fb010e3abb2`.

#### Sided Fabric storage compatibility

A local fixture mod registered two sided item-storage providers through
Fabric Transfer API 8.0.26, part of Fabric API 0.165.2+26.3. The test
placed both providers on lodestone blocks. One exposed a source on its
bottom face, and the other accepted insertion on its top face. The
fixture used component-bearing diamond stacks with distinct custom
names. Hoppers extracted 16 items from the source provider into a
vanilla barrel and inserted a separate set of 16 into the destination
provider. The fixture verified counts, names, and that both source
inventories were empty after transfer.

| Fabric bootstrap | Hopper fast path | Extracted / inserted | Reopen | Chunk save errors |
| --- | --- | ---: | --- | ---: |
| Pinned Arclight | Default | 16 / 16 | Passed | 0 |
| Repaired Accellium | Off | 16 / 16 | Passed | 0 |
| Repaired Accellium | On | 16 / 16 | Passed | 0 |

For reopen, the fixture stored the destination provider's result in a
second vanilla barrel and checked both barrels from a new JVM. The
provider itself was in-memory. The cases establish compatibility for
this Fabric API integration with the JVM flag off and on. Production
mods, broader storage behavior, and signed-in survival remain separate
coverage.

Local evidence is in `accellium-m46-fabric-transfer.tar.gz`.
SHA-256 `5007161a842c35b2822100f12e4ef6a7fcb0c8c5d3b18050028a1f584efff5e6`.

##### Storage Drawers release check

[Storage Drawers 26.3.0.1 for Fabric](https://modrinth.com/mod/storagedrawers/version/26.3.0.1%2Bfabric)
was tested with its published artifact hash verified. The fixture placed
two oak single drawers and used their actual sided storage endpoints.
A hopper extracted 16 named diamonds from the first drawer into a
vanilla barrel. A second hopper inserted 16 differently named diamonds
into the other drawer. The fixture checked that both source inventories
were empty and that each destination held all 16 items with their names
intact.

Pinned Arclight and repaired Accellium with the fast path off and on
all passed. Each server saved, stopped, and restarted. The restarted
fixture verified the extraction barrel and the actual destination drawer
contents. All six launches completed without chunk-save failures.
This covers one published mod and a specific container type. Signed-in
survival and broader modpack coverage remain open.

The local archive `accellium-m46-storage-drawers.tar.gz` includes the
artifact hash and release metadata, fixture source, commands, and logs.
SHA-256 `dd2593f0c47dff9a71edfa67e7ef58899e2e8efb2e860491bcc589543581b005`.

#### Headless survival placement and reopen

The repaired Accellium candidate booted an isolated Minecraft 26.3
server with online mode, secure profiles and the existing two-account
whitelist. The preparation run placed and saved two survival lanes on
loopback and stopped. Account login was outside this preparation pass.

The headless runs used copies of that same prepared world and a
separate test whitelist. Two loopback clients joined in survival on
repaired Accellium and pinned Arclight. Each client received chunks,
confirmed its teleport and submitted the ordinary 26.3 use-on-block
packet from within reach of its emerald pad. The server checked live
survival mode, the gold-block placement statistic, and the block at
each destination. Both servers saved and stopped without chunk-save
errors. Both gold blocks and both saved player game modes verified
after restart.

Two setup attempts timed out on fill-command feedback. The first
looked for different wording and the second attempted to fill an
already prepared floor. The final runner checks the actual pad block
and scoreboard objective. The local archive retains the failed setup
logs and the verified comparison. Signed-in gameplay on the repaired
build remains pending.

Local evidence is in `accellium-m46-headless-survival.tar.gz`.
SHA-256 `7dec2ed18678ca1d6e5ab117677632bdbb33dedbc6c8f26f61a136a4a45fe32c`.

#### Signed-in survival placement and reopen

On 2026-12-15, two authenticated Minecraft Java 26.3 clients joined the
repaired candidate with online mode, secure profiles, and an enforced whitelist.
The runner verified both survival-mode placements on an isolated world copy.
Both gold blocks and both saved survival game modes survived a clean restart.
Both stages passed without chunk-save errors.

Candidate SHA-256: `8c20d4236de4959ac971cf7d1263c075f6bcd7b4ba959ff144d952015fb07585`.
Commands: `python3 -u survival.py survival` and `python3 -u survival.py reopen`.
Local WSL evidence: `/var/tmp/accellium-m46-signed.iwZQdOFt`.
Broader modpack and plugin terrain-generator coverage remains open.

#### Bukkit terrain-generator smoke test

On 2026-12-15, pinned Arclight and repaired Accellium each booted an isolated
world with seed `314159` and `M46GeneratorFixture` selected in `bukkit.yml`.
The startup plugin used Bukkit's `generateSurface` callback to place distinct
markers at `(8192, 65, 8192)` and `(8208, 65, 8192)`. Both builds verified both
markers during generation and after restart, and stopped without chunk-save
errors. The existing region reader also verified both markers on disk on both
builds. This covers one synthetic generator, not third-party generators,
custom biome providers, or a full modpack.

Compile `scripts/M46GeneratorFixture.java` with Java 25 against the built
Paper API and its Adventure, annotations, and Guava dependencies. Package it
with `scripts/m46-generator-plugin.yml` as `plugin.yml`, then run
`python3 -u scripts/verify-m46-generator.py JAVA UPSTREAM_JAR CANDIDATE_JAR TEMPLATE FIXTURE_JAR`
in WSL as root (server subprocesses run as `nobody`). The template is an
administrator-prepared isolated instance with dependencies and EULA state.
Local logs, configs, and binary digests: `/var/tmp/accellium-m46-generator-x1ksmd9e`.

### Rebuilt Fabric candidate on 2026-12-16

An isolated checkout of main at `de3afa89` incorporated the local candidate
changes while retaining main's release metadata. On Windows, the pinned
wrapper's `:bootstrap:fabricJar --offline --stacktrace` failed because the
Forge sources JAR was uncached. The online retry
`:bootstrap:fabricJar --stacktrace` passed. The archive verifier passed
for SHA-256 `a70e62f7908c14fddd021554c425a0a85d7dd0512860fc94e791b43375292d19`.

On WSL 2, the Fabric and Bukkit smoke fixtures logged mod initialization
and plugin enable and disable. The fixed-order candidate matched both
pinned Arclight fresh controls across 12 chunks in the three vanilla
dimensions and matched the flat control across four chunks. Both candidate
worlds reopened and their sampled blocks and biomes matched the applicable
Arclight controls after reopen. The standard reopen comparison reused the
previous pinned Arclight restart control.

All headless routes completed without chunk-save errors. The fresh route
verified 26 full-status chunks. The combined-flags replay matched all
104 prepared route chunks. The default replay changed two grass blocks to
dirt in one sampled chunk. A retest with random ticks already disabled in
the saved Overworld also changed two grass blocks at different positions.
Pinned Arclight replayed the same persisted-rule input and changed one
grass block to dirt. Exact saved-route parity remained variable under
this workload. The pinned control reproduced the type of difference.

Raw logs, workload scripts, and comparison reports are in the workspace
archive `accellium-m46-rebuilt-verification-2026-12-16.tar.gz`.
SHA-256 `850d690d9b456966f613d27b7b5e95b9f6c715e94f867f723f72e6ce7caf5752`.
