#!/usr/bin/env bash
# The app for a real iPhone, unsigned, as an .ipa: whoever installs it signs it with their own Apple ID (SideStore does). ipa.sh <folder>
# Next to it the UI tests for a real iPhone, as BrowserStack wants them: TrackhopUITests-Runner.app in a zip, unsigned too.
set -euo pipefail
OUT=${1:?folder}; mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd)
cd "$(dirname "$0")/.."
xcodebuild build-for-testing -project app/Trackhop.xcodeproj -scheme Trackhop -configuration Release -destination generic/platform=iOS -derivedDataPath build/xcode-phone \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY= > "$OUT/xcodebuild-phone.log" 2>&1 || { grep -E "error:|\*\* " "$OUT/xcodebuild-phone.log" | sort -u | head -40; exit 1; }
BUILT=build/xcode-phone/Build/Products/Release-iphoneos
rm -rf build/ipa; mkdir -p build/ipa/Payload; cp -R "$BUILT/Trackhop.app" build/ipa/Payload/
xcrun strip -S -x build/ipa/Payload/Trackhop.app/Trackhop
(cd build/ipa && rm -f "$OUT/Trackhop-alpha-unsigned.ipa"; zip -qry "$OUT/Trackhop-alpha-unsigned.ipa" Payload)
(cd "$BUILT" && zip -qr --symlinks "$OUT/TrackhopUITests-Runner.zip" TrackhopUITests-Runner.app)
[ "$(lipo -archs "$BUILT/TrackhopUITests-Runner.app/PlugIns/TrackhopUITests.xctest/TrackhopUITests")" = arm64 ]

# What is in it, checked and written down.
P=build/ipa/Payload/Trackhop.app
{
  plutil -convert xml1 -o - "$P/Info.plist"
  find "$P" -type f -exec stat -f '%z %N' {} + | sort -rn
  file "$P/Trackhop"; otool -l "$P/Trackhop" | grep -A4 LC_BUILD_VERSION; otool -L "$P/Trackhop"
  ls -l "$OUT/Trackhop-alpha-unsigned.ipa"
} > "$OUT/ipa.txt"
for k in CFBundleIdentifier CFBundleShortVersionString CFBundleVersion MinimumOSVersion CFBundleDisplayName NSLocalNetworkUsageDescription; do echo "$k: $(plutil -extract $k raw "$P/Info.plist")"; done
[ "$(plutil -extract CFBundleIdentifier raw "$P/Info.plist")" = com.xlollx.trackhop.alpha ]
# For the app in the background: the names of its tasks as built, and the Shortcuts actions packed with it.
echo "Task names: $(plutil -extract BGTaskSchedulerPermittedIdentifiers json -o - "$P/Info.plist" 2>/dev/null || echo none)"
echo "Background modes: $(plutil -extract UIBackgroundModes json -o - "$P/Info.plist" 2>/dev/null || echo none)"
echo "Shortcuts actions: $(ls "$P/Metadata.appintents" 2>/dev/null | tr '\n' ' ' || true)"
[ "$(plutil -extract MinimumOSVersion raw "$P/Info.plist")" = 15.0 ]
[ "$(lipo -archs "$P/Trackhop")" = arm64 ]
[ -s "$P/engine-texts.json" ]
[ -f "$P/Assets.car" ]
[ ! -e "$P/_CodeSignature" ]
[ ! -e "$P/embedded.mobileprovision" ]
# SideStore has to be able to sign it: tried on a copy, with nobody's signature.
rm -rf build/signed; mkdir build/signed; cp -R "$P" build/signed/
codesign --force --sign - build/signed/Trackhop.app
codesign --verify --strict --verbose=2 build/signed/Trackhop.app
rm -rf build/signed
# Nothing of the machine that built it.
if strings "$P/Trackhop" | grep -m3 "/Users/"; then echo "(paths of the build machine are in the program)"; fi
ls -l "$OUT"/*.ipa "$OUT"/*.zip "$P/Trackhop"
