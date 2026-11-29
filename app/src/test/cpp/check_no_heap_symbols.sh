#!/bin/sh
# Real-time safety gate: the bank must exist, `nm` must succeed, and the bank may only
# import compiler/runtime/sanitizer helpers (no heap, stdio, locking, thread or float-lib symbols).
set -eu
lib="${1:?usage: check_no_heap_symbols.sh <archive>}"
test -f "$lib"
command -v nm >/dev/null

# Do not silence stderr or ignore exit code: if nm fails, the test must fail.
raw=$(nm -u "$lib")
syms=$(printf '%s\n' "$raw" | awk 'NF && $NF !~ /:$/ {print $NF}')

bad=$(printf '%s\n' "$syms" | grep -Ev '^(memcpy|memset|memmove|__aeabi_.*|__stack_chk_.*|__asan_.*|__ubsan_.*|_GLOBAL_OFFSET_TABLE_)$' || true)
if [ -n "$bad" ]; then
    echo "FAIL: $lib imports unapproved undefined symbols:"
    echo "$bad"
    exit 1
fi
echo "ok: $lib imports only approved runtime/sanitizer symbols"
