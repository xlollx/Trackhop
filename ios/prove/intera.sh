#!/usr/bin/env bash
# The whole app (app-intera) on a fresh simulator, on a Mac, against the made-up TIDAL: intera.sh <folder for pictures and logs>
# Before: ./gradlew :pagine:linkReleaseFrameworkIosSimulatorArm64 :pagine:pageFiles
set -euo pipefail
OUT=${1:?folder}; mkdir -p "$OUT/shots"; OUT=$(cd "$OUT" && pwd)
cd "$(dirname "$0")/.."
# The "e" models are 390 points wide, the most common width.
RUNTIME=$(xcrun simctl list runtimes available -j | python3 -c "
import json, sys
r = [x for x in json.load(sys.stdin)['runtimes'] if x['platform'] == 'iOS']
r.sort(key=lambda x: [int(n) for n in x['version'].split('.')])
print(r[-1]['identifier'] + '|' + next(d['identifier'] for d in sorted(r[-1]['supportedDeviceTypes'], key=lambda d: d['name'][-2:] not in ('6e', '7e')) if d['productFamily'] == 'iPhone' and 'Pro' not in d['name'] and 'Plus' not in d['name'] and 'Max' not in d['name']))")
echo "Simulator: $RUNTIME"
PHONE=$(xcrun simctl create "Trackhop whole" "${RUNTIME#*|}" "${RUNTIME%|*}")
xcrun simctl bootstatus "$PHONE" -b
xcrun simctl status_bar "$PHONE" override --time 9:41 --batteryState charged --batteryLevel 100 || true
python3 prove/tidal-finto.py 18080 "$OUT/tidal.log" & FAKE=$!
trap 'kill $FAKE 2>/dev/null || true; xcrun simctl delete "$PHONE" || true' EXIT
XC=(-project app-intera/Trackhop.xcodeproj -scheme Trackhop -configuration Release -destination "id=$PHONE" -derivedDataPath build/xcode-intera CODE_SIGN_IDENTITY=-)
xcodebuild build-for-testing "${XC[@]}" > "$OUT/build.log" 2>&1 || { grep -E "error:|\*\* " "$OUT/build.log" | sort -u | head -40; exit 1; }
END=0
# A list in the folder the app has in Files, where a person would put it.
xcrun simctl install "$PHONE" build/xcode-intera/Build/Products/Release-iphonesimulator/Trackhop.app && cp prove/songs.csv "$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.whole data)/Documents/From the phone.csv" || echo "no list in Files"
TEST_RUNNER_SHOTS="$OUT/shots" TEST_RUNNER_PRETEND=http://127.0.0.1:18080 xcodebuild test-without-building "${XC[@]}" -resultBundlePath "$OUT/whole.xcresult" > "$OUT/whole.log" 2>&1 || END=1
grep -E "error:|Test [Cc]ase|\*\* " "$OUT/whole.log" | sort -u | head -40 || true
# What it weighs in memory, a minute after the start and with nobody touching it.
SIMCTL_CHILD_PRETEND=http://127.0.0.1:18080 xcrun simctl launch "$PHONE" com.xlollx.trackhop.whole || true
sleep 20; ps -axo rss,command | grep -E "Trackhop.app/Trackhop|WebKit.WebContent" | grep -v grep | tee "$OUT/memory.txt" || true
# Another program on the same phone (a simulator shares the Mac's own network, so this shell is one): every page must be refused
# without the window's cookie, and nothing may answer on the address other machines reach.
{
  for p in / /connectors /tools /settings /api/v1/status /syncs /log '/unlock?c=guess' '/callback?code=x&state=y'; do
    printf '%s -> ' "$p"; curl -s -o "$OUT/other.txt" -w '%{http_code} %{redirect_url}' --max-time 10 "http://127.0.0.1:8642$p"; printf ' %s bytes, mentions the account: %s\n' "$(wc -c < "$OUT/other.txt" | tr -d ' ')" "$(grep -c tester "$OUT/other.txt" || true)"
  done
  LAN=$(ipconfig getifaddr en0 || true); echo "from the network ($LAN):"; curl -s -o /dev/null -w '%{http_code}\n' --max-time 5 "http://$LAN:8642/" || echo "no answer (curl $?)"
} | tee "$OUT/other-app.txt" || true
APP=$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.whole data 2>/dev/null || true)
[ -n "$APP" ] && cp -R "$APP/Library/Application Support/Trackhop" "$OUT/app-folder" 2>/dev/null || true
# The smallest screen iOS 15 and later still has (375 points): the same pages, as pictures.
SMALL=$(xcrun simctl create "Trackhop small" "com.apple.CoreSimulator.SimDeviceType.iPhone-SE-3rd-generation" "${RUNTIME%|*}") && {
  # The simulators share the Mac's network, and the first phone's app is still there with port 8642: this one must start
  # and work all the same, on another. And here the dark theme.
  xcrun simctl launch "$PHONE" com.xlollx.trackhop.whole || true
  xcrun simctl bootstatus "$SMALL" -b > /dev/null; xcrun simctl ui "$SMALL" appearance dark || true; mkdir -p "$OUT/shots-375"
  TEST_RUNNER_SHOTS="$OUT/shots-375" TEST_RUNNER_PRETEND=http://127.0.0.1:18080 xcodebuild test-without-building "${XC[@]/id=$PHONE/id=$SMALL}" -only-testing:TrackhopUITests/WholeUITests/test1SignInToTidal -only-testing:TrackhopUITests/WholeUITests/test9LookAtThePages > "$OUT/small.log" 2>&1 || END=1
  grep -E "error:|Test [Cc]ase" "$OUT/small.log" | sort -u | head -20 || true
  xcrun simctl launch "$SMALL" com.xlollx.trackhop.whole || true; sleep 8
  lsof -nP -iTCP -sTCP:LISTEN | grep -i trackhop | tee "$OUT/ports.txt" || true
  xcrun simctl delete "$SMALL" || true
} || true
grep -h "^AUDIT" "$OUT/whole.log" "$OUT/small.log" > "$OUT/audit.txt" 2>/dev/null || true
cp "$HOME"/Library/Logs/DiagnosticReports/Trackhop*.ips "$OUT/" 2>/dev/null || true
exit $END
