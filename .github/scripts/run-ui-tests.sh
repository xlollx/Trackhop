#!/usr/bin/env bash
# Runs inside the emulator steps of .github/workflows/ui-tests.yml (working directory: android).
# The UI flow tests (app/src/androidTest/.../flows) of the build flavors in FLAVORS, one after the other on
# the emulator of level API, with the network off: the tests use fake services and must never reach a real
# one. What each leaves goes to ui-out/<flavor>-api<API>: Gradle's reports and results, the failure screenshots
# (written by the tests to /sdcard/ui-test-failures), the log and "status", Gradle's exit code. TIMES: the same
# tests again and again, for one that fails now and then; from the second time on in ui-out/<flavor>-api<API>-<n>.
# A shard that hangs is stopped by ui-tests-watch.sh, which keeps what says why.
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
ARGS+=("-Pandroid.testInstrumentationRunnerArguments.how=$HOW")
[ "$HOW" != freeze ] || (for i in $(seq 100); do sleep 3; grep -q "TestRunner: started: bHangs" ui-out/full-api34/logcat-live.txt 2>/dev/null && { sleep 5; pkill -STOP -f qemu-system; echo "FROZEN"; break; }; done) &
for flavor in ${FLAVORS:-full}; do for n in $(seq "${TIMES:-1}"); do
  out="ui-out/$flavor-api${API:?}"
  [ "$n" = 1 ] || out="$out-$n"
  mkdir -p "$out"
  rm -rf app/build/reports/androidTests app/build/outputs/androidTest-results
  # A run before this one can have left an emulator that does not answer: nothing more to run on it.
  timeout 60 adb shell rm -rf /sdcard/ui-test-failures; [ $? != 124 ] || break 2
  timeout 60 adb logcat -c || true
  echo "Test arguments: ${ARGS[*]}" | tee "$out/args.txt"
  # As it comes, for an emulator that stops answering: the log could not be asked for any more.
  adb logcat > "$out/logcat-live.txt" 2>&1 &
  live=$!
  : > "$out/gradle.log"
  bash "$(dirname "$0")/ui-tests-watch.sh" "$out" &
  watch=$!
  gradle "connected${flavor^}DebugAndroidTest" "${ARGS[@]}" \
    --no-daemon --stacktrace --continue 2>&1 | tee "$out/gradle.log"
  status=${PIPESTATUS[0]}
  touch "$out/ended"
  if [ -e "$out/stopped" ]; then
    wait "$watch"
    status="$status, stopped: $(tr '\n' ' ' < "$out/stopped")"
  else kill "$watch" 2>/dev/null; fi
  # Bounded: if the emulator has gone (it happens), adb would wait for the device until the job's
  # timeout; better the reports now and a red job in minutes.
  timeout 120 adb pull /sdcard/ui-test-failures "$out/failures" || true
  timeout 120 adb logcat -d > "$out/logcat.txt" || true
  kill "$live" 2>/dev/null
  if [ -s "$out/logcat.txt" ]; then rm -f "$out/logcat-live.txt"; else mv "$out/logcat-live.txt" "$out/logcat.txt"; fi
  grep -E "UiFlow|AndroidRuntime|FATAL" "$out/logcat.txt" | tail -n 300 > "$out/logcat-short.txt" || true
  cp -r app/build/reports/androidTests app/build/outputs/androidTest-results "$out/" || true
  echo "$status" > "$out/status"
done; done
exit 0
