#!/usr/bin/env bash
# How light and quiet the Android app is (docs/features/light-quiet-fast.md): start time, memory, processor use at rest and in the background.
# Uses only the separate measuring app (app.anotelly.android.perf, its own empty data); the real app and its notes are never touched.
#   bash scripts/measure-android.sh <file.apk>     # installs that build first
#   bash scripts/measure-android.sh                # measures what is installed
export MSYS_NO_PATHCONV=1
ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"; P=app.anotelly.android.perf
sh() { "$ADB" shell "$@" | tr -d '\r'; }
[ -n "$1" ] && { "$ADB" install -r "$1" | tail -1 || exit 1; }
A=$(sh cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $P | tail -1)
mem() { sh dumpsys meminfo $P | awk -v n="$1" '/Java Heap:/&&!j{j=$3} /Native Heap:/&&!h{h=$3} /Graphics:/{g=$2} /Code:/{c=$2} /TOTAL PSS:|TOTAL:/&&!t{for(i=1;i<=NF;i++) if($i ~ /^[0-9]+$/){t=$i;break}} END{printf "%s | memory %d MB (java %d, native %d, graphics %d, code %d)\n", n, t/1024, j/1024, h/1024, g/1024, c/1024}'; }
ticks() { sh cat /proc/$(sh pidof $P)/stat | awk '{print $14+$15}'; }
rest() { local a=$(ticks); sleep 10; local b=$(ticks); awk -v n="$1" -v d=$((b-a)) 'BEGIN{printf "%s | %.1f %% of one processor over 10 s\n", n, d/10}'; }
for i in 1 2 3; do sh am force-stop $P; sleep 1; sh am start -W -n "$A" | awk '/TotalTime/{print "cold start | " $2 " ms"}'; sleep 2; done
sleep 4; mem "library"; rest "library, at rest"
sh input keyevent HOME; sleep 4; mem "in the background"; rest "in the background"
sh dumpsys power | grep -i "wake_lock.*$P" | head -2; sh dumpsys activity services $P | grep -c ServiceRecord | sed 's/^/services running | /'
sh am start -W -n "$A" | awk '/TotalTime/{print "back again | " $2 " ms"}'
