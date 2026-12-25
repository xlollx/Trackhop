#!/usr/bin/env bash
# The server image that has a browser beside it (server/Dockerfile, target `browser`), tried in its two ways:
#   try_browser_image.sh <image>
# as one container (the server answers, its browser opens a window, the server's data are closed to it), and
# as a second container of a network without internet. Says the size and what it takes in memory. No service
# is contacted: the window opens on an empty page of Trackhop's own.
set -euo pipefail
image=${1:?image}
one=trackhop-try-one two=trackhop-try-two net=trackhop-try
cleanup() { docker rm -f $one $two > /dev/null 2>&1 || true; docker network rm $net > /dev/null 2>&1 || true; }
trap cleanup EXIT
cleanup

fail() { echo "::error::$*"; docker logs $one 2>&1 | tail -n 30 || true; docker logs $two 2>&1 | tail -n 30 || true; exit 1; }
healthy() {
  for _ in $(seq 1 45); do [ "$(docker inspect -f '{{.State.Health.Status}}' "$1")" = healthy ] && return; sleep 2; done
  fail "$1 is not healthy"
}
memory() { docker stats --no-stream --format '{{.MemUsage}}' "$1"; }
# <container> <the state of Chromium's own sandbox, a pattern> <where>: a window opens and is read, and the check says
# how Chromium's own sandbox is. What it says is always printed, also when it fails.
check() {
  local out
  out=$(docker exec "$1" trackhop-entrypoint browser check 2>&1) || { echo "$out"; fail "the browser does not work $3"; }
  echo "$out"
  grep -qE "Chromium's own sandbox: ($2)" <<<"$out" || fail "$3 Chromium's own sandbox is not said, or not as it should be ($2)"
}
# The most it has taken since it started: with the browser's window open, on an empty page.
peak() { echo "$(($(docker exec "$1" cat /sys/fs/cgroup/memory.peak 2> /dev/null || echo 0) / 1000000)) MB"; }

echo "Size: $(docker run --rm --entrypoint du "$image" -smx / 2> /dev/null | cut -f 1) MB unpacked"

# One container, as from an app store of a NAS: root at the start, Docker's own rules.
docker run -d --name $one --health-interval 2s --health-start-period 0s "$image" > /dev/null
healthy $one
echo "One container, nobody signing in: $(memory $one)"
# On or OFF is up to Docker's own rules; that the check says which is up to us.
check $one 'on\.|OFF, ' "in one container"
echo "One container, at most, with a window: $(peak $one)"
# The browser's user is not the server's, and the other way round.
# Also what an earlier version left readable, and below the first folder: made up here, then a new start.
docker exec $one sh -c 'mkdir -p /data/users/anna && echo made-up > /data/users/anna/store.json && echo made-up > /data/old.log && chmod -R o+rX /data/users /data/old.log && chown -R songport:songport /data/users /data/old.log'
docker restart $one > /dev/null; healthy $one
readable=$(docker exec $one setpriv --reuid=browser --regid=browser --clear-groups -- find /data -path /data/browser -prune -o -type f -readable -printf '%P ' 2> /dev/null || true)
echo "Of the server's files its browser could read: ${readable:-none}"
if [ -n "$readable" ]; then fail "the browser's user reads the server's files"; fi
docker exec $one setpriv --reuid=songport --regid=songport --clear-groups -- ls /data/browser > /dev/null 2>&1 && fail "the server's user opens the browser's profiles"
# shellcheck disable=SC2016
program=$(docker exec $one sh -c 'for p in /proc/[0-9]*; do grep -qa "server[.]BrowserAgent" "$p/cmdline" 2>/dev/null && echo "${p#/proc/}" && exit; done; exit 1') || fail "the browser's program is not running"
# Its own user reads it: the container's root may not look into another user's program.
docker exec -u browser $one sh -c "tr '\\0' '\\n' < /proc/$program/environ" > "${TMPDIR:-/tmp}/trackhop-try-env"
grep -q '^TRACKHOP_BROWSER_KEY=' "${TMPDIR:-/tmp}/trackhop-try-env" || fail "the program's settings could not be read"
grep -q '^SONGPORT_' "${TMPDIR:-/tmp}/trackhop-try-env" && fail "the browser's program was given the server's settings"
rm -f "${TMPDIR:-/tmp}/trackhop-try-env"
# The rules of browser-policies.json hold in this Chromium: it shows no file of the container, and without them it does.
file_shown() {
  docker run --rm -u browser -e HOME=/tmp --network none --entrypoint chromium "$@" "$image" --headless=new --no-sandbox --user-data-dir=/tmp/rules --dump-dom file:///etc/debian_version 2> /dev/null || true
}
version=$(docker exec $one cat /etc/debian_version)
shown=$(file_shown); if grep -qF "$version" <<<"$shown"; then fail "the browser shows the container's files"; fi
shown=$(file_shown -v /dev/null:/etc/chromium/policies/managed/trackhop.json); grep -qF "$version" <<<"$shown" || fail "the look at the browser's rules proves nothing: without them no file is shown either"
# Whole, then searched: a search that leaves early would break the pipe it reads from.
logs=$(docker logs $one 2>&1)
grep "Chromium's own sandbox" <<<"$logs" | sort -u
said() { grep -q "$1" <<<"$logs" || fail "$2"; }
said "Chromium's own sandbox" "the state of Chromium's sandbox is not said"
said 'browser container: Chromium' "the server did not say how its browser is"
said 'Trackhop browser: ready' "the browser's program did not start"
said 'sign-in in the browser' "the server did not see the browser"

# The second container: a network with no way out, no privileges to gain, only its own command.
docker network create --internal $net > /dev/null
docker run -d --name $two --network $net --security-opt no-new-privileges --health-interval 2s --health-start-period 0s "$image" browser > /dev/null
healthy $two
echo "Second container, nobody signing in: $(memory $two)"
check $two 'on\.|OFF, ' "as a second container"
echo "Second container, at most, with a window: $(peak $two)"
docker exec $two curl -fsS -m 5 https://example.com > /dev/null 2>&1 && fail "the second container has a way out of its own"
# The same without Docker's filter of system calls: is Chromium's own sandbox on then?
docker rm -f $two > /dev/null
docker run -d --name $two --network $net --security-opt no-new-privileges --security-opt seccomp=unconfined --health-interval 2s --health-start-period 0s "$image" browser > /dev/null
healthy $two
echo "The second container without Docker's seccomp filter:"
# On: the guide (docs/guide/docker.md) sends people here to turn it on. A kernel that lets no ordinary user make namespaces refuses it all the same; GitHub's machines allow it.
check $two 'on\.' "without Docker's seccomp filter"
echo "The browser image works on $(uname -m), $(docker version -f '{{.Server.Version}}'), $(docker info -f '{{.SecurityOptions}}')."
