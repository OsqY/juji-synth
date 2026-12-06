# Vendored Upstream: JIANT (M-VAVE FM-1 Firmware)

- **Upstream repository:** `https://github.com/juanjiant-bit/JIANT`
- **Pinned commit:** `c35c3572b999048800a764c6906d7d6dbbe1b930`
- **Firmware version (`FELUCCA_VERSION`):** `v0.9.18`
- **License:** `GPL-3.0-only` (see [`LICENSE`](LICENSE), [`LICENSING.md`](LICENSING.md), and [`LICENSES/`](LICENSES/))

## Included minimal subset

Only the C sources, HAL headers, pre-generated lookup/UI headers (`gen/`), and license files needed to compile the headless `ports/core/jiant_core.c` library cleanly in-tree:

- `ports/core/jiant_core.h`, `ports/core/jiant_core.c`
- `web/emu/felucca_web.c`
- `tests/hostsim.c`
- `firmware/src/` and `firmware/hal/`
- `gen/` (generated from upstream `tools/build.py`)

## Regenerating `gen/` headers

From a clean checkout of upstream commit `c35c3572b999048800a764c6906d7d6dbbe1b930` (requires Python 3 with `Pillow`, `numpy`, and `fontTools`):

```bash
python3 -c "import sys; sys.path.insert(0, 'tools'); import build; build.generate()"
```

## Policy

Do **not** edit files inside `app/src/main/cpp/third_party/jiant/`. All Juji DAW symbol-isolation, multitimbral presets, C++ hosting, and JNI bindings live in `app/src/main/cpp/jiant/`.
