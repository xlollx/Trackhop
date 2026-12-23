#!/usr/bin/env bash
# The app's UI tests on a fresh simulator, on a Mac: ui.sh <folder for pictures and logs> [part of the runtime's name, e.g. "iOS 18"]
set -euo pipefail
OUT=${1:?folder}; mkdir -p "$OUT/shots"; OUT=$(cd "$OUT" && pwd)
cd "$(dirname "$0")/.."
RUNTIME=$(xcrun simctl list runtimes available -j | WANT="${2:-iOS}" python3 -c "
import json, os, sys
r = [x for x in json.load(sys.stdin)['runtimes'] if x['name'].startswith(os.environ['WANT']) and x['platform'] == 'iOS']
r.sort(key=lambda x: [int(n) for n in x['version'].split('.')])
print(r[-1]['identifier'] + '|' + next(d['identifier'] for d in r[-1]['supportedDeviceTypes'] if d['productFamily'] == 'iPhone' and 'Pro' not in d['name'] and 'Plus' not in d['name'] and 'Max' not in d['name']))")
echo "Simulator: $RUNTIME"
PHONE=$(xcrun simctl create "Trackhop tests" "${RUNTIME#*|}" "${RUNTIME%|*}")
xcrun simctl bootstatus "$PHONE" -b
xcrun simctl status_bar "$PHONE" override --time 9:41 --batteryState charged --batteryLevel 100 || true

# The file to import, in Files' "On My iPhone". Its folder is there only once Files has been opened.
xcrun simctl launch "$PHONE" com.apple.DocumentsApp || true
GROUPS_DIR="$HOME/Library/Developer/CoreSimulator/Devices/$PHONE/data/Containers/Shared/AppGroup"
for _ in $(seq 30); do FILES=$(find "$GROUPS_DIR" -maxdepth 2 -name "File Provider Storage" 2>/dev/null | head -1); [ -n "$FILES" ] && break; sleep 2; done
if [ -z "$FILES" ]; then
  for m in "$GROUPS_DIR"/*/.com.apple.mobile_container_manager.metadata.plist; do
    if [ "$(plutil -extract MCMMetadataIdentifier raw "$m")" = group.com.apple.FileProvider.LocalStorage ]; then FILES="$(dirname "$m")/File Provider Storage"; mkdir -p "$FILES"; fi
  done
fi
[ -n "$FILES" ] || { echo "Files has no folder on this simulator" >&2; exit 1; }
cp prove/songs.csv "$FILES/songs.csv"
sleep 3; xcrun simctl terminate "$PHONE" com.apple.DocumentsApp || true

rm -rf "$OUT/ui.xcresult"
tests() { # <name> <what xcodebuild does> <more of its options…>
  local name=$1 what=$2; shift 2
  TEST_RUNNER_SHOTS="$OUT/shots" xcodebuild "$what" -project app/Trackhop.xcodeproj -scheme Trackhop -configuration Release -destination "id=$PHONE" \
    -derivedDataPath build/xcode -resultBundlePath "$OUT/$name.xcresult" CODE_SIGN_IDENTITY=- "$@" > "$OUT/$name.log" 2>&1 || END=1
  grep -E "error:|warning: .*swift|Test [Cc]ase|\*\* " "$OUT/$name.log" | sort -u | head -40 || true
}
END=0
rm -rf "$OUT"/*.xcresult
tests ui test -skip-testing:TrackhopUITests/TrackhopUITests/test5Looks -skip-testing:TrackhopUITests/TrackhopUITests/test6PasswordLost
# The looks, set as a person sets them: in the simulator's own settings.
xcrun simctl ui "$PHONE" appearance dark
TEST_RUNNER_LOOK=dark tests dark test-without-building -only-testing:TrackhopUITests/TrackhopUITests/test5Looks
xcrun simctl ui "$PHONE" appearance light
xcrun simctl ui "$PHONE" content_size accessibility-extra-extra-extra-large
TEST_RUNNER_LOOK=large tests large test-without-building -only-testing:TrackhopUITests/TrackhopUITests/test5Looks
xcrun simctl ui "$PHONE" content_size large
xcrun simctl keychain "$PHONE" reset
TEST_RUNNER_LOST=1 tests lost test-without-building -only-testing:TrackhopUITests/TrackhopUITests/test6PasswordLost
# The app's own log, from its folder: what the engine did.
APP=$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.alpha data 2>/dev/null || true)
[ -n "$APP" ] && cp "$APP/Library/Application Support/Trackhop/log.txt" "$OUT/app-log.txt" 2>/dev/null || true
cp "$HOME"/Library/Logs/DiagnosticReports/Trackhop*.ips "$OUT/" 2>/dev/null || true
xcrun simctl delete "$PHONE" || true
exit $END
