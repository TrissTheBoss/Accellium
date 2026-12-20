#!/usr/bin/env python3
"""Exercise the Milestone 4 Bukkit fixture with two loopback clients, then reopen."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import pwd
import re
import subprocess
import threading
import time

from benchmark_headless_client import HeadlessClient, offline_uuid


def run(args, account, reopen):
    label = "reopen" if reopen else "simulation"
    target = args.output / label
    target.mkdir()
    os.chown(target, account.pw_uid, account.pw_gid)
    clients = []
    lines = []
    ansi = re.compile(r"\x1b\[[0-9;]*m")
    with (target / "server.log").open("w") as log, subprocess.Popen(
        [str(args.java), "-Xms1G", "-Xmx2G", "-XX:ActiveProcessorCount=4",
         f"-XX:StartFlightRecording=filename={target / 'profile.jfr'},settings=profile,settings={args.jfr},maxsize=256m",
         "-jar", str(args.jar), "nogui", "--universe", str(args.output)],
        cwd=args.instance, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT, text=True, errors="replace",
        user=account.pw_uid, group=account.pw_gid, extra_groups=[],
    ) as process:
        def drain():
            for line in process.stdout:
                line = ansi.sub("", line)
                log.write(line)
                log.flush()
                if any(marker in line for marker in ("Done (", "The game time is", "joined the game", "M4_SIMULATION")):
                    lines.append(line)

        def wait(text, offset=0, timeout=180):
            deadline = time.monotonic() + timeout
            while time.monotonic() < deadline:
                for client in clients:
                    client.snapshot()
                if process.poll() is not None:
                    raise RuntimeError(f"Server exited with status {process.returncode}")
                end = len(lines)
                for line in lines[offset:end]:
                    if "M4_SIMULATION failed" in line:
                        raise RuntimeError(line.strip())
                    if text in line:
                        return line.strip()
                offset = end
                time.sleep(0.05)
            raise TimeoutError(text)

        def send(command):
            process.stdin.write(command + "\n")
            process.stdin.flush()

        reader = threading.Thread(target=drain)
        reader.start()
        try:
            wait("Done (")
            if reopen:
                print(wait("M4_SIMULATION reopened"), flush=True)
            else:
                for _ in range(2):
                    offset = len(lines)
                    send("time query gametime")
                    wait("The game time is", offset)
                for name in ("BenchOne", "BenchTwo"):
                    clients.append(HeadlessClient(args.port, name, 9.0))
                for client in clients:
                    wait(f"{client.name} joined the game")
                print(wait("M4_SIMULATION checked"), flush=True)
                print(wait("M4_SIMULATION passed"), flush=True)
                packets = {client.name: client.snapshot() for client in clients}
                if any(counts["chunk"] == 0 for counts in packets.values()):
                    raise RuntimeError("Both clients must receive chunks during the simulation")
                (target / "packets.json").write_text(json.dumps(packets, indent=2) + "\n")
        finally:
            for client in clients:
                client.close()
            try:
                if process.poll() is None:
                    send("stop")
                    process.wait(timeout=60)
            except (BrokenPipeError, subprocess.TimeoutExpired):
                process.kill()
                process.wait()
            reader.join()
            if process.returncode:
                raise RuntimeError(f"Server stopped with status {process.returncode}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("instance", "output", "jar", "java", "jfr"):
        parser.add_argument(name, type=lambda path: Path(path).resolve())
    parser.add_argument("--sha256", required=True)
    parser.add_argument("--port", type=int, default=49190)
    args = parser.parse_args()
    if not 1024 <= args.port <= 65535:
        parser.error("port must be between 1024 and 65535")
    with args.jar.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != args.sha256:
            parser.error("server JAR checksum mismatch")
    if "eula=true" not in (args.instance / "eula.txt").read_text().splitlines():
        parser.error("the administrator must accept the EULA for the isolated instance")
    plugin = args.instance / "plugins" / "M4SimulationFixture.jar"
    if not plugin.is_file():
        parser.error("install the simulation fixture in the isolated instance")
    whitelist = args.instance / "whitelist.json"
    properties = args.instance / "server.properties"
    original_properties = properties.read_bytes()
    original_whitelist = whitelist.read_bytes()
    args.output.mkdir()
    account = pwd.getpwnam("nobody")
    os.chown(args.output, account.pw_uid, account.pw_gid)
    try:
        whitelist.write_text(json.dumps([{"name": name, "uuid": str(offline_uuid(name))}
                                         for name in ("BenchOne", "BenchTwo")]))
        properties.write_text(
            f"server-ip=127.0.0.1\nserver-port={args.port}\nonline-mode=false\n"
            "max-players=2\nwhite-list=true\nenforce-whitelist=true\nenforce-secure-profile=false\n"
            "enable-query=false\nenable-rcon=false\npause-when-empty-seconds=-1\n"
            "view-distance=10\nsimulation-distance=6\nlevel-name=world\nlevel-seed=17291729\n"
        )
        run(args, account, reopen=False)
        run(args, account, reopen=True)
    finally:
        properties.write_bytes(original_properties)
        whitelist.write_bytes(original_whitelist)


if __name__ == "__main__":
    main()
