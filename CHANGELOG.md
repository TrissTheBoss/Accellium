# Changelog

## 0.1.0-alpha.3

### Changed

- Reduced allocation in Fabric single-value chunk palettes, natural spawning and inventory viewer handling on chunk unload.
- Added opt-in CPU experiments, chunk scheduling diagnostics and an OpenCL terrain verifier. The OpenCL verifier is disabled by default and the CPU remains authoritative.

### Validation

- Preserved the Minecraft 26.3, Fabric Loader 0.20.1, Fabric API 0.165.2+26.3 and Java 25 baseline.
- See the [roadmap](ROADMAP.md) and [benchmark report](docs/benchmark.md) for compatibility fixtures, scoped measurements and open limits.

## 0.1.0-alpha.2 and earlier

### Added

- Asterfall build codename in the startup banner and release metadata.

- Accellium foundation documentation, contribution templates, and GitHub Actions for builds and draft releases.
- Provenance and verification instructions for the Minecraft 26.3 Fabric target.

### Fixed

- The Minecraft F3 debug screen shows Accellium Asterfall as the server brand.
- Paper source preparation on Windows handles non-POSIX permissions and CRLF patch checkouts.
