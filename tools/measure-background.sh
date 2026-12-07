#!/usr/bin/env bash
# Run over wireless ADB on an unplugged device. Set BattFo's monitoring switch first.
set -euo pipefail
mode=${1:-}
minutes=${2:-60}
if [[ ! "$mode" =~ ^(on|off)$ || ! "$minutes" =~ ^[1-9][0-9]*$ ]]; then
  echo "Usage: $0 on|off [minutes]" >&2
  exit 2
fi
out=$(mktemp -d "battfo-power-$mode-XXXXXXXX")
package=com.jbuilds.battfo
capture() {
  local stage=$1
  adb shell dumpsys battery > "$out/$stage-battery.txt"
  if grep -Eiq '(AC|USB|Wireless|Dock) powered: true' "$out/$stage-battery.txt"; then
    echo "Disconnect external power and repeat the trial." >&2
    exit 1
  fi
  adb shell dumpsys power > "$out/$stage-power.txt"
  if ! grep -Eq 'mWakefulness=(Asleep|Dozing)' "$out/$stage-power.txt"; then
    echo "Screen-off state could not be confirmed." >&2
    exit 1
  fi
  adb shell dumpsys activity services "$package" > "$out/$stage-service.txt"
  local actual=off
  if grep -q 'ServiceRecord{.*BatteryMonitoringService' "$out/$stage-service.txt"; then actual=on; fi
  if [[ "$actual" != "$mode" ]]; then
    echo "Expected monitoring $mode, observed $actual." >&2
    exit 1
  fi
  adb shell dumpsys batterystats --charged "$package" > "$out/$stage-batterystats.txt"
  date -u +%s > "$out/$stage-time.txt"
}
adb shell input keyevent KEYCODE_SLEEP
sleep 5
capture start
sleep "$((minutes * 60))"
capture end
echo "Trial recorded in $out"
