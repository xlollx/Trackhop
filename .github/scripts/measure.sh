#!/usr/bin/env bash
# In the emulator: each build (a: before, b: after) as just installed, with its profile compiled, and compiled whole; twice, in turns.
set -u
P=com.xlollx.songport
adb shell settings put global hide_error_dialogs 1; adb shell svc wifi disable; adb shell svc data disable
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher
adb logcat -G 16M; mkdir -p out
one() { # label traced
  adb shell am force-stop $P
  adb shell am instrument -w -e class $P.flows.SwitchMeasure -e label "$1" -e traced "$2" $P.test/androidx.test.runner.AndroidJUnitRunner | tail -n 15
}
for turn in 1 2 3; do for v in a b; do
  adb uninstall $P; adb uninstall $P.test
  adb install -t apks/$v-app.apk; adb install -t apks/$v-test.apk
  adb shell cmd package compile -m verify -f $P
  one "$v-installed-$turn" no
  if [ $turn = 1 ]; then one "$v-traced" yes; adb pull /sdcard/$v-traced.trace out/; fi
  adb shell am start -W -n $P/.MainActivity; sleep 3
  adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n $P/androidx.profileinstaller.ProfileInstallReceiver
  adb shell cmd package compile -m speed-profile -f $P; adb shell dumpsys package dexopt | grep -A6 "\[$P\]" | tee -a out/dexopt.txt
  one "$v-profile-$turn" no
  adb shell cmd package compile -m speed -f $P
  one "$v-compiled-$turn" no
done; done
adb logcat -d > out/logcat.txt
grep -h "measure|" out/logcat.txt | sed 's/.*measure| //' | tee out/measure.txt
