# Optimization project research

This is a screening pass using upstream project documentation and the pinned Paper patch tree. Third-party release pins, per-file license review, Mixin application and performance on Minecraft 26.3 remain verification tasks. No dependency is approved by this screening.

| Project | Technique and overlap | Decision and verification |
| --- | --- | --- |
| [Lithium](https://github.com/CaffeineMC/lithium) | Game logic fast paths. Compare hopper, entity queries and navigation to existing vanilla and hybrid Mixins. | Benchmark hopper/entity first. Listener cancellation, sided inventory and modded transfers make direct adaptation costly. |
| [FerriteCore](https://github.com/malte0811/FerriteCore) | State representation and deduplication. Retained block-state memory differs from the transient palette arrays already measured. | Profile heap first. Verify registry/state identity and modded states. Benefit is unquantified. |
| [C2ME](https://github.com/RelativityMC/C2ME-fabric) | Concurrent chunk generation and I/O. Compare Minecraft scheduling, the Arclight bridge, and Paper's Moonrise scheduler independently. | Defer scheduler replacement. Conflicting chunk Mixins and save ordering make maintenance and correctness costs high. |
| [C2ME OpenCL](https://www.curseforge.com/minecraft/mc-mods/c2me-ocl) | GPU world-generation acceleration. Compare C2ME's eligible graphs and batching against the current OpenCL volume verifier. | Benchmark first. Verify source module, scheduling dependencies, unsupported graphs and CPU parity. |
| [Moonrise](https://github.com/Tuinity/Moonrise) | Chunk lifecycle, scheduling and other server optimizations. Paper's pinned feature patch contains Moonrise. Arclight redirects Bukkit chunk-state APIs to its own bridge. | Use Paper as a source comparator. Trace which code actually ships on Fabric before claiming inheritance or introducing another scheduler. |
| [Krypton](https://github.com/astei/krypton) | Networking and tracker optimizations. Compare vanilla Netty and pinned Paper paths before duplicating them. | Defer until encoding or tracking cost is measured. Preserve auth, ordering, buffer ownership and per-player plugin interception. |
| [VMP](https://github.com/RelativityMC/VMP-fabric) | High-player-count server paths. Compare entity tracking and chunk distribution with Paper before adapting. | Defer pending representative load. Verify visibility and plugin packet semantics. |
| [ServerCore](https://github.com/Wesley1808/ServerCore) | Server tuning and simulation work. Compare Paper and vanilla settings. | Treat simulation throttling as optional behavior changes. Exclude it from default-path performance claims. |
| [Alternate Current](https://github.com/SpaceWalkerRS/alternate-current) | Redstone wire processing. Compare the pinned Paper implementation and existing Bukkit event hooks. | Optional only if settings and redstone ordering are understood and measured. |
| [ScalableLux](https://github.com/RelativityMC/ScalableLux) | Starlight-derived lighting. Compare the pinned Paper lighting patches and Fabric generation pipeline. | Defer until lighting contributes enough to matter. Verify chunk boundaries and persisted light. |
| [ModernFix](https://github.com/embeddedt/ModernFix) | Loading, memory and targeted fixes. Compare loader and bootstrap patches individually. | Defer broad adoption. Profile relevant phases before reviewing targeted fixes. |
| [Paper](https://github.com/PaperMC/Paper) | Pinned source cd1c3b630424e7db58eeaf48d70be0c1f97d1383. The standalone benchmark peer is build 273. | Use as reference for hybrid overhead. Verify inherited feature paths in the Fabric artifact. |

For a technique selected for implementation, record its inspected commit, exact source and license notices, matched Mixin targets, existing upstream equivalents, compatibility tests, GPU interaction, measured benefit and maintenance cost in the tracker. Use the existing [benchmark report](../benchmark.md) and [terrain research](../terrain-research.md) for reproduction.

## Minecraft 26.3 Fabric release metadata

The publisher listings below were queried on 2026-12-12 with both Minecraft
26.3 and Fabric filters. Stable releases take precedence where available.
These are test candidates. Accellium compatibility is untested for every
combination in this table.

| Project | Fabric version and publication | Publisher license | Required project dependency in release metadata |
| --- | --- | --- | --- |
| Lithium | [0.26.6](https://modrinth.com/mod/lithium/version/W9og9eYF), release | LGPL-3.0-only | None listed |
| FerriteCore | [9.0.0](https://modrinth.com/mod/ferrite-core/version/d5ddUdiB), release | MIT | None listed |
| Krypton | [0.3.2](https://modrinth.com/mod/krypton/version/UugdIYJw), release | LGPL-3.0-only | None listed |
| Alternate Current | [1.9.0](https://modrinth.com/mod/alternate-current/version/nSBWPz6x), release | MIT | None listed |
| ServerCore | [1.5.21+26.3](https://modrinth.com/mod/servercore/version/YNdFPSov), release | MIT | None listed |
| VMP | [0.2.0+beta.7.238+26.3](https://modrinth.com/mod/vmp-fabric/version/2TFDVjDf), alpha in publisher metadata | MIT | None listed |
| ScalableLux | [0.3.0-alpha.0.7+26.3](https://modrinth.com/mod/scalablelux/version/Rk0njkTn), alpha | LGPL-3.0-only | None listed |
| C2ME | [0.4.2-alpha.0.126+26.3](https://modrinth.com/mod/c2me-fabric/version/uJXIGMNg), alpha | LGPL-3.0-only | None listed |
| Chunky | [1.5.116](https://modrinth.com/mod/chunky/version/4TTPJJVn), release | GPL-3.0-only | Fabric API |
| spark | [1.10.199](https://modrinth.com/mod/spark/version/9no1HuPN), release | GPL-3.0-only | None listed |
| ModernFix | [No 26.3 Fabric file in the checked listing](https://modrinth.com/mod/modernfix/versions) | LGPL-3.0-only | Pending a compatible release |
| C2ME OpenCL | [No 26.3 Fabric file in the checked Modrinth listing](https://modrinth.com/mod/c2me-ocl/versions) | Listing declares All Rights Reserved. Review the specific distribution and source files independently | Pending a pinned distribution |

Chunky is a chunk pregeneration workload and spark is a profiler. Each can
help measure candidate changes. Neither requires adopting a new server tick,
networking or chunk-scheduling implementation. Before testing any downloaded
JAR, verify its digest and declared Fabric Loader and mod dependencies.

## Individual Accellium checks

These results apply to the regular Fabric JAR with SHA-256
`1d54cc4f0fa002473e6ecf4ffb4d85a0328329aa0ce15081835ee7a25c8f01b9`.
Each run started from a clean instance with the same Bukkit simulation
fixture and two loopback clients. Every downloaded JAR matched its
publisher SHA-512. No combined optimization-mod configuration was used.

| Project | Result |
| --- | --- |
| [FerriteCore 9.0.0 Fabric](https://modrinth.com/mod/ferrite-core/version/d5ddUdiB) | Passed startup, both client connections and chunk delivery, hopper events and item accounting, async chunk-state and sync generation checks, save, and reopen. Compatibility verified for this fixture. |
| [Lithium 0.26.6 Fabric](https://modrinth.com/mod/lithium/version/W9og9eYF) | Known incompatible with the tested default configuration. Lithium's `ai.sensor.replace_streams.tempting` Mixin replaces `TemptingSensor.doTick`. Arclight's lower-priority `arclight$entityTarget` redirect could not apply, so startup failed before any world verification. |
| [Krypton 0.3.2](https://modrinth.com/mod/krypton/version/UugdIYJw) | Passed the same startup, two-client, simulation, and reopen checks. The loopback fixture exercises offline login and packet delivery. Authentication, encryption, third-party packet hooks, and throughput gains remain unverified. |

The tests preserve Arclight's event hook. Disabling Lithium's conflicting
rule would be a different configuration and requires its own startup and
behavior checks. The successful cases are compatibility observations.
They do not quantify the mods' heap or CPU effects.



## M4.1 and M4.2 disposition

The installed FerriteCore 9.0.0 artifact declares block-state cache,
state-holder fast-map, data-component, and palette thread-detector
Mixins. Its block-state and component work concerns retained or
duplicated state. The eight-client replay profiles primarily sampled
transient lighting snapshots, chunk serialization, and palette
re-encoding. The palette target overlap is a reason to require an
individual mod configuration test before combining changes. The
existing FerriteCore fixture verified compatibility only.

Arclight already invokes player-based activation ranges, uses the
upstream entity section index, and preserves Bukkit entity load and
unload callbacks. Its hopper Mixin already handles cooldowns and
Bukkit's transfer hooks. The pinned Paper tree includes an Alternate
Current option with different wire update ordering. The M4.2 fixture
checks scheduled lamp and comparator behavior in the shipped Fabric
build. A wire engine change needs its own workload, ordering and
plugin-event evidence, and remains deferred.
