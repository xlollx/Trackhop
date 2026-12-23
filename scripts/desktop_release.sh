#!/usr/bin/env bash
# Trackhop Desktop's release on GitHub, for .github/workflows/desktop.yml:
#
#   desktop_release.sh <version> <commit> <folder with the files> <notes file>
#
# Makes the release server-v<version> with every file, once. A release a stopped run left as a draft is
# completed and published; one that is out gets the files it is missing, and nothing it has is replaced.
# A file that did not come out of its build stops the script before anything is published.
# Prints "version=<version>" on its last line when the jobs after it (stores, channels) are to run: the
# release was made now, or was made from this very commit (a re-run). Needs gh, signed in.
set -euo pipefail
version=${1:?version}; commit=${2:?commit}; dist=${3:?folder}; notes=${4:?notes}
tag="server-v$version"
name="Trackhop-Desktop-v$version"

missing=''
for f in windows.msi windows.zip windows.msix macos-arm64.dmg macos-x64.dmg linux.deb linux.tar.gz linux-arm64.deb linux-arm64.tar.gz; do
  [ -s "$dist/$name-$f" ] || missing="$missing $name-$f"
done
if [ -n "$missing" ]; then echo "::error::$tag is not released, files missing:$missing" >&2; exit 1; fi

if state=$(gh release view "$tag" --json isDraft,targetCommitish -q '"\(.isDraft) \(.targetCommitish)"' 2>&1); then
  read -r draft target <<<"$state"
elif grep -qi 'release not found' <<<"$state"; then
  draft=none target=''
else
  echo "::error::Could not tell whether $tag is out: $state" >&2; exit 1
fi

case "$draft" in
  none)
    gh release create "$tag" "$dist"/* --target "$commit" --prerelease --latest=false \
      --title "Trackhop Desktop & Server $version" --notes-file "$notes"
    echo "version=$version"
    ;;
  true)
    echo "$tag is a draft a stopped run left: completed with this run's files and published."
    gh release upload "$tag" "$dist"/* --clobber
    gh release edit "$tag" --draft=false --target "$commit" --prerelease --latest=false \
      --title "Trackhop Desktop & Server $version" --notes-file "$notes"
    echo "version=$version"
    ;;
  false)
    echo "$tag is out already."
    # A Flatpak that failed on the release's run and built on a later one joins it here, as any other file.
    has=$(gh release view "$tag" --json assets -q '.assets[].name')
    for f in "$dist"/*; do
      grep -qxF "$(basename "$f")" <<<"$has" && continue
      gh release upload "$tag" "$f"
      echo "$(basename "$f") added to $tag."
    done
    if [ "$target" = "$commit" ]; then echo "version=$version"; fi
    ;;
  *) echo "::error::$tag: unexpected answer: $state" >&2; exit 1 ;;
esac
