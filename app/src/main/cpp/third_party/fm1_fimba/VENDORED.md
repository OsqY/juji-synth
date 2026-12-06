# Vendored Upstream: FiMba-1 (`fm1-fimba`, Modal Kalimba & Granular Cloud for M-VAVE FM-1)

- **Upstream repository:** `https://github.com/jadamsowers/fm1-fimba`
- **Pinned commit:** `838aa1d233d934c8a388acaaa47358655d6bfffe`
- **Firmware version (`OM_VERSION`):** `0.7.0`
- **License:** `GPL-3.0-only` (see [`LICENSE`](LICENSE) and [`LICENSING.md`](LICENSING.md))

## Included minimal subset

Unmodified upstream files required to compile the headless FiMba-1 host/instrument core in-tree:

- `LICENSE`, `LICENSING.md`, `VERSION`
- `firmware/src/app/{app.h,plat.h,project.c,ui.c}`
- `firmware/src/dsp/{fastmath.h,kalimba.h,kalimba.c}`
- `firmware/src/{gfx.c,announce.c}` and `firmware/words.tsv`
- `host/kalimba_host.c` and `web/emu/kalimba_web.c`
- `gen/{felucca_font.h,ann_words.h}` (generated from upstream commit `838aa1d233d934c8a388acaaa47358655d6bfffe`)

## Regenerating `gen/` headers

From a clean checkout of upstream commit `838aa1d233d934c8a388acaaa47358655d6bfffe` (requires Python 3 + `Pillow`):

```bash
python3 tools/gen_font.py <dst>/gen/felucca_font.h
python3 tools/gen_words.py firmware/words.tsv /tmp/fimba_words <dst>/gen/ann_words.h
```

## Policy

Do **not** edit files inside `app/src/main/cpp/third_party/fm1_fimba/`. All Juji DAW symbol isolation, real-time audio/MIDI bridging, C++ hosting, and JNI bindings live in `app/src/main/cpp/fimba/`.
