#!/usr/bin/env bash
# Usage: scripts/shot.sh <name>  -> docs/screenshots/<name>.png from the running emulator.
set -euo pipefail
[ $# -eq 1 ] || { echo "usage: $0 <name>" >&2; exit 2; }
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/docs/screenshots/${1%.png}.png"
mkdir -p "$(dirname "$OUT")"
"$ANDROID_HOME/platform-tools/adb" exec-out screencap -p >"$OUT"
echo "$OUT"
