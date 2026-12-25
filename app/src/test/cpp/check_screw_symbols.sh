#!/usr/bin/env bash
set -euo pipefail
LIB="$1"
LEAKS="$(nm -g --defined-only "$LIB" | awk '$2 ~ /^[TDBRS]$/ {print $3}' | grep -v '^screw_juji_' || true)"
if [[ -n "$LEAKS" ]]; then
    echo "ERROR: libscrew_core.a leaks non-prefixed symbols:"
    echo "$LEAKS"
    exit 1
fi
echo "OK: libscrew_core.a exports only screw_juji_* symbols."
