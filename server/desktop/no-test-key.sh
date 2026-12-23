#!/usr/bin/env bash
# No package may trust the throwaway key of the updates' own test (gradle -PdesktopUpdateTestKey,
# desktop-update.yml): whoever ran that test could sign for it.
#
#   no-test-key.sh <package>...
#
# Opens each package and stops at one that carries the key, or that it cannot look into: the .msi only on
# Windows, the .dmg only on macOS, the .deb only where dpkg is (desktop.yml's package job runs it on each
# system). A name it does not know is refused too.
set -euo pipefail
stop() { echo "::error::$1" >&2; exit 1; }
[ $# -gt 0 ] || stop "no package given"
# Python reads the archives: there is no unzip on GitHub's Windows machines.
python=$(command -v python3 || command -v python) || stop "python is needed"
d=$(mktemp -d)
mounted=''
clean() { [ -z "$mounted" ] || hdiutil detach "$mounted" -force > /dev/null 2>&1 || true; rm -rf "$d"; }
trap clean EXIT

for f in "$@"; do
  [ -s "$f" ] || stop "$f is not there"
  x="$d/x"; rm -rf "$x"; mkdir "$x"
  case "$f" in
    *.tar.gz) tar -xzf "$f" -C "$x" ;;
    *.zip|*.msix) "$python" -m zipfile -e "$f" "$x" ;;
    *.deb) dpkg-deb -x "$f" "$x" ;;
    *.dmg)
      mounted=$x
      hdiutil attach -nobrowse -readonly -noautoopen -mountpoint "$x" "$f" > /dev/null ;;
    *.msi)
      # Unpacked, not installed (an "administrative installation").
      MSYS2_ARG_CONV_EXCL='*' msiexec.exe /a "$(cygpath -aw "$f")" /qn "TARGETDIR=$(cygpath -aw "$x")" ;;
    *) stop "$f: not a package this script knows" ;;
  esac
  n=0
  while IFS= read -r jar; do
    n=$((n + 1))
    # The file is in every build, and empty but for the test's; anything else than that answer stops here.
    found=$("$python" -c '
import sys, zipfile
print("key" if zipfile.ZipFile(sys.argv[1]).read("desktop-update-test-key.txt").strip() else "empty")' "$jar" | tr -d '\r') || stop "$(basename "$f"): its songport-server jar could not be read"
    case "$found" in
      empty) ;;
      key) stop "$(basename "$f") trusts the test key of desktop-update.yml: never to be released" ;;
      *) stop "$(basename "$f"): no answer about the test key" ;;
    esac
  done < <(find "$x" -name 'songport-server-*.jar')
  [ "$n" -gt 0 ] || stop "$(basename "$f") holds no songport-server jar"
  if [ -n "$mounted" ]; then hdiutil detach "$mounted" -force > /dev/null; mounted=''; fi
  echo "$(basename "$f"): no test key"
done
