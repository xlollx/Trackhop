#!/usr/bin/env bash
# The server image's tags, for .github/workflows/server.yml: is a version out, and is it out everywhere?
#
#   image_release.sh new <version> <image>...
#       "true" when no image has the version yet: it is to be built and pushed.
#   image_release.sh complete <version> <move latest: true|false> <image>...
#       After the push, and at every later run: the images a push that stopped half way left without the
#       version get it, copied from one that has it (the same image, never one built again), then "latest"
#       follows. A tag that is right already is not touched, and a version already out is never replaced.
#
# A registry that does not answer stops the script: it never guesses. Needs docker with buildx, signed in.
set -euo pipefail

# The digest a tag points to; nothing when the registry says there is no such tag.
digest() {
  local res
  if res=$(docker buildx imagetools inspect --format '{{.Manifest.Digest}}' "$1" 2>&1); then
    res=$(grep -oE 'sha256:[0-9a-f]{64}' <<<"$res" | head -n 1) || { echo "::error::$1: no digest in the registry's answer" >&2; return 1; }
    echo "$res"
  elif ! grep -qiE 'not found|manifest unknown|name unknown' <<<"$res"; then
    echo "::error::Could not tell whether $1 is published: $res" >&2
    return 1
  fi
}

copy() {
  echo "$2 <- $1"
  docker buildx imagetools create --prefer-index=false -t "$2" "$1"
}

command=${1:?new or complete}; version=${2:?version}; shift 2
[ -n "$version" ] || { echo "::error::no version" >&2; exit 1; }

case "$command" in
  new)
    for image in "$@"; do
      at=$(digest "$image:$version")
      if [ -n "$at" ]; then echo "$image:$version is out already: not built again." >&2; echo false; exit 0; fi
    done
    echo true
    ;;
  complete)
    latest=${1:?true or false}; shift
    source='' want=''
    for image in "$@"; do
      want=$(digest "$image:$version")
      if [ -n "$want" ]; then source="$image@$want"; break; fi
    done
    [ -n "$source" ] || { echo "::error::$version is on none of: $*" >&2; exit 1; }
    for image in "$@"; do
      at=$(digest "$image:$version")
      if [ -z "$at" ]; then copy "$source" "$image:$version"; at=$(digest "$image:$version"); fi
      if [ "$at" != "$want" ]; then echo "::error::$image:$version is ${at:-missing}, not $want" >&2; exit 1; fi
    done
    # Last: who follows "latest" gets it once the version is everywhere.
    if [ "$latest" = true ]; then
      for image in "$@"; do
        at=$(digest "$image:latest")
        if [ "$at" != "$want" ]; then copy "$source" "$image:latest"; at=$(digest "$image:latest"); fi
        if [ "$at" != "$want" ]; then echo "::error::$image:latest is ${at:-missing}, not $want" >&2; exit 1; fi
      done
    fi
    echo "$version is out on: $*"
    ;;
  *) echo "::error::$command: new or complete" >&2; exit 2 ;;
esac
