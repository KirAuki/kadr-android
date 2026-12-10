#!/usr/bin/env bash
# Real TalkBack pass: research/audit/talkback.sh <label> <steps>
# Expects the app already open on the screen to check. Turns TalkBack on, moves the focus with its keyboard
# shortcut (Alt+Right = next item), takes a screenshot per step, then turns TalkBack off again.
set -euo pipefail
label=$1; steps=$2
sdk=/c/Users/kiril/AppData/Local/Android/Sdk
adb() { MSYS_NO_PATHCONV=1 "$sdk/platform-tools/adb" "$@"; }
root=$(cd "$(dirname "$0")/../.." && pwd)
out=$root/research/local/audit/talkback/$label
mkdir -p "$out"
service=com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService
off() { adb shell settings put secure enabled_accessibility_services '""' >/dev/null; adb shell settings put secure accessibility_enabled 0; }
trap off EXIT
adb shell settings put secure enabled_accessibility_services "$service"
adb shell settings put secure accessibility_enabled 1
sleep 4
for i in $(seq -w 1 "$steps"); do
  adb shell input keyboard keycombination KEYCODE_ALT_LEFT KEYCODE_DPAD_RIGHT
  sleep 1.2
  adb exec-out screencap -p > "$out/step-$i.png"
done
echo "$label: $steps steps in $out"
