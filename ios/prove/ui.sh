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

# The app's folder in Files, with the file to import, as BrowserStack makes it on its iPhones.
xcodebuild build-for-testing -project app/Trackhop.xcodeproj -scheme Trackhop -configuration Release -destination "id=$PHONE" \
  -derivedDataPath build/xcode CODE_SIGN_IDENTITY=- > "$OUT/build.log" 2>&1 || { grep -E "error:|\*\* " "$OUT/build.log" | sort -u | head -40; exit 1; }
grep -E "swift:[0-9]+:[0-9]+: warning" "$OUT/build.log" | sort -u | head -20 || true
file_there() {
  xcrun simctl install "$PHONE" build/xcode/Build/Products/Release-iphonesimulator/Trackhop.app
  local d; d="$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.alpha data)/Documents/Custom_Files"
  mkdir -p "$d"; cp prove/songs.csv "$d/songs.csv"
}

tests() { # <name> <what xcodebuild does> <more of its options…>
  local name=$1 what=$2; shift 2
  TEST_RUNNER_SHOTS="$OUT/shots" xcodebuild "$what" -project app/Trackhop.xcodeproj -scheme Trackhop -configuration Release -destination "id=$PHONE" \
    -derivedDataPath build/xcode -resultBundlePath "$OUT/$name.xcresult" CODE_SIGN_IDENTITY=- "$@" > "$OUT/$name.log" 2>&1 || END=1
  grep -E "error:|warning: .*swift|Test [Cc]ase|CHOOSER|\*\* " "$OUT/$name.log" | sort -u | head -40 || true
}
END=0
T=TrackhopUITests/TrackhopUITests
# The trial of the app in the background alone (ios/app/Trackhop/Background.swift): its findings are the "BG:" lines. Never red:
# on a simulator iOS runs no background task at all, so this only shows that the app builds and falls back in good order.
if [ -n "${TRIAL:-}" ]; then
  file_there
  tests trial test-without-building -only-testing:$T/test8Background
  grep -h "BG: " "$OUT/trial.log" | sed 's/^.*BG: /BG: /' || echo "(no BG: lines: see trial.log in the artifact)"
  xcrun simctl delete "$PHONE" || true
  exit 0
fi
# First with the tests' own servers, as on a real iPhone; then, from nothing, with two real Navidrome.
file_there
SINCE=$(date "+%Y-%m-%d %H:%M:%S")
tests fakes test-without-building -skip-testing:$T/test6Looks -skip-testing:$T/test7PasswordLost
# Why the file chooser stays open the first time (test2FileImported): what iOS itself wrote then.
if grep -q "CHOOSER" "$OUT/fakes.log"; then
  xcrun simctl spawn "$PHONE" log show --start "$SINCE" --style compact --predicate 'process == "Trackhop" OR process CONTAINS "fileprovider" OR process CONTAINS "DocumentManager" OR process CONTAINS "FileProvider"' 2>/dev/null | tail -c 6000000 > "$OUT/chooser.log" || true
fi
mv "$OUT/shots" "$OUT/shots-fakes"; mkdir "$OUT/shots"
xcrun simctl uninstall "$PHONE" com.xlollx.trackhop.alpha; xcrun simctl keychain "$PHONE" reset
file_there
export TEST_RUNNER_SERVERS=navidrome
tests ui test-without-building -skip-testing:$T/test6Looks -skip-testing:$T/test7PasswordLost
# The looks, set as a person sets them: in the simulator's own settings.
xcrun simctl ui "$PHONE" appearance dark
TEST_RUNNER_LOOK=dark tests dark test-without-building -only-testing:$T/test6Looks
xcrun simctl ui "$PHONE" appearance light
xcrun simctl ui "$PHONE" content_size accessibility-extra-extra-extra-large
TEST_RUNNER_LOOK=large tests large test-without-building -only-testing:$T/test6Looks
xcrun simctl ui "$PHONE" content_size large
xcrun simctl keychain "$PHONE" reset
TEST_RUNNER_LOST=1 tests lost test-without-building -only-testing:$T/test7PasswordLost
# The app's own log, from its folder: what the engine did.
APP=$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.alpha data 2>/dev/null || true)
[ -n "$APP" ] && cp "$APP/Library/Application Support/Trackhop/log.txt" "$OUT/app-log.txt" 2>/dev/null || true
cp "$HOME"/Library/Logs/DiagnosticReports/Trackhop*.ips "$OUT/" 2>/dev/null || true
xcrun simctl delete "$PHONE" || true
exit $END
