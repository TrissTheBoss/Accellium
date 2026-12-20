#!/usr/bin/env python3
"""Run pinned Arclight, Asterfall and optional Paper benchmarks on Linux."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import pwd
import re
import statistics
import subprocess
import threading
import time
import zipfile

BINARIES = {
    "arclight": "ac637829a6a3b94c66b09b87a202d2f146f848019db0596ef48bec38d29dabe8",
    "accellium": "2c9510dabbabaaaff0d264c22116581fa421c7b597dda14b980f1aa98d5d9824",
}
PROPERTIES = """server-ip=127.0.0.1
server-port=25575
online-mode=true
enable-rcon=false
enable-query=false
pause-when-empty-seconds=-1
view-distance=6
simulation-distance=4
level-seed=17291729
level-name=world
max-players=1
"""
READY = re.compile(r'Done \([\d.]+s\)!')
TICK_QUERY = re.compile(r'(?:average|target tick|tick times|milliseconds per tick|MSPT|percentile|ticking)', re.I)
GAME_TIME = re.compile(r"The game time is (\d+) tick\(s\)")
ANSI = re.compile(r'\x1b\[[0-9;]*m')


def benchmark(root, java, account, trial, build, warmup, duration):
    folder = root / trial
    folder.mkdir()
    os.chown(folder, account.pw_uid, account.pw_gid)
    instance = root / "instance"
    if build == "paper":
        # Paper has its own runtime libraries and plugin configuration.
        instance = folder / "instance"
        instance.mkdir()
        os.chown(instance, account.pw_uid, account.pw_gid)
        for name in ("server.properties", "eula.txt"):
            (instance / name).write_bytes((root / "instance" / name).read_bytes())
            os.chown(instance / name, account.pw_uid, account.pw_gid)
    capture = []
    timeline = []
    start_epoch = time.time()
    start = time.monotonic()
    with (folder / "server.log").open("w") as log:
        process = subprocess.Popen(
            [str(java), "-Xms1G", "-Xmx2G", "-XX:ActiveProcessorCount=4",
             f"-Xlog:gc*,safepoint:file={folder / 'gc.log'}:uptime,level,tags",
             f"-XX:StartFlightRecording=filename={folder / 'profile.jfr'},settings=profile,dumponexit=true",
             "-jar", str(root / f"{build}.jar"), "nogui", "--universe", str(folder)],
            cwd=instance, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT, text=True, errors="replace",
            user=account.pw_uid, group=account.pw_gid, extra_groups=[],
        )

        def drain():
            for line in process.stdout:
                clean = ANSI.sub("", line).replace("\r", "").rstrip()
                log.write(clean + "\n")
                log.flush()
                capture.append((round(time.monotonic() - start, 3), clean))

        def send(command):
            timeline.append([round(time.monotonic() - start, 3), command])
            process.stdin.write(command + "\n")
            process.stdin.flush()

        def wait_for(pattern, offset, timeout=180):
            deadline = time.monotonic() + timeout
            while time.monotonic() < deadline:
                if any(pattern.search(line) for _, line in capture[offset:]):
                    return
                if process.poll() is not None:
                    raise RuntimeError(f"{trial} exited with code {process.returncode}")
                time.sleep(0.1)
            raise TimeoutError(f"{trial} timed out waiting for {pattern.pattern}")

        def sample():
            proc = Path("/proc") / str(process.pid)
            stat = (proc / "stat").read_text().rsplit(")", 1)[1].split()
            rss = int((proc / "statm").read_text().split()[1]) * os.sysconf("SC_PAGE_SIZE")
            cpu = (int(stat[11]) + int(stat[12])) / os.sysconf("SC_CLK_TCK")
            return [round(time.monotonic() - start, 3), cpu, rss]

        def chunks(x, z):
            send("forceload remove all")
            send(f"forceload add {x} {z} {x + 16} {z + 16}")

        def measure(name, route=()):
            send(f"say benchmark-start-{name}")
            first = len(capture)
            send("tick query")
            send("time query gametime")
            began = time.monotonic()
            samples = [sample()]
            for second in range(duration):
                if route and second % 4 == 0:
                    chunks(*route[(second // 4) % len(route)])
                time.sleep(max(0, began + second + 1 - time.monotonic()))
                samples.append(sample())
            send("tick query")
            send("time query gametime")
            send(f"say benchmark-end-{name}")
            wait_for(re.compile(f"benchmark-end-{name}"), first, timeout=30)
            phase_log = capture[first:]
            lines = [entry for entry in phase_log if TICK_QUERY.search(entry[1])]
            if route:
                loaded = sum("Marked 4 chunks" in line for _, line in phase_log)
                if loaded != (duration + 3) // 4:
                    raise RuntimeError(f"{trial} acknowledged only {loaded} force-load batches in {name}")
            if not lines:
                raise RuntimeError(f"{trial} produced no tick statistics in {name}")
            game_times = [(elapsed, int(match[1])) for elapsed, line in phase_log
                          if (match := GAME_TIME.search(line))]
            if len(game_times) != 2 or game_times[1][0] <= game_times[0][0]:
                raise RuntimeError(f"{trial} did not return two ordered game-time samples in {name}")
            (wall_start, tick_start), (wall_end, tick_end) = game_times
            if tick_end <= tick_start:
                raise RuntimeError(f"{trial} did not advance game ticks in {name}")
            return {
                "proc_samples_elapsed_s_cpu_s_rss_bytes": samples,
                "cpu_core_equivalents": (samples[-1][1] - samples[0][1]) / (samples[-1][0] - samples[0][0]),
                "median_rss_mib": statistics.median(sample[2] for sample in samples) / 2**20,
                "peak_rss_mib": max(sample[2] for sample in samples) / 2**20,
                "tick_query": lines,
                "game_time_samples_elapsed_s_ticks": game_times,
                "observed_tps": (tick_end - tick_start) / (wall_end - wall_start),
            }

        reader = threading.Thread(target=drain, daemon=True)
        reader.start()
        workloads = {}
        try:
            wait_for(READY, 0)
            startup = next(elapsed for elapsed, line in capture if READY.search(line))
            time.sleep(warmup)
            workloads["idle"] = measure("idle")

            existing = [(1024 + i * 128, 1024) for i in range(3)]
            for x, z in existing:
                chunks(x, z)
                time.sleep(5)
            first = len(capture)
            send("save-all flush")
            wait_for(re.compile(r'Saved the game'), first)
            send("forceload remove all")
            time.sleep(30)
            workloads["exploration_proxy"] = measure("exploration-proxy", existing)
            send("forceload remove all")
            time.sleep(10)

            new = [(4096 + i * 128, 4096) for i in range((duration + 3) // 4)]
            workloads["chunk_generation"] = measure("chunk-generation", new)
            send("forceload remove all")
            time.sleep(10)

            send("forceload add 0 0 63 63")
            time.sleep(10)
            for x in range(4, 64, 8):
                for z in range(4, 64, 8):
                    send(f'execute positioned {x} 0 {z} positioned over motion_blocking_no_leaves run summon minecraft:cow ~ ~ ~ {{Tags:["benchmark"]}}')
            time.sleep(2)
            first = len(capture)
            send('execute if entity @e[type=minecraft:cow,tag=benchmark]')
            wait_for(re.compile(r'Test passed[.,] [Cc]ount: 64'), first, timeout=30)
            time.sleep(10)
            workloads["entities"] = measure("entities")
            send("stop")
            if process.wait(timeout=120):
                raise RuntimeError(f"{trial} exited with code {process.returncode}")
            return {
                "build": build,
                "start_unix_s": start_epoch,
                "startup_s": startup,
                "workloads": workloads,
            }
        finally:
            if process.poll() is None:
                try:
                    send("stop")
                    process.wait(timeout=60)
                except (BrokenPipeError, subprocess.TimeoutExpired):
                    process.kill()
                    process.wait()
            reader.join()
            (folder / "commands.json").write_text(json.dumps(timeline, indent=2) + "\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("java", type=Path)
    parser.add_argument("--warmup", type=int, default=30)
    parser.add_argument("--duration", type=int, default=24)
    parser.add_argument("--pilot", action="store_true")
    parser.add_argument("--series", default="baseline")
    parser.add_argument("--paper-sha256", help="include root/paper.jar with this pinned SHA-256")
    parser.add_argument("--accellium-sha256", help="override the historical pin for root/accellium.jar")
    args = parser.parse_args()
    binaries = dict(BINARIES)
    if args.accellium_sha256:
        if not re.fullmatch(r"[a-fA-F0-9]{64}", args.accellium_sha256):
            parser.error("--accellium-sha256 must be a SHA-256 digest")
        binaries["accellium"] = args.accellium_sha256.lower()
    if args.paper_sha256:
        if not re.fullmatch(r"[a-fA-F0-9]{64}", args.paper_sha256):
            parser.error("--paper-sha256 must be a SHA-256 digest")
        binaries["paper"] = args.paper_sha256.lower()
    if args.warmup < 0 or args.duration < 8:
        parser.error("warmup must be nonnegative and duration must be at least eight seconds")
    if not re.fullmatch(r"[a-z0-9][a-z0-9-]*", args.series):
        parser.error("series must contain lowercase letters, digits or hyphens")
    root = args.root.resolve()
    instance = root / "instance"
    if "eula=true" not in (instance / "eula.txt").read_text().splitlines():
        parser.error("the administrator must accept the EULA in the isolated benchmark instance")
    for build, expected in binaries.items():
        binary = root / f"{build}.jar"
        with binary.open("rb") as stream:
            actual = hashlib.file_digest(stream, "sha256").hexdigest()
        if actual != expected:
            parser.error(f"{build} checksum mismatch")
        with zipfile.ZipFile(binary) as archive:
            print(archive.read("META-INF/MANIFEST.MF").decode(), flush=True)

    (instance / "server.properties").write_text(PROPERTIES)
    account = pwd.getpwnam("nobody")
    os.chown(instance / "server.properties", account.pw_uid, account.pw_gid)
    order = ("arclight",) if args.pilot else ("arclight", "accellium", "accellium", "arclight")
    if args.paper_sha256:
        order = ("paper",) if args.pilot else ("arclight", "accellium", "paper", "paper", "accellium", "arclight")
    prefix = "pilot" if args.pilot else "trial"
    for index, build in enumerate(order, 1):
        name = f"{args.series}-{prefix}-{index:02d}-{build}"
        result = benchmark(root, args.java.resolve(), account, name, build, args.warmup, args.duration)
        result.update(warmup_seconds=args.warmup, duration_seconds=args.duration, seed=17291729, binary_sha256=binaries[build], trial_order=order)
        (root / name / "metrics.json").write_text(json.dumps(result, indent=2) + "\n")
        print(name, "complete", flush=True)


if __name__ == "__main__":
    main()
