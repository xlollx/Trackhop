#!/usr/bin/env bash
# The whole app (app-intera) on a fresh simulator, on a Mac, against the made-up TIDAL: intera.sh <folder for pictures and logs>
# Before: ./gradlew :pagine:linkReleaseFrameworkIosSimulatorArm64 :pagine:pageFiles
set -euo pipefail
OUT=${1:?folder}; mkdir -p "$OUT/shots"; OUT=$(cd "$OUT" && pwd)
cd "$(dirname "$0")/.."
RUNTIME=$(xcrun simctl list runtimes available -j | python3 -c "
import json, sys
r = [x for x in json.load(sys.stdin)['runtimes'] if x['platform'] == 'iOS']
r.sort(key=lambda x: [int(n) for n in x['version'].split('.')])
print(r[-1]['identifier'] + '|' + next(d['identifier'] for d in r[-1]['supportedDeviceTypes'] if d['productFamily'] == 'iPhone' and 'Pro' not in d['name'] and 'Plus' not in d['name'] and 'Max' not in d['name']))")
echo "Simulator: $RUNTIME"
PHONE=$(xcrun simctl create "Trackhop whole" "${RUNTIME#*|}" "${RUNTIME%|*}")
xcrun simctl bootstatus "$PHONE" -b
xcrun simctl status_bar "$PHONE" override --time 9:41 --batteryState charged --batteryLevel 100 || true
python3 prove/tidal-finto.py 18080 "$OUT/tidal.log" & FAKE=$!
trap 'kill $FAKE 2>/dev/null || true; xcrun simctl delete "$PHONE" || true' EXIT
XC=(-project app-intera/Trackhop.xcodeproj -scheme Trackhop -configuration Release -destination "id=$PHONE" -derivedDataPath build/xcode-intera CODE_SIGN_IDENTITY=-)
xcodebuild build-for-testing "${XC[@]}" > "$OUT/build.log" 2>&1 || { grep -E "error:|\*\* " "$OUT/build.log" | sort -u | head -40; exit 1; }
END=0
TEST_RUNNER_SHOTS="$OUT/shots" TEST_RUNNER_PRETEND=http://127.0.0.1:18080 xcodebuild test-without-building "${XC[@]}" -resultBundlePath "$OUT/whole.xcresult" > "$OUT/whole.log" 2>&1 || END=1
grep -E "error:|Test [Cc]ase|\*\* " "$OUT/whole.log" | sort -u | head -40 || true
# What it weighs in memory, a minute after the start and with nobody touching it.
SIMCTL_CHILD_PRETEND=http://127.0.0.1:18080 xcrun simctl launch "$PHONE" com.xlollx.trackhop.whole || true
sleep 20; ps -axo rss,command | grep -E "Trackhop.app/Trackhop|WebKit.WebContent" | grep -v grep | tee "$OUT/memory.txt" || true
APP=$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.whole data 2>/dev/null || true)
[ -n "$APP" ] && cp -R "$APP/Library/Application Support/Trackhop" "$OUT/app-folder" 2>/dev/null || true
cp "$HOME"/Library/Logs/DiagnosticReports/Trackhop*.ips "$OUT/" 2>/dev/null || true
exit $END
