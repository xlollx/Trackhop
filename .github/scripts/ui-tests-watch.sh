#!/usr/bin/env bash
# Beside the UI tests (run-ui-tests.sh starts it, one for each run of Gradle; $1 = the run's folder in ui-out).
# A shard that says nothing for QUIET_MINUTES, or a runner almost out of memory (GitHub then loses the machine,
# and with it every log), is stopped here instead of waiting for the job's timeout, and what says why is kept
# first, in <folder>/hang: the threads of the app and of Android (kill -3), the log, a picture, the memory and the
# processes of the runner. "stopped" says it in a line: the run is red, with the reports of what ran before.
set -u
out=$1
quiet=${QUIET_MINUTES:-10}
app=com.xlollx.songport
hang="$out/hang"
low=0
why=""
while [ -z "$why" ]; do
  sleep 15
  free=$(awk '/^MemAvailable/ {print int($2 / 1024)}' /proc/meminfo)
  echo "$(date -u +%T) ${free} MB free, load $(cut -d' ' -f1 /proc/loadavg)" >> "$out/runner.txt"
  low=$((free < 400 ? low + 1 : 0))
  still=$(($(date +%s) - $(stat -c %Y "$out/gradle.log" 2>/dev/null || date +%s)))
  if [ "$low" -ge 2 ]; then why="the runner had ${free} MB of memory left"
  elif [ "$still" -ge $((quiet * 60)) ]; then why="nothing from the tests for $quiet minutes"; fi
done

mkdir -p "$hang"
echo "$why" > "$out/stopped"
# Every command is bounded: an emulator that has stopped would keep adb waiting.
a() { timeout -k 5 "${T:-30}" adb "$@" 2>&1; }

{ date -u; free -m; df -h .; uptime; ps aux --sort=-rss | cut -c1-200 | head -n 20; sudo dmesg | tail -n 60; } > "$hang/runner.txt" 2>&1
for p in $(pgrep java); do timeout 20 jstack -l "$p" > "$hang/java-$p.txt" 2>&1; done

T=120 a logcat -d > "$hang/logcat.txt"
grep -q "TestRunner: " "$hang/logcat.txt" || cp "$out/logcat-live.txt" "$hang/logcat.txt"
at=$(grep -oE "TestRunner: (started|finished): .*" "$hang/logcat.txt" | tail -n 1 | tr -d '\r')
echo "$why; last: ${at:-no test}" > "$out/stopped"

if [ "$(a shell echo alive | tr -d '\r')" = "alive" ]; then
  # su: Android's test images have it for the shell; run-as reaches the app alone, where there is none.
  for name in "$app" system_server com.android.systemui; do
    pid=$(a shell pidof "$name" | tr -d '\r')
    echo "$name: pid ${pid:-none}" >> "$hang/pids.txt"
    [ -n "$pid" ] || continue
    a shell su 0 kill -3 "$pid" >> "$hang/pids.txt"
    [ "$name" != "$app" ] || a shell run-as "$app" kill -3 "$pid" >> "$hang/pids.txt"
    sleep 3
  done
  a shell 'su 0 sh -c "for f in \$(ls -t /data/anr/* | head -n 6); do echo \"=== \$f\"; cat \$f; done"' > "$hang/threads.txt"
  a exec-out screencap -p > "$hang/screen.png"
  { a shell top -b -n 1 -m 30; a shell cat /proc/meminfo; a shell dumpsys activity activities; a shell dumpsys window displays; } > "$hang/android.txt"
else
  echo "The emulator does not answer." | tee -a "$out/stopped" > "$hang/threads.txt"
  top -H -b -n 1 -p "$(pgrep -f qemu-system | head -n 1)" > "$hang/emulator.txt" 2>&1
fi

echo "::group::The shard was stopped: $(head -n 1 "$out/stopped")"
cat "$hang/runner.txt" "$hang/pids.txt" 2>/dev/null | cut -c1-200
tail -n 1 "$hang/threads.txt" | grep "does not answer"
# The app's main thread and the test's, from its own part of the threads.
awk -v app="$app" '/^Cmd line: /{on = ($3 == app)} on && /^"(main|Instr: |hang-watch)/{p = 1} /^$/{p = 0} on && p' "$hang/threads.txt" | head -n 160
echo "::endgroup::"

# The app's process gone, Android's test runner ends by itself and Gradle writes the results of the tests that ran.
a shell am force-stop "$app" > /dev/null
for _ in $(seq 24); do [ -e "$out/ended" ] && exit 0; sleep 5; done
# It did not: Gradle and the test platform are stopped, and an emulator that does not answer too (its action
# would wait for it).
pkill -9 java
[ "$(a shell echo alive | tr -d '\r')" = "alive" ] || pkill -9 -f qemu-system
exit 0
