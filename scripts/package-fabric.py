"""Verify the Arclight Fabric bootstrap and stage Accellium release assets."""

import argparse
import hashlib
from io import BytesIO
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tomllib
from zipfile import BadZipFile, ZipFile


ROOT = Path(__file__).resolve().parents[1]
METADATA = json.loads((ROOT / "scripts/release-metadata.json").read_text(encoding="utf-8"))
RELEASE_VERSION = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)-(alpha|beta|rc)\.[1-9][0-9]*")


def verify_release_source():
    with (ROOT / "gradle/libs.versions.toml").open("rb") as catalog_file:
        versions = tomllib.load(catalog_file)["versions"]
    for key in ("minecraft", "fabric_loader", "fabric_api"):
        if METADATA[key] != versions[key.replace("_", "-")]:
            raise SystemExit(f"Release metadata differs from the Gradle catalog: {key}")
    wrapper = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text(encoding="utf-8")
    if not any(line.startswith("distributionUrl=") and
               line.endswith(f"/gradle-{METADATA['gradle']}-bin.zip")
               for line in wrapper.splitlines()):
        raise SystemExit("Release Gradle version differs from the wrapper")
    subprocess.run(["git", "merge-base", "--is-ancestor", METADATA["upstream_commit"], "HEAD"],
                   cwd=ROOT, check=True)
    paper_commit = subprocess.check_output(["git", "rev-parse", "HEAD:upstream/Paper"],
                                          cwd=ROOT, text=True).strip()
    if paper_commit != METADATA["paper_commit"]:
        raise SystemExit("Release Paper commit differs from the pinned submodule")


def verify_archive(archive, name, nested_jars):
    names = archive.namelist()
    if len(set(names)) != len(names):
        raise SystemExit(f"Duplicate entries in {name}")
    jars = {entry for entry in names if entry.lower().endswith(".jar")}
    if jars != nested_jars.keys():
        raise SystemExit(f"Unexpected nested JAR inventory in {name}: {sorted(jars)}")
    for entry in names:
        if entry.startswith(("net/minecraft/", "assets/minecraft/")) or (
            entry.startswith("data/minecraft/")
            and entry not in {"data/minecraft/", "data/minecraft/datapacks/"}
            and not entry.startswith("data/minecraft/datapacks/paper/")
        ):
            raise SystemExit(f"Unexpected Minecraft entry in {name}: {entry}")
    if corrupt := archive.testzip():
        raise SystemExit(f"Corrupted entry in {name}: {corrupt}")
    for path, children in nested_jars.items():
        with ZipFile(BytesIO(archive.read(path))) as child:
            verify_archive(child, f"{name}!/{path}", children)


def verify_bootstrap(directory):
    candidates = list(directory.glob(f"arclight-fabric-{METADATA['minecraft']}-*.jar"))
    if len(candidates) != 1:
        raise SystemExit(f"Expected one Fabric bootstrap JAR in {directory}, found {len(candidates)}")
    jar = candidates[0]
    nested_jars = {
        "common.jar": {"META-INF/jars/fabric-permissions-api-0.7.0.jar": {}},
        "gson.jar": {},
    }
    try:
        with ZipFile(jar) as archive:
            required = {"META-INF/MANIFEST.MF", "META-INF/installer.json",
                        "io/izzel/arclight/server/Launcher.class"}
            missing = required.difference(archive.namelist())
            if missing:
                raise SystemExit(f"Incomplete Fabric bootstrap: {', '.join(sorted(missing))}")
            manifest = archive.read("META-INF/MANIFEST.MF").splitlines()
            if b"Main-Class: io.izzel.arclight.server.Launcher" not in manifest:
                raise SystemExit("Unexpected Fabric bootstrap launcher")
            verify_archive(archive, jar.name, nested_jars)
    except BadZipFile as error:
        raise SystemExit(f"Invalid ZIP in Fabric bootstrap {jar}: {error}") from error
    print(f"Verified bootstrap structure: {jar}")
    return jar


def stage_release(jar, directory, channel):
    commit = os.environ["GITHUB_SHA"]
    repository = os.environ["GITHUB_REPOSITORY"]
    source = f"https://github.com/{repository}/tree/{commit}"
    metadata = {**METADATA, "commit": commit, "source": source,
                "run_id": os.environ["GITHUB_RUN_ID"], "channel": channel}
    directory.mkdir()
    name = f"Accellium-mc{METADATA['minecraft']}-fabric-{METADATA['version']}.jar"
    staged = directory / name
    shutil.copyfile(jar, staged)
    with staged.open("rb") as binary:
        digest = hashlib.file_digest(binary, "sha256").hexdigest()
    (directory / "SHA256SUMS").write_text(f"{digest}  {name}\n", encoding="utf-8")
    (directory / "build-metadata.json").write_text(
        json.dumps(metadata, indent=2) + "\n", encoding="utf-8"
    )
    for notice in ("LICENSE", "NOTICE.md"):
        shutil.copyfile(ROOT / notice, directory / notice)
    for notice in (
        "LICENSE-gson-2.10.1.txt",
        "LICENSE-fabric-permissions-api-0.7.0.txt",
        "LICENSE-jline-3.30.4.txt",
    ):
        shutil.copyfile(ROOT / "licenses" / notice, directory / notice)
    (directory / "release-notes.md").write_text(
        f"Experimental Accellium {METADATA['codename']} {METADATA['version']} for Minecraft {METADATA['minecraft']}.\n\n"
        f"Fabric Loader {METADATA['fabric_loader']}, Fabric API {METADATA['fabric_api']}, "
        f"Java {METADATA['java']}.\n\n"
        f"Upstream Arclight commit `{METADATA['upstream_commit']}`. "
        f"[Exact source commit]({source}).\n\n"
        "Verify the distribution against SHA256SUMS before use. "
        "Complete the release review, compatibility notes and upgrade guidance before publishing.\n",
        encoding="utf-8",
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("directory", nargs="?", type=Path)
    mode.add_argument("--check-tag")
    parser.add_argument("--stage", type=Path)
    args = parser.parse_args()

    version = RELEASE_VERSION.fullmatch(METADATA["version"])
    if not version:
        raise SystemExit("Release metadata must contain a supported prerelease version")
    if args.check_tag is not None:
        if args.stage or args.check_tag != f"v{METADATA['version']}":
            raise SystemExit("Dispatch tag must match the prerelease version in metadata")
        verify_release_source()
        return

    jar = verify_bootstrap(args.directory)
    if args.stage:
        stage_release(jar, args.stage, version.group(4))


if __name__ == "__main__":
    main()
