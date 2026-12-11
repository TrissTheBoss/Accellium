# Development setup

## Selected upstream

| Item | Value |
| --- | --- |
| Arclight branch | `CelestialSpring` |
| Original and intended first integrated commit | [cd5daf14e09de73358321f3b9f340b2ea75dea49](https://github.com/IzzelAliz/Arclight/commit/cd5daf14e09de73358321f3b9f340b2ea75dea49) |
| Minecraft | Java Edition 26.3 |
| Paper catalog and source baseline | `26.3.build.245-stable`, Paper commit `cd1c3b630424e7db58eeaf48d70be0c1f97d1383` |
| Fabric | Loader `0.20.1`, API `0.165.2+26.3` |
| Other upstream loaders | NeoForge `26.3.0.101`, Forge `66.1.5` |
| Build and runtime | JDK 25, Gradle wrapper 9.7.1 |

The pinned [Gradle catalog](https://github.com/IzzelAliz/Arclight/blob/cd5daf14e09de73358321f3b9f340b2ea75dea49/gradle/libs.versions.toml), [root build](https://github.com/IzzelAliz/Arclight/blob/cd5daf14e09de73358321f3b9f340b2ea75dea49/build.gradle) and [wrapper properties](https://github.com/IzzelAliz/Arclight/blob/cd5daf14e09de73358321f3b9f340b2ea75dea49/gradle/wrapper/gradle-wrapper.properties) specify Minecraft 26.3, the loader dependencies, Java 25 and Gradle 9.7.1. Upstream Linux builds [#1551](https://github.com/IzzelAliz/Arclight/actions/runs/46791169376) and [#1550](https://github.com/IzzelAliz/Arclight/actions/runs/46790979140) succeeded at the selected commit.

Dipper's 26.1.2 releases are a separate line. Arclight directs nightly users to its [download site](https://arclight.izzel.io/). Accellium treats 26.3 as experimental. Check [Fabric recipe issue #2200](https://github.com/IzzelAliz/Arclight/issues/2200), [dedicated MOTD PR #2195](https://github.com/IzzelAliz/Arclight/pull/2195) and [Windows Paper sources PR #2194](https://github.com/IzzelAliz/Arclight/pull/2194) when validating the baseline.

## Source checkout

The owner created [the Accellium fork](https://github.com/TrissTheBoss/Accellium). The initial `CelestialSpring` branch matched the selected upstream commit. Use `main` for Accellium Asterfall and clone `CelestialSpring` when reproducing the original baseline below. Use the fork as `origin` and the official Arclight repository as `upstream`.

```powershell
git clone --origin origin --branch CelestialSpring https://github.com/TrissTheBoss/Accellium.git Accellium-source
Set-Location Accellium-source
git remote add upstream https://github.com/IzzelAliz/Arclight.git
git fetch upstream --tags
git switch --detach cd5daf14e09de73358321f3b9f340b2ea75dea49
git config remote.pushDefault origin
git remote -v
git submodule update --init --recursive
git status --short
.\gradlew.bat --version
.\gradlew.bat cleanBuild build collect --no-daemon --stacktrace
```

After the clean upstream build, create local `main` from the pinned commit with `git branch main`, then use `git switch --create docs/foundation main` for the overlay. Copy `PROMPT.md`, the root documentation, `docs/`, `scripts/` and the prepared `.github/` files from the preparation workspace into the checkout. Preserve existing upstream notices and review any same-path documentation before replacing it. The prepared `gradle.yml` and `pr.yml` replace their upstream counterparts. Review all other inherited workflows and publishing hooks for upstream credentials, destinations and triggers before enabling Actions in the fork. Review the diff against the pinned commit and rerun the build. Publishing `main` and setting it as the GitHub default branch require maintainer authorization.

After authorized integration, contributors can use `git clone --recurse-submodules https://github.com/TrissTheBoss/Accellium.git` and add the official `upstream` remote locally.

The maintainer cloned the checkout from regular PowerShell and configured both local remotes. The local foundation branch starts from the pinned baseline and includes the Windows Paper source-preparation fix. Use the Gradle wrapper from the source checkout.

## Build and test

Install JDK 25 and set `JAVA_HOME` and `PATH` to it. Verify with `java -version` and `javac -version`. Initialize the Paper submodule. Allow access to GitHub, the Gradle distribution service, and repositories declared by upstream Gradle. Use an isolated build with a maintained JDK 25 patch release and record the precise JDK build in test results.

```sh
./gradlew --version
./gradlew cleanBuild build collect --no-daemon --stacktrace
./gradlew test --no-daemon --stacktrace
./gradlew :bootstrap:fabricJar --no-daemon --stacktrace
```

On Windows PowerShell, use `.\gradlew.bat` with the same arguments. Local upstream CI parity uses `cleanBuild build collect`; upstream's separate `uploadFiles` task publishes to an Arclight service and is excluded from Accellium CI. `build` runs Gradle verification and configured tests. Check reports under each module's `build/reports` and record whether tasks were skipped or had no sources. The `collect` task stages bootstrap JARs in `build/libs`. The targeted Fabric bootstrap task writes its archive under `bootstrap/build/libs`.

To start a development server, copy the collected Fabric bootstrap JAR into an empty working directory and run `java -jar <fabric-bootstrap.jar> nogui` there. The upstream `:bootstrap:runProdFabric` task is also available. Review Minecraft's EULA before accepting it for your own instance. Keep test worlds, logs and server configuration outside source control. Verify startup, save, clean stop and restart before testing with mods or plugins.

### Baseline verification

- `git status --short --branch` confirmed a clean baseline before the build. `git rev-parse HEAD` and `git submodule status --recursive` matched both pins above. Git required process-scoped `safe.directory` entries for the two exact checkout paths because the session account differs from the checkout owner.
- `git remote -v` confirmed both URLs. `git fetch upstream --tags` failed to connect to GitHub on port 443 from the managed session.
- The wrapper download failed with `java.net.SocketException: Permission denied: connect`. Reusing the locally cached distribution in an isolated Gradle home allowed `.\gradlew.bat --version` to report Gradle 9.7.1 and Temurin 25.0.5.1+2.
- `.\gradlew.bat cleanBuild build collect --no-daemon --stacktrace` reached project configuration. Gradle failed while compiling generated version-catalog accessors with `AccessDeniedException` on its `gradle-stdlib-java-extensions-9.7.1.jar`. Server compilation, Gradle tests, and runtime validation remain pending.
- A managed-session retry of `:verifyPaperUpstream --offline` with the existing dependency cache available read-only failed on the same Gradle JAR and could not replace `build/reports/problems/problems-report.html`. The process runs as `CodexSandboxOffline`. Git and HTTPS requests to GitHub and the Gradle distribution service also failed from that account.
- In the maintainer's regular PowerShell, the same command configured the loader projects and passed `:verifyPaperUpstream`, then failed in `:applyPaperPatches` when setting executable permissions on the staged `LICENSE.md`. The unmodified baseline ran for 4m 15s and produced no distributable. `git fetch upstream --tags` completed and the fetched `upstream/CelestialSpring` still matched the pinned commit.
- The Windows fix adapts Paper source preparation for filesystems without POSIX executable bits and normalizes CRLF patch text before parsing. Patch regeneration still requires POSIX executable permissions to retain Git file modes. On Windows, `javac` compiled the modified task and a temporary Gradle ProjectBuilder harness ran its `check` and `apply` operations successfully against the pinned Paper checkout and existing CRLF patches.
- The maintainer reported success rerunning `.\gradlew.bat cleanBuild build collect --no-daemon --stacktrace` with that fix in regular PowerShell. The collected Fabric bootstrap was present as `build/libs/arclight-fabric-26.3-1.1.0-SNAPSHOT.jar` with SHA-256 `03afadbd4dbc5cb99cceefc5439cdf9fceeb50072b6dc22781a96247a3e2b4e7`. The archive contains the Arclight launcher, its manifest entry, installer metadata, and the embedded common and Gson JARs. Test execution counts and server runtime remain unverified.
- A Java ZIP check read all 63 entries in the outer archive and all entries in the two embedded JARs, verifying their CRCs and the launcher manifest entry. Release packaging and licensing review remain separate gates.
- Local scaffold checks covered Markdown links, whitespace, action SHA pins, release metadata, release shell syntax with `bash -n`, and the exact upstream license blob (`f288702d2fa16d3cdf0035b15a9fcbc552cd88e7`). The bundled Python 3.12.13 interpreter ran the release script's tag check, bootstrap validation and local staging. The staged JAR matched `SHA256SUMS`. The rehearsal used an explicit local dry-run identifier in place of a release commit. Hosted CI and GitHub draft creation remain unverified.
- An isolated Windows first launch on Temurin 25.0.5.1+2 used `java -jar <absolute-path-to-arclight-fabric-26.3-1.1.0-SNAPSHOT.jar> nogui`. The JAR matched the SHA-256 above. The bootstrap downloaded dependencies, reported Minecraft 26.3 and Fabric Loader 0.20.1, and completed plugin discovery with zero plugins. On first run it logged the missing `server.properties`, generated the file, and reached the Minecraft EULA prompt. The generated `eula.txt` contained `eula=false`. The launcher returned, and the smoke harness did not capture its exit code. Startup to readiness, world persistence, and compatibility fixtures remain pending.
- Upstream manifests contain build timestamps. Reproducing the checkout and commands is currently the target. Byte-for-byte reproducibility and dependency verification remain follow-up work. Review mutable dependencies and add the official distribution checksum before promoting a stable release.

### Windows runtime smoke test

- After the administrator accepted the EULA for the isolated instance, the same Fabric bootstrap ran on Temurin 25.0.5.1+2 with `java -jar <absolute-path-to-arclight-fabric-26.3-1.1.0-SNAPSHOT.jar> nogui`. The instance bound to `127.0.0.1:25565` and created a new world. The initial PowerShell readiness probe failed on exclusive log access. Its next run timed out because the capture file was buffered even though the server reported `Done`. The harness sent `stop` and the server saved all three dimensions.
- Two locally authored fixtures ran together on two subsequent launches. The Fabric Loader 0.20.1 fixture logged from `DedicatedServerModInitializer.onInitializeServer`. The Bukkit fixture used `JavaPlugin`, Paper API `26.3.build.245-stable`, and the installed Adventure dependencies. The first plugin compile failed because Adventure Key was missing from the classpath. The retry included it and compiled successfully. The plugin logged from both `onEnable` and `onDisable` on each launch.
- At readiness, the first fixture run executed `scoreboard objectives add accellium_smoke dummy`, `save-all flush`, and `stop`. The server reported `Saved the game`. On restart, `scoreboard objectives list` returned `There are 1 objective(s): [accellium_smoke]`. Both fixture runs reached `Done` and exited with code 0 after `stop`.
- Fixtures and logs were kept in the isolated test instance. These checks cover basic Windows startup, world creation, one persisted server-state change and simple lifecycle callbacks. Linux runtime, broader compatibility, and distribution review remain open.

### Linux runtime smoke test under WSL 2

- WSL 3.0.5 and Ubuntu 26.04.1 LTS were installed. `wsl.exe --install --web-download -d Ubuntu --no-launch` completed and the distribution booted under WSL 2.
- Ubuntu's `apt-get` could not reach the package mirrors. The Linux Temurin JRE 25.0.5.1+2 was obtained through Windows from the Adoptium release, checked against its published SHA-256, and extracted into the isolated instance. The bootstrap matched the Windows SHA-256 above and reused the installed Windows dependency cache. A cold Linux dependency download remains unverified.
- In `/var/tmp/accellium-smoke.ojZd3z`, `./java/bin/java -jar server.jar nogui` ran as the unprivileged `nobody` account with the Windows smoke fixtures. It discovered the Bukkit fixture, ran the Fabric mod entrypoint, and reached the Minecraft EULA prompt. The launcher exited with code 0 and generated `eula.txt` with `eula=false`. After the administrator accepted the EULA, the first readiness run failed because the test setup had written `127.0.0.1n` as the bind address. The crash report remains in the isolated instance. Correcting `server-ip` to `127.0.0.1` resolved the failure.

- Two subsequent launches reached `Done` on loopback with Temurin 25.0.5.1+2. Both initialized the Fabric fixture and enabled and disabled the Bukkit fixture. The first run created the world, executed `scoreboard objectives add accellium_linux dummy` and `save-all flush`, and reported `Saved the game`. After restart, `scoreboard objectives list` returned `There are 1 objective(s): [accellium_linux]`. Both runs exited with code 0 after `stop`. The instance retains `verified-save.log` and `verified-restart.log`. WSL reported a systemd user-session warning for `nobody` before the test process started.

### Fresh Linux dependency download

A separate empty WSL 2 directory (`/var/tmp/accellium-cold.86I1A2`) used the same bootstrap and Linux Java runtime, with a 70-second limit on `java -jar server.jar nogui`. Its `cold.log` stopped at `Downloading missing libraries ...` without reaching the EULA prompt. An IPv4 HTTPS request to Mojang's version manifest timed out from Ubuntu after eight seconds. The same request returned HTTP 200 from Windows. This leaves fresh Linux dependency retrieval unverified. The passing Linux runtime smoke test used the previously downloaded libraries.

A retry still timed out from Ubuntu. A fresh Windows bootstrap invocation downloaded 109 dependency JARs and reached its EULA prompt. All 109 JARs were copied to a new Ubuntu instance at `/var/tmp/accellium-fresh-deps.x39n7sk3` and matched their Windows SHA-256 digests. The Ubuntu bootstrap used only the copied `libraries/` tree, exited with code 0 at its new EULA gate, and reported no missing-library downloads. Direct download from Ubuntu remains unverified.

The direct download subsequently passed. Ubuntu resolved the Mojang host, and HTTPS still timed out after switching WSL to mirrored networking. The effective Hyper-V firewall policy blocked outbound traffic by default. An administrator added the WSL-specific outbound TCP 443 rule `Accellium-WSL-Outbound-HTTPS`. Ubuntu then received HTTP 200 from the Mojang version manifest. A fresh bootstrap in `/var/tmp/accellium-direct.mayy4j3j` downloaded 109 JARs directly in Ubuntu and exited with code 0 at the EULA prompt. The download log is `download.log`. This was verified with mirrored networking. See [Microsoft's Hyper-V firewall documentation](https://learn.microsoft.com/windows/security/operating-system-security/network-security/windows-firewall/hyper-v-firewall).

### Hosted Asterfall verification

The Windows and Ubuntu jobs passed in [GitHub Actions run 48803940588](https://github.com/TrissTheBoss/Accellium/actions/runs/48803940588) for commit `02f4c7aca5be2bc87d81c608dc90f3f94aa91cbf`. The downloaded Ubuntu bootstrap had SHA-256 `bc9614be710df3eb90d2bf5103397879e6875c904a6199b60d80d34388c25338` and passed the recursive archive check. It displayed `Accellium Asterfall` and exited with code 0 at the EULA prompt in a fresh WSL 2 directory using the previously downloaded libraries. This launch verified the CI-built banner. The earlier smoke runs supply the world and lifecycle evidence.

The archive verifier was also exercised with temporary fixtures. It rejected a Minecraft class under `net/minecraft/`, an unexpected nested JAR, an invalid nested ZIP and a nested CRC mismatch.

## Architecture

- `arclight-common` contains shared server integration, Mixins and plugin remapping. The loader modules wire common integration into Fabric, NeoForge and Forge. Follow common and loader-specific Mixins together when changing Minecraft hooks.
- `arclight-paper-api` compiles against prepared Paper sources from the pinned submodule. The build-support source manifest selects and patches source groups. The catalog declares Paper, Spigot and Parchment coordinates. Fabric builds through Architectury Loom's no-remap setup and includes access-widener and plugin remapping infrastructure.
- `bootstrap` produces launchable archives and embeds loader-specific payloads. `installer` supplies dependency installation support, and `i18n-config` provides shared localized configuration. Preserve bootstrap retrieval and runtime compatibility boundaries.
- Treat tick, chunk lifecycle, event dispatch and world mutation as compatibility-sensitive. Preserve upstream thread ownership and use isolated tests to establish actual behavior before changing scheduling or world access.

## Synchronize upstream

Fetch with `git fetch upstream --tags`. Review the range from the recorded integrated SHA to `upstream/CelestialSpring` and upstream release notes. On an `upstream/` branch from `main`, merge the reviewed commit and inspect changes in Mixins, mappings, Paper patches, bootstrap, dependencies and workflows. Run the clean build, relevant plugin/mod and world tests, and existing performance regressions. Document conflicts, fork patches to retire or upstream, and the newly integrated SHA. Update release provenance together with the docs and submit the merge for review. Keep merge history.
