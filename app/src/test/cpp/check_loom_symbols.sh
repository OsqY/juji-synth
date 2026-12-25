#!/bin/sh
set -eu
LIB="$1"
BAD=$(nm --defined-only --extern-only "$LIB" 2>/dev/null | awk '{print $3}' | grep -Ev '^(loom_juji_|loom_internal_|__|$)' || true)
if [ -n "$BAD" ]; then
    echo "ERROR: unprefixed exported symbols in $LIB:"
    echo "$BAD"
    exit 1
fi
echo "OK: $LIB symbol hygiene clean"
