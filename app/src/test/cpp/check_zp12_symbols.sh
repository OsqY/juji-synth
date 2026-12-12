#!/usr/bin/env sh
# Verify libzp12_core.a defines only `zp12_*` global symbols (no collisions with other cores).
set -eu
archive="$1"
syms=$(nm -g --defined-only "$archive")
bad=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ && $NF !~ /^(__odr_asan\.)?zp12_/ { print }')
if [ -n "$bad" ]; then
    echo "FAIL: non-zp12 global symbols exported from $archive:"
    printf '%s\n' "$bad"
    exit 1
fi
count=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ { n++ } END { print n + 0 }')
echo "ok: $count symbols all start with zp12_"
