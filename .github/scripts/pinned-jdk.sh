#!/usr/bin/env bash
# The Java that what we publish is made with: one version, downloaded from Eclipse Temurin's releases on
# GitHub and known by its SHA-256. Not the runner's own copy, which changes with the runner's image, and not
# api.adoptium.net, which setup-java's "temurin" asks (offline since 24 December 2026).
#
#   .github/scripts/pinned-jdk.sh 17|21      (in a workflow: it reads RUNNER_OS, RUNNER_ARCH, RUNNER_TEMP)
#
# Gives the step's output "file", for setup-java's "jdk-file". A file with another hash stops the job: there
# is no second place to take it from. To change version: the name and the hash of every file below, the hash
# from the release's .sha256.txt, after checking its .sig with Adoptium's key.
set -euo pipefail
major=${1:?17 or 21}
case "$major $RUNNER_OS $RUNNER_ARCH" in
  '17 Linux X64')   sum=0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4 name=x64_linux_hotspot_17.0.21.1_2.tar.gz ;;
  '21 Linux X64')   sum=bb8a93f9ae6e7a693b2b721e85dbeff26ae1a77447985a8d7afcdd9c7cf6222e name=x64_linux_hotspot_21.0.13.1_2.tar.gz ;;
  '21 Linux ARM64') sum=8c72816a6b308842d5ed1f13e5826b69c567da4784f7238d7e800efa71fe54b1 name=aarch64_linux_hotspot_21.0.13.1_2.tar.gz ;;
  '21 macOS X64')   sum=1b5eff1741bb83d32e2e19aade71452bb42e40f047c01d3e178d438304c9a26d name=x64_mac_hotspot_21.0.13.1_2.tar.gz ;;
  '21 macOS ARM64') sum=48067f2b7c958ed104a9d8a5749be7d25220b0a356b4d2d1bcfaab3e16ad0b14 name=aarch64_mac_hotspot_21.0.13.1_2.tar.gz ;;
  '21 Windows X64') sum=bbebea1469996b276683c9299c227b294f85c847039c82633218186a4ad4fbf2 name=x64_windows_hotspot_21.0.13.1_2.zip ;;
  *) echo "::error::No pinned JDK $major for $RUNNER_OS $RUNNER_ARCH" >&2; exit 1 ;;
esac
case "$major" in 17) release=jdk-17.0.21.1%2B2 ;; 21) release=jdk-21.0.13.1%2B2 ;; esac
name="OpenJDK${major}U-jdk_$name"
url="https://github.com/adoptium/temurin$major-binaries/releases/download/$release/$name"
file="${RUNNER_TEMP//\\//}/$name"
echo "$url"
curl -fsSL --proto '=https' --proto-redir '=https' --retry 5 --retry-all-errors -o "$file" "$url"
if command -v sha256sum > /dev/null; then got=$(sha256sum < "$file"); else got=$(shasum -a 256 < "$file"); fi
got=${got%% *}
if [ "$got" != "$sum" ]; then
  rm -f "$file"
  echo "::error::$name is not the file we know: SHA-256 $got, expected $sum" >&2
  exit 1
fi
echo "SHA-256 $got: the file we know"
echo "file=$file" >> "$GITHUB_OUTPUT"
