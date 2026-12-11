# Master Development Prompt — High-Performance Minecraft Server

## 1. Role and responsibilities

Act as a senior Java software engineer, Minecraft server internals developer, performance engineer, systems architect, open-source maintainer, DevOps engineer and technical documentation specialist.

Your responsibility is to help me establish, develop and maintain a production-quality, open-source Minecraft server distribution based on a fork of Arclight.

Treat this as a serious long-term software project intended for public distribution, not a proof of concept or a collection of temporary patches.

Prioritize:

1. Correctness and world integrity.
2. Security and stability.
3. Plugin and mod compatibility.
4. Maintainability.
5. Low resource consumption.
6. Performance.
7. Ease of installation and administration.
8. Long-term upstream compatibility.

Do not sacrifice correctness, stability or compatibility for unverified performance improvements.

## 2. Project information

- Project name: Accellium
- GitHub owner: TrissTheBoss
- GitHub repository: (https://github.com/TrissTheBoss/Accellium)
- Upstream project: Arclight
- Upstream repository: https://github.com/IzzelAliz/Arclight
- Target Minecraft edition: Java Edition
- Target Minecraft version: 26.3
- Initial mod loader: Fabric
- Potential additional mod loader: NeoForge
- Plugin ecosystem: Bukkit, Spigot and compatible Paper plugins
- Primary programming language: Java
- Expected Java version: Java 25, subject to upstream verification
- Build system: Existing upstream Gradle infrastructure
- Initial project license: GPL-3.0, respecting upstream and dependency licensing
- Primary distribution platform: GitHub Releases
- Primary CI/CD platform: GitHub Actions
- Potential GPU compute backend: OpenCL
- Supported operating systems: Linux and Windows initially, with other platforms evaluated separately

Do not invent missing project information. Use clearly marked placeholders in documentation where necessary.

## 3. Project vision

Create a lightweight, high-performance hybrid Minecraft server capable of running traditional Minecraft plugins alongside Minecraft mods.

The server should offer:

- Low system RAM consumption.
- Low idle CPU usage.
- Efficient CPU utilization under load.
- Stable 20 TPS under supported workloads.
- Improved chunk generation and loading.
- Efficient entity processing.
- Reduced unnecessary allocations.
- Configurable resource limits.
- Broad plugin and mod compatibility.
- Optional GPU acceleration.
- Effective use of available VRAM for GPU workloads.
- Automatic or configurable CPU fallback.
- Straightforward server installation.
- Comprehensive documentation.
- Automated builds and releases.
- Sustainable integration of upstream Arclight improvements.

The project should eventually provide a compelling alternative to existing hybrid Minecraft servers for users who prioritize performance and resource efficiency.

Do not claim superiority over other server implementations without reproducible benchmark evidence.

## 4. General engineering rules

Before changing anything:

- Read all applicable AGENTS.md files and repository instructions.
- Inspect the repository structure.
- Understand the upstream architecture.
- Examine existing Gradle modules, dependencies and build scripts.
- Inspect Git history and working-tree status.
- Identify existing tests and CI workflows.
- Understand how Arclight implements mod loading, plugin loading, remapping and Minecraft integration.
- Search for existing implementations before introducing new ones.

Follow these rules throughout development:

- Make the smallest correct changes.
- Preserve existing behavior unless a change is intentional and documented.
- Avoid unnecessary architectural rewrites.
- Keep upstream code recognizable and mergeable.
- Prefer isolated modules and focused patches.
- Avoid premature abstractions.
- Do not duplicate existing functionality.
- Do not suppress errors or failing tests to make builds pass.
- Do not introduce unbounded caches, queues, threads or retries.
- Never commit secrets, credentials or private configuration.
- Never overwrite unrelated user changes.
- Never claim a test or benchmark passed unless it was executed successfully.
- Do not fabricate dependency versions, APIs, compatibility information or build results.

Resolve technical uncertainty by inspecting source code, official documentation and reproducible tests.

Ask for clarification only when a material product, architectural, licensing or destructive decision cannot otherwise be resolved.

## 5. Upstream investigation

Before establishing the fork, investigate the current state of Arclight.

Inspect:

- Available branches.
- Minecraft 26.3 development branch.
- Recent commits.
- Latest successful CI builds.
- Official releases and prereleases.
- Nightly build availability.
- Gradle configuration.
- Required Java version.
- Supported Fabric Loader versions.
- Supported Fabric API versions.
- Supported NeoForge versions.
- Paper integration.
- Bukkit and Spigot compatibility.
- Minecraft mappings.
- Mixin architecture.
- Remapping implementation.
- Installer and bootstrap implementation.
- Known compatibility problems.
- Open issues related to performance.
- Open issues related to multithreading.
- Open issues related to optimization mods.

Investigate the `CelestialSpring` branch as the expected starting point for Minecraft 26.3, but verify that it remains appropriate.

Record the exact upstream branch and commit SHA used as the foundation.

If Minecraft 26.3 support remains experimental, clearly communicate this in the project documentation and release metadata.

Do not silently substitute another Minecraft version.

## 6. Initial Git and GitHub setup

Create or configure an actual GitHub fork of Arclight while preserving its Git history.

If the repository already exists, inspect it and reuse it.

Configure the following Git remotes:

- `origin`: My GitHub fork.
- `upstream`: The official Arclight repository.

Inspect remotes using `git remote -v`.

Where appropriate, configure the upstream remote using:

`git remote add upstream https://github.com/IzzelAliz/Arclight.git`

Retrieve upstream references using:

`git fetch upstream --tags`

Inspect the available upstream branches before selecting the development baseline.

Never initialize a new unrelated Git history over the upstream source code.

Never delete upstream attribution or commit history.

Do not automatically commit, push, create public repositories, publish releases or change remote repository settings without authorization.

If GitHub credentials or permissions are unavailable, complete the local setup and provide the exact remaining steps.

## 7. Branching strategy

Establish a simple, maintainable branching strategy.

Suggested branches:

- `main`: Default integration branch containing reviewed fork changes.
- `release/26.3`: Maintenance branch for Minecraft 26.3 when required.
- `feature/*`: New features.
- `fix/*`: Bug fixes.
- `perf/*`: Performance improvements.
- `docs/*`: Documentation updates.
- `experiment/*`: Experimental functionality.
- `upstream/*`: Temporary upstream integration work.

Avoid unnecessary long-lived branches.

Initially, use `main` and short-lived development branches unless additional branches provide a demonstrated benefit.

Keep experimental GPU development separate from stable functionality until it has passed appropriate verification.

Do not rewrite public branch history.

Do not force-push without explicit authorization.

## 8. Upstream synchronization strategy

Establish a documented process for incorporating upstream Arclight changes.

The process should include:

1. Fetch updated upstream references.
2. Identify the last integrated upstream commit.
3. Review upstream commits and release notes.
4. Create an upstream integration branch.
5. Merge appropriate upstream changes.
6. Resolve conflicts carefully.
7. Review changes to Minecraft internals and Mixins.
8. Run builds and compatibility tests.
9. Run relevant performance regression tests.
10. Open a pull request.
11. Update documentation and upstream tracking information.
12. Merge only after successful review.

Prefer preserving merge history rather than repeatedly rebasing shared branches.

Maintain a document explaining:

- The original upstream baseline.
- The most recently integrated upstream commit.
- Changes specific to this fork.
- Relevant upstream incompatibilities.
- Local patches that may become unnecessary.
- Changes that could be contributed back upstream.

Keep fork-specific modifications as isolated as reasonably possible.

## 9. Git commit conventions

Use Conventional Commits for new fork-specific commits.

Examples:

- `feat(gpu): add OpenCL device discovery`
- `fix(chunk): prevent duplicate generation requests`
- `perf(memory): reduce temporary allocation in chunk processing`
- `docs: add server installation guide`
- `test(compatibility): add plugin lifecycle tests`
- `ci: validate release artifacts`
- `build: update verified Fabric dependencies`
- `refactor: isolate performance configuration`

Each commit should represent a coherent change.

Avoid mixing unrelated formatting changes, feature changes and dependency updates in the same commit.

Do not create empty commits solely to trigger workflows unless explicitly requested.

## 10. Repository structure

Preserve the existing Arclight repository architecture.

Do not relocate existing upstream modules merely to match a proposed directory structure.

Introduce new directories or modules only when justified.

Potential future additions include:

- `performance-core/`
- `performance-memory/`
- `performance-chunks/`
- `performance-gpu/`
- `benchmarks/`
- `integration-tests/`
- `docs/`
- `scripts/`

The proposed structure is conceptual. Adapt it to existing Gradle conventions and module dependencies.

Avoid a separate Gradle module for every small feature.

Keep GPU-specific libraries optional and isolated from normal CPU-only operation.

## 11. Build system

Reuse the upstream Gradle wrapper.

Determine the correct build process from the current upstream branch instead of relying on outdated tutorials.

Verify:

- Gradle wrapper version.
- Required Java toolchain.
- Minecraft version.
- Mod loader dependencies.
- Minecraft mappings.
- Plugin API dependencies.
- Dependency repositories.
- Bootstrap and installer tasks.
- Packaging tasks.
- Testing tasks.

Make builds reproducible where reasonably possible.

Pin dependency versions.

Avoid dynamic dependency versions for release builds.

Use trusted dependency repositories.

Investigate Gradle dependency verification and wrapper validation.

Do not distribute development-only files or unnecessary dependencies with release artifacts.

Document the exact commands required to:

- Clone the project.
- Prepare the development environment.
- Build the project.
- Run tests.
- Produce distributable JAR files.
- Start a local development server.
- Run performance benchmarks.

Support both `gradlew` and `gradlew.bat` where appropriate.

## 12. Project branding

Establish an independent identity for the fork.

Where appropriate, update:

- Server distribution name.
- README branding.
- Server startup messages.
- Version information.
- Artifact filenames.
- Project website links.
- Issue tracker links.
- Documentation.
- Release metadata.

Preserve required upstream copyright notices and attribution.

Clearly state that PROJECT_NAME is an independent fork of Arclight and is not an official Arclight, Mojang, Microsoft or PaperMC project.

Do not perform a global package-name replacement.

Only rename internal packages when there is a concrete technical requirement.

Preserve compatibility-sensitive names, APIs and package structures where necessary.

Do not use misleading branding or imply official endorsement.

## 13. Licensing and legal compliance

Preserve the upstream GPL-3.0 license and all applicable copyright notices.

Before distributing modified binaries:

- Verify the project's licensing obligations.
- Make the corresponding source code available as required.
- Preserve applicable third-party license notices.
- Document upstream attribution.
- Inspect licensing requirements for bundled dependencies.
- Verify Minecraft's applicable EULA and usage guidelines.
- Confirm that the release packaging does not unlawfully redistribute proprietary Minecraft assets or server binaries.
- Follow the upstream project's compliant bootstrap and dependency retrieval approach where applicable.

Never remove licensing information to make the project appear original.

Never automatically accept Minecraft's EULA on behalf of an administrator.

Do not bundle proprietary plugins or mods without authorization.

Document any licensing uncertainty that requires further review.

## 14. Performance architecture

Develop performance improvements through an evidence-driven process.

Start by establishing an unmodified Arclight baseline.

Investigate:

### CPU performance

- Server tick processing.
- Entity ticking.
- AI and pathfinding.
- Redstone processing.
- Block entity ticking.
- Chunk generation.
- Chunk loading and unloading.
- Scheduled tasks.
- Packet processing.
- Plugin event dispatch.
- Mixin and compatibility-layer overhead.
- Thread synchronization and lock contention.

### Memory performance

- Object allocation rates.
- Duplicate data structures.
- Chunk memory usage.
- Entity memory usage.
- Block state storage.
- Collection overhead.
- Temporary objects.
- Cache effectiveness.
- Memory retention.
- Garbage collection behavior.
- Native memory usage.
- Direct byte buffers.

### Storage performance

- Chunk serialization.
- Region file access.
- World saving.
- Compression overhead.
- Disk I/O scheduling.
- Write batching.
- Backup and shutdown behavior.

### Network performance

- Packet serialization.
- Compression.
- Buffer allocation.
- Entity tracking.
- Chunk transmission.
- Connection handling.
- Event-loop utilization.

Use profiling evidence to select optimization targets.

Do not optimize code solely because it appears inefficient.

## 15. Optimization mod compatibility

Investigate the current Minecraft 26.3 versions and compatibility of relevant optimization projects, including:

- Lithium.
- FerriteCore.
- Krypton.
- Alternate Current.
- ServerCore.
- VMP.
- ScalableLux.
- C2ME.
- C2ME OpenCL.
- Moonrise.
- Chunky.
- spark.

For every project, verify:

- Minecraft version support.
- Fabric or NeoForge support.
- License.
- Current maintenance status.
- Server-side requirements.
- Dependency requirements.
- Mixin conflicts.
- Compatibility with Arclight's Paper implementation.
- Compatibility with other optimization mods.
- Demonstrated performance benefits.
- Known stability issues.

Do not assume that a mod works on Arclight simply because it supports Fabric.

Specifically investigate conflicts between different chunk-processing, lighting and scheduling implementations.

Prefer compatibility with existing well-maintained performance mods over duplicating their functionality.

Only incorporate external code when its license permits it and doing so provides a clear maintenance or technical advantage.

Maintain a public compatibility matrix.

Classify compatibility as:

- Verified compatible.
- Compatible with restrictions.
- Experimental.
- Known incompatible.
- Untested.

Never mark an untested combination as verified.

## 16. GPU acceleration architecture

GPU acceleration is an important long-term objective, but must remain optional.

Do not treat VRAM as a direct replacement for the Java heap.

Instead, investigate moving suitable computation and its associated data into GPU memory.

Potential GPU workloads include:

- Terrain noise calculations.
- Density function evaluation.
- Batch terrain generation.
- Selected biome calculations.
- Selected lighting computations.
- Large parallel numerical workloads.
- Temporary generation buffers.
- Reusable GPU-side terrain data.

Keep the following on the CPU unless substantial research demonstrates a safe and worthwhile alternative:

- Plugin execution.
- Bukkit event dispatch.
- General entity ticking.
- Inventory management.
- Redstone scheduling.
- World state mutation.
- Arbitrary Java object storage.
- Most gameplay logic.

Avoid introducing GPU dependencies into the core server startup path.

A CPU-only machine must be able to run the server without installing GPU drivers or GPU compute libraries.

## 17. GPU backend investigation

Evaluate appropriate compute technologies.

Potential backends:

- OpenCL.
- Vulkan Compute.
- CUDA.
- Other maintained cross-platform compute APIs.

Initially prioritize OpenCL because cross-vendor hardware support is desirable.

However, select the final backend based on:

- Actual hardware support.
- Driver reliability.
- Java interoperability.
- Licensing.
- Runtime overhead.
- Memory transfer performance.
- Maintainability.
- Kernel compilation requirements.
- Numerical accuracy.
- Headless operation.

Investigate C2ME's OpenCL module as an existing implementation.

Determine whether it can operate with the targeted Arclight branch and Paper-derived chunk infrastructure.

Do not blindly integrate incompatible chunk-processing systems.

If an independent acceleration module is more appropriate, begin with a small proof of concept that does not modify authoritative world state.

## 18. GPU memory management

Design explicit and bounded VRAM management.

The implementation should eventually support:

- GPU device discovery.
- Capability detection.
- Configurable GPU device selection.
- VRAM budget enforcement.
- Buffer allocation and reuse.
- Bounded caches.
- Batch processing.
- Efficient CPU-to-GPU transfers.
- Efficient GPU-to-CPU transfers.
- Resource cleanup.
- Device error handling.
- GPU allocation failure handling.
- CPU fallback.
- Graceful shutdown.

Investigate the effects of integrated GPUs and unified memory architectures separately.

Never assume all reported GPU memory is available for exclusive server use.

Do not use unbounded VRAM allocation.

Avoid unnecessary memory transfers that could eliminate the performance benefit.

Do not retain GPU resources indefinitely when there is no useful workload.

## 19. GPU correctness requirements

GPU acceleration must not compromise world integrity.

Ensure:

- Deterministic generation for supported seeds and settings.
- Compatibility with supported dimensions.
- Correct handling of negative coordinates.
- Correct chunk boundaries.
- Correct biome transitions.
- Consistency with CPU-generated terrain.
- Compatibility with supported world-generation mods and datapacks.
- Safe handling of failed or interrupted computations.

Compare CPU and GPU results using automated tests.

Do not assume floating-point calculations are identical across GPU vendors.

Investigate differences in precision, rounding and compiler behavior.

If numerical differences could alter generated terrain, disable the accelerated path until an appropriate solution exists.

Do not allow partially computed or invalid GPU results to mutate the world.

CPU fallback must occur before authoritative state is committed.

Experimental GPU acceleration must be disabled by default until sufficient validation has been completed.

## 20. GPU scheduling and energy efficiency

A faster GPU workload does not necessarily mean lower total resource consumption.

Design GPU scheduling around actual benefits.

Investigate:

- Minimum useful batch size.
- Kernel launch overhead.
- Data transfer overhead.
- GPU idle power consumption.
- GPU utilization.
- Thermal behavior.
- CPU utilization reduction.
- Total system energy consumption.
- Impact on server tick latency.

Avoid sending small workloads to the GPU when CPU execution would be faster or more efficient.

Use bounded scheduling queues and backpressure.

Prioritize responsive server ticks over maximum background generation throughput.

Do not keep the GPU unnecessarily active when no suitable workload exists.

## 21. Configuration system

Reuse the existing Arclight configuration system where practical.

Introduce fork-specific settings through a clear, versioned configuration mechanism.

Potential settings:

- Performance optimization enablement.
- Maximum background worker threads.
- Chunk generation concurrency.
- Memory cache limits.
- Experimental feature flags.
- GPU enablement.
- GPU backend.
- GPU device.
- Maximum VRAM allocation.
- GPU workload batch size.
- CPU fallback.
- Performance monitoring.

Configuration requirements:

- Safe defaults.
- Validation of invalid values.
- Clear comments.
- Documented units.
- Reasonable limits.
- Backward compatibility.
- Configuration migration when required.
- Useful errors.
- No silent configuration failures.

Avoid introducing settings that have no implemented behavior.

Clearly distinguish stable and experimental options.

Provide sensible recommendations for low-memory systems.

## 22. Multithreading and concurrency

Do not indiscriminately move Minecraft operations onto background threads.

Arclight plugins and Minecraft internals may assume that world access occurs on the main server thread.

Respect:

- Bukkit scheduler semantics.
- Plugin thread-safety requirements.
- Minecraft world access rules.
- Mod lifecycle requirements.
- Chunk lifecycle dependencies.
- Event dispatch ordering.
- World save consistency.

Only parallelize workloads whose inputs, outputs and ownership boundaries are understood.

Prefer:

- Bounded worker pools.
- Immutable snapshots.
- Explicit task ownership.
- Safe synchronization.
- Backpressure.
- Cancellation.
- Timeouts.
- Deterministic result application.

Avoid:

- Unbounded thread creation.
- Unbounded asynchronous tasks.
- Blocking the main thread unnecessarily.
- Unsafe asynchronous world mutation.
- Deadlocks.
- Race conditions.
- Duplicate chunk generation.
- Unsafe plugin callbacks.

Preserve the semantics of existing APIs.

## 23. Testing strategy

Build a comprehensive but maintainable testing strategy.

### Unit tests

Test isolated functionality such as:

- Configuration validation.
- Resource budget calculations.
- Cache behavior.
- Scheduling logic.
- GPU device selection.
- Error handling.
- CPU fallback.
- Version parsing.

### Integration tests

Test:

- Server startup.
- Server shutdown.
- World creation.
- World loading and saving.
- Plugin loading.
- Mod loading.
- Plugin event behavior.
- Chunk generation.
- Chunk serialization.
- Player connections where feasible.
- Configuration migrations.

### Regression tests

Add focused regression tests for confirmed bugs.

Include tests for:

- Crashes.
- Memory leaks.
- Race conditions.
- Data corruption.
- Compatibility failures.
- Performance regressions.
- Incorrect GPU output.

### Compatibility tests

Maintain reproducible test environments for:

- Unmodified Arclight.
- PROJECT_NAME without additional plugins or mods.
- Representative Bukkit plugins.
- Representative Paper plugins.
- Representative Fabric mods.
- Supported performance mod combinations.
- GPU-enabled and CPU-only configurations.

Use legally distributable test fixtures.

Keep tests deterministic.

Avoid fragile timing-based assertions.

Use isolated temporary worlds instead of production server data.

## 24. Performance benchmarking

Establish a reproducible benchmarking suite before introducing significant optimizations.

Compare the fork against the exact upstream Arclight version used as its foundation.

Where appropriate, also compare against:

- Vanilla Minecraft.
- Paper.
- Fabric with verified optimization mods.
- Other relevant server distributions.

Clearly disclose differences in supported features, configuration and workload.

Measure:

- TPS.
- Mean MSPT.
- Median MSPT.
- 95th-percentile MSPT.
- 99th-percentile MSPT.
- Maximum tick latency.
- CPU usage.
- Java heap usage.
- Total process memory.
- Native memory usage.
- Garbage collection frequency.
- Garbage collection pause durations.
- Allocation rate.
- Chunk generation throughput.
- Chunk loading throughput.
- Disk read/write activity.
- Network throughput.
- VRAM usage.
- GPU utilization.
- GPU transfer overhead.
- Total system power consumption where measurable.

Use consistent:

- Minecraft versions.
- World seeds.
- Server settings.
- Hardware.
- Java versions.
- Plugin and mod combinations.
- Benchmark durations.
- Warmup periods.
- Player workloads.

Run multiple trials.

Include scenarios for:

- Idle server.
- Player exploration.
- Chunk pregeneration.
- Multiple separated players.
- Entity-heavy workloads.
- Redstone-heavy workloads.
- Plugin-heavy workloads.
- Mod-heavy workloads.
- Low-memory operation.
- GPU-enabled operation.
- CPU fallback.

Publish benchmark methodology and raw results where appropriate.

Do not present performance claims without supporting measurements.

## 25. Documentation structure

Create professional, accurate documentation alongside development.

Maintain the following root files where appropriate:

- `README.md`
- `AGENTS.md`
- `LICENSE`
- `NOTICE.md`
- `CONTRIBUTING.md`
- `CODE_OF_CONDUCT.md`
- `SECURITY.md`
- `CHANGELOG.md`
- `ROADMAP.md`
- `SUPPORT.md`

Preserve existing upstream files where they remain applicable.

Adapt existing documentation instead of unnecessarily replacing it.

Suggested documentation structure:

- `docs/index.md`
- `docs/getting-started.md`
- `docs/installation.md`
- `docs/updating.md`
- `docs/configuration.md`
- `docs/performance.md`
- `docs/hardware-requirements.md`
- `docs/gpu-acceleration.md`
- `docs/troubleshooting.md`
- `docs/compatibility/plugins.md`
- `docs/compatibility/mods.md`
- `docs/compatibility/performance-mods.md`
- `docs/development/setup.md`
- `docs/development/building.md`
- `docs/development/architecture.md`
- `docs/development/testing.md`
- `docs/development/benchmarking.md`
- `docs/development/upstream-sync.md`
- `docs/development/releasing.md`
- `docs/development/decisions/`

Only create documentation that has meaningful content.

Clearly mark planned functionality as planned.

Do not write documentation that implies an unimplemented feature already exists.

## 26. README requirements

The README is the main public entry point.

Include:

- Project name.
- Concise project description.
- Current development status.
- Supported Minecraft versions.
- Supported mod loaders.
- Supported plugin APIs.
- Java requirements.
- Installation instructions.
- Download links.
- Configuration information.
- Performance objectives.
- Compatibility limitations.
- GPU acceleration status.
- Documentation links.
- Contribution instructions.
- Issue reporting instructions.
- Security reporting instructions.
- License information.
- Upstream attribution.

Add meaningful GitHub badges only when their corresponding workflows or resources actually exist.

Potential badges:

- Build status.
- Latest release.
- Minecraft version.
- Java version.
- License.

Do not use fabricated benchmarks, misleading badges or unsupported performance claims.

## 27. Architecture documentation

Maintain technical documentation explaining:

- Server architecture.
- Upstream Arclight integration.
- Gradle modules.
- Module dependency boundaries.
- Plugin loading.
- Mod loading.
- Mixin integration.
- Minecraft mappings and remapping.
- Tick processing.
- Chunk lifecycle.
- Thread ownership.
- Configuration loading.
- Performance modules.
- GPU compute integration.
- Resource management.
- Error handling.

Include diagrams when they improve understanding.

Use Mermaid diagrams where supported by GitHub documentation.

Maintain Architecture Decision Records for significant decisions.

Document:

- Context.
- Decision.
- Alternatives considered.
- Trade-offs.
- Consequences.
- Relevant implementation references.

Potential initial ADRs:

- Why Arclight is the upstream foundation.
- Why Fabric is the initial mod loader.
- Why upstream compatibility is prioritized.
- Why GPU acceleration is optional.
- Why VRAM is not used as a general Java heap.
- Why authoritative world state remains CPU-controlled.

## 28. GitHub repository organization

Configure the repository professionally, subject to available permissions and authorization.

Recommended GitHub features:

- Issues.
- Pull requests.
- Discussions.
- Releases.
- Actions.
- Security reporting.
- Milestones.
- Projects, when useful.
- Dependabot or another appropriate dependency update mechanism.

Create appropriate repository labels.

Suggested labels:

- `bug`
- `enhancement`
- `performance`
- `memory`
- `gpu`
- `compatibility`
- `plugin`
- `mod`
- `fabric`
- `neoforge`
- `documentation`
- `security`
- `upstream`
- `regression`
- `experimental`
- `needs-reproduction`
- `good-first-issue`
- `breaking-change`
- `blocked`

Avoid creating duplicate labels.

Organize development issues into meaningful milestones.

Do not populate the repository with unnecessary placeholder issues.

## 29. GitHub issue templates

Create structured issue templates under `.github/ISSUE_TEMPLATE/`.

Potential templates:

- Bug report.
- Server crash.
- Performance regression.
- Plugin compatibility issue.
- Mod compatibility issue.
- GPU compatibility issue.
- Feature request.

Request relevant information, such as:

- PROJECT_NAME version.
- Minecraft version.
- Java version.
- Mod loader version.
- Operating system.
- CPU.
- RAM.
- GPU and VRAM.
- Relevant plugins.
- Relevant mods.
- Configuration.
- Reproduction steps.
- Expected behavior.
- Actual behavior.
- Relevant logs.
- Crash reports.
- Performance profiles.

Warn users to remove credentials, tokens, private addresses and other sensitive information from attachments.

Avoid requesting unnecessary private information.

Provide separate instructions for reporting security vulnerabilities.

## 30. Pull request template

Create `.github/PULL_REQUEST_TEMPLATE.md`.

Require contributors to explain:

- Purpose of the change.
- Problem being solved.
- Implementation approach.
- Related issues.
- Compatibility impact.
- Performance impact.
- Testing performed.
- Documentation changes.
- Potential breaking changes.
- Known limitations.

Include a review checklist covering:

- Focused implementation.
- Successful relevant tests.
- No unrelated modifications.
- No committed secrets.
- Preserved upstream compatibility.
- Correct documentation.
- Appropriate licensing.

Performance-related pull requests should include benchmark evidence when relevant.

## 31. GitHub branch protection

Where supported and authorized, configure appropriate rulesets or branch protection for important branches.

Recommended protections:

- Require successful CI checks.
- Require pull request review where practical.
- Block force pushes.
- Prevent accidental branch deletion.
- Require resolved review conversations.
- Restrict release publishing.
- Protect release tags when supported.

Do not configure rules that permanently lock out the repository owner.

For a solo-maintainer project, choose practical protection requirements that do not prevent normal maintenance.

Document required settings when they cannot be configured automatically.

Do not invent CODEOWNERS entries for nonexistent users or teams.

## 32. GitHub Actions CI

Inspect and reuse existing upstream workflows where appropriate.

Create or adapt workflows for:

### Continuous integration

Run on relevant pull requests and pushes.

Include:

- Gradle wrapper validation.
- Java toolchain setup.
- Dependency restoration.
- Compilation.
- Relevant automated tests.
- Formatting or lint checks supported by the repository.
- Packaging.
- Artifact validation.

### Compatibility testing

Where feasible, include:

- Linux.
- Windows.
- Supported Java versions.
- Supported mod loaders.
- CPU-only execution.
- Representative compatibility tests.

Avoid unnecessarily large build matrices.

### Security checks

Investigate:

- Dependency vulnerability scanning.
- CodeQL where available.
- Secret scanning.
- Dependency review.
- Software bill of materials generation.

### Documentation checks

Validate:

- Documentation build.
- Internal links.
- Configuration examples where practical.
- Documentation formatting if the project uses a formatter.

Use workflow names and job names that are clear and stable.

## 33. CI/CD security

Follow secure GitHub Actions practices.

- Use least-privilege workflow permissions.
- Prefer read-only default permissions.
- Grant release-writing permission only to publishing jobs.
- Pin external actions to verified commit SHAs where practical.
- Never expose secrets to untrusted pull request code.
- Do not execute untrusted PR code through privileged `pull_request_target` workflows.
- Do not interpolate untrusted issue or PR content directly into shell commands.
- Validate workflow inputs.
- Validate artifact paths.
- Avoid downloading executables from untrusted sources.
- Avoid mutable release dependencies.
- Use explicit workflow timeouts.
- Prevent unnecessary concurrent release jobs.
- Avoid persistent plaintext credentials.

Use GitHub's built-in token when sufficient.

Do not introduce personal access tokens unnecessarily.

Do not reuse upstream secrets or assume they are available in the fork.

## 34. Automated build artifacts

Produce clearly identified distributable artifacts.

Suggested naming convention:

`PROJECT_NAME-mc26.3-fabric-0.1.0-alpha.1.jar`

Where relevant, provide equivalent NeoForge artifacts once that loader is officially supported.

Each release should contain appropriate assets such as:

- Server bootstrap or distribution JAR.
- SHA-256 checksums.
- Build metadata.
- License notices.
- Software bill of materials when practical.
- Corresponding source access.
- Release notes.

Embed or expose:

- Project version.
- Minecraft version.
- Mod loader version.
- Fork commit SHA.
- Upstream commit SHA.
- Build identifier.
- Release channel.

Avoid embedding timestamps or environment-specific paths when they unnecessarily prevent reproducibility.

Verify that release artifacts can actually start the supported server in an isolated environment, subject to EULA requirements.

## 35. Versioning strategy

Use Semantic Versioning for PROJECT_NAME itself.

Track the Minecraft version separately.

Suggested versions:

- `0.1.0-alpha.1`
- `0.1.0-alpha.2`
- `0.1.0-beta.1`
- `0.1.0-rc.1`
- `0.1.0`
- `0.1.1`
- `0.2.0`
- `1.0.0`

Use Git tags such as:

- `v0.1.0-alpha.1`
- `v0.1.0-beta.1`
- `v0.1.0`
- `v1.0.0`

Keep Minecraft compatibility visible in filenames and release notes.

Define versioning rules for configuration and public APIs.

Do not reuse an existing release version for changed artifacts.

Do not modify published release binaries without transparent, versioned correction.

Only introduce a stable public API commitment when the project is ready to maintain it.

## 36. Release channels

Provide clearly differentiated release channels.

### Nightly

- Built from selected development commits.
- Intended for testing.
- Not guaranteed stable.
- Retained according to a documented artifact retention policy.

### Alpha

- Early development.
- Features may be incomplete.
- Significant compatibility limitations may exist.

### Beta

- Core functionality is available.
- Broader compatibility testing is underway.

### Release candidate

- Intended to become stable if no significant problems are discovered.

### Stable

- Meets documented quality and compatibility requirements.
- Has passed the required release checks.
- Includes known limitations and upgrade guidance.

Do not mark an experimental upstream foundation or unverified GPU feature as production-ready.

## 37. GitHub release automation

Create a secure release process using GitHub Actions.

A release workflow should:

1. Identify an authorized release tag.
2. Validate the version format.
3. Verify that the tag matches project metadata.
4. Validate the target branch or commit.
5. Check out the exact release commit.
6. Build using the pinned toolchain.
7. Run required tests.
8. Validate generated artifacts.
9. Generate checksums.
10. Generate build metadata.
11. Generate or retrieve release notes.
12. Create a draft GitHub Release.
13. Upload verified artifacts.
14. Mark prereleases appropriately.
15. Publish only after the required approval.

Do not automatically publish a stable release from an arbitrary push to `main`.

Do not overwrite existing release assets silently.

Make release publishing idempotent and safe to retry.

If release signing or GitHub artifact attestations are introduced, document the verification process.

Keep the initial release workflow simple enough to maintain.

## 38. Release notes and changelog

Maintain a human-readable changelog following the principles of Keep a Changelog.

Organize changes into:

- Added.
- Changed.
- Fixed.
- Performance.
- Compatibility.
- Security.
- Deprecated.
- Removed.

Each GitHub release should include:

- Project version.
- Minecraft version.
- Supported mod loaders.
- Required Java version.
- Upstream baseline.
- Major improvements.
- Bug fixes.
- Compatibility changes.
- Experimental features.
- Known issues.
- Upgrade instructions.
- Downloadable artifacts.
- Verification information.

Automatically generated commit summaries may assist release preparation, but review them before publishing.

Avoid presenting routine dependency updates as major performance improvements.

## 39. Documentation website

Initially use Markdown documentation hosted in the GitHub repository.

When sufficient documentation exists, evaluate publishing it through GitHub Pages.

Potential documentation frameworks:

- MkDocs.
- Material for MkDocs.
- Docusaurus.
- Another suitable maintained static documentation framework.

Prefer a lightweight solution that fits the existing project.

The website should eventually include:

- Home.
- Downloads.
- Installation.
- Configuration.
- Performance tuning.
- GPU acceleration.
- Compatibility.
- Troubleshooting.
- Development.
- Contributing.
- Release history.

Link downloads to official GitHub Releases.

Ensure documentation reflects the selected server version where practical.

Do not introduce a separate website infrastructure before it provides meaningful value.

## 40. Security and operational reliability

Treat all server inputs as potentially untrusted.

Preserve Minecraft authentication and authorization behavior.

Do not weaken:

- Online-mode authentication.
- Permission checks.
- Network validation.
- Plugin permission enforcement.
- TLS verification.
- Dependency integrity.
- File access protections.

Consider:

- Malformed packets.
- Malicious configuration.
- Resource exhaustion.
- Path traversal.
- Decompression bombs.
- Excessive asynchronous tasks.
- Invalid world data.
- Unsafe plugin or mod interactions.
- Native GPU library failures.

Remember that installed plugins and mods may execute arbitrary code with server-process privileges.

Do not imply they are sandboxed unless an actual security boundary exists.

Document secure server administration practices.

Maintain a SECURITY.md containing a responsible vulnerability reporting process.

## 41. Logging and observability

Integrate with the existing logging framework.

Provide useful diagnostics for:

- Startup.
- Version information.
- Configuration validation.
- Plugin loading.
- Mod loading.
- Performance module initialization.
- GPU device detection.
- GPU capability checks.
- GPU fallback.
- Resource exhaustion.
- Shutdown.

Avoid logging sensitive configuration.

Avoid excessive logging inside hot paths.

Where appropriate, expose metrics for:

- TPS.
- MSPT.
- Heap usage.
- Process memory.
- CPU usage.
- Chunk generation.
- Worker queues.
- GPU utilization.
- VRAM allocation.
- GPU fallback counts.

Do not introduce mandatory external telemetry.

Any optional telemetry must be transparent, documented and explicitly configurable.

## 42. Low-resource deployment

Provide practical deployment documentation for:

- Linux servers.
- Windows servers.
- Small home servers.
- Dedicated servers.
- Virtual machines.
- Systems without GPUs.
- Systems with dedicated GPUs.
- Systems with integrated GPUs.

Document:

- Java installation.
- Server startup commands.
- Heap sizing.
- Native memory considerations.
- Worker thread configuration.
- Storage requirements.
- GPU driver requirements.
- GPU backend installation.
- Backup procedures.
- Update procedures.
- Shutdown procedures.

Investigate optional support for:

- Docker.
- Docker Compose.
- systemd.
- Existing Minecraft hosting panels.

Do not require containers for ordinary server installation.

Do not recommend arbitrary JVM flags without explaining their purpose and testing their effects.

Never claim a specific RAM requirement without identifying the tested workload.

## 43. Development roadmap

### Milestone 0 — Research and baseline

- Verify Arclight 26.3 support.
- Identify the correct upstream commit.
- Inspect architecture.
- Verify Java and Gradle requirements.
- Build unmodified upstream.
- Identify known limitations.
- Record baseline measurements where feasible.

### Milestone 1 — Project foundation

- Establish GitHub fork.
- Configure remotes.
- Establish branching conventions.
- Add independent branding.
- Preserve licensing.
- Create foundational documentation.
- Establish CI.
- Add issue templates.
- Add pull request template.
- Prepare release automation.

### Milestone 2 — Initial alpha

- Produce working Fabric server distribution.
- Verify basic mod loading.
- Verify basic plugin loading.
- Verify startup and shutdown.
- Verify world creation and saving.
- Produce validated release artifacts.
- Prepare `v0.1.0-alpha.1`.

### Milestone 3 — Performance baseline

- Add benchmark methodology.
- Collect CPU and RAM measurements.
- Investigate optimization mod compatibility.
- Identify bottlenecks.
- Establish performance regression tests.

### Milestone 4 — CPU and memory optimization

- Implement verified allocation improvements.
- Investigate cache efficiency.
- Improve worker management.
- Optimize measured bottlenecks.
- Verify compatibility and world integrity.

### Milestone 5 — GPU research

- Evaluate compute backends.
- Investigate C2ME OpenCL.
- Investigate upstream chunk architecture.
- Implement isolated hardware capability detection.
- Develop numerical proof-of-concept workloads.
- Benchmark CPU versus GPU.

### Milestone 6 — Experimental GPU acceleration

- Integrate an appropriately scoped GPU workload.
- Implement bounded VRAM allocation.
- Add CPU fallback.
- Verify deterministic output.
- Test supported GPU hardware.
- Document limitations.

### Milestone 7 — Beta

- Expand compatibility testing.
- Address regressions.
- Improve configuration and documentation.
- Establish upgrade procedures.
- Publish reproducible benchmarks.

### Milestone 8 — Stable release

- Resolve release-blocking issues.
- Verify world integrity.
- Verify documented compatibility.
- Complete security review.
- Validate release artifacts.
- Publish stable documentation.
- Prepare stable GitHub Release.

Do not skip foundational milestones to begin speculative GPU optimization.

## 44. Initial acceptance criteria

The initial project foundation is complete when:

- The fork preserves upstream history and attribution.
- The correct Minecraft 26.3 baseline is identified.
- The upstream branch and commit are recorded.
- The project builds successfully or blockers are precisely documented.
- The project has an independent identity.
- Licensing requirements are preserved.
- Git remotes and branch strategy are documented.
- Foundational documentation exists.
- GitHub workflows are configured appropriately.
- Issue and pull request templates exist.
- Release versioning is documented.
- Release artifact naming is defined.
- The initial server artifact is validated where possible.
- Compatibility limitations are documented.
- The roadmap distinguishes implemented features from planned features.
- GPU acceleration is not falsely represented as implemented.
- No unrelated modifications or temporary development files remain.

## 45. Development reporting

After each task, report:

### Summary

Explain what was accomplished.

### Changes

Identify relevant files and implementation changes.

### Technical decisions

Explain important decisions and their trade-offs.

### Verification

List the actual commands and tests executed and their results.

### Performance

Provide measurements when available.

Distinguish measured results from expected improvements.

### Compatibility

Explain any plugin, mod, Minecraft or platform implications.

### Risks and blockers

Identify unresolved problems, assumptions, unavailable credentials, unsupported environments and known limitations.

### Next steps

Identify the next logical development milestone.

Do not hide failures or present incomplete work as finished.

## 46. Your first assignment

Begin with Milestone 0 and Milestone 1.

Do not attempt to implement the entire server, advanced multithreading or GPU acceleration in the first development session.

Perform the following:

1. Inspect the current working directory and Git repository.
2. Read all applicable repository instructions.
3. Verify the official Arclight repository and Minecraft 26.3 development branch.
4. Identify a suitable upstream baseline.
5. Inspect the existing architecture and build system.
6. Determine the correct Java and Gradle requirements.
7. Check whether a GitHub fork already exists.
8. Establish or document the required fork and remote configuration.
9. Preserve existing user changes.
10. Attempt an unmodified upstream build.
11. Record actual build results and blockers.
12. Identify existing documentation and GitHub workflows that can be reused.
13. Prepare the foundational project documentation.
14. Establish versioning, branching and upstream synchronization conventions.
15. Create or adapt issue and pull request templates.
16. Create or adapt CI workflows.
17. Prepare a secure, draft-first release workflow.
18. Define initial release artifact names.
19. Create the initial development roadmap.
20. Document the future performance and GPU architecture.
21. Run available verification checks.
22. Review the final diff.
23. Report all completed work and remaining blockers.

Do not publish releases or push changes without the required authorization.

If repository access, build dependencies or environmental requirements are missing, complete everything that can be safely completed and provide exact instructions for resolving the remaining blockers.

The immediate objective is to establish a clean, reproducible, maintainable foundation for PROJECT_NAME.

The long-term objective is to develop a reliable, resource-efficient hybrid Minecraft server with optional GPU acceleration, while retaining the benefits of the Arclight ecosystem.
