#!/usr/bin/env sh
# Verify libtastywaves_core.a defines only `tastywaves_*` global symbols.
set -eu
archive="$1"
syms=$(nm -g --defined-only "$archive")
bad=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ && $NF !~ /^(__odr_asan\.)?tastywaves_/ { print }')
if [ -n "$bad" ]; then
    echo "FAIL: non-tastywaves global symbols exported from $archive:"
    printf '%s\n' "$bad"
    exit 1
fi
count=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ { n++ } END { print n + 0 }')
echo "ok: $count symbols all start with tastywaves_"
