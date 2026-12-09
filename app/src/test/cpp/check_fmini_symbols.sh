#!/usr/bin/env sh
# Verify libfmini_core.a defines only `fmini_*` global symbols (no collisions with Felucca, JIANT, FiMba, X0X, Hortator, sloopDX, AMB-1, or Juji).
set -eu
archive="$1"
syms=$(nm -g --defined-only "$archive")
bad=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ && $NF !~ /^(__odr_asan\.)?fmini_/ { print }')
if [ -n "$bad" ]; then
    echo "FAIL: non-fmini global symbols exported from $archive:"
    printf '%s\n' "$bad"
    exit 1
fi
count=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ { n++ } END { print n + 0 }')
echo "ok: $count symbols all start with fmini_"
