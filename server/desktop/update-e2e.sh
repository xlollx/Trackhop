#!/usr/bin/env bash
# Trackhop Desktop updating itself, for real, on this computer (desktop-update.yml):
#
#   server/desktop/update-e2e.sh <targz|deb|msi|zip|dmg>
#
# 1. Three builds (server/desktop/package.sh) that trust a throwaway key made for this run only
#    (UpdateKeys.java, gradle -PdesktopUpdateTestKey; never the release key): this version, the next one
#    made so that it does not start (its main class ends at once, as a broken release would), and the
#    one after, whole. Each release's files get a SHA256SUMS signed with that key, and a stand-in for
#    GitHub serves them on 127.0.0.1 (update-e2e-server.py, SONGPORT_UPDATE_SOURCE).
# 2. This version installed as people install it (the .tar.gz unpacked, the .deb through apt, the .msi
#    per user, the .zip unpacked, the app copied from the .dmg into ~/Applications), "Update
#    automatically" on, and started.
# 3. The broken version offered: Trackhop must download it, check it, install it, see it not start and
#    go back to this version, started again ("ROLLED_BACK").
# 4. The whole one offered: Trackhop must end up on it, started ("INSTALLED"), with nothing left beside it.
#
# Only /health is asked meanwhile: a page asked would put the automatic update off (DesktopUpdater.quiet).
# GRADLE (default: gradle) and GRADLE_ARGS (default: --no-daemon) for the builds; SKIP_BUILD=1 reuses
# the builds of the last run, ONLY_BUILD=1 stops once they are made.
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
v1="$major.$minor.$((patch + 1))"
v2="$major.$minor.$((patch + 2))"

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

# A main class that ends at once: the version that does not start.
broken_jar() { # jar
  local d
  d=$(mktemp -d)
  mkdir -p "$d/src/com/xlollx/songport/server" "$d/classes"
  cat > "$d/src/com/xlollx/songport/server/DesktopKt.java" <<'JAVA'
package com.xlollx.songport.server;

/** update-e2e.sh's broken version: it ends as soon as it starts, before it answers. */
public class DesktopKt {
    public static void main(String[] args) {
        System.err.println("update-e2e: this version does not start");
        System.exit(3);
    }
}
JAVA
  javac -d "$d/classes" "$d/src/com/xlollx/songport/server/DesktopKt.java"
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
[ "${ONLY_BUILD:-}" != 1 ] || exit 0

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
  grep -h '\[update\]' "$data/songport.log" 2>/dev/null | tail -80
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
  deb) sudo apt-get install -y -q "$from" > "$logs/apt-install.log" 2>&1 || { cat "$logs/apt-install.log"; exit 1; } ;;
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

mkdir -p "$data/desktop-update"
printf 'auto=true\n' > "$state"

start_app() {
  echo "== Starting Trackhop ($1)"
  started_app=1
  SONGPORT_UPDATE_SOURCE="http://127.0.0.1:$port" "$launcher" --background > "$logs/app-$1.log" 2>&1 &
  for _ in $(seq 1 120); do health && return 0; sleep 1; done
  echo "Trackhop did not answer" >&2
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

# ---------------------------------------------------------------- 3. a version that does not start

start_app "$v0"
echo "== Offering $v1, which does not start"
wait_for ROLLED_BACK "$v0"
test "$(installed_version)" = "$v0"
case ",$(prop "$state" failed)," in *",$v1,"*) ;; *) echo "$v1 is not marked as failed" >&2; exit 1 ;; esac
echo "OK: $v1 did not start, and Trackhop went back to $v0"

# ---------------------------------------------------------------- 4. a version that does

curl -sf -m 5 -X POST -H "Origin: $app_url" "$app_url/quit" > /dev/null
for _ in $(seq 1 30); do health || break; sleep 1; done
printf '%s %s\n' "$v2" "$v1" > "$e2e/listed"
# Checked again at the start, not twelve hours later.
sed -i.bak '/^checked=/d' "$data/updates.properties"
start_app "$v0, again"
echo "== Offering $v2"
wait_for INSTALLED "$v2"
test "$(installed_version)" = "$v2"
case "$kind" in
  targz|zip|dmg)
    left=$(ls -A "$(dirname "$app_root")" | grep '^\.trackhop-' || true)
    [ -z "$left" ] || { echo "left beside the app: $left" >&2; exit 1; } ;;
  msi|deb) test -f "$work/installed/$(asset "$v2")" ;;
esac
echo "OK: Trackhop updated itself from $v0 to $v2 ($kind)"
