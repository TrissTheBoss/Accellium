# Accellium

<p align="center">
  <img src="logo.png" alt="Accellium Logo" width="30%" />
</p>

Accellium is an independent fork project based on [Arclight](https://github.com/IzzelAliz/Arclight), targeting a hybrid Minecraft Java Edition 26.3 server for Fabric mods and Bukkit, Spigot and compatible Paper plugins. Accellium has no affiliation with Arclight, Mojang, Microsoft or PaperMC.

**Asterfall** is the experimental Accellium build for Minecraft 26.3 on Fabric. The primary build branch is `main`. The Fabric bootstrap passed isolated startup, save and restart checks on Windows and Ubuntu under WSL 2, using one Fabric mod fixture and one Bukkit plugin fixture. A fresh dependency download also passed on Ubuntu under WSL 2. Broader compatibility testing is pending. Java 25 is required, and Fabric is the initial distribution target. Linux and Windows are initial verification targets. Forge and NeoForge are outside the initial support scope.

- **[Download Asterfall alpha builds](https://github.com/TrissTheBoss/Accellium/releases)**
- [Development setup and upstream baseline](docs/development.md)
- [Roadmap and compatibility](ROADMAP.md)
- [Release procedure](docs/releasing.md)
- [Contributing](CONTRIBUTING.md) and [security reporting](SECURITY.md)

Versioned alpha downloads, checksums and release notes are available on the Releases page. For an isolated local build and startup, follow the development guide. The initial server uses upstream configuration and startup behavior. Lower CPU and memory usage are project objectives. GPU acceleration is planned.

Licensed under [GPL-3.0](LICENSE). See [NOTICE.md](NOTICE.md) for attribution and distribution requirements.
