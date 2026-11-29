# Vendored: Felucca-Engines

- Upstream: https://github.com/hugelton/Felucca-Engines
- Commit: `9a304aac5b2c29b14f38b8c7777f2dea5531bb92` (2026-11-27)
- License: MIT (see `LICENSE`), (c) 2026 Leo Kuroshita (@kurogedelic), Hugelton Instruments
- Vendored on: 2026-11-29. `.github/` omitted (CI config only).

**Do not edit these files.** To update, re-vendor from a new upstream commit and
refresh `VENDORED.sha256`. Our own host code lives in `../../felucca/`.

Clean-room rule: the host in `felucca/` is written only from the contract documented in
`src/felucca_engine.h`. Never read or copy from the GPL-3.0 `hugelton/Felucca` repository.

Verify: `cd app/src/main/cpp/third_party/felucca-engines && sha256sum -c VENDORED.sha256`

Regenerate rate tables (output is checked in under `felucca/tables/`):
`python3 tools/gen_engine_tables.py --fs RATE fe_tables_RATE.h`

## Compiler warnings suppressed for vendored code

Our bank is built with `-O3 -Wall -Wextra -Werror` (`felucca/felucca.cmake`). One targeted waiver:

- `-Wno-sign-compare` (plus the repo-wide `-Wno-unused-function -Wno-unused-parameter`, which
  upstream's own `tests/run.sh` also passes): `src/dsp.c` `FE_HOLD(n)` is
  `((n) <= 1 ? (n) : FE_T(n))`, which mixes `int` and `unsigned` operands of `?:` at every sample
  rate other than 44100. It is harmless for the constant counts the engines pass, and upstream
  ships it unchanged (this is the only warning seen).
