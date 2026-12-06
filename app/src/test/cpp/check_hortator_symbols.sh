#!/bin/sh
# Verify libhortator_core.a defines only `hortator_*` global symbols (no collisions with Felucca, JIANT, FiMba, X0X, or Juji).
set -eu
archive="${1:?archive path required}"
syms=$(nm -g --defined-only "$archive")
bad=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ && $NF !~ /^(__odr_asan\.)?hortator_/ { print }')
if [ -n "$bad" ]; then
    echo "FAIL: non-hortator global symbols exported from $archive:"
    echo "$bad"
    exit 1
fi
count=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ { count++ } END { print count+0 }')
echo "ok: $count symbols all start with hortator_"
