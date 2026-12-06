#!/bin/sh
# Verify libx0x_core.a defines only `x0x_*` global symbols (no collisions with Felucca, JIANT, FiMba, or Juji).
set -eu
archive="${1:?archive path required}"
syms=$(nm -g --defined-only "$archive")
bad=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ && $NF !~ /^(__odr_asan\.)?x0x_/ { print }')
if [ -n "$bad" ]; then
    echo "FAIL: non-x0x global symbols exported from $archive:"
    echo "$bad"
    exit 1
fi
count=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ { count++ } END { print count+0 }')
echo "ok: $count symbols all start with x0x_"
