#!/usr/bin/env bash
# The app for a real iPhone, unsigned, as an .ipa: whoever installs it signs it with their own Apple ID (SideStore does).
# ipa.sh <folder> [app|app-intera]: the small alpha (Trackhop-alpha-unsigned.ipa) or the whole app (Trackhop-iphone-<version>.ipa).
# Next to it the UI tests for a real iPhone, as BrowserStack wants them: TrackhopUITests-Runner.app in a zip, unsigned too.
set -euo pipefail
OUT=${1:?folder}; mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); KIND=${2:-app}
cd "$(dirname "$0")/.."
xcodebuild build-for-testing -project "$KIND/Trackhop.xcodeproj" -scheme Trackhop -configuration Release -destination generic/platform=iOS -derivedDataPath "build/xcode-phone-$KIND" \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY= > "$OUT/xcodebuild-phone.log" 2>&1 || { grep -E "error:|\*\* " "$OUT/xcodebuild-phone.log" | sort -u | head -40; exit 1; }
BUILT="build/xcode-phone-$KIND/Build/Products/Release-iphoneos"
P=build/ipa/Payload/Trackhop.app
rm -rf build/ipa; mkdir -p build/ipa/Payload; cp -R "$BUILT/Trackhop.app" build/ipa/Payload/
xcrun strip -S -x "$P/Trackhop"
VERSION=$(plutil -extract CFBundleShortVersionString raw "$P/Info.plist")
if [ "$KIND" = app ]; then ID=com.xlollx.trackhop.alpha IPA="$OUT/Trackhop-alpha-unsigned.ipa" NEEDS=engine-texts.json
else ID=com.xlollx.trackhop.whole IPA="$OUT/Trackhop-iphone-$VERSION.ipa" NEEDS=songport-version.txt; fi
(cd build/ipa && rm -f "$IPA" && zip -qry "$IPA" Payload)

# The tests' program. Its own libraries that Xcode leaves out, because a newer iOS has them: without them it does not start
# on iOS 15 (lib_TestingInterop.dylib, run 51666709006). Taken from Xcode, until nothing asks for one more.
RUNNER="$BUILT/TrackhopUITests-Runner.app"; DEV="$(xcode-select -p)/Platforms/iPhoneOS.platform/Developer"
[ "$(lipo -archs "$RUNNER/PlugIns/TrackhopUITests.xctest/TrackhopUITests")" = arm64 ]
# BrowserStack finds a test by its plain Swift symbol, which the optimiser may take away: it then leaves the test out and says
# nothing (run 51890227007). Hence SWIFT_OPTIMIZATION_LEVEL -Onone on the tests' target, and this.
if [ "$KIND" != app ]; then
  nm "$RUNNER/PlugIns/TrackhopUITests.xctest/TrackhopUITests" > build/symbols.txt
  sed -nE 's/^ *func (test[A-Za-z0-9]+)\(\).*/\1/p' "$KIND/TrackhopUITests/PhoneUITests.swift" | while read -r t; do
    # A word used before in the symbol is written short: the beginning is enough.
    grep -qE "[0-9]${t:0:12}[A-Za-z0-9]*yyF$" build/symbols.txt || { echo "$t has no symbol of its own: BrowserStack would leave it out"; exit 1; }
  done
fi
MORE=1
while [ "$MORE" = 1 ]; do
  MORE=0
  while IFS= read -r lib; do
    [ ! -e "$RUNNER/Frameworks/$lib" ] || continue
    for from in "$DEV/usr/lib" "$DEV/Library/Frameworks" "$DEV/Library/PrivateFrameworks"; do
      [ -e "$from/${lib%%/*}" ] || continue
      echo "added to the tests' program: ${lib%%/*}"; cp -R "$from/${lib%%/*}" "$RUNNER/Frameworks/"; MORE=1; break
    done
  done < <(find "$RUNNER/Frameworks" "$RUNNER/PlugIns" "$RUNNER/TrackhopUITests-Runner" -type f -perm -u+x -o -type f -name '*.dylib' | while IFS= read -r f; do otool -L "$f" 2>/dev/null | sed -n 's/^[[:space:]]*@rpath\/\([^ ]*\) .*/\1/p'; done | sort -u)
done
rm -f "$OUT/TrackhopUITests-Runner.zip"; (cd "$BUILT" && zip -qr --symlinks "$OUT/TrackhopUITests-Runner.zip" TrackhopUITests-Runner.app)

# What is in it, checked and written down.
{
  plutil -convert xml1 -o - "$P/Info.plist"
  find "$P" -type f -exec stat -f '%z %N' {} + | sort -rn
  file "$P/Trackhop"; otool -l "$P/Trackhop" | grep -A4 LC_BUILD_VERSION; otool -L "$P/Trackhop"
  ls -l "$IPA"
} > "$OUT/ipa.txt"
for k in CFBundleIdentifier CFBundleShortVersionString CFBundleVersion MinimumOSVersion CFBundleDisplayName NSLocalNetworkUsageDescription; do echo "$k: $(plutil -extract $k raw "$P/Info.plist")"; done
[ "$(plutil -extract CFBundleIdentifier raw "$P/Info.plist")" = "$ID" ]
[ "$(plutil -extract MinimumOSVersion raw "$P/Info.plist")" = 15.0 ]
[ "$(lipo -archs "$P/Trackhop")" = arm64 ]
[ -s "$P/$NEEDS" ]
if [ "$KIND" != app ]; then
  # What a sync that goes on off the screen asks of iOS 26, Shortcuts' action, and the commit for the log people send.
  plutil -extract BGTaskSchedulerPermittedIdentifiers xml1 -o - "$P/Info.plist" | grep -q "$ID.sync"; plutil -extract UIBackgroundModes xml1 -o - "$P/Info.plist" | grep -q processing
  [ -d "$P/Metadata.appintents" ]; [ -f "$P/commit.txt" ]
fi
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
