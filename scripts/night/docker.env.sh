# The Docker image: how this machine starts, stops, cuts and measures it. Two networks: "front" (the
# published port) and "music" (the made-up servers); the cut takes "music" away. "front" comes first
# in the alphabet, so the container's way out and its published port do not move with the cut.
export BASE=http://127.0.0.1:8080 DATA="$PWD/data" PASSWORD=night-test-only MAX_MB=700
export SEEN_A=http://fake-a:4701 SEEN_B=http://fake-b:4702 SEEN_C=http://fake-c:4703 CTL_A=http://127.0.0.1:4701 CTL_B=http://127.0.0.1:4702 CTL_C=http://127.0.0.1:4703
export CMD_START='docker start trackhop'
export CMD_STOP='docker stop -t 10 trackhop && [ "$(docker inspect -f "{{.State.ExitCode}}" trackhop)" != 137 ]'
export CMD_KILL='docker kill trackhop'
export CMD_HOLD='sudo kill -STOP "$(docker inspect -f "{{.State.Pid}}" trackhop)"'
export CMD_LET_GO='sudo kill -CONT "$(docker inspect -f "{{.State.Pid}}" trackhop)"'
export CMD_CUT='docker network disconnect music trackhop'
export CMD_MEND='docker network connect music trackhop'
export CMD_PROBE='p=$(docker inspect -f "{{.State.Pid}}" trackhop); echo "$(awk "/VmRSS/{print \$2}" /proc/$p/status) $(sudo ls /proc/$p/fd | wc -l) $(awk "/Threads/{print \$2}" /proc/$p/status)"'
export CMD_FILES='sudo python3 files.py "$DATA"'
export CMD_HALF='sudo find "$DATA" -name "*.tmp" -printf "%f %T@\n"'
# The runner's own JDK asks the server in the container (it has none): a full collection, then the classes.
export CMD_HEAP='sudo "$JAVA_HOME_17_X64/bin/jcmd" "$(docker inspect -f "{{.State.Pid}}" trackhop)" GC.class_histogram'
# Before that, the same process as it is: Java's count by part, where its heap lies, and every mapping's resident pages.
export CMD_NATIVE='p=$(docker inspect -f "{{.State.Pid}}" trackhop); for c in "VM.native_memory summary scale=KB" GC.heap_info; do sudo "$JAVA_HOME_17_X64/bin/jcmd" $p $c; done; sudo cat /proc/$p/smaps'
export CMD_OUT='docker logs trackhop 2>&1'
export CMD_LOG='sudo cat "$DATA/songport.log.1" "$DATA/songport.log" 2>/dev/null'
export CMD_EXTRA='h=$(docker inspect -f "{{.State.Health.Status}} {{.State.OOMKilled}}" trackhop); [ "$h" = "healthy false" ] || echo "the container ended as: $h (healthy, out of memory)"'
