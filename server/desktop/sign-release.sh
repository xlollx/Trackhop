#!/usr/bin/env bash
# The release's checksums for Trackhop Desktop's own updates (DesktopUpdater.kt, desktop.yml):
#
#   DESKTOP_UPDATE_SIGNING_KEY=<PEM> server/desktop/sign-release.sh dist
#
# Writes <dir>/SHA256SUMS (every file in <dir>, as sha256sum writes it) and <dir>/SHA256SUMS.sig, its
# Ed25519 signature (64 bytes, openssl pkeyutl -rawin) with the private key in DESKTOP_UPDATE_SIGNING_KEY,
# the repository secret of the same name (packaging/README.md, "Desktop updates: the signing key").
# Trackhop Desktop installs a release by itself only when that signature checks out with the public key
# it carries (DesktopUpdateSigning.kt), and the file's SHA-256 is in the list.
#
# Without the secret: SHA256SUMS only, and a warning; Desktop then leaves this release to be installed
# by hand. A key that does not match the public key(s) in DesktopUpdateSigning.kt stops the release:
# no installed Trackhop could check it. The key is written to a file only this job can read, and removed.
set -euo pipefail
dir=${1:?usage: sign-release.sh <folder of the release files>}
here=$(cd "$(dirname "$0")" && pwd)
kotlin="$here/../src/main/kotlin/com/xlollx/songport/server/DesktopUpdateSigning.kt"
cd "$dir"
rm -f SHA256SUMS SHA256SUMS.sig
find . -maxdepth 1 -type f ! -name 'SHA256SUMS*' -printf '%f\0' | LC_ALL=C sort -z | xargs -0 -r sha256sum > SHA256SUMS
[ -s SHA256SUMS ] || { echo "sign-release: no files in $dir" >&2; exit 1; }
cat SHA256SUMS

if [ -z "${DESKTOP_UPDATE_SIGNING_KEY:-}" ]; then
  echo "::warning::No DESKTOP_UPDATE_SIGNING_KEY secret: SHA256SUMS is not signed, so Trackhop Desktop will not install this release by itself (packaging/README.md)."
  exit 0
fi
umask 077
key=$(mktemp "${RUNNER_TEMP:-/tmp}/desktop-update-key.XXXXXX")
trap 'rm -f "$key"' EXIT
printf '%s\n' "$DESKTOP_UPDATE_SIGNING_KEY" > "$key"
openssl pkeyutl -sign -rawin -inkey "$key" -in SHA256SUMS -out SHA256SUMS.sig
pub=$(openssl pkey -in "$key" -pubout | grep -v -- '-----' | tr -d '\r\n')
rm -f "$key"
# Checked as an installed Trackhop will: with the public key only.
openssl pkeyutl -verify -rawin -pubin -inkey <(printf -- '-----BEGIN PUBLIC KEY-----\n%s\n-----END PUBLIC KEY-----\n' "$pub") \
  -in SHA256SUMS -sigfile SHA256SUMS.sig > /dev/null
embedded=$(grep -o 'MCowBQYDK2VwAyEA[A-Za-z0-9+/]\{43\}=' "$kotlin" || true)
if [ -z "$embedded" ]; then
  echo "::warning::DesktopUpdateSigning.kt carries no public key yet (only its placeholder): put $pub in DesktopUpdateKeys.EMBEDDED so that the next versions install their updates."
elif ! grep -qxF "$pub" <<< "$embedded"; then
  echo "::error::DESKTOP_UPDATE_SIGNING_KEY is not the key whose public half is in DesktopUpdateSigning.kt: no installed Trackhop could check this release." >&2
  exit 1
fi
echo "SHA256SUMS signed with the key $pub"
