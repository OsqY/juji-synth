#!/bin/sh
# Verify libfimba_core.a defines only `fimba_*` global symbols (no collisions with Felucca, JIANT, or other engines).
set -eu
archive="${1:?archive path required}"
syms=$(nm -g --defined-only "$archive")
bad=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ && $NF !~ /^(__odr_asan\.)?fimba_/ { print }')
if [ -n "$bad" ]; then
    echo "FAIL: non-fimba global symbols exported from $archive:"
    echo "$bad"
    exit 1
fi
count=$(printf '%s\n' "$syms" | awk '!/^[ \t]*$/ && !/:$/ { count++ } END { print count+0 }')
echo "ok: $count symbols all start with fimba_"
