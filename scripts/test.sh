#!/usr/bin/env bash
# Runs the unit tests. Start scripts/simulator.sh first.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${CONNECTIQ_SDK:-$(cat "$HOME/.Garmin/ConnectIQ/current-sdk.cfg" 2>/dev/null || true)}"
RT="${CONNECTIQ_RUNTIME:-$ROOT/.tools/runtime}"
[[ -d "$RT/root/usr/lib/x86_64-linux-gnu" ]] && export LD_LIBRARY_PATH="$RT/root/usr/lib/x86_64-linux-gnu"
"$ROOT/scripts/build.sh" tests
OUT="$(mktemp)"; trap 'rm -f "$OUT"' EXIT
timeout 100 "$SDK/bin/monkeydo" "$ROOT/bin/RunPath-tests.prg" vivoactive5 -t 2>&1 | tee "$OUT" || true
# monkeydo's exit code is unreliable on Linux: require the explicit result.
grep -Eq '^PASSED \(passed=[1-9][0-9]*, failed=0, errors=0\)$' "$OUT"
