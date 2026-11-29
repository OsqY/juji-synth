#!/bin/sh
# Felucca host tests (Linux). Run via `./gradlew feluccaHostTest` or directly:
#   sh app/src/test/cpp/run_felucca_host_tests.sh [build-dir]
# Steps:
#   1. vendored upstream files still match VENDORED.sha256 (nobody edited them)
#   2. upstream's own golden tests pass on a copy (never inside the source tree)
#   3. the checked-in rate tables equal what the vendored generator produces
#   4. our bank tests (plain, then ASan+UBSan) and the no-heap-symbol gate
set -eu

here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../../../.." && pwd)
main_cpp="$repo/app/src/main/cpp"
vendor="$main_cpp/third_party/felucca-engines"
out="${1:-$repo/build/felucca-host-test-run}"
export PYTHONDONTWRITEBYTECODE=1

rm -rf "$out"
mkdir -p "$out"

echo "== 1/4 vendored files unchanged"
(cd "$vendor" && sha256sum -c VENDORED.sha256 --quiet)
echo "ok: vendored files match VENDORED.sha256"

echo "== 2/4 upstream golden tests"
if [ "${FELUCCA_SKIP_UPSTREAM:-0}" = 1 ]; then
    echo "skip: FELUCCA_SKIP_UPSTREAM=1"
else
    cp -r "$vendor" "$out/upstream"
    if (cd "$out/upstream" && sh tests/run.sh) >"$out/upstream.log" 2>&1; then
        grep -E '^(ok|skip):' "$out/upstream.log"
    else
        cat "$out/upstream.log"
        echo "FAIL: upstream tests/run.sh"
        exit 1
    fi
fi

echo "== 3/4 rate tables are current"
for rate in 44100 48000 96000; do
    python3 "$vendor/tools/gen_engine_tables.py" --fs "$rate" "$out/fe_tables_$rate.h"
    cmp "$out/fe_tables_$rate.h" "$main_cpp/felucca/tables/fe_tables_$rate.h"
done
echo "ok: fe_tables_{44100,48000,96000}.h are what the vendored generator writes"

echo "== 4/4 bank tests"
cmake -S "$here" -B "$out/plain" -DCMAKE_BUILD_TYPE=Release >/dev/null
cmake --build "$out/plain" >/dev/null
(cd "$out/plain" && ctest --output-on-failure)
cmake -S "$here" -B "$out/san" -DCMAKE_BUILD_TYPE=Debug -DFELUCCA_SANITIZE=ON >/dev/null
cmake --build "$out/san" >/dev/null
(cd "$out/san" && ctest --output-on-failure)
echo "ALL FELUCCA HOST TESTS PASSED"
