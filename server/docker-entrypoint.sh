#!/bin/sh
# Started as root (the image's default): the data folder becomes the server user's, then the server
# runs as that user, never as root. A folder Docker has just created for a bind mount (compose's
# ./trackhop-data, Unraid's appdata) or a platform's disk (Railway, Render) belongs to root, and the
# server could not write there. PUID and PGID pick another user, e.g. 99 and 100 on Unraid; root is
# never used. Started with --user (or a platform's own user): runs as it is.
#
# The `browser` image (server/Dockerfile) has a Chromium beside the server. With the command `browser` only
# that runs, for a second container next to the plain image (`browser check`: tries it and says so). Without it the server runs and the browser's
# own program beside it, as a user of its own that cannot read the server's data.
set -e
server=/opt/songport/bin/songport-server
browser=/opt/songport/bin/trackhop-browser
if [ "${1:-}" = browser ]; then
  shift
  home=${TRACKHOP_BROWSER_DATA:-/browser}
  export HOME="$home" TRACKHOP_BROWSER_DATA="$home"
  # `browser check` only tries the browser and leaves; without a word the container is the browser's (HEALTHCHECK).
  if [ $# = 0 ]; then : > /tmp/trackhop-only-browser; fi
  if [ "$(id -u)" != 0 ]; then exec "$browser" "$@"; fi
  mkdir -p "$home"
  if [ "$(stat -c %U "$home")" != browser ]; then chown -R browser:browser "$home" 2>/dev/null || true; fi
  exec setpriv --reuid=browser --regid=browser --clear-groups -- "$browser" "$@"
fi
data=${SONGPORT_DATA:-/data}
# Render gives the service's public address here; SONGPORT_URL, when set, wins.
if [ -z "${SONGPORT_URL:-}" ] && [ -n "${RENDER_EXTERNAL_URL:-}" ]; then export SONGPORT_URL="$RENDER_EXTERNAL_URL"; fi
if [ "$(id -u)" != 0 ]; then
  if [ -n "${TRACKHOP_WITH_BROWSER:-}" ] && [ -z "${TRACKHOP_BROWSER_HOST:-}" ]; then
    echo "Note: this container was started as a fixed user, so its browser cannot be kept apart from the server's data and does not start. Run it as a second container instead: https://trackhop.org/guide/docker#sign-in-with-the-browser" >&2
  fi
  exec "$server" "$@"
fi
uid=${PUID:-$(id -u songport)}
gid=${PGID:-$(id -g songport)}
if [ "$uid" = 0 ] || [ "$gid" = 0 ]; then echo "PUID and PGID cannot be 0: the server never runs as root" >&2; exit 1; fi
mkdir -p "$data"
# Only when the folder is someone else's: a volume already the user's is left as it is. A share that
# refuses chown (NFS with root_squash, SMB, rootless Podman) does not stop the start when the user can
# write there all the same; when it cannot, a sentence that says what to set.
if [ "$(stat -c %u:%g "$data")" != "$uid:$gid" ] && ! chown -R "$uid:$gid" "$data" 2>/dev/null; then
  if setpriv --reuid="$uid" --regid="$gid" --clear-groups -- test -w "$data"; then
    echo "Note: $data could not be given to uid $uid (a network share?), but that user can write there: starting." >&2
  else
    echo "The data folder $data cannot be written by uid $uid (gid $gid), and it could not be given to that user: set PUID and PGID to its owner ($(stat -c %u:%g "$data")), or let that user write there." >&2
    exit 1
  fi
fi
# The browser beside the server: its profiles in the same volume, in a folder only its own user can open.
if [ -n "${TRACKHOP_WITH_BROWSER:-}" ] && [ -z "${TRACKHOP_BROWSER_HOST:-}" ] && [ "${TRACKHOP_BROWSER:-}" != off ]; then
  home="$data/browser"
  # Given to the browser's user once: root does not walk again through a folder that user writes in.
  if ! { mkdir -p "$home" && { [ "$(stat -c %U "$home")" = browser ] || chown -R browser:browser "$home"; } && chmod 700 "$home" && setpriv --reuid=browser --regid=browser --clear-groups -- test -w "$home"; } 2>/dev/null; then
    # A share that keeps every file one user's, or a data folder closed to others: the profiles stay in the container and go with it.
    home=/browser
    echo "Note: the browser's profiles cannot be kept in $data (a network share, or a folder closed to other users): after an update of the container you sign in again." >&2
  fi
  key=$(head -c 48 /dev/urandom | od -An -tx1 | tr -d ' \n')
  export TRACKHOP_BROWSER_HOST=127.0.0.1:9333 TRACKHOP_BROWSER_KEY="$key"
  # What the server writes is its user's and group's, not the browser's; what an earlier version left open too.
  umask 027
  find "$data" -mindepth 1 -maxdepth 1 ! -name browser -exec chmod -R o-rwx {} + 2>/dev/null || true
  # Nothing of the server's settings goes to it: they may hold passwords.
  env -i PATH="$PATH" LANG="${LANG:-C.UTF-8}" JAVA_HOME="${JAVA_HOME:-}" HOME="$home" TRACKHOP_BROWSER_DATA="$home" TRACKHOP_BROWSER_KEY="$key" TRACKHOP_BROWSER_BIND=127.0.0.1 \
    setpriv --reuid=browser --regid=browser --clear-groups -- "$browser" &
fi
export HOME="$data"
exec setpriv --reuid="$uid" --regid="$gid" --clear-groups -- "$server" "$@"
