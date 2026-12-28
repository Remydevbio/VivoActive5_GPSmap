#!/usr/bin/env bash
# Starts Garmin's simulator. --headless uses a private virtual display, so
# nothing appears on your desktop. CONNECTIQ_RUNTIME points to a folder with
# root/usr/bin/Xvfb and root/usr/lib when these are not installed.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${CONNECTIQ_SDK:-$(cat "$HOME/.Garmin/ConnectIQ/current-sdk.cfg" 2>/dev/null || true)}"
RT="${CONNECTIQ_RUNTIME:-$ROOT/.tools/runtime}"
[[ -d "$RT/root/usr/lib/x86_64-linux-gnu" ]] && export LD_LIBRARY_PATH="$RT/root/usr/lib/x86_64-linux-gnu"
[[ -f "$RT/config/fonts.conf" ]] && export FONTCONFIG_FILE="$RT/config/fonts.conf"
if [[ "${1:-}" == --headless ]]; then
    mkdir -p "$ROOT/.tools"
    XVFB="$RT/root/usr/bin/Xvfb"; [[ -x "$XVFB" ]] || XVFB="$(command -v Xvfb)"
    rm -f "$ROOT/.tools/display"
    "$XVFB" -displayfd 3 -screen 0 1280x1024x24 -nolisten tcp -ac 3>"$ROOT/.tools/display" >/dev/null 2>&1 &
    XPID=$!
    trap 'kill $XPID 2>/dev/null || true' EXIT
    for _ in $(seq 50); do [[ -s "$ROOT/.tools/display" ]] && break; sleep 0.1; done
    export DISPLAY=":$(cat "$ROOT/.tools/display")"
    echo "Virtual display $DISPLAY"
fi
"$SDK/bin/simulator"
