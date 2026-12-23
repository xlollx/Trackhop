#!/usr/bin/env bash
# Two Navidrome servers on this machine for the tests, without Docker (a macOS runner has none):
#   navidrome.sh up <folder>     # http://127.0.0.1:4533 (library a) and :4534 (library b), user "tester", password "tester"
#   navidrome.sh down <folder>
set -euo pipefail
VERSION=0.58.0
HERE=$(cd "$(dirname "$0")" && pwd)
D=${2:?folder}
if [ "${1:-}" = down ]; then for s in a b; do [ -f "$D/$s.pid" ] && kill "$(cat "$D/$s.pid")" 2>/dev/null || true; done; exit 0; fi
mkdir -p "$D"
case "$(uname -s)-$(uname -m)" in
  Linux-x86_64) P=linux_amd64 SUM=a9bfbad658e47f2bb141e31d51487d2331b52d80ac30de430623224a956a0337 ;;
  Darwin-arm64) P=darwin_arm64 SUM=72e36c7d3014a2f3afc7e39bcb6ebbae1d91f3b1ca9a68b779a1a1483c710bf5 ;;
  *) echo "no Navidrome for $(uname -sm)" >&2; exit 1 ;;
esac
if [ ! -x "$D/navidrome" ]; then
  curl -fsSL --retry 5 -o "$D/nd.tgz" "https://github.com/navidrome/navidrome/releases/download/v$VERSION/navidrome_${VERSION}_$P.tar.gz"
  echo "$SUM  $D/nd.tgz" | shasum -a 256 -c -
  tar -xzf "$D/nd.tgz" -C "$D" navidrome
  # A Mac runs no program without a signature, not even one of nobody's.
  if [ "$(uname -s)" = Darwin ]; then codesign --force --sign - "$D/navidrome"; fi
fi
[ -d "$D/music" ] || python3 "$HERE/songs.py" "$D/music"
json() { python3 -c "import json,sys; print(json.load(sys.stdin)$1)"; }
for s in a b; do
  [ $s = a ] && port=4533 want=10 || { port=4534; want=306; }
  mkdir -p "$D/data-$s"
  # No services outside, no pictures looked for: the servers answer the tests and nothing else.
  ND_MUSICFOLDER="$D/music/$s" ND_DATAFOLDER="$D/data-$s" ND_PORT=$port ND_ADDRESS=127.0.0.1 ND_LOGLEVEL=warn ND_ENABLEINSIGHTSCOLLECTOR=false \
    ND_ENABLEEXTERNALSERVICES=false nohup "$D/navidrome" > "$D/$s.log" 2>&1 &
  echo $! > "$D/$s.pid"
  for _ in $(seq 60); do curl -sf -o /dev/null "http://127.0.0.1:$port/ping" && break; sleep 1; done
  curl -s -o /dev/null -H 'Content-Type: application/json' -X POST "http://127.0.0.1:$port/auth/createAdmin" -d '{"username":"tester","password":"tester"}'
  n=0
  for _ in $(seq 90); do
    n=$(curl -s "http://127.0.0.1:$port/rest/getScanStatus?u=tester&p=tester&v=1.16.1&c=prove&f=json" | json '["subsonic-response"]["scanStatus"].get("count",0)' 2>/dev/null || echo 0)
    [ "$n" -ge $want ] && break; sleep 1
  done
  echo "Navidrome $s on $port: $n songs of $want"
  [ "$n" -ge $want ] || { tail -20 "$D/$s.log" >&2; exit 1; }
done
