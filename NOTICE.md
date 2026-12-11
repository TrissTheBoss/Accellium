# Attribution and distribution

Accellium is derived from Arclight by IzzelAliz and Arclight contributors. Preserve upstream Git history, copyright headers, and the upstream [GPL-3.0 license](LICENSE). Paper is maintained by PaperMC and contributors. Preserve the license and notices from the pinned Paper sources and each bundled dependency.

Before distributing an Accellium binary, inspect the outer and embedded JARs, verify third-party redistribution terms, and include all applicable license texts and notices. Make complete corresponding source available for the exact build, including build scripts, patches and any required pinned source dependencies. A source link alone does not establish that the linked contents are complete.

Retain the upstream bootstrap and installer approach. Review package contents to exclude proprietary Minecraft binaries and assets. The administrator reviews and accepts the EULA for their own test or production instance. [Minecraft EULA](https://www.minecraft.net/en-us/eula) · [Minecraft Usage Guidelines](https://www.minecraft.net/en-us/usage-guidelines)

## Local archive review

- The Windows-built Fabric bootstrap with SHA-256 `03afadbd4dbc5cb99cceefc5439cdf9fceeb50072b6dc22781a96247a3e2b4e7` passed recursive Python `ZipFile.testzip()` checks. The outer archive had 63 entries. Its embedded `common.jar` and `gson.jar` had 7,582 and 238 entries respectively. The Fabric Permissions API 0.7.0 JAR inside `common.jar` had 16 entries. None of the four archives had duplicate paths.
- The archive inventory found no bundled Minecraft server JAR or `net/minecraft/` class entries. The Minecraft data namespace contains Paper's datapack metadata and `data/paper/chat_type/raw.json` from the pinned Paper sources. The runtime installer retrieves the Minecraft server separately. See the [Minecraft EULA](https://www.minecraft.net/en-us/eula) for distribution terms.
- `common.jar` contains Paper and Paper server notices and `META-INF/LICENSE.txt` and `META-INF/NOTICE.txt`. The embedded Gson 2.10.1 and Fabric Permissions API 0.7.0 JARs contained no license or notice files under conventional names. Release staging includes the tagged upstream license files for these dependencies. Update the versioned files and the staging list together when a bundled dependency changes.

| Bundled dependency | License | Upstream text |
| --- | --- | --- |
| Gson 2.10.1 | Apache-2.0 | [Tagged LICENSE](https://github.com/google/gson/blob/gson-parent-2.10.1/LICENSE) |
| Fabric Permissions API 0.7.0 | MIT | [Tagged LICENSE.txt](https://github.com/lucko/fabric-permissions-api/blob/v0.7.0/LICENSE.txt) |
| JLine 3.30.4 | BSD-3-Clause | [Tagged LICENSE.txt](https://github.com/jline/jline3/blob/jline-3.30.4/LICENSE.txt) |

A local WSL 2 staging run verified the bootstrap checksum, compared all three staged license files byte-for-byte, and passed `bash -n` on the draft upload script.

- Git records Paper at `cd1c3b630424e7db58eeaf48d70be0c1f97d1383`. Both local `HEAD` and the cached `origin/HEAD` point to the Arclight baseline `cd5daf14e09de73358321f3b9f340b2ea75dea49`. The tested JAR was built with the local, uncommitted Windows source-preparation fix. A link to that baseline alone omits the fix. For the release build, use a reviewed source revision and verify that the exact source, build scripts, patches and pinned Paper checkout can be retrieved. See [GPL-3.0, section 6](LICENSE).
