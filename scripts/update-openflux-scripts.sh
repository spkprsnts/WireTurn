#!/bin/bash
# Refreshes OpenFlux's JS transports bundled in app/src/main/assets/openflux/scripts from their
# stable channel (OpenFluxTeam/OpenFluxTransports, branch "updates"): downloads each package the
# channel names, checks its SHA-256 against update.json and, with a core binary given, its
# signature against the key the app passes the core (OpenFluxScripts.SIGNING_KEY).
#
#   scripts/update-openflux-scripts.sh [path/to/openflux]
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="$ROOT_DIR/app/src/main/assets/openflux/scripts"
INDEX="https://raw.githubusercontent.com/OpenFluxTeam/OpenFluxTransports/updates"
IDS=(mtslink bitrix)
OPENFLUX_BIN="${1:-}"
KEY=$(sed -n 's/.*const val SIGNING_KEY = "\([0-9a-f]*\)".*/\1/p' \
    "$ROOT_DIR/app/src/main/java/com/wireturn/app/data/kernel/OpenFluxScripts.kt")

field() { python3 -c "import json,sys; print(json.load(sys.stdin)['channels']['stable']['$1'])"; }

mkdir -p "$OUT_DIR"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

for id in "${IDS[@]}"; do
    index=$(curl -fsSL "$INDEX/$id/update.json")
    url=$(field url <<<"$index")
    sha=$(field sha256 <<<"$index")
    version=$(field version <<<"$index")
    curl -fsSL -o "$tmp/$id.flux" "$url"
    got=$(sha256sum "$tmp/$id.flux" | cut -d' ' -f1)
    if [ "$got" != "$sha" ]; then
        echo "$id: SHA-256 mismatch ($got, update.json says $sha)" >&2
        exit 1
    fi
    if [ -n "$OPENFLUX_BIN" ]; then
        sig=$("$OPENFLUX_BIN" --inspect-script --data="$tmp/$id.flux" --pubkey="$KEY" |
            python3 -c "import json,sys; print(json.load(sys.stdin).get('signature'))")
        if [ "$sig" != "valid" ]; then
            echo "$id: signature $sig under SIGNING_KEY" >&2
            exit 1
        fi
    fi
    mv "$tmp/$id.flux" "$OUT_DIR/$id.flux"
    echo "$id $version"
done
