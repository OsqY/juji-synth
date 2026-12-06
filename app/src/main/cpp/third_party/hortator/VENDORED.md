# Vendored Upstream: DeadActive Hortator

- Upstream repository: https://github.com/DeadActive/hortator
- Upstream commit: `44c9ad4aa57bebf63f412bd552e57143c30b4065`
- Upstream version: `1.0.1` (`VERSION.txt`)
- License: `GPL-3.0-only` (with MIT subcomponents documented in `LICENSING.md` and `LICENSES/`)
- Contents:
  - Unmodified `LICENSE`, `LICENSING.md`, `VERSION.txt`, `LICENSES/`
  - Unmodified transitive `#include` closure of `tests/sim_core.c` (`firmware/hal/`, `firmware/src/`, `tests/`)
  - Pre-generated C headers in `gen/` produced by upstream `tools/build.py` (`generate()`) and `tools/build_sim.sh` (`sim_keymap.h`)
- No modifications have been made to the vendored upstream files; all symbol isolation and Juji DAW integration lives under `app/src/main/cpp/hortator/`.
