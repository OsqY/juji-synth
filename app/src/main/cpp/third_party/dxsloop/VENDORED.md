# Vendored Upstream: sloopDX (zvenson/dxsloop)

- Upstream repository: https://github.com/zvenson/dxsloop
- Upstream commit: `f4cca032ba34833556db866fcc6f78d674b8cedc`
- Upstream version: `sloopDX 4.0.1` (`firmware/src/ui.c`)
- License: `GPL-3.0-only` (with Apache-2.0 msfa DX7 core + SIL OFL 1.1 Terminus font documented in `LICENSING.md`)
- Contents:
  - Unmodified `LICENSE`, `LICENSING.md`
  - Unmodified `#include` closure of `tests/hostsim.c` and the FM-1 UI/storage modules (`firmware/hal/`, `firmware/src/`, `tests/`)
  - Pre-generated C headers in `gen/` produced by upstream `tools/build.py` (`generate()`)
- No modifications have been made to the vendored upstream files; all symbol isolation and Juji DAW integration lives under `app/src/main/cpp/dxsloop/`.
