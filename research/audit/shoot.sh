#!/usr/bin/env bash
# Design audit screenshots: research/audit/shoot.sh <label> <font_scale> [<wm size> <density>]
# Example: research/audit/shoot.sh base 1.0; research/audit/shoot.sh narrow 1.0 840x1800 420
# KADR_SHOTS=ComponentShots research/audit/shoot.sh components-1.0 1.0 shoots the design-system specimens instead;
# KADR_PALETTE=<name> (Theme.kt palettes) draws a debug build in another palette.
# Runs AuditScreens on the isolated .qa debug build, then pulls PNG + accessibility TSV into research/local/audit/<label>.
set -euo pipefail
label=$1; scale=$2; size=${3:-}; density=${4:-}
suite=${KADR_SHOTS:-AuditScreens}
sdk=/c/Users/kiril/AppData/Local/Android/Sdk
adb() { MSYS_NO_PATHCONV=1 "$sdk/platform-tools/adb" "$@"; }
root=$(cd "$(dirname "$0")/../.." && pwd)
out=$root/research/local/audit/$label
restore() { adb shell settings put system font_scale 1.0; adb shell wm size reset; adb shell wm density reset; }
trap restore EXIT
adb shell rm -rf "/sdcard/Download/kadr-audit/$label"
adb shell settings put system font_scale "$scale"
if [ -n "$size" ]; then adb shell wm size "$size"; adb shell wm density "$density"; fi
adb shell input keyevent KEYCODE_WAKEUP
cd "$root"
# With pipefail the status is Gradle's: grep alone would report «failed» whenever Gradle prints nothing.
if ! JAVA_HOME="/c/Program Files/Android/Android Studio1/jbr" ./gradlew.bat :app:connectedDebugAndroidTest -PkadrIsolatedTest \
  -Pandroid.testInstrumentationRunnerArguments.class=ru.kadr.mobile.$suite \
  -Pandroid.testInstrumentationRunnerArguments.kadrAudit="$label" \
  ${KADR_PALETTE:+-Pandroid.testInstrumentationRunnerArguments.kadrPalette=$KADR_PALETTE} --console=plain -q 2>&1 | { grep -v "^WARNING" || true; }
then echo "SOME SCENES FAILED ($label)"; fi
rm -rf "$out"; mkdir -p "$out"
adb pull "/sdcard/Download/kadr-audit/$label/." "$(cygpath -w "$out")" > /dev/null
echo "$label: $(ls "$out" | grep -c png) screenshots"
