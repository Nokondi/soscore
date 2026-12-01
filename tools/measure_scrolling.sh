#!/usr/bin/env bash
# Measures how smoothly soscore scrolls a long score, on a connected device or emulator.
#
# 1. Make the 50-page sample: ./gradlew :core:musicxml:exportSamples
# 2. Copy core/musicxml/build/exports/99-soscore-50-pages.mxl to the device and open it in soscore (Ctrl+O).
#    Leave the score fitted to the page width.
# 3. Run: tools/measure_scrolling.sh [device serial]   (the serial is only needed with several devices)
#
# The script scrolls down the score with 20 swipes and prints Android's frame statistics. At 60 frames a second
# a frame has 16.7 ms: look at the 50th and 90th percentiles. Swipes sent by adb start and stop abruptly, so a
# few janky frames come from the swipes themselves.
#
# Screen readers change the result: with TalkBack on, every symbol on screen is an accessibility node that
# moves as the score scrolls. Measure with assistive technology off unless that is what's being checked.
set -euo pipefail

adb_cmd=(adb)
if [[ $# -ge 1 ]]; then adb_cmd+=(-s "$1"); fi

size=$("${adb_cmd[@]}" shell wm size | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1)
# The size is given for the screen's natural orientation, which may not be how it's held: stay within the
# shorter side, which fits either way.
short=$(( ${size%x*} < ${size#*x} ? ${size%x*} : ${size#*x} ))
x=$((short / 2))

"${adb_cmd[@]}" shell dumpsys gfxinfo org.soscore.app reset > /dev/null
for _ in $(seq 1 20); do
    "${adb_cmd[@]}" shell input swipe "$x" $((short * 3 / 4)) "$x" $((short / 4)) 400
done
"${adb_cmd[@]}" shell dumpsys gfxinfo org.soscore.app |
    grep -E "Total frames|Janky frames:|50th percentile|90th percentile|99th percentile|Slow UI thread"
