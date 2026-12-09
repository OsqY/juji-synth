#!/usr/bin/env sh
# Verify libamb_core.a defines only `amb_*` global symbols (no collisions with Felucca, JIANT, FiMba, X0X, Hortator, sloopDX, or Juji).
set -eu
archive="$1"
syms=$(nm -g --defined-only "$archive")
bad=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ && $NF !~ /^(__odr_asan\.)?amb_/ { print }')
if [ -n "$bad" ]; then
    echo "FAIL: non-amb global symbols exported from $archive:"
    printf '%s\n' "$bad"
    exit 1
fi
count=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ { n++ } END { print n + 0 }')
echo "ok: $count symbols all start with amb_"
