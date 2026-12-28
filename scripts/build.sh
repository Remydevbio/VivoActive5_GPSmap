#!/usr/bin/env bash
# Usage: scripts/build.sh [device|tests|export]
#   device  installer for the watch, with your bundled routes if you made any
#   tests   unit tests for the simulator
#   export  Connect IQ Store package, without any bundled route
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
SDK="${CONNECTIQ_SDK:-$(cat "$HOME/.Garmin/ConnectIQ/current-sdk.cfg" 2>/dev/null || true)}"
KEY="${CONNECTIQ_KEY:-$ROOT/.private/developer_key.der}"
MODE="${1:-device}"
[[ -f "$SDK/bin/monkeybrains.jar" ]] || { echo "Set CONNECTIQ_SDK to your Connect IQ SDK folder." >&2; exit 1; }
if [[ ! -f "$KEY" ]]; then
    [[ -z "${CONNECTIQ_KEY:-}" ]] || { echo "CONNECTIQ_KEY does not exist." >&2; exit 1; }
    mkdir -p .private && chmod 700 .private
    openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:4096 -out .private/developer_key.pem 2>/dev/null
    openssl pkcs8 -topk8 -inform PEM -outform DER -in .private/developer_key.pem -out "$KEY" -nocrypt
    chmod 600 .private/developer_key.*
fi
mkdir -p bin
BUNDLE=none
FLAGS=(-y "$KEY" -w -l 1)
case "$MODE" in
    device) [[ -f bundled/mine/Bundled.mc ]] && BUNDLE=mine; FLAGS+=(-d vivoactive5 -r -o bin/RunPath.prg) ;;
    tests) BUNDLE=test; FLAGS+=(-d vivoactive5 -t -o bin/RunPath-tests.prg) ;;
    export) FLAGS+=(-e -r -o bin/RunPath.iq) ;;
    *) sed -n '2,5p' "$0" >&2; exit 2 ;;
esac
SRC="source;bundled/$BUNDLE"; RES="resources"
[[ "$MODE" == tests ]] && SRC="$SRC;tests"
[[ -d "bundled/$BUNDLE/resources" ]] && RES="$RES;bundled/$BUNDLE/resources"
sed -e "s#^base.sourcePath.*#base.sourcePath = $SRC#" -e "s#^base.resourcePath.*#base.resourcePath = $RES#" monkey.jungle > .build.jungle
trap 'rm -f .build.jungle' EXIT
java -Djava.awt.headless=true -classpath "$SDK/bin/monkeybrains.jar" \
    com.garmin.monkeybrains.Monkeybrains -f .build.jungle "${FLAGS[@]}"
[[ "$BUNDLE" == none ]] || echo "Bundled routes: $BUNDLE"
