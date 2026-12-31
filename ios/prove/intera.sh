#!/usr/bin/env bash
# The whole app (app-intera) on a fresh simulator, on a Mac, against the made-up TIDAL: intera.sh <folder for pictures and logs>
# PART: "app" for the app's own tests, "ways" for the sign-ins, "real" for the sign-ins and a look at the real sites; "tour" for the newer pages alone; none: the first two.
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
SLOW=1.5 NAPS=1 python3 prove/tidal-finto.py 18080 "$OUT/tidal.log" & FAKE=$!
trap 'kill $FAKE 2>/dev/null || true; xcrun simctl delete "$PHONE" || true' EXIT
# The connectors whose sign-in is their own page, in the list already: the tests start from there.
connectors() { python3 - "$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.whole data)/Library/Application Support/Trackhop" <<'PY'
import json, os, sys
sys.path.insert(0, "prove"); import siti
d = sys.argv[1]; os.makedirs(d, exist_ok=True); f = d + "/store.json"
s = json.load(open(f)) if os.path.exists(f) else {}
g = s.setdefault("settings", {}); g["connectorsInit"] = True; g["appLock"] = False
g["connectors"] = "ytm apple_bridge apple spotify_bridge deezer_bridge soundcloud amazon audiomack_web tunefind_web liveone_web gaana_web qobuz_web anghami_web clonehero".split()
g.setdefault("clientIds", {})["apple"] = siti.APPLE_DEV
json.dump(s, open(f, "w"))
# An app with data in it was there before: nothing new to be told, or its sheet lies over the first page.
os.makedirs(d + "/kv", exist_ok=True)
if not os.path.exists(d + "/kv/ui.json"): json.dump({"welcome": "done", "whatsNew": "99"}, open(d + "/kv/ui.json", "w"))
PY
}
# A look at the first page of the real sites whose robots.txt allows it (nothing is typed there), then every sign-in on a made-up one.
ways() {
  xcrun simctl terminate "$PHONE" com.xlollx.trackhop.whole 2>/dev/null || true
  connectors
  # Two songs of a game in a folder a person made in Trackhop's own place in Files.
  SONGS="$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.whole data)/Documents/Band songs"
  for n in 1 2; do mkdir -p "$SONGS/Set/Song $n" && printf '[song]\nname = Made-up %s\nartist = Nobody\nalbum = None\nsong_length = 180000\n' $n > "$SONGS/Set/Song $n/song.ini"; done
  TEST_RUNNER_WAYS=1 TEST_RUNNER_REAL=$([ "${PART:-}" = real ] && echo 1) TEST_RUNNER_SHOTS="$OUT/shots" TEST_RUNNER_PRETEND=http://127.0.0.1:18080 xcodebuild test-without-building "${XC[@]}" -only-testing:TrackhopUITests/WaysInTests > "$OUT/ways.log" 2>&1 || END=1
  grep -E "error:|Test [Cc]ase|\*\* |^WAY |^REAL " "$OUT/ways.log" | awk '!s[$0]++' | cut -c1-400 | head -80 || true
  curl -s http://127.0.0.1:18080/seen > "$OUT/seen.json" || true
  echo "YouTube Music's calls from a page of the site: $(grep -c '^POST - /youtubei/' "$OUT/tidal.log" || true), others: $(grep -c '^POST music.youtube.com /youtubei/' "$OUT/tidal.log" || true)"
  xcrun simctl spawn "$PHONE" log show --last 20m --style compact --predicate 'process == "Trackhop" AND eventMessage CONTAINS "Trackhop:"' > "$OUT/ways-said.txt" 2>/dev/null || true
}
XC=(-project app-intera/Trackhop.xcodeproj -scheme Trackhop -configuration Release -destination "id=$PHONE" -derivedDataPath build/xcode-intera CODE_SIGN_IDENTITY=-)
# Just made, Xcode may not know it yet (run 51822958740 stopped here).
for i in 1 2 3 4 5 6; do xcodebuild -showdestinations -project app-intera/Trackhop.xcodeproj -scheme Trackhop 2>/dev/null | grep -q "$PHONE" && break; sleep 10; done
xcodebuild build-for-testing "${XC[@]}" > "$OUT/build.log" 2>&1 || { grep -E "error:|\*\* " "$OUT/build.log" | sort -u | head -40; exit 1; }
END=0
# A list in the folder the app has in Files, where a person would put it.
xcrun simctl install "$PHONE" build/xcode-intera/Build/Products/Release-iphonesimulator/Trackhop.app && cp prove/songs.csv "$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.whole data)/Documents/From the phone.csv" || echo "no list in Files"
case "${PART:-}" in ways|real) ways; exit $END;; esac
TEST_RUNNER_SHOTS="$OUT/shots" TEST_RUNNER_PRETEND=http://127.0.0.1:18080 xcodebuild test-without-building "${XC[@]}" $([ "${PART:-}" = tour ] && echo -only-testing:TrackhopUITests/WholeUITests/test1SignInToTidal || echo -skip-testing:TrackhopUITests/PhoneUITests) -resultBundlePath "$OUT/whole.xcresult" > "$OUT/whole.log" 2>&1 || END=1
grep -E "error:|Test [Cc]ase|\*\* " "$OUT/whole.log" | sort -u | head -40 || true
# A sync of minutes, on the same phone, signed in by the tests above: 900 songs of a list, on a service that takes its time.
xcrun simctl terminate "$PHONE" com.xlollx.trackhop.whole 2>/dev/null || true
DATA="$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.whole data)/Library/Application Support/Trackhop"
python3 - "$DATA" <<'PY' || END=1
import json, os, sys
d = sys.argv[1]; os.makedirs(d + "/csv", exist_ok=True)
open(d + "/csv/Slow list.csv", "w").write("Title,Artist\n" + "".join("Slow song %d,Slow band\n" % i for i in range(1, 901)))
s = json.load(open(d + "/store.json")); ref = lambda p, i, n: {"provider": p, "playlistId": i, "playlistName": n}
s["jobs"] = [{"id": "slow", "name": "Slow list", "source": ref("csv", "Slow list", "Slow list"), "target": ref("tidal", "pl-3", "Slow evening")}]
s.setdefault("settings", {})["appLock"] = False
json.dump(s, open(d + "/store.json", "w"))
print("sign-ins in the app's folder:", os.path.exists(d + "/tokens.json"))
PY
[ "${PART:-}" = tour ] || TEST_RUNNER_LONG=1 TEST_RUNNER_SHOTS="$OUT/shots" TEST_RUNNER_PRETEND=http://127.0.0.1:18080 xcodebuild test-without-building "${XC[@]}" -only-testing:TrackhopUITests/WholeUITests/testLongSync > "$OUT/long.log" 2>&1 || END=1
[ "${PART:-}" = tour ] || grep -E "error:|Test [Cc]ase|\*\* " "$OUT/long.log" | sort -u | head -20 || true
# The newer pages one after the other, on the same phone, with something to show on each (prove/giro.py).
xcrun simctl terminate "$PHONE" com.xlollx.trackhop.whole 2>/dev/null || true
# Xcode puts the app on the phone again for every run of tests, and its folder goes to another address with it: asked again.
DATA="$(xcrun simctl get_app_container "$PHONE" com.xlollx.trackhop.whole data)/Library/Application Support/Trackhop"
python3 prove/giro.py "$DATA" || END=1
TEST_RUNNER_TOUR="$DATA" TEST_RUNNER_SHOTS="$OUT/shots" TEST_RUNNER_PRETEND=http://127.0.0.1:18080 xcodebuild test-without-building "${XC[@]}" -only-testing:TrackhopUITests/WholeUITests/testTour > "$OUT/tour.log" 2>&1 || END=1
grep -E "error:|Test [Cc]ase|\*\* |^TOUR " "$OUT/tour.log" | awk '!s[$0]++' | cut -c1-300 | head -60 || true
python3 - "$OUT/tidal.log" <<'PY' | tee "$OUT/searched.txt" || true
import collections, re, sys
n = collections.Counter(re.findall(r"slow(?:%20|\+|%2520)song(?:%20|\+|%2520)(\d+)", open(sys.argv[1]).read().lower()))
print("%d songs searched, %d of them more than once" % (len(n), sum(1 for v in n.values() if v > 1)))
PY
[ "${PART:-}" != tour ] || exit $END
[ "${PART:-}" = app ] || ways
xcrun simctl spawn "$PHONE" log show --last 30m --style compact --predicate 'process == "Trackhop" AND eventMessage CONTAINS "Trackhop:"' > "$OUT/said.txt" 2>/dev/null || true
grep -m3 "nothing to unlock" "$OUT/said.txt" || true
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
  xcrun simctl bootstatus "$SMALL" -b > /dev/null
  # Just made, Xcode may not know it yet.
  for i in 1 2 3 4 5 6; do xcodebuild -showdestinations -project app-intera/Trackhop.xcodeproj -scheme Trackhop 2>/dev/null | grep -q "$SMALL" && break; sleep 10; done
  xcrun simctl ui "$SMALL" appearance dark || true; mkdir -p "$OUT/shots-375"
  TEST_RUNNER_SHOTS="$OUT/shots-375" TEST_RUNNER_PRETEND=http://127.0.0.1:18080 xcodebuild test-without-building "${XC[@]/id=$PHONE/id=$SMALL}" -only-testing:TrackhopUITests/WholeUITests/test1SignInToTidal -only-testing:TrackhopUITests/WholeUITests/test9LookAtThePages > "$OUT/small.log" 2>&1 || END=1
  grep -E "error:|Test [Cc]ase" "$OUT/small.log" | sort -u | head -20 || true
  xcrun simctl launch "$SMALL" com.xlollx.trackhop.whole || true; sleep 8
  lsof -nP -iTCP -sTCP:LISTEN | grep -i trackhop | tee "$OUT/ports.txt" || true
  xcrun simctl delete "$SMALL" || true
} || true
grep -h "^AUDIT" "$OUT/whole.log" "$OUT/small.log" > "$OUT/audit.txt" 2>/dev/null || true
cp "$HOME"/Library/Logs/DiagnosticReports/Trackhop*.ips "$OUT/" 2>/dev/null || true
exit $END
