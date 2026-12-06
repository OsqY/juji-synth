#!/bin/sh
# Verify libjiant_core.a defines only `jiant_*` global symbols (no collisions with Felucca or Juji).
set -eu
archive="${1:?archive path required}"
syms=$(nm -g --defined-only "$archive")
bad=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ && $NF !~ /^(__odr_asan\.)?jiant_/ { print }')
if [ -n "$bad" ]; then
    echo "FAIL: non-jiant global symbols exported from $archive:"
    echo "$bad"
    exit 1
fi
count=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ { count++ } END { print count+0 }')
echo "ok: $count symbols all start with jiant_"
