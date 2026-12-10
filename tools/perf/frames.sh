#!/usr/bin/env bash
# Frame timing for GoatTV on a device or emulator, from SurfaceFlinger's real present times (not the app's own
# idea of a frame). Prints every gap longer than one refresh and the frame rate of the app window.
#
#   tools/perf/frames.sh [-s serial] [-p package] [-t seconds] cold
#   tools/perf/frames.sh [-s serial] [-p package] [-t seconds] key KEYCODE_DPAD_LEFT
#   tools/perf/frames.sh [-s serial] [-p package] [-t seconds] load http://127.0.0.1:8766/big.m3u
#
#   cold  force-stops the app, starts it and times the opening animation (and what follows).
#   key   sends one key to the running app and times what it does (e.g. opening the channel list).
#   load  clears the app's data and loads the given M3U as a fresh install would (debug and staging builds only:
#         release builds ignore the demo_m3u extra). Clearing data needs a test build, never the real app.
#
# The video itself is a separate surface: only the app's own drawing (menus, opening, loading screen) is timed.
# Gaps right after a key include the time `adb shell input` takes to start (100-300 ms on an emulator).
set -euo pipefail

SERIAL=""
PKG="cc.slokker.itv.staging"
SECONDS_TOTAL=6
while getopts "s:p:t:" o; do
  case "$o" in
    s) SERIAL="$OPTARG" ;;
    p) PKG="$OPTARG" ;;
    t) SECONDS_TOTAL="$OPTARG" ;;
    *) exit 2 ;;
  esac
done
shift $((OPTIND - 1))
MODE="${1:-cold}"
ARG="${2:-}"

ADB=(adb)
[ -n "$SERIAL" ] && ADB=(adb -s "$SERIAL")
# Git Bash on Windows would turn /data/... into a Windows path.
export MSYS_NO_PATHCONV=1

LAYER="$PKG/cc.slokker.itv.MainActivity#0"
SAMPLES=$(( SECONDS_TOTAL * 20 / 9 + 1 ))   # SurfaceFlinger keeps ~127 frames: sample every 0.45 s

case "$MODE" in
  cold) ACTION="am force-stop $PKG; sleep 1; am start -n $PKG/cc.slokker.itv.MainActivity >/dev/null" ;;
  key)  [ -n "$ARG" ] || { echo "key needs a key code" >&2; exit 2; }
        ACTION="dumpsys SurfaceFlinger --latency-clear '$LAYER' >/dev/null; input keyevent $ARG" ;;
  load) [ -n "$ARG" ] || { echo "load needs a playlist URL" >&2; exit 2; }
        case "$PKG" in *.staging|*.debug) ;; *) echo "load clears app data: use a test build (-p ...staging)" >&2; exit 2 ;; esac
        ACTION="am force-stop $PKG; pm clear $PKG >/dev/null; sleep 1; am start -n $PKG/cc.slokker.itv.MainActivity --es demo_m3u '$ARG' --es demo_name Test >/dev/null" ;;
  *) echo "mode: cold | key KEYCODE | load URL" >&2; exit 2 ;;
esac

"${ADB[@]}" shell "rm -f /data/local/tmp/goattv-frames.txt; $ACTION; i=0; while [ \$i -lt $SAMPLES ]; do sleep 0.45; dumpsys SurfaceFlinger --latency '$LAYER' >> /data/local/tmp/goattv-frames.txt; i=\$((i+1)); done"
OUT=$("${ADB[@]}" shell cat /data/local/tmp/goattv-frames.txt)
"${ADB[@]}" shell rm -f /data/local/tmp/goattv-frames.txt

# Line 1 of each sample is the refresh period (ns); then "desired present  actual present  frame ready" per frame.
OUT=$(echo "$OUT" | tr -d '\r')
PERIOD=$(echo "$OUT" | awk 'NF == 1 { print $1; exit }')
echo "$OUT" | awk 'NF == 3 && $2 > 0 && $2 < 9e18 { print $2 }' | sort -un | awk -v period="${PERIOD:-16666666}" '
  NR == 1 { first = $1; prev = $1; n = 1; next }
  {
    g = ($1 - prev) / 1e6
    if (g > period / 1e6 * 1.5) slow = slow sprintf(" %.0fms@%.0f", g, ($1 - first) / 1e6)
    prev = $1; n++
  }
  END {
    if (n < 2) { print "no frames (is the app in front?)"; exit 1 }
    span = (prev - first) / 1e6
    printf "%d frames in %.0f ms (%.1f fps, refresh %.2f ms)\nslow:%s\n", n, span, (n - 1) * 1000 / span, period / 1e6, (slow == "" ? " none" : slow)
  }'
