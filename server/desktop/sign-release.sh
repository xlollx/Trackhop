#!/usr/bin/env bash
# The signed checksums of a release, for Trackhop Desktop's own updates (DesktopUpdater.kt):
#
#   sign-release.sh key                    prints the public key(s) in DesktopUpdateSigning.kt, or nothing
#   sign-release.sh who <version>          prints who signs that version: "none" (no key in the code, or the
#                                          release is out already), "owner" (on their own computer, the usual
#                                          way: scripts/sign_desktop_release.sh) or "ci" (DESKTOP_SIGNING=ci)
#   sign-release.sh list <folder>          writes SHA256SUMS, every file in the folder as sha256sum writes it
#   DESKTOP_UPDATE_SIGNING_KEY=<PEM> sign-release.sh sign <folder>
#   sign-release.sh verify <folder>
#
# "sign", in "ci" only, writes SHA256SUMS and SHA256SUMS.sig, its Ed25519 signature (64 bytes, openssl
# pkeyutl -rawin), with the private key in the secret DESKTOP_UPDATE_SIGNING_KEY of the environment
# "desktop-signing"; what that does not protect from is in packaging/README.md, "Desktop updates: the signing
# key". It stops, and the release with it, when that key is missing or is not the one whose public half the
# code carries (no installed Trackhop could check the release), or when a package carries the test key of
# desktop-update.yml. "verify" checks the folder as an installed Trackhop will: with the public key in the
# code only.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
kotlin=${SIGNING_KT:-$here/../src/main/kotlin/com/xlollx/songport/server/DesktopUpdateSigning.kt}
embedded=$(grep -o 'MCowBQYDK2VwAyEA[A-Za-z0-9+/]\{43\}=' "$kotlin" || true)
stop() { echo "::error::$1" >&2; exit 1; }

# A signature of SHA256SUMS (the second one too: DesktopUpdateSigning.SIGNATURE2) by a public key in the code.
signed_by_embedded() {
  local k sig
  for sig in SHA256SUMS.sig SHA256SUMS.sig2; do for k in $embedded; do
    if [ -f "$sig" ] && openssl pkeyutl -verify -rawin -pubin -inkey <(printf -- '-----BEGIN PUBLIC KEY-----\n%s\n-----END PUBLIC KEY-----\n' "$k") \
      -in SHA256SUMS -sigfile "$sig" > /dev/null 2>&1; then return 0; fi
  done; done
  return 1
}

case "${1:-}" in
  key) [ -z "$embedded" ] || printf '%s\n' "$embedded" ;;
  who)
    v=${2:?version}
    if [ -z "$embedded" ]; then echo none; exit 0; fi
    if answer=$(gh api "repos/${GITHUB_REPOSITORY:?}/git/ref/tags/server-v$v" 2>&1); then echo none; exit 0; fi
    # Only "there is no such tag" is a new version: GitHub not answering is not.
    grep -q 'HTTP 404' <<<"$answer" || stop "Could not tell whether server-v$v is out: $answer"
    if [ "${DESKTOP_SIGNING:-}" = ci ]; then echo ci; else echo owner; fi
    ;;
  list)
    cd "${2:?folder}"
    rm -f SHA256SUMS SHA256SUMS.sig SHA256SUMS.sig2
    find . -maxdepth 1 -type f ! -name 'SHA256SUMS*' -printf '%f\0' | LC_ALL=C sort -z | xargs -0 -r sha256sum > SHA256SUMS
    [ -s SHA256SUMS ] || stop "no files in $2"
    ;;
  sign)
    cd "${2:?folder}"
    [ -n "$embedded" ] || stop "DesktopUpdateSigning.kt carries no public key: nothing to sign for"
    [ -n "${DESKTOP_UPDATE_SIGNING_KEY:-}" ] || stop "The secret DESKTOP_UPDATE_SIGNING_KEY is missing (environment desktop-signing): this release could not be installed by the Trackhops already out"
    # The .msi and the .dmg were looked into where they were made (desktop.yml, job package).
    for f in *.tar.gz *.zip *.msix *.deb; do [ ! -f "$f" ] || bash "$here/no-test-key.sh" "$f"; done
    bash "$here/sign-release.sh" list .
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
    for f in *.msi *.msix *.zip *.dmg *.deb *.tar.gz; do
      [ ! -f "$f" ] || grep -qF "  $f" SHA256SUMS || stop "$f is not in SHA256SUMS"
    done
    echo "SHA256SUMS: signature and files checked"
    ;;
  *) echo "usage: sign-release.sh key | who <version> | list <folder> | sign <folder> | verify <folder>" >&2; exit 2 ;;
esac
