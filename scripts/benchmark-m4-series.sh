#!/usr/bin/env bash
# Run from a Linux host with administrator-accepted EULA and cached Fabric files.
set -euo pipefail

if [ "$#" -ne 7 ]; then
    echo "Usage: $0 CACHE ROOT JAVA ARCLIGHT_JAR ARCLIGHT_SHA256 ACCELLIUM_JAR ACCELLIUM_SHA256" >&2
    exit 2
fi
cache=$(realpath "$1")
root=$(realpath -m "$2")
java=$(realpath "$3")
upstream=$(realpath "$4")
upstream_sha=$5
candidate=$(realpath "$6")
candidate_sha=$7
scripts=$(dirname "$(realpath "$0")")
mkdir "$root"
chmod 755 "$root"
export PYTHONDONTWRITEBYTECODE=1

printf 'Arclight %s\nAccellium %s\n' "$upstream_sha" "$candidate_sha" > "$root/builds.txt"
cp "$scripts/benchmark-client-route.py" "$scripts/benchmark_headless_client.py" "$scripts/tick-trace.jfc" "$root/"
cd "$root"
python3 - <<'PY'
import json
from pathlib import Path
from benchmark_headless_client import offline_uuid

players = ("BenchOne", "BenchTwo")
Path("whitelist.json").write_text(json.dumps([
    {"name": name, "uuid": str(offline_uuid(name))} for name in players
]) + "\n")
PY

trial() {
    local label=$1 jar=$2 digest=$3 seconds=$4
    shift 4
    local instance="$root/$label-instance"
    mkdir "$instance"
    cp -a "$cache/libraries" "$cache/versions" "$cache/mods" "$cache/eula.txt" "$instance/"
    cp whitelist.json "$instance/"
    touch "$instance/server.properties"
    chown -R nobody:nogroup "$instance"
    printf '%s %s\n' "$label" "$digest"
    python3 -u benchmark-client-route.py "$instance" "$root/$label" "$java" "$jar" "$root/tick-trace.jfc" \
        --sha256 "$digest" --players BenchOne BenchTwo --headless --seconds "$seconds" --port 49190 "$@"
}

trial smoke "$candidate" "$candidate_sha" 30
trial 01-arclight "$upstream" "$upstream_sha" 120
trial 02-default "$candidate" "$candidate_sha" 120
trial 03-default "$candidate" "$candidate_sha" 120
trial 04-arclight "$upstream" "$upstream_sha" 120
trial 05-palette-off "$candidate" "$candidate_sha" 120 --jvm-option=-Daccellium.cpu.singleValuePalette=false
trial 06-spawn-off "$candidate" "$candidate_sha" 120 --jvm-option=-Daccellium.cpu.skipUnobservedSpawnEvents=false
trial 07-spawn-off "$candidate" "$candidate_sha" 120 --jvm-option=-Daccellium.cpu.skipUnobservedSpawnEvents=false
trial 08-palette-off "$candidate" "$candidate_sha" 120 --jvm-option=-Daccellium.cpu.singleValuePalette=false
trial 09-slow-peer "$candidate" "$candidate_sha" 120 --chunks-per-tick 9 0.1
