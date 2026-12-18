#!/usr/bin/env bash
# Starts the "fiszki" AVD headless if no emulator is running, then waits until Android has booted.
set -euo pipefail
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"
EMULATOR="$ANDROID_HOME/emulator/emulator"
AVD="${AVD:-fiszki}"
LOG="${TMPDIR:-/tmp}/fiszki-emulator.log"

if ! "$ADB" devices | grep -q '^emulator-'; then
  if pgrep -f "qemu.*-avd $AVD" >/dev/null 2>&1; then
    echo "Emulator process exists but adb does not see it yet; waiting."
  else
    echo "Starting emulator $AVD (log: $LOG)"
    nohup "$EMULATOR" -avd "$AVD" -no-window -no-audio -no-boot-anim \
      -gpu swiftshader_indirect -no-snapshot-save >"$LOG" 2>&1 &
    disown || true
  fi
fi

"$ADB" wait-for-device
for _ in $(seq 1 180); do
  if [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
    "$ADB" shell input keyevent 82 >/dev/null 2>&1 || true
    echo "Emulator booted: $("$ADB" devices | grep '^emulator-' | cut -f1)"
    exit 0
  fi
  sleep 2
done
echo "Emulator did not finish booting in time" >&2
exit 1
