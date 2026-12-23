#!/usr/bin/env bash
# Trackhop Desktop updating itself, for real, on this computer (desktop-update.yml):
#
#   server/desktop/update-e2e.sh <targz|deb|msi|zip|dmg>
#
# 1. Three builds (server/desktop/package.sh) that trust a throwaway key made for this run only
#    (UpdateKeys.java, gradle -PdesktopUpdateTestKey; never the release key): this version, a newer one
#    made so that it does not start (its main class spoils the data, then ends, as a very bad release
#    would), and a newer one still, whole. Each release's files get a SHA256SUMS signed with that key, and a
#    stand-in for GitHub serves them on 127.0.0.1 (update-e2e-server.py, SONGPORT_UPDATE_SOURCE).
# 2. This version installed as people install it (the .tar.gz unpacked, the .deb through apt, the .msi
#    per user, the .zip unpacked, the app copied from the .dmg into ~/Applications), with some data in it,
#    "Update automatically" on (offered by these test builds only: DesktopUpdater.AUTOMATIC), and started.
#    The .deb stops there: Trackhop must only tell about the new version and link to it, whoever asks.
# 3. Releases that must be refused, one after the other: signed with another key, a file altered after the
#    signature, a download cut half way, an old release's signed list under a new number, an older version,
#    and a good one that was taken back after it was made ready.
# 4. The broken version, first with its files changed on the disk between the check and the installation
#    (refused), then as released: Trackhop must install it, see it not start and go back to this version
#    and to the data it had, started again ("ROLLED_BACK"). On Linux by "Update now", as its owner.
# 5. The whole one: Trackhop must end up on it, started, with its data ("INSTALLED") and nothing left over.
#
# Only /health is asked while an automatic update is awaited: a page asked would put it off
# (DesktopUpdater.quiet). GRADLE (default: gradle) and GRADLE_ARGS (default: --no-daemon) for the
# builds; SKIP_BUILD=1 reuses the builds of the last run, ONLY_BUILD=1 stops once they are made.
set -euo pipefail
kind=${1:?usage: update-e2e.sh <targz|deb|msi|zip|dmg>}
root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
e2e="$root/server/build/update-e2e"
logs="$e2e/logs"
gradle=${GRADLE:-gradle}
read -r -a gradle_args <<< "${GRADLE_ARGS:---no-daemon}"
port=18642
app_url=http://127.0.0.1:8642

v0=$(tr -d '[:space:]' < server/VERSION)
IFS=. read -r major minor patch <<< "$v0"
v1="$major.$minor.$((patch + 21))"
v2="$major.$minor.$((patch + 22))"
# The releases to refuse; the last is older than this version.
bad_key="$major.$minor.$((patch + 11))"; altered="$major.$minor.$((patch + 12))"
cut="$major.$minor.$((patch + 13))"; replayed="$major.$minor.$((patch + 14))"; older=0.1.0

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) os=windows ;;
  Darwin) os=macos ;;
  *) os=linux ;;
esac
suffix=linux; [ "$(uname -m)" = aarch64 ] && suffix=linux-arm64
mac_arch=$(uname -m); [ "$mac_arch" = x86_64 ] && mac_arch=x64
asset() { # version
  case "$kind" in
    targz) echo "Trackhop-Desktop-v$1-$suffix.tar.gz" ;;
    deb) echo "Trackhop-Desktop-v$1-$suffix.deb" ;;
    msi) echo "Trackhop-Desktop-v$1-windows.msi" ;;
    zip) echo "Trackhop-Desktop-v$1-windows.zip" ;;
    dmg) echo "Trackhop-Desktop-v$1-macos-$mac_arch.dmg" ;;
    *) echo "unknown kind $kind" >&2; exit 2 ;;
  esac
}

# Where this kind installs, and where Trackhop keeps its data and its updates (Desktop.kt, DesktopUpdater.kt).
case "$kind" in
  targz) app_root="$HOME/apps/Trackhop"; launcher="$app_root/bin/Trackhop"; jars="$app_root/lib/app" ;;
  deb) app_root=/opt/trackhop; launcher="$app_root/bin/Trackhop"; jars="$app_root/lib/app" ;;
  msi) app_root="$(cygpath -u "$LOCALAPPDATA")/Trackhop"; launcher="$app_root/Trackhop.exe"; jars="$app_root/app" ;;
  zip) app_root="$HOME/apps/Trackhop"; launcher="$app_root/Trackhop.exe"; jars="$app_root/app" ;;
  dmg) app_root="$HOME/Applications/Trackhop.app"; launcher="$app_root/Contents/MacOS/Trackhop"; jars="$app_root/Contents/app" ;;
esac
case "$os" in
  windows) data="$(cygpath -u "$APPDATA")/Trackhop"; work="$(cygpath -u "$LOCALAPPDATA")/Trackhop-updates" ;;
  macos) data="$HOME/Library/Application Support/Trackhop"; work="$HOME/Library/Caches/Trackhop/updates" ;;
  *) data="${XDG_DATA_HOME:-$HOME/.local/share}/trackhop"; work="${XDG_CACHE_HOME:-$HOME/.cache}/trackhop/updates" ;;
esac
state="$data/desktop-update/state.properties"
started="$data/desktop-update/started.properties"

# ---------------------------------------------------------------- 1. the builds

# A main class that spoils the data and ends: the version that does not start.
broken_jar() { # jar
  local d
  d=$(mktemp -d)
  mkdir -p "$d/src/com/xlollx/songport/server" "$d/classes"
  cat > "$d/src/com/xlollx/songport/server/DesktopKt.java" <<'JAVA'
package com.xlollx.songport.server;

import java.io.File;
import java.nio.file.Files;

/** update-e2e.sh's broken version: it rewrites the data its own way, then ends before it answers. */
public class DesktopKt {
    public static void main(String[] args) throws Exception {
        String os = System.getProperty("os.name"), home = System.getProperty("user.home"), xdg = System.getenv("XDG_DATA_HOME");
        File data = os.startsWith("Windows") ? new File(System.getenv("APPDATA"), "Trackhop")
            : os.startsWith("Mac") ? new File(home, "Library/Application Support/Trackhop")
            : new File(xdg == null || xdg.isBlank() ? home + "/.local/share" : xdg, "trackhop");
        Files.writeString(new File(data, "store.json").toPath(), "{\"spoiled\":true}");
        Files.writeString(new File(data, "spoiled.json").toPath(), "spoiled");
        File[] lists = new File(data, "csv").listFiles();
        if (lists != null) for (File f : lists) f.delete();
        System.exit(3);
    }
}
JAVA
  javac -encoding UTF-8 -d "$d/classes" "$d/src/com/xlollx/songport/server/DesktopKt.java"
  rm -f "$1"
  jar --create --file "$1" -C "$d/classes" .
  rm -rf "$d"
}

build() { # version [broken]
  local v=$1 out="$e2e/releases/server-v$1"
  echo "== Building $v${2:+ ($2)}"
  printf '%s\n' "$v" > server/VERSION
  "$gradle" -p server installDist desktopLibs -PdesktopUpdateTestKey="$pub" "${gradle_args[@]}" -q
  if [ "${2:-}" = broken ]; then broken_jar "server/build/install/songport-server/lib/songport-server-$v.jar"; fi
  rm -rf dist
  server/desktop/package.sh > "$logs/package-$v.log" 2>&1 || { cat "$logs/package-$v.log"; return 1; }
  rm -rf "$out" && mkdir -p "$out"
  mv dist/* "$out"/
  java server/desktop/UpdateKeys.java sums "$out" > /dev/null
  java server/desktop/UpdateKeys.java sign "$e2e/keys/private.pk8" "$out/SHA256SUMS"
}

if [ "${SKIP_BUILD:-}" != 1 ]; then
  rm -rf "$e2e"
  mkdir -p "$e2e/keys" "$logs"
  # The throwaway key: made here, trusted by these builds only, gone with the runner.
  pub=$(java server/desktop/UpdateKeys.java generate "$e2e/keys" | tail -1)
  trap 'printf "%s\n" "$v0" > server/VERSION' EXIT
  build "$v0"
  build "$v1" broken
  build "$v2"
  printf '%s\n' "$v0" > server/VERSION
  trap - EXIT
fi
mkdir -p "$logs"
for v in "$v0" "$v1" "$v2"; do
  java server/desktop/UpdateKeys.java verify "$e2e/keys/public.txt" "$e2e/releases/server-v$v/SHA256SUMS"
done
# desktop.yml's guard against these very builds sees their key, in every kind of package.
if bash server/desktop/no-test-key.sh "$e2e/releases/server-v$v0/$(asset "$v0")" 2> "$logs/no-test-key.log"; then echo "the test key was not seen" >&2; exit 1; fi
grep -q "trusts the test key" "$logs/no-test-key.log" || { cat "$logs/no-test-key.log" >&2; exit 1; }
[ "${ONLY_BUILD:-}" != 1 ] || exit 0

# ---------------------------------------------------------------- the releases to refuse

# A release named $1 whose package is this version's, signed as it should be; what is wrong comes after.
fake() { # version
  local out="$e2e/releases/server-v$1"
  rm -rf "$out" && mkdir -p "$out"
  cp "$e2e/releases/server-v$v0/$(asset "$v0")" "$out/$(asset "$1")"
  java server/desktop/UpdateKeys.java sums "$out" > /dev/null
  java server/desktop/UpdateKeys.java sign "$e2e/keys/private.pk8" "$out/SHA256SUMS"
}
fake "$older"
fake "$bad_key"
java server/desktop/UpdateKeys.java generate "$e2e/other-keys" > /dev/null
java server/desktop/UpdateKeys.java sign "$e2e/other-keys/private.pk8" "$e2e/releases/server-v$bad_key/SHA256SUMS"
fake "$altered"
printf 'x' | dd of="$e2e/releases/server-v$altered/$(asset "$altered")" bs=1 seek=100000 conv=notrunc 2> /dev/null
fake "$cut"
touch "$e2e/releases/server-v$cut/$(asset "$cut").cut"
fake "$replayed"
cp "$e2e/releases/server-v$v0/SHA256SUMS" "$e2e/releases/server-v$v0/SHA256SUMS.sig" "$e2e/releases/server-v$replayed/"

# ---------------------------------------------------------------- the stand-in for GitHub

python=$(command -v python3 || command -v python)
printf '%s\n' "$v1" > "$e2e/listed"
"$python" server/desktop/update-e2e-server.py "$e2e" "$port" 2> "$logs/stand-in.log" &
standin=$!

health() { curl -sf -m 3 "$app_url/health" > /dev/null 2>&1; }
prop() { sed -n "s/^$2=//p" "$1" 2>/dev/null | head -1 | tr -d '\r'; }

# Trackhop's port is fixed: another Trackhop answering on it would be taken for this one.
if health; then kill "$standin"; echo "Something already answers on $app_url: stop it first" >&2; exit 1; fi
started_app=

finish() {
  local code=$?
  set +e
  echo "== The app's log (updates)"
  grep -h '\[update\]' "$data/songport.log" 2>/dev/null | tail -120
  cp "$data/songport.log" "$logs/" 2>/dev/null
  cp "$state" "$started" "$logs/" 2>/dev/null
  cp "$work"/install-*.log "$work/helper.log" "$logs/" 2>/dev/null
  echo "== state.properties"; cat "$state" 2>/dev/null
  echo "== started.properties"; cat "$started" 2>/dev/null
  # Only the Trackhop this run started.
  [ -z "$started_app" ] || curl -sf -m 5 -X POST -H "Origin: $app_url" "$app_url/quit" > /dev/null 2>&1
  kill "$standin" 2>/dev/null
  exit "$code"
}
trap finish EXIT

# ---------------------------------------------------------------- 2. this version, installed

from="$e2e/releases/server-v$v0/$(asset "$v0")"
echo "== Installing $v0 ($kind)"
case "$kind" in
  targz) mkdir -p "$HOME/apps" && tar -xzf "$from" -C "$HOME/apps" ;;
  deb) sudo apt-get update -q > /dev/null; sudo apt-get install -y -q "$from" > "$logs/apt-install.log" 2>&1 || { cat "$logs/apt-install.log"; exit 1; } ;;
  msi)
    powershell -NoProfile -Command "\$p = Start-Process msiexec -ArgumentList '/i','$(cygpath -w "$from")','/qn','/norestart' -Wait -PassThru; exit \$p.ExitCode"
    ;;
  zip) mkdir -p "$HOME/apps" && "$(cygpath -u "${SYSTEMROOT:-C:\\Windows}")/System32/tar.exe" -xf "$(cygpath -w "$from")" -C "$(cygpath -w "$HOME/apps")" ;;
  dmg)
    mnt=$(mktemp -d)
    hdiutil attach -nobrowse -readonly -noautoopen -mountpoint "$mnt" "$from" > /dev/null
    mkdir -p "$HOME/Applications"
    ditto "$mnt/Trackhop.app" "$app_root"
    hdiutil detach "$mnt" -force > /dev/null
    ;;
esac
test -x "$launcher" || { echo "no launcher at $launcher" >&2; exit 1; }
test -f "$jars/songport-server-$v0.jar"

# Some data, to be found again at the end: a file playlist and a setting that is not the default.
mkdir -p "$data/desktop-update" "$data/csv"
printf 'auto=true\n' > "$state"
printf 'title,artist\nCaf\303\251,Someone\n' > "$data/csv/e2e list.csv"
csv_before=$(cksum < "$data/csv/e2e list.csv")

# On Linux "the browser" is ours: it notes the address Trackhop opens, which makes its visitor the owner.
opened="$e2e/opened"
if [ "$os" = linux ]; then
  mkdir -p "$e2e/bin"
  printf '#!/bin/sh\nprintf "%%s\\n" "$1" > "%s"\n' "$opened" > "$e2e/bin/xdg-open"
  chmod +x "$e2e/bin/xdg-open"
  export PATH="$e2e/bin:$PATH"
fi

start_app() {
  echo "== Starting Trackhop ($1)"
  started_app=1
  SONGPORT_UPDATE_SOURCE="http://127.0.0.1:$port" "$launcher" --background > "$logs/app-$1.log" 2>&1 &
  for _ in $(seq 1 120); do health && return 0; sleep 1; done
  echo "Trackhop did not answer" >&2
  return 1
}

stop_app() {
  curl -sf -m 5 -X POST -H "Origin: $app_url" "$app_url/quit" > /dev/null || true
  for _ in $(seq 1 30); do health || return 0; sleep 1; done
  echo "Trackhop did not quit" >&2
  return 1
}

settings() { curl -s -m 20 -o /dev/null -w '%{redirect_url}' -X POST -H "Origin: $app_url" "$@" "$app_url/settings"; }

# [version] is GitHub's newest from now on; "restart" lets Trackhop find out by itself.
offer() { printf '%s\n' "$1" > "$e2e/listed"; }
restart() {
  stop_app
  # Checked again at the start, not twelve hours later.
  sed -i.bak '/^checked=/d' "$data/updates.properties"
  start_app "$1"
}

update_log() { grep -h '\[update\]' "$data/songport.log" 2>/dev/null || true; }

# Until the log says [text] about updates ([times] times in all, once unless given), at most five minutes.
wait_log() { # text [times]
  local until=$((SECONDS + 300))
  while [ "$SECONDS" -lt "$until" ]; do
    if [ "$(update_log | grep -cF -- "$1")" -ge "${2:-1}" ]; then return 0; fi
    sleep 3
  done
  echo "Waited in vain for the log to say: $1 (${2:-1})" >&2
  return 1
}

# Until the helper has written [outcome] and Trackhop [version] answers again, at most 15 minutes.
wait_for() { # outcome version
  local until=$((SECONDS + 900))
  while [ "$SECONDS" -lt "$until" ]; do
    if [ "$(prop "$state" result)" = "$1" ] && [ "$(prop "$started" version)" = "$2" ] && health; then
      # Going back: the sign of life is the restarted one's, after the outcome was written.
      if [ "$1" != ROLLED_BACK ] || [ "$(prop "$started" at)" -gt "$(prop "$state" resultAt)" ]; then return 0; fi
    fi
    sleep 5
  done
  echo "Waited in vain for $1 with $2 running" >&2
  return 1
}

# The version in the app's folder (the .deb's own version carries jpackage's release: 1.2.3-1).
installed_version() { ls "$jars" | sed -n 's/^songport-server-\(.*\)\.jar$/\1/p'; }

data_is_there() {
  test "$(cksum < "$data/csv/e2e list.csv")" = "$csv_before" || { echo "the playlist changed" >&2; return 1; }
  grep -q '"isrcLookup": *false' "$data/store.json" || { echo "the setting is gone: $(head -c 300 "$data/store.json")" >&2; return 1; }
  test ! -e "$data/spoiled.json" || { echo "the broken version's file is still in the data" >&2; return 1; }
}

still_v0() { health && test "$(installed_version)" = "$v0" && test -z "$(prop "$state" result)" && data_is_there; }

# ---------------------------------------------------------------- the .deb: told about, never installed

if [ "$kind" = deb ]; then
  offer "$v2"
  start_app "$v0"
  settings -d action=check > /dev/null
  test "$(prop "$data/updates.properties" latest)" = "$v2"
  for _ in $(seq 1 30); do [ -s "$opened" ] && break; sleep 1; done
  curl -s -o /dev/null -c "$e2e/cookies" "$(cat "$opened")"
  curl -s -b "$e2e/cookies" "$app_url/settings" > "$logs/settings.html"
  grep -q "releases/tag/server-v$v2" "$logs/settings.html"
  if grep -q 'value="desktop-update' "$logs/settings.html"; then echo "the .deb is offered an update it does not install" >&2; exit 1; fi
  # Asked all the same, by its owner; and the helper started by hand on a plan.
  settings -b "$e2e/cookies" -d "action=desktop-update&version=$v2" > "$logs/asked.txt"
  if grep -q '/tools/task/' "$logs/asked.txt"; then echo "an update of the .deb was started" >&2; exit 1; fi
  mkdir -p "$work" && printf 'from=%s\nto=%s\n' "$v0" "$v2" > "$work/plan.properties"
  code=0; "$launcher" --update-helper "$work/plan.properties" || code=$?
  test "$code" -ne 0
  test ! -e "$work/helper.pid"
  rm -f "$work/plan.properties"
  sleep 70   # a turn of Desktop's timer, with "Update automatically" in the file
  if update_log | grep -q "preparing"; then echo "$v2 was prepared" >&2; exit 1; fi
  test ! -e "$work/$v2"
  health
  test "$(installed_version)" = "$v0"
  echo "OK: the .deb of $v0 tells about $v2, links to it and installs nothing"
  exit 0
fi

# ---------------------------------------------------------------- 3. releases that must be refused

offer "$older"
start_app "$v0"
settings -d action=isrc > /dev/null
sleep 2
stop_app
start_app "$v0, with data"
data_is_there

settings -d action=check > /dev/null
test "$(prop "$data/updates.properties" latest)" = "$older"
sleep 70
if update_log | grep -q "preparing"; then echo "$older is older, and was prepared" >&2; exit 1; fi
still_v0
echo "OK: $older, older than $v0, is not offered"

refused() { # version, what the log must say, what it is
  offer "$1"
  settings -d action=check > /dev/null
  wait_log "preparing $1"
  wait_log "$2"
  wait_log "$1 not made ready"
  still_v0
  test ! -e "$work/$1/$(asset "$1")" || { echo "the refused file of $1 was kept" >&2; exit 1; }
  test ! -e "$(dirname "$app_root")/.trackhop-update-$1" || { echo "$1 was unpacked" >&2; exit 1; }
  echo "OK: $3 is refused, and $v0 goes on"
}
refused "$bad_key" "server-v$bad_key: $(asset "$bad_key") refused: The release's signature is not Trackhop's" "a release signed with another key"
refused "$altered" "$(asset "$altered"): SHA-256 differs from the signed list" "a file altered after it was signed"
refused "$cut" "$(asset "$cut"): not downloaded" "a download cut half way"
refused "$replayed" "$(asset "$replayed") refused: $(asset "$replayed") is not in the release's signed list" "an old release's signed list under a new number"

# ---------------------------------------------------------------- 4. a version that does not start

# Made ready, then taken back by its maker (a draft again): not installed by itself, and forgotten.
offer "$v1"
restart "$v0, offered $v1"
wait_log "$v1 is ready to install"
offer "$older"
wait_log "$v1 is no longer the release to install"
still_v0
test ! -e "$work/ready.properties"
echo "OK: $v1, taken back before it was installed, is not installed"

offer "$v1"
settings -d action=check > /dev/null
wait_log "$v1 is ready to install" 2
case "$kind" in
  msi) changed="$work/$v1/$(asset "$v1")" ;;
  dmg) changed="$(dirname "$app_root")/.trackhop-update-$v1/Trackhop.app/Contents/app/songport-server-$v1.jar" ;;
  zip) changed="$(dirname "$app_root")/.trackhop-update-$v1/Trackhop/app/songport-server-$v1.jar" ;;
  *) changed="$(dirname "$app_root")/.trackhop-update-$v1/Trackhop/lib/app/songport-server-$v1.jar" ;;
esac
printf 'x' >> "$changed"
wait_log "the helper did not go ahead"
still_v0
echo "OK: $v1, changed on the disk after its check, is not installed, and $v0 never closed"

if [ "$os" = linux ]; then
  rm -f "$opened"
  sed 's/^auto=.*/auto=false/' "$state" > "$state.new" && mv "$state.new" "$state"
fi
restart "$v0, offered $v1 again"
if [ "$os" = linux ]; then
  # By hand, as the person does: the owner's page, then Update now.
  settings -d action=check > /dev/null
  for _ in $(seq 1 30); do [ -s "$opened" ] && break; sleep 1; done
  test "$(settings -d "action=desktop-update&version=$v1" | sed 's/?.*//')" = "$app_url/settings"
  echo "OK: Update now is refused to anybody but the owner"
  curl -s -o /dev/null -c "$e2e/cookies" "$(cat "$opened")"
  curl -s -b "$e2e/cookies" "$app_url/settings" | grep -q 'value="desktop-update"'
  settings -b "$e2e/cookies" -d "action=desktop-update&version=$older" | grep -q 'err='
  settings -b "$e2e/cookies" -d "action=desktop-update&version=$v1" | grep -q '/tools/task/'
fi
wait_for ROLLED_BACK "$v0"
test "$(installed_version)" = "$v0"
data_is_there
case ",$(prop "$state" failed)," in *",$v1,"*) ;; *) echo "$v1 is not marked as failed" >&2; exit 1 ;; esac
echo "OK: $v1 did not start, and Trackhop went back to $v0 and its data"

# ---------------------------------------------------------------- 5. a version that does

sed 's/^auto=.*/auto=true/' "$state" > "$state.new" && mv "$state.new" "$state"
offer "$v2"
# Closed by the person in its first seconds, under the helper's eyes: not taken for a crash.
restart "$v0, offered $v2"
for _ in $(seq 1 60); do [ -e "$work/plan.properties" ] || break; sleep 1; done
test ! -e "$work/plan.properties"
test "$(prop "$state" result)" = ROLLED_BACK
wait_for INSTALLED "$v2"
test "$(installed_version)" = "$v2"
data_is_there
test ! -e "$data/desktop-update/before"
case "$kind" in
  targz|zip|dmg)
    left=$(ls -A "$(dirname "$app_root")" | grep '^\.trackhop-' || true)
    [ -z "$left" ] || { echo "left beside the app: $left" >&2; exit 1; } ;;
  msi) test -f "$work/installed/$(asset "$v2")" ;;
esac
echo "OK: Trackhop updated itself from $v0 to $v2 ($kind)"
