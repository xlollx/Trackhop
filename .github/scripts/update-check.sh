#!/bin/bash
# The new APK over the published 2.4.6, on an emulator with root: what 2.4.6 saved, before and after. Prints lines that begin with CHECK.
P=com.xlollx.songport; O=up/out; F=/data/data/$P/files; bad=0
say(){ echo "CHECK $*"; }
fail(){ say "FAIL $*"; bad=1; }
pkg(){ adb shell dumpsys package $P | grep -E "^ *(versionName|versionCode|firstInstallTime|lastUpdateTime)" | sed 's/^ *//' | sort -u | tr -d '\r' | tr '\n' ' '; }
open(){ adb logcat -c; adb shell am start -W -n $P/.MainActivity --ei tab 0 >/dev/null; sleep "$2"
  adb shell pidof $P >/dev/null && say "$1: running" || fail "$1: not running"
  adb exec-out screencap -p > "$O/$1.png"; adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; adb exec-out cat /data/local/tmp/ui.xml > "$O/$1.xml"
  adb logcat -d > "$O/$1.log.txt"; n=$(grep -c "FATAL EXCEPTION\|ANR in $P" "$O/$1.log.txt"); [ "$n" = 0 ] && say "$1: no crash" || { fail "$1: $n crash or ANR"; grep -A12 "FATAL EXCEPTION" "$O/$1.log.txt" | head -30; }
  say "$1 shows: $(python3 -I .github/scripts/update_check.py texts "$O/$1.xml")"; }
shut(){ adb shell input keyevent KEYCODE_HOME; sleep 3; adb shell am force-stop $P; sleep 1; adb exec-out cat $F/store.json > "$O/$1.json"; }
adb root; sleep 4; adb wait-for-device; adb shell cmd connectivity airplane-mode enable; sleep 2
adb install up/pub.apk | tail -1; say "installed: $(pkg)"
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
open 1-first-246 12; shut 1-first-246
uid=$(adb shell stat -c %u /data/data/$P | tr -d '\r')
adb push up/seed.json /data/local/tmp/seed.json >/dev/null
adb shell "cp /data/local/tmp/seed.json $F/store.json && chown $uid:$uid $F/store.json && chmod 600 $F/store.json && restorecon $F/store.json"
open 2-data-in-246 20; shut 2-data-in-246
r=$(adb install -r up/new.apk 2>&1 | tail -1); say "update over it: $r"; [ "$r" = Success ] || fail "the update was refused"
say "installed: $(pkg)"
adb exec-out cat $F/store.json | cmp - "$O/2-data-in-246.json" && say "the data file is untouched by the install" || fail "the install changed the data file"
[[ "$(pkg)" == *"versionCode=209"*"versionName=2.5.0"* ]] && say "it says 209 / 2.5.0" || fail "not 209 / 2.5.0"
# A small phone (360 x 640 dp) with the largest text: "What's new" comes by itself.
adb shell wm size 720x1280; adb shell wm density 320; adb shell settings put system font_scale 2.0; sleep 6
open 3-after-update 25
python3 -I .github/scripts/whatsnew_walk.py "$O" || bad=1
shut 3-after-update
adb shell wm size reset; adb shell wm density reset; adb shell settings put system font_scale 1.0; sleep 6
open 4-second-start 12; shut 4-second-start
python3 -I .github/scripts/update_check.py compare "$O/2-data-in-246.json" "$O/3-after-update.json" || bad=1
python3 -I .github/scripts/update_check.py compare "$O/3-after-update.json" "$O/4-second-start.json" || bad=1
say "RESULT $([ $bad = 0 ] && echo good || echo BAD)"; exit $bad
