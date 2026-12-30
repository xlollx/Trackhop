#!/usr/bin/env bash
# The tests made for a real iPhone (PhoneUITests), on a fresh simulator: before each release, and before spending a real phone on them.
# telefono.sh <folder for pictures and logs>. Before: ./gradlew :pagine:linkReleaseFrameworkIosSimulatorArm64 :pagine:pageFiles
set -euo pipefail
OUT=${1:?folder}; mkdir -p "$OUT/shots"; OUT=$(cd "$OUT" && pwd)
cd "$(dirname "$0")/.."
read -r RUNTIME MODEL < <(xcrun simctl list runtimes available -j | python3 -c "
import json, sys
r = max((x for x in json.load(sys.stdin)['runtimes'] if x['platform'] == 'iOS'), key=lambda x: [int(n) for n in x['version'].split('.')])
print(r['identifier'], [d['identifier'] for d in r['supportedDeviceTypes'] if d['productFamily'] == 'iPhone' and not any(w in d['name'] for w in ('Pro', 'Plus', 'Max'))][-1])")
echo "Simulator: $RUNTIME $MODEL"
PHONE=$(xcrun simctl create "Trackhop phone tests" "$MODEL" "$RUNTIME")
trap 'xcrun simctl delete "$PHONE" || true' EXIT
xcrun simctl bootstatus "$PHONE" -b
xcrun simctl status_bar "$PHONE" override --time 9:41 --batteryState charged --batteryLevel 100 || true
XC=(-project app-intera/Trackhop.xcodeproj -scheme Trackhop -configuration Release -destination "id=$PHONE" -derivedDataPath build/xcode-telefono CODE_SIGN_IDENTITY=-)
xcodebuild build-for-testing "${XC[@]}" > "$OUT/build.log" 2>&1 || { grep -E "error:|\*\* " "$OUT/build.log" | sort -u | head -40; exit 1; }
# How the app reads its own signature: made-up profiles and names, no simulator needed.
END=0
mkdir -p build; { swiftc app-intera/Trackhop/Signing.swift prove/firma/main.swift -o build/firma && build/firma; } || END=1
TEST_RUNNER_SHOTS="$OUT/shots" xcodebuild test-without-building "${XC[@]}" -only-testing:TrackhopUITests/PhoneUITests > "$OUT/phone.log" 2>&1 || END=1
grep -E "error:|PHONE:|Test [Cc]ase.*(passed|failed)|\*\* " "$OUT/phone.log" | sort -u | head -40 || true
cp "$HOME"/Library/Logs/DiagnosticReports/Trackhop*.ips "$OUT/" 2>/dev/null || true
exit $END
