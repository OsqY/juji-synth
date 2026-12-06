# Vendored Upstream: X0X (`fm1-x0x`, 909/808/303/Breakbeat Groovebox for M-VAVE FM-1)

- **Upstream repository:** `https://github.com/charlesvestal/fm1-x0x`
- **Pinned commit:** `37dbb026c7445a04f01b1c77e23fbdf8d362450e`
- **License:** `GPL-3.0-only` (see [`LICENSE`](LICENSE) and [`LICENSING.md`](LICENSING.md))

## Included minimal subset

Unmodified upstream files required to compile the headless X0X groovebox/DSP/sequencer core in-tree:

- `LICENSE`, `LICENSING.md`
- `firmware/src/{announce.c,backup.c,gfx.c}` and `firmware/words.tsv`
- `firmware/src/app/{editor.c,engine.c,engine.h,lz.c,midicc.c,plat.h,project.c,slots.c,ui.c,undo.c,x0x.h}`
- `firmware/src/dsp/*` and `firmware/src/seq/*`
- `host/x0x_host.c` and `web/emu/x0x_web.c`
- `gen/{felucca_font.h,x0x_drum_samples.h,x0x_drum_tables.h,x0x_break_bank.h,ann_words.h}`

## Regenerating `gen/` headers

From a clean checkout of upstream commit `37dbb026c7445a04f01b1c77e23fbdf8d362450e` (requires Python 3 + `Pillow` and a host C compiler):

```bash
python3 tools/gen_font.py <dst>/gen/felucca_font.h
python3 tools/gen_drum_samples.py <dst>/gen/x0x_drum_samples.h
python3 tools/gen_words.py firmware/words.tsv /tmp/x0x_words <dst>/gen/ann_words.h
sh tools/gen_builtin_break.sh /tmp/x0x_brk && cp /tmp/x0x_brk/x0x_break_bank.h <dst>/gen/
```

## Policy

Do **not** edit files inside `app/src/main/cpp/third_party/fm1_x0x/`. All Juji DAW symbol isolation, real-time audio/MIDI bridging, C++ hosting, and JNI bindings live in `app/src/main/cpp/x0x/`.
