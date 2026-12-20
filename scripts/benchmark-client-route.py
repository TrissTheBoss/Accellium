#!/usr/bin/env python3
"""Profile an isolated Minecraft 26.3 cart route on Linux."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import pwd
import re
import shutil
import subprocess
import threading
import time

from benchmark_headless_client import HeadlessClient, offline_uuid

ANSI = re.compile(r"\x1b\[[0-9;]*m")
POSITION = r"entity data: \[([-\d.Ee+]+)d?, ([-\d.Ee+]+)d?, ([-\d.Ee+]+)d?\]"
GAME_TIME = r"The game time is (\d+) tick\(s\)"


def run(args, account, digest):
    args.output.mkdir()
    os.chown(args.output, account.pw_uid, account.pw_gid)
    if args.saved_world is not None:
        world = args.output / "world"
        shutil.copytree(args.saved_world, world)
        for path in (world, *world.rglob("*")):
            os.chown(path, account.pw_uid, account.pw_gid, follow_symlinks=False)
    epoch, origin = time.time(), time.monotonic()
    events, commands, phases = [], [], {}
    clock_ticks = os.sysconf("SC_CLK_TCK")
    page_size = os.sysconf("SC_PAGE_SIZE")
    complete = False
    clients = []
    jfr_settings = f"settings=profile,settings={args.jfr}" if args.headless else f"settings={args.jfr}"
    with (args.output / "server.log").open("w") as log:
        process = subprocess.Popen(
            [str(args.java), "-Xms1G", "-Xmx2G", "-XX:ActiveProcessorCount=4",
             *args.jvm_option,
             f"-Xlog:gc*,safepoint:file={args.output / 'gc.log'}:uptime,level,tags",
             f"-XX:StartFlightRecording=filename={args.output / 'profile.jfr'},{jfr_settings},dumponexit=true,maxsize=256m",
             "-jar", str(args.jar), "nogui", "--universe", str(args.output)],
            cwd=args.instance, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT, text=True, errors="replace",
            user=account.pw_uid, group=account.pw_gid, extra_groups=[],
        )

        def drain():
            for line in process.stdout:
                line = ANSI.sub("", line).rstrip()
                log.write(line + "\n")
                log.flush()
                events.append((time.monotonic() - origin, line))

        def send(command):
            commands.append((time.monotonic() - origin, command))
            process.stdin.write(command + "\n")
            process.stdin.flush()

        def wait(pattern, offset, timeout=30):
            deadline = time.monotonic() + timeout
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    raise RuntimeError(f"Server exited with status {process.returncode}")
                for client in clients:
                    client.snapshot()
                boundary = len(events)
                for elapsed, line in events[offset:boundary]:
                    if match := re.search(pattern, line):
                        return elapsed, match
                offset = boundary
                time.sleep(0.05)
            raise TimeoutError(pattern)

        def query(command, pattern, timeout=15):
            offset = len(events)
            send(command)
            return wait(pattern, offset, timeout=timeout)

        def positions():
            return {
                name: [elapsed, *map(float, match.groups())]
                for name in args.players
                for elapsed, match in [query(f"data get entity {name} Pos", POSITION)]
            }

        def gametime():
            elapsed, match = query("time query gametime", GAME_TIME)
            return [elapsed, int(match[1])]

        proc_path = Path("/proc") / str(process.pid)

        def sample():
            stat = (proc_path / "stat").read_text().rsplit(")", 1)[1].split()
            rss = int((proc_path / "statm").read_text().split()[1]) * page_size
            return [time.monotonic() - origin, int(stat[11]) + int(stat[12]), rss]

        reader = threading.Thread(target=drain, daemon=True)
        reader.start()
        try:
            wait(r"Done \([\d.]+s\)!", 0, timeout=180)
            if args.headless:
                # Fabric rejects connections until its first server tick completes.
                gametime()
                gametime()
                for name, rate, delay in zip(args.players, args.chunks_per_tick, args.chunk_delays):
                    clients.append(HeadlessClient(args.port, name, rate, delay))
            if not args.headless:
                print(f"READY at 127.0.0.1:{args.port}. Join and leave the controls idle.", flush=True)
            for name in args.players:
                wait(rf"\b{re.escape(name)} joined the game", 0, timeout=300)
            if args.prepare_replay:
                for name in args.players:
                    send(f"gamemode spectator {name}")
                first_chunk = 512
                last_chunk = int(8192.5 + 6.4 * args.seconds) // 16
                for chunk in range(first_chunk, last_chunk + 1):
                    for index, name in enumerate(args.players):
                        z = 8192.5 + 512 * index
                        send(f"tp {name} {chunk * 16 + 0.5} 300 {z} -90 0")
                    gametime()
                    deadline = time.monotonic() + 120
                    quiet_since = time.monotonic()
                    previous = [client.snapshot()["chunk"] for client in clients]
                    while time.monotonic() - quiet_since < 3:
                        if time.monotonic() >= deadline:
                            raise TimeoutError(f"Chunk delivery did not settle at x={chunk}")
                        time.sleep(0.25)
                        current = [client.snapshot()["chunk"] for client in clients]
                        if current != previous:
                            quiet_since = time.monotonic()
                            previous = current
                query("save-all flush", r"Saved the game", timeout=90)
            route_phases = ["replay"] if args.saved_world else ["fresh"]
            if not args.saved_world and not args.fresh_only:
                route_phases.append("replay")
            route_phases.extend(f"replay-{run}" for run in range(2, args.replays + 1))
            for phase in route_phases:
                phase_offset = len(events)
                for index, name in enumerate(args.players):
                    z = 8192.5 + 512 * index
                    send(f"gamemode spectator {name}")
                    send(f"tp {name} 8192.5 300 {z} -90 0")
                    if not args.headless:
                        send(f'summon minecraft:minecart 8192.5 300 {z} {{NoGravity:1b,Tags:["bench_cart_{index}"]}}')
                time.sleep(20)
                if not args.headless:
                    for index, name in enumerate(args.players):
                        send(f"gamemode creative {name}")
                        send(f"ride {name} mount @e[tag=bench_cart_{index},limit=1]")
                before = positions()
                start_tick = gametime()
                packet_start = [client.snapshot() for client in clients]
                for client, delay in zip(clients, args.chunk_delays):
                    client.chunk_delay = delay
                begin = time.monotonic()
                samples = []
                for step in range(2 * args.seconds + 1):
                    time.sleep(max(0, begin + step / 2 - time.monotonic()))
                    if step % 2 == 0:
                        samples.append(sample())
                    if step < 2 * args.seconds:
                        for index, name in enumerate(args.players):
                            if args.headless:
                                x = 8192.5 + 3.2 * (step + 1)
                                z = 8192.5 + 512 * index
                                send(f"tp {name} {x:.1f} 300 {z} -90 0")
                            else:
                                send(f"data merge entity @e[tag=bench_cart_{index},limit=1] {{Motion:[0.5d,0d,0d]}}")
                packet_end = [client.snapshot() for client in clients]
                for client in clients:
                    client.chunk_delay = 0.0
                end_tick = gametime()
                after = positions()
                distances = {name: after[name][1] - before[name][1] for name in args.players}
                phases[phase] = {
                    "start_epoch": epoch + begin - origin,
                    "start_pos": before, "end_pos": after, "samples": samples,
                    "game_time_samples_elapsed_s_ticks": [start_tick, end_tick],
                    "log": events[phase_offset:],
                }
                for client, start, end in zip(clients, packet_start, packet_end):
                    counts = {key: end[key] - start[key] for key in start}
                    phases[phase].setdefault("client_packets", {})[client.name] = counts
                    if counts["chunk"] == 0:
                        raise RuntimeError(f"{client.name} received no chunks on the {phase} route")
                for name, distance in distances.items():
                    if distance < 5 * args.seconds or abs(after[name][3] - before[name][3]) > 1:
                        raise RuntimeError(f"{name} left the expected {phase} route")
                print(phase, distances, flush=True)
                for index, name in enumerate(args.players):
                    if not args.headless:
                        send(f"ride {name} dismount")
                        send(f"kill @e[tag=bench_cart_{index}]")
                    send(f"tp {name} 0.5 300 0.5 -90 0")
                final_phase = phase == route_phases[-1]
                if final_phase:
                    for client in clients:
                        client.close()
                    clients.clear()
                query("save-all flush", r"Saved the game", timeout=90)
                if not final_phase:
                    time.sleep(45)
            send("stop")
            if process.wait(timeout=120):
                raise RuntimeError(f"Server exited with status {process.returncode}")
            complete = True
        finally:
            for client in clients:
                client.close()
            if process.poll() is None:
                try:
                    send("stop")
                    process.wait(timeout=60)
                except (BrokenPipeError, subprocess.TimeoutExpired):
                    process.kill()
                    process.wait()
            reader.join()
            save_error = next((line for _, line in events if "Failed to save chunk" in line), None)
            (args.output / "metrics.json").write_text(json.dumps({
                "complete": complete and save_error is None, "headless": args.headless,
                "save_error": save_error,
                "chunks_per_tick": args.chunks_per_tick if args.headless else None,
                "jvm_options": args.jvm_option,
                "chunk_delays": args.chunk_delays if args.headless else None, "binary_sha256": digest, "epoch": epoch,
                "clock_ticks": clock_ticks, "duration_seconds": args.seconds,
                "phases": phases, "commands": commands,
            }, indent=2) + "\n")
        if save_error is not None:
            raise RuntimeError(f"Chunk save failed. See {args.output / 'server.log'}: {save_error}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("instance", "output", "java", "jar", "jfr"):
        parser.add_argument(name, type=lambda path: Path(path).resolve())
    parser.add_argument("--sha256", required=True)
    parser.add_argument("--players", nargs="+", required=True)
    parser.add_argument("--seconds", type=int, default=120, choices=range(30, 181), metavar="30..180")
    parser.add_argument("--port", type=int, default=25575)
    parser.add_argument("--replays", type=int, choices=range(1, 33), default=1, metavar="1..32",
                        help="repeat the saved route for memory and unload checks")
    parser.add_argument("--headless", action="store_true", help="use built-in loopback protocol clients")
    parser.add_argument("--chunks-per-tick", nargs="+", type=float)
    parser.add_argument("--chunk-delays", nargs="+", type=float,
                        help="seconds to pause reading after each chunk, per headless client")
    parser.add_argument("--fresh-only", action="store_true", help="measure a single fresh route")
    parser.add_argument("--saved-world", type=lambda path: Path(path).resolve(),
                        help="copy an isolated prepared world and measure replay only")
    parser.add_argument("--prepare-replay", action="store_true",
                        help="settle chunk delivery at each route chunk before measuring a saved replay")
    parser.add_argument("--jvm-option", action="append", default=[], metavar="OPTION")
    args = parser.parse_args()
    if args.saved_world is not None and (not args.headless or not (args.saved_world / "level.dat").is_file()):
        parser.error("--saved-world requires a headless run and an existing world with level.dat")
    if args.saved_world is not None:
        if args.saved_world in args.output.parents:
            parser.error("keep the output directory outside the saved-world template")
        if any(path.is_symlink() for path in args.saved_world.rglob("*")):
            parser.error("the saved-world template cannot contain symbolic links")
    if args.prepare_replay and args.saved_world is None:
        parser.error("--prepare-replay requires --saved-world")
    if args.fresh_only and (args.saved_world is not None or args.replays != 1):
        parser.error("--fresh-only cannot be combined with --saved-world or multiple replays")
    count = len(args.players)
    if count not in ((2, 4, 8) if args.headless else (2,)):
        parser.error("provide 2, 4, or 8 headless players, or 2 signed-in players")
    if args.chunk_delays is None:
        args.chunk_delays = [0.0] * count
    if args.chunks_per_tick is None:
        args.chunks_per_tick = [9.0] * count
    if len(args.chunk_delays) != count or len(args.chunks_per_tick) != count:
        parser.error("provide one chunk rate and delay per player when overriding defaults")
    if any(not 0 <= delay <= 1 for delay in args.chunk_delays):
        parser.error("chunk delays must be between zero and one second")
    if any(not 0.1 <= rate <= 64 for rate in args.chunks_per_tick):
        parser.error("chunk rates must be between 0.1 and 64 chunks per tick")
    if any(not re.fullmatch(r"[A-Za-z0-9_]{3,16}", name) for name in args.players):
        parser.error("provide valid Minecraft usernames")
    names = {name.casefold() for name in args.players}
    if len(names) != count or not 1024 <= args.port <= 65535:
        parser.error("provide distinct players and a port between 1024 and 65535")
    with args.jar.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    if args.sha256.lower() != digest:
        parser.error("server JAR checksum mismatch")
    if "eula=true" not in (args.instance / "eula.txt").read_text().splitlines():
        parser.error("the administrator must accept the EULA in the isolated benchmark instance")
    whitelist = json.loads((args.instance / "whitelist.json").read_text())
    if {entry["name"].casefold() for entry in whitelist} != names:
        parser.error("the isolated benchmark whitelist must contain exactly the test players")
    if args.headless and any(entry.get("uuid") != str(offline_uuid(entry["name"])) for entry in whitelist):
        parser.error("headless runs require an isolated whitelist with offline UUIDs")
    if args.output.exists() or not args.jfr.is_file():
        parser.error("use a new output directory and an existing JFR settings file")

    properties = args.instance / "server.properties"
    original = properties.read_bytes()
    settings = (
        f"server-ip=127.0.0.1\nserver-port={args.port}\nonline-mode={str(not args.headless).lower()}\n"
        "white-list=true\nenforce-whitelist=true\nenable-rcon=false\nenable-query=false\n"
        f"max-players={count}\nview-distance=10\nsimulation-distance=6\n"
        "pause-when-empty-seconds=-1\nlevel-name=world\nlevel-seed=17291729\n"
    )
    if args.headless:
        settings += "enforce-secure-profile=false\n"
    account = pwd.getpwnam("nobody")
    try:
        properties.write_text(settings)
        run(args, account, digest)
    finally:
        properties.write_bytes(original)


if __name__ == "__main__":
    main()
