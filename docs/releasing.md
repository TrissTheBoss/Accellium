# Releases

Use Semantic Versioning for Accellium, independently of Minecraft's version. The first candidate is Asterfall, `v0.1.0-alpha.1`. Its distribution filename is `Accellium-mc26.3-fabric-0.1.0-alpha.1.jar`. Upstream internal package names, loader identity and manifests are preserved at this stage. Update `scripts/release-metadata.json` when cutting a new version or integrating a new baseline. Do not reuse a released version.

Nightlies are testing builds. GitHub CI artifacts are retained for seven days. Alpha, beta and release candidates communicate increasing validation coverage. Stable requires verified compatibility, world integrity, supported platforms and release checks. The draft workflow currently accepts alpha, beta and RC versions only.

1. Close the alpha roadmap gates and review [distribution requirements](../NOTICE.md). Run build and smoke checks on clean Linux and Windows environments. Verify boot, clean shutdown, world persistence and representative mod and plugin loading.
2. Verify binary contents and corresponding source, including license notices and pinned Paper source. Review the changelog and draft notes. Configure the `release-draft` environment with a `main` deployment restriction and a reviewer where supported. Protect version tags and require the Linux build on `main`. The Windows job reports failures in Actions. Keep its status check optional for merging while the upstream Windows build issue is investigated.
3. With authorization, create and push the matching version tag at the current reviewed `main` commit. Dispatch **Prepare release draft** on `main` with that tag before `main` advances. The workflow verifies the tag, exact commit, loader catalog, wrapper version and Paper pin, then builds and validates the Fabric bootstrap in a read-only job. The packaging script requires Python 3.11 or newer. It checks every nested JAR for CRC failures and duplicate paths, matches the reviewed nested JAR inventory, and rejects unexpected entries in Minecraft namespaces. Review the inventory in `scripts/package-fabric.py` when a bundled dependency changes.
4. The restricted publishing job creates or resumes a prerelease draft. It compares existing assets byte-for-byte before skipping or refuses a conflicting upload. If an upload failed, rerun the publishing job using the existing build artifact. If rebuilding produced different bytes, review the draft manually before replacing anything.
5. Inspect SHA-256, metadata, notices, source availability, the final artifact and notes. Confirm the three versioned dependency license assets match the bundled Gson, Fabric Permissions API and JLine versions. Add any required corresponding-source or notice assets and describe known issues and upgrade instructions. Publish the draft manually after approval.

Verify the downloaded JAR against `SHA256SUMS` using `sha256sum -c SHA256SUMS` on Linux or compare `Get-FileHash -Algorithm SHA256 <jar>` to the recorded hash on Windows. The build metadata records the fork commit, upstream commit, toolchain, loader versions and run ID. It links the exact source commit to retrieve the matching checkout.

Use the full commit from `build-metadata.json` to retrieve the matching checkout, then initialize the pinned Paper sources.

```sh
git clone https://github.com/TrissTheBoss/Accellium.git
cd Accellium
git checkout --detach <commit-from-build-metadata>
git submodule update --init --recursive
git rev-parse HEAD
git submodule status --recursive
```

Compare the two revisions with `commit` and `paper_commit` in the build metadata. Use the Gradle wrapper in that checkout and the build commands in the [development guide](development.md).
