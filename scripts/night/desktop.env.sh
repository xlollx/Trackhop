# The Desktop package: how this machine starts, stops, cuts and measures it.
export BASE=http://127.0.0.1:8642 DATA="$XDG_DATA_HOME/trackhop"
export SEEN_A=http://127.0.0.1:4701 SEEN_B=http://127.0.0.1:4702 SEEN_C=http://127.0.0.1:4703 CTL_A=http://127.0.0.1:4701 CTL_B=http://127.0.0.1:4702 CTL_C=http://127.0.0.1:4703
export CMD_START='nohup env -u DISPLAY SONGPORT_UPDATE_CHECK=false JAVA_TOOL_OPTIONS=-XX:NativeMemoryTracking=summary "$APP" --background >> trackhop.out 2>&1 & echo $! > pid'
export CMD_STOP='curl -s -m 20 -o /dev/null -X POST -H "Origin: $BASE" "$BASE/quit"; for i in $(seq 1 60); do kill -0 "$(cat pid)" 2>/dev/null || exit 0; sleep 0.25; done; exit 1'
export CMD_KILL='kill -9 "$(cat pid)"; sleep 1'
export CMD_HOLD='kill -STOP "$(cat pid)"'
export CMD_LET_GO='kill -CONT "$(cat pid)"'
export CMD_CUT='for c in "$CTL_A" "$CTL_B" "$CTL_C"; do curl -s "$c/_ctl/cut?on=2" > /dev/null; done'
export CMD_MEND='for c in "$CTL_A" "$CTL_B" "$CTL_C"; do curl -s "$c/_ctl/cut?on=0" > /dev/null; done'
export CMD_PROBE='p=$(cat pid); echo "$(awk "/VmRSS/{print \$2}" /proc/$p/status) $(ls /proc/$p/fd | wc -l) $(awk "/Threads/{print \$2}" /proc/$p/status)"'
export CMD_FILES='python3 files.py "$DATA"'
export CMD_HALF='find "$DATA" -name "*.tmp" -printf "%f %T@\n"'
export CMD_HEAP='"$JAVA_HOME/bin/jcmd" "$(cat pid)" GC.class_histogram'
export CMD_NATIVE='p=$(cat pid); for c in "VM.native_memory summary scale=KB" GC.heap_info; do "$JAVA_HOME/bin/jcmd" $p $c; done; cat /proc/$p/smaps'
export CMD_OUT='cat trackhop.out'
export CMD_LOG='cat "$DATA/songport.log.1" "$DATA/songport.log" 2>/dev/null'
export CMD_EXTRA='true'
