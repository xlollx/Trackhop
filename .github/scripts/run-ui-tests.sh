#!/usr/bin/env bash
# Runs inside the emulator steps of .github/workflows/ui-tests.yml (working directory: android).
# The UI flow tests (app/src/androidTest/.../flows) of the build flavors in FLAVORS, one after the other on
# the emulator of level API, with the network off: the tests use fake services and must never reach a real
# one. What each leaves goes to ui-out/<flavor>-api<API>: Gradle's reports and results, the failure screenshots
# (written by the tests to /sdcard/ui-test-failures), the log and "status", Gradle's exit code.
set -u
# No "isn't responding" dialogs over the app on a slow emulator.
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure anr_show_background 0 || true
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
# Offline: airplane mode (Wi-Fi and mobile data off).
adb shell cmd connectivity airplane-mode enable || adb shell settings put global airplane_mode_on 1 || true
adb shell svc wifi disable || true
adb shell svc data disable || true
adb logcat -G 16M || true
# CLASSES: a comma-separated list of classes of the flows package (the workflow's "only" input, or a job's
# subset), unsharded. Else the whole package, in NUM_SHARDS shards of which this job runs SHARD_INDEX
# (AndroidJUnitRunner's own sharding).
P="com.xlollx.songport.flows"
ARGS=()
CLASSES=$(tr -d '[:space:]' <<< "${CLASSES:-}")
if [ -n "$CLASSES" ]; then ARGS+=("-Pandroid.testInstrumentationRunnerArguments.class=$(sed "s/\([^,]\+\)/$P.\1/g" <<< "$CLASSES")")
else
  ARGS+=("-Pandroid.testInstrumentationRunnerArguments.package=$P")
  if [ "${NUM_SHARDS:-1}" -gt 1 ]; then
    ARGS+=("-Pandroid.testInstrumentationRunnerArguments.numShards=$NUM_SHARDS" "-Pandroid.testInstrumentationRunnerArguments.shardIndex=${SHARD_INDEX:-0}")
  fi
fi
for flavor in ${FLAVORS:-full}; do
  out="ui-out/$flavor-api${API:?}"
  mkdir -p "$out"
  rm -rf app/build/reports/androidTests app/build/outputs/androidTest-results
  adb shell rm -rf /sdcard/ui-test-failures || true
  adb logcat -c || true
  echo "Test arguments: ${ARGS[*]}" | tee "$out/args.txt"
  gradle "connected${flavor^}DebugAndroidTest" "${ARGS[@]}" \
    --no-daemon --stacktrace --continue 2>&1 | tee "$out/gradle.log"
  status=${PIPESTATUS[0]}
  # Bounded: if the emulator has gone (it happens), adb would wait for the device until the job's
  # timeout; better the reports now and a red job in minutes.
  timeout 120 adb pull /sdcard/ui-test-failures "$out/failures" || true
  timeout 120 adb logcat -d > "$out/logcat.txt" || true
  grep -E "UiFlow|AndroidRuntime|FATAL" "$out/logcat.txt" | tail -n 300 > "$out/logcat-short.txt" || true
  cp -r app/build/reports/androidTests app/build/outputs/androidTest-results "$out/" || true
  echo "$status" > "$out/status"
done
exit 0
