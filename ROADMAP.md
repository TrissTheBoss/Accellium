# Roadmap

| Milestone | Status and exit criteria |
| --- | --- |
| 0. Research and baseline | Verified both source pins and two upstream Linux builds. The unmodified Windows build exposed a Paper source-preparation failure. The local fix produced a Fabric bootstrap on Windows, and its archive structure was checked. |
| 1. Project foundation | GitHub fork cloned with upstream history and both local remotes configured. Asterfall is on the default `main` branch. Local release staging and checksum verification passed. The foundation review branch and Asterfall on main both passed hosted Windows and Ubuntu builds. The fork uses GitHub Actions for builds and draft releases. |
| 2. Initial alpha | Asterfall [alpha.1 and alpha.2](https://github.com/TrissTheBoss/Accellium/releases) are available as experimental Minecraft 26.3 Fabric prereleases. Isolated startup, save, restart, and basic Fabric and Bukkit lifecycle checks have been exercised. |
| 3. Performance baseline | Local comparisons cover pinned Arclight, Accellium, and standalone Paper across selected workloads. Broader workload coverage and repeated comparisons remain part of performance acceptance. |
| 4. CPU and memory | In progress. Local development covers allocation, memory endurance, simulation compatibility, and multiplayer chunk scheduling. The current focus is tracing chunk readiness before changing ticket admission. These experiments are pending integration review. |
| 5. GPU research | Local OpenCL terrain verification is experimental. Establish deterministic world output and an end-to-end benefit before considering production acceleration. |
| 6. Experimental GPU | Validate an opt-in workload on multiple devices with deterministic output and failure recovery. |
| 7. Beta | Expand compatibility and upgrade testing, close regressions, and publish benchmarks. |
| 8. Stable | Complete release, security and world-integrity checks and document supported configurations. |

| Compatibility target | Status |
| --- | --- |
| Minecraft 26.3 with Fabric Loader 0.20.1 and Fabric API 0.165.2+26.3 | Experimental upstream foundation. Startup and basic Fabric mod initialization verified on Windows and Ubuntu under WSL 2. |
| Bukkit, Spigot and Paper plugins | Basic Bukkit plugin enable and disable verified on Windows and Ubuntu under WSL 2 with one fixture. Broader Bukkit, Spigot and Paper plugin coverage pending. |
| NeoForge and Forge | Present in upstream build. Outside initial Accellium support. |
| Lithium, FerriteCore, Krypton, Alternate Current, ServerCore, VMP, ScalableLux, C2ME, C2ME OpenCL, Moonrise, Chunky and spark | Untested. Evaluate individual versions and combinations, including Mixin and chunk lifecycle conflicts. |

Benchmark releases and development builds against pinned versions and representative workloads. Keep raw recordings, logs, test worlds, and detailed trial results outside Git. Public updates summarize milestone status, verification scope, and known limitations.

Future GPU work should start with isolated numerical workloads such as terrain noise. Transfer and scheduling costs count toward the benchmark. Keep authoritative world mutation and plugin execution on CPU. Bound VRAM and queue size, validate deterministic output across seeds, dimensions, coordinates and devices, and fall back before applying results. CPU-only startup must remain independent of GPU libraries.
