# Vendored: zp12 (M-VAVE FM-1 12-bit sampling drum machine)

- Upstream: https://github.com/zvenson/zp12
- Commit: 70972d2dc0f25decec6e28b2b35f85b3f55dc491
- Version: 3.0
- License: GPL-3.0-only (see `LICENSE`, `LICENSING.md`). Factory kit samples: CC0 (VSCO-2 CE, VCSL, Sonic Pi), bank D from SLOOP's hip-hop pack, E-piano by Greg Sullivan (CC BY 3.0); see `assets/samples-cc0/*CREDITS*`/`ATTRIBUTION.txt`.
- Files under this directory are unmodified upstream, except `gen/zp12_kit.h` which is generated:
  `python3 tools/gen_kit.py build/gen/zp12_kit.h` (run in the upstream checkout; needs numpy).
- Juji DAW bridge / symbol prefixing / HAL glue live in `../../zp12/`. `sim/hal/` is upstream's simulator HAL (used instead of `firmware/hal/`); only `firmware/hal/fm1_usb.h` is also vendored because `usb.c` includes it by relative path.
