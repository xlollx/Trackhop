#!/usr/bin/env bash
# Desktop and Docker screenshots, ALWAYS in the Vinyl LIGHT theme (house rule; Android's are Vinyl dark).
#
#   scripts/desktop-screenshots.sh [path/to/songport-server/bin/songport-server] [out-dir]
#
# Starts the built server on port 18777 with an empty temp data folder filled with demo data (no real
# accounts, no network: scripts/desktop-screenshots/seed.py), sets kv/ui.json to theme "light" +
# style "vinyl", captures Syncs, Review, Radio sync, Your numbers, Services and Tools with Playwright
# (1280x800, deviceScaleFactor 2) into <out-dir>/raw-*.png, then stops only the server it started.
# Build the server first: gradle :server:installDist. Resize to ~1000 px webp for the README yourself.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
bin=${1:-"$here/../server/build/install/songport-server/bin/songport-server"}
out=${2:-"$PWD/desktop-shots"}
data=$(mktemp -d); mkdir -p "$out"
python3 "$here/desktop-screenshots/seed.py" "$data"
mkdir -p "$data/kv"
echo '{"theme":"light","style":"vinyl","texture":"on","fill":"off"}' > "$data/kv/ui.json"
SONGPORT_DATA="$data" SONGPORT_PORT=18777 "$bin" > "$data/server.out" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true; rm -rf "$data"' EXIT
sleep 10
(cd "$out" && node "$here/desktop-screenshots/shot.mjs" http://localhost:18777)
echo "Screenshots in $out"
