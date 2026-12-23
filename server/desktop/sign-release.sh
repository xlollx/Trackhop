#!/usr/bin/env bash
# The signed checksums of a release, for Trackhop Desktop's own updates (DesktopUpdater.kt):
#
#   sign-release.sh key                    prints the public key(s) in DesktopUpdateSigning.kt, or nothing
#   DESKTOP_UPDATE_SIGNING_KEY=<PEM> sign-release.sh sign <folder of the release files>
#   sign-release.sh verify <folder of the release files>
#
# "sign" writes SHA256SUMS (every file in the folder, as sha256sum writes it) and SHA256SUMS.sig, its
# Ed25519 signature (64 bytes, openssl pkeyutl -rawin), with the private key kept in the secret
# DESKTOP_UPDATE_SIGNING_KEY of the environment "desktop-signing" (packaging/README.md, "Desktop updates:
# the signing key"). It stops, and the release with it, when that key is missing or is not the one whose
# public half the code carries (no installed Trackhop could check the release), or when a package carries
# the test key of desktop-update.yml. "verify" checks the folder as an installed Trackhop will: with
# the public key in the code only.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
kotlin=${SIGNING_KT:-$here/../src/main/kotlin/com/xlollx/songport/server/DesktopUpdateSigning.kt}
embedded=$(grep -o 'MCowBQYDK2VwAyEA[A-Za-z0-9+/]\{43\}=' "$kotlin" || true)
stop() { echo "::error::$1" >&2; exit 1; }

# The signature of SHA256SUMS by one of the public keys in the code.
signed_by_embedded() {
  local k
  for k in $embedded; do
    if openssl pkeyutl -verify -rawin -pubin -inkey <(printf -- '-----BEGIN PUBLIC KEY-----\n%s\n-----END PUBLIC KEY-----\n' "$k") \
      -in SHA256SUMS -sigfile SHA256SUMS.sig > /dev/null 2>&1; then return 0; fi
  done
  return 1
}

# No package may trust the throwaway key of the update's own test (gradle -PdesktopUpdateTestKey).
no_test_key() {
  local d f jar
  d=$(mktemp -d)
  for f in *.tar.gz *.zip *.deb; do
    [ -f "$f" ] || continue
    rm -rf "$d/x"; mkdir "$d/x"
    case "$f" in
      *.tar.gz) tar -xzf "$f" -C "$d/x" --wildcards '*/songport-server-*.jar' ;;
      *.zip) unzip -q "$f" '*/songport-server-*.jar' -d "$d/x" ;;
      *.deb) dpkg-deb --fsys-tarfile "$f" | tar -x -C "$d/x" --wildcards '*/songport-server-*.jar' ;;
    esac
    jar=$(find "$d/x" -name 'songport-server-*.jar' | head -1)
    [ -n "$jar" ] || stop "$f holds no songport-server jar"
    if [ -n "$(unzip -p "$jar" desktop-update-test-key.txt 2>/dev/null)" ]; then stop "$f trusts the test key of desktop-update.yml: never to be released"; fi
  done
  rm -rf "$d"
}

case "${1:-}" in
  key) [ -z "$embedded" ] || printf '%s\n' "$embedded" ;;
  sign)
    cd "${2:?folder}"
    [ -n "$embedded" ] || stop "DesktopUpdateSigning.kt carries no public key: nothing to sign for"
    [ -n "${DESKTOP_UPDATE_SIGNING_KEY:-}" ] || stop "The secret DESKTOP_UPDATE_SIGNING_KEY is missing (environment desktop-signing): this release could not be installed by the Trackhops already out"
    rm -f SHA256SUMS SHA256SUMS.sig
    no_test_key
    find . -maxdepth 1 -type f ! -name 'SHA256SUMS*' -printf '%f\0' | LC_ALL=C sort -z | xargs -0 -r sha256sum > SHA256SUMS
    [ -s SHA256SUMS ] || stop "no files in $2"
    cat SHA256SUMS
    # Read by openssl from a file only this job can open, gone right after.
    umask 077
    key=$(mktemp "${RUNNER_TEMP:-/tmp}/desktop-update-key.XXXXXX")
    trap 'rm -f "$key"' EXIT
    printf '%s\n' "$DESKTOP_UPDATE_SIGNING_KEY" > "$key"
    openssl pkeyutl -sign -rawin -inkey "$key" -in SHA256SUMS -out SHA256SUMS.sig 2>/dev/null || stop "DESKTOP_UPDATE_SIGNING_KEY is not an Ed25519 private key (the whole file, BEGIN and END lines included)"
    rm -f "$key"
    signed_by_embedded || stop "DESKTOP_UPDATE_SIGNING_KEY is not the key whose public half is in DesktopUpdateSigning.kt"
    echo "SHA256SUMS signed"
    ;;
  verify)
    cd "${2:?folder}"
    signed_by_embedded || stop "the signature of SHA256SUMS does not check out"
    sha256sum -c --strict --quiet SHA256SUMS
    # Every package is in the list, not only the listed ones whole.
    for f in *.msi *.zip *.dmg *.deb *.tar.gz; do
      [ ! -f "$f" ] || grep -qF "  $f" SHA256SUMS || stop "$f is not in SHA256SUMS"
    done
    echo "SHA256SUMS: signature and files checked"
    ;;
  *) echo "usage: sign-release.sh key | sign <folder> | verify <folder>" >&2; exit 2 ;;
esac
