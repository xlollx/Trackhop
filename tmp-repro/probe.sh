#!/bin/bash
# usage: probe.sh <src android dir> <runs> <prefix command or ""> <gradle args...>
set -u
A=$1; N=$2; PRE=$3; shift 3
OUT=$RUNNER_TEMP/out; mkdir -p "$OUT"
cd "$A"
for x in ${EXTRA:-}; do echo "$x" >> gradle.properties; done; tail -3 gradle.properties
nproc; $PRE nproc; java -version 2>&1 | head -2
$PRE ./gradlew --no-daemon -q assembleFdroidRelease "$@" 2>&1 | grep -v "^w:" | tail -30
APK=$(find app/build/outputs/apk/fdroid/release -name '*.apk')
cp "$APK" "$OUT/first.apk"; ls -l "$APK"
echo "INPUTS $(find core/build bridge/build ytm/build app/build/tmp/kotlin-classes app/build/intermediates/javac \( -name '*.class' \) | sort | xargs sha256sum | sha256sum)"
curl -sSL -o "$OUT/ref.apk" https://github.com/xlollx/Trackhop/releases/download/builds-v2.4.6/Trackhop-v2.4.6-fdroid.apk
python3 "$GITHUB_WORKSPACE/tmp-repro/apkcmp.py" "$OUT/first.apk" "$OUT/ref.apk"
unzip -qo "$OUT/ref.apk" classes.dex -d "$OUT"; r=$(sha256sum < "$OUT/classes.dex" | cut -c1-12); mv "$OUT/classes.dex" "$OUT/$r.dex"; echo "REF $r"
unzip -qo "$OUT/first.apk" classes.dex -d "$OUT"; h=$(sha256sum < "$OUT/classes.dex" | cut -c1-12); mv "$OUT/classes.dex" "$OUT/$h.dex"; echo "RUN 0 $h"
for i in $(seq 1 "$N"); do
  s=$SECONDS
  $PRE ./gradlew --no-daemon -q :app:minifyFdroidReleaseWithR8 --rerun "$@" 2>&1 | grep -v "^w:" | tail -5
  d=$(find app/build/intermediates/dex/fdroidRelease -name classes.dex | head -1)
  h=$(sha256sum < "$d" | cut -c1-12); m=$(sha256sum < app/build/outputs/mapping/fdroidRelease/mapping.txt | cut -c1-12); cp "$d" "$OUT/$h.dex"; echo "RUN $i $h mapping $m $((SECONDS-s))s"
done
rm -f "$OUT"/*.apk
cd "$OUT"; DD=$(ls -d $ANDROID_HOME/build-tools/36.0.0)/dexdump
$DD -d $r.dex | tail -n +3 > ref.txt
for f in *.dex; do [ $f = $r.dex ] && continue; echo "== $f vs ref $r"; $DD -d $f | tail -n +3 | diff ref.txt - | head -40; done
rm -f ref.txt
