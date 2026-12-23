#!/usr/bin/env bash
# Signs a new release of Trackhop Desktop on the owner's own computer, then publishes it
# (packaging/README.md, "Desktop updates: the signing key"):
#
#   sign_desktop_release.sh <version> <private key file> [second private key file]
#
# desktop.yml leaves the release as a draft with its files and SHA256SUMS, the list of what they must be.
# This script downloads the list, compares it with the files GitHub holds, shows version, commit and files,
# and signs it once the version has been typed. It checks the signature, uploads it (SHA256SUMS.sig), looks
# at the draft again, and publishes it when told to. The private key is read by openssl here and goes
# nowhere else. The second key, while the key is being changed, makes SHA256SUMS.sig2.
#
# Keep a copy of this script next to the key and run that copy: the one in the repository could be changed
# by whoever can write there, and that is what signing here is meant to stop.
# Needs gh, signed in as the owner, and OpenSSL 3 (OPENSSL=/path/to/openssl for another one). Works with
# macOS's bash 3.2 and with Git Bash on Windows.
set -euo pipefail
export GH_REPO=xlollx/Trackhop
stop() { echo "STOP: $1" >&2; exit 1; }
usage="usage: sign_desktop_release.sh <version> <private key file> [second private key file]"
[ $# -ge 2 ] && [ $# -le 3 ] || { echo "$usage" >&2; exit 2; }
version=${1#server-v}; shift
[[ $version =~ ^[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || stop "$version is not a version, such as 2.5.0"
tag="server-v$version"
for k in "$@"; do [ -s "$k" ] || stop "there is no key file $k"; done
command -v gh > /dev/null || stop "gh, GitHub's command, is not installed: https://cli.github.com"

openssl=${OPENSSL:-}
if [ -z "$openssl" ]; then
  # macOS's own openssl cannot do this; Homebrew's can.
  for o in openssl /opt/homebrew/opt/openssl@3/bin/openssl /usr/local/opt/openssl@3/bin/openssl; do
    if "$o" version 2> /dev/null | grep -Eq '^OpenSSL ([3-9]|[1-9][0-9])\.'; then openssl=$o; break; fi
  done
fi
[ -n "$openssl" ] || stop "OpenSSL 3 is needed (on a Mac: brew install openssl@3)"

umask 077
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
sha() { "$openssl" dgst -sha256 -r "$1" | cut -d' ' -f1; }

# The release's files as GitHub holds them now: "sha256:<hash>  <name>  <id>" a line, by name.
files() {
  gh api "repos/$GH_REPO/releases?per_page=100" --jq ".[] | select(.tag_name == \"$tag\") | .assets[] | \"\\(.digest)  \\(.name)  \\(.id)\"" | tr -d '\r' | LC_ALL=C sort -k2
}
packages() { grep -vE '^[^ ]+  SHA256SUMS(\.sig2?)?  ' || true; }

# ---------------------------------------------------------------- the draft
releases() { gh api "repos/$GH_REPO/releases?per_page=100" --jq '.[] | select(.tag_name | startswith("server-v")) | "\(.draft) \(.target_commitish) \(.tag_name)"' | tr -d '\r'; }
releases > "$work/releases"
found=$(grep -F " $tag" "$work/releases" | grep -E " $tag\$" || true)
[ -n "$found" ] || stop "there is no draft $tag on GitHub (is its workflow, Desktop, done? is gh signed in as the owner?)"
[ "$(printf '%s\n' "$found" | wc -l)" -eq 1 ] || stop "there is more than one release $tag: delete the wrong one first"
read -r draft commit _ <<< "$found"
[ "$draft" = true ] || stop "$tag is out already: a release that is out is never signed afterwards"
[[ $commit =~ ^[0-9a-f]{40}$ ]] || stop "$tag is made from \"$commit\", not from one commit: its workflow did not make it"

# The newest version that is out; this one must be newer.
last=$(sed -n 's/^false [^ ]* server-v\([0-9][0-9.]*\)$/\1/p' "$work/releases" | sort -t. -k1,1n -k2,2n -k3,3n | tail -1)
newest=$(printf '%s\n%s\n' "${last:-0.0.0}" "$version" | sort -t. -k1,1n -k2,2n -k3,3n | tail -1)
{ [ "$newest" = "$version" ] && [ "$last" != "$version" ]; } || stop "$version is not newer than $last, which is out"

# ---------------------------------------------------------------- the list is of these files, all of them
files > "$work/before"
list_id=$(awk '$2 == "SHA256SUMS" { print $3 }' "$work/before")
[ -n "$list_id" ] || stop "$tag has no SHA256SUMS"
gh api "repos/$GH_REPO/releases/assets/$list_id" -H 'Accept: application/octet-stream' > "$work/SHA256SUMS"
[ -s "$work/SHA256SUMS" ] || stop "SHA256SUMS is empty"
grep -qxF "sha256:$(sha "$work/SHA256SUMS")  SHA256SUMS  $list_id" "$work/before" || stop "SHA256SUMS did not arrive as GitHub holds it: try again"
name_re=${version//./\\.}
strange=$(grep -vE "^[0-9a-f]{64}  Trackhop-Desktop-v$name_re-[A-Za-z0-9._-]+\$" "$work/SHA256SUMS" || true)
[ -z "$strange" ] || stop "SHA256SUMS holds something that is not a file of $version: $strange"
twice=$(awk '{ print $2 }' "$work/SHA256SUMS" | sort | uniq -d)
[ -z "$twice" ] || stop "SHA256SUMS names a file twice: $twice"
sed 's/^/sha256:/' "$work/SHA256SUMS" | LC_ALL=C sort > "$work/listed"
packages < "$work/before" | awk '{ print $1 "  " $2 }' | LC_ALL=C sort > "$work/held"
differ=$(LC_ALL=C comm -3 "$work/listed" "$work/held" | awk '{ print $2 }' | sort -u)
[ -z "$differ" ] || stop "SHA256SUMS and the draft's files are not the same: $(echo $differ)"

# ---------------------------------------------------------------- the keys are the ones the program trusts
gh api "repos/$GH_REPO/contents/server/src/main/kotlin/com/xlollx/songport/server/DesktopUpdateSigning.kt?ref=$commit" -H 'Accept: application/vnd.github.raw' > "$work/code"
trusted=$(grep -oE 'MCowBQYDK2VwAyEA[A-Za-z0-9+/]{43}=' "$work/code" | sort -u || true)
[ -n "$trusted" ] || stop "$version trusts no key at all (DesktopUpdateSigning.kt): nothing to sign for"
mine=''
n=0
for k in "$@"; do
  n=$((n + 1))
  # A key with a passphrase: openssl asks for it, here and again to sign.
  "$openssl" pkey -in "$k" -pubout -out "$work/public$n" || stop "$k could not be read"
  mine="$mine $(sed -n 2p "$work/public$n" | tr -d '\r')"
done
for t in $trusted; do
  case " $mine " in *" $t "*) ;; *) stop "$version trusts $t, which is not the key you gave: do not sign unless you put it there yourself" ;; esac
done

# ---------------------------------------------------------------- shown, then signed
echo
echo "Trackhop Desktop $version (now out: ${last:-none})"
gh api "repos/$GH_REPO/commits/$commit" --jq '"Commit \(.commit.message | split("\n")[0]), by \(.commit.author.name), \(.commit.author.date)"'
echo "$commit"
[ -z "$last" ] || echo "What changed: https://github.com/$GH_REPO/compare/server-v$last...$commit"
echo
sed 's/^/  /' "$work/SHA256SUMS"
echo
echo "Installed Trackhops will trust these files. Go on only if you meant to release $version now."
printf 'Type the version to sign it: '
read -r typed || typed=''
[ "${typed%$'\r'}" = "$version" ] || stop "Nothing was signed."

n=0
signatures=()
for k in "$@"; do
  n=$((n + 1))
  sig="$work/SHA256SUMS.sig"; [ $n = 1 ] || sig="$work/SHA256SUMS.sig2"
  "$openssl" pkeyutl -sign -rawin -inkey "$k" -in "$work/SHA256SUMS" -out "$sig" || stop "$k could not sign (it must be an Ed25519 key)"
  "$openssl" pkeyutl -verify -rawin -pubin -inkey "$work/public$n" -in "$work/SHA256SUMS" -sigfile "$sig" > /dev/null || stop "the signature by $k does not check out"
  signatures+=("$sig")
done
gh release upload "$tag" "${signatures[@]}" --clobber

# Nothing may have moved since it was shown.
files > "$work/after"
packages < "$work/before" > "$work/was"; packages < "$work/after" > "$work/is"
cmp -s "$work/was" "$work/is" && grep -qxF "sha256:$(sha "$work/SHA256SUMS")  SHA256SUMS  $list_id" "$work/after" && releases | grep -qxF "$found" ||
  stop "the draft changed while it was being signed: not published. Delete the draft, run the workflow Desktop again, then sign the new one"
for s in "${signatures[@]}"; do
  grep -qF "sha256:$(sha "$s")  $(basename "$s")  " "$work/after" || stop "$(basename "$s") did not arrive whole: run this again"
done
echo "Signed and checked: $tag is still a draft."
printf 'Type "publish" to publish it now, anything else to leave it as a draft: '
read -r typed || typed=''
if [ "${typed%$'\r'}" = publish ]; then
  gh release edit "$tag" --draft=false
  echo "Published. The stores follow by themselves (Actions, Desktop)."
else
  echo "Left as a draft. Run this again to publish it, or publish it from its page on GitHub."
fi
