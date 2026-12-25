# Upgrade 001 — MPC Pad Grid, Firmware Rack Picker, LOOM-8 & SCREW-1

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor`_

## Summary

This upgrade adds four major capabilities to the FM-1 **Boxes** workstation in Juji DAW:

1. **Toggleable MPC 4×4 Pad Grid (`KEYS | PADS`)** in `Fm1GrooveboxView.kt`
   - ZP-12 defaults to `Fm1InputMode.PADS` using white-key `PADS` and a black-key `LOOPS` strip.
   - Other FM-1 boxes support Bank A/B chromatic pads with stuck-note prevention on mode/bank switches.
   - Pure layout/filter helpers live in `Fm1PadGridMath.kt` (`buildFm1MpcPadRows`, `buildFm1BlackKeyLoops`, `filterFm1Modules`).
2. **Redesigned Firmware Rack Picker (`Fm1FirmwarePickerDialog`)** in `BoxesScreen.kt`
   - Category filter chips across all 13 FM-1 boxes (`Fm1DeviceConfig.kt` + per-box configs).
   - 2-column rack cards with live status/track badges, 1-tap `+ T{n}` attach, prev/next steppers, and a pinned USB MIDI footer.
3. **LOOM-8 (`charlesvestal/fm1-loom`) integration** as dynamic `libfm1_loom.so`
   - Vendored unmodified under `app/src/main/cpp/third_party/fm1_loom/` (commit `98ba14c`, `base/` `6701f09`).
   - Isolated wrapper in `app/src/main/cpp/loom/` with 8 channels, 8-bus multi-bus stem routing, and `check_loom_symbols.sh`.
   - Kotlin config/backend in `app/src/main/java/com/jujidaw/audio/loom/` and host tests in `LoomModuleHostTest.cpp`.
4. **SCREW-1 (`fm1-screw`) integration** as dynamic `libfm1_screw.so`
   - Vendored unmodified under `app/src/main/cpp/third_party/fm1_screw/`.
   - Isolated wrapper in `app/src/main/cpp/screw/` with O(1) two-phase audio-thread sample handoff (`prepareUserSample` off-thread + `commitUserSample` pointer swap on audio thread).
   - `SCREW_HOST_LARGE_BUF=1` removed from `screw.cmake`, reducing `libscrew_core.a` `.bss` from **42.7 MB** to **~600 KB** while preserving full 8-minute user song capacity (`<= 10,584,000` frames) inside `Fm1ModuleHost`.
   - `screw_sync_active_ext_user()` keeps `g_active_pcm` pointed at external user buffers across `screw_juji_render()`, `screw_step_ms()`, MIDI entrypoints, and `screw_juji_state_load()`.
   - Streaming WAV import in `Fm1Jni.cpp` (`streamWavToMono22050`) and `ScrewWavPicker.kt` (`FileOutputStream` + `patchMono16WavHeader`, multi-channel downmix, `INFO_OUTPUT_FORMAT_CHANGED`, PCM 16/float/8 support, cleanup on unsupported encoding).
   - `SynthScreen.kt` gates `rememberScrewWavLoader(slot = 0)` on `activeFm1Config.moduleId == "screw"`.

## Library Sizes (`arm64-v8a` Debug APK)

| Library | Size |
| --- | --- |
| `libfm1_screw.so` | 98,712 bytes (~96 KB) |
| `libfm1_loom.so` | 1,682,872 bytes (~1.68 MB) |
| `libjujisynth.so` | 1,818,384 bytes (~1.82 MB) |
| `libscrew_core.a` `.bss` (sanitized / non-sanitized) | 617,216 B / 614,076 B (down from 42,691,072 B) |

## Independent Adversarial Reviews

| Scope | Reviewer | Verdict |
| --- | --- | --- |
| MPC Pad Grid, Rack Picker & LOOM-8 | `MPC Grid, Picker & LOOM-8 Adversarial Reviewer` | **APPROVED** (0 blocking findings) |
| SCREW-1 (Round 2) | `SCREW-1 Adversarial Reviewer Round 2` | **APPROVED** (0 blocking findings) |

### Resolved Blocking Findings (SCREW-1)
1. **O(1) audio-thread commit:** Split user sample loading into off-thread `prepareUserSample` (peak calculation) and O(1) audio-thread `commitUserSample` (pointer swap + `memcpy` of 64-byte peaks).
2. **`.bss` bloat & streaming WAV import:** Removed `SCREW_HOST_LARGE_BUF=1` from `screw.cmake`, streamed WAV decoding in 4096-frame chunks in `Fm1Jni.cpp`, and released `pendingSamplePcm_` capacity on all exit paths.
3. **`ScrewWavPicker.kt` decoding & gating:** Streamed output via `FileOutputStream` + `patchMono16WavHeader`, handled format changes and multi-channel downmix for 8/16/float PCM, deleted partial `outWav` on unsupported encoding, and gated `rememberScrewWavLoader` in `SynthScreen.kt`.
4. **Bank-switch & threaded handoff test coverage:** Added bounds checks (`frames == 0`, `frames > kMaxUserSampleFrames`, `slot == 2`), real threaded `SAMPLE_LOAD_READY` test (`allowDirectFallback = false`), and `EN_ALGO` bank-switch-back ASan regressions triggering slice 15 past frame 65,536 (replacing the earlier `CC 21` Vinyl Crackle calls).

## Verification

- `cmake -S app/src/test/cpp -B build/cpp-host-test -DFELUCCA_SANITIZE=ON && cmake --build build/cpp-host-test -j && ctest --test-dir build/cpp-host-test --output-on-failure` — **41/41 passed**.
- `cmake -S app/src/test/cpp -B build/cpp-host-test-nosan -DFELUCCA_SANITIZE=OFF && cmake --build build/cpp-host-test-nosan -j && ctest --test-dir build/cpp-host-test-nosan --output-on-failure` — **41/41 passed**.
- `screw_*` re-run after final Round 2 edits — **2/2 passed** (sanitized 0.05s, non-sanitized 0.04s).
- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug compileDebugAndroidTestKotlin` — **BUILD SUCCESSFUL** (1m 07s).
- `./gradlew compileDebugKotlin testDebugUnitTest assembleDebug` (after `ScrewWavPicker.kt` 1-line edit) — **BUILD SUCCESSFUL** (14s).
- `adb devices -l` — no connected device/emulator; `connectedDebugAndroidTest` **skipped**.

## Commit Note

Committed with explicit file paths only; `app/src/main/cpp/oboe`, `.commandcode/`, `obs.txt`, and pre-existing untracked `docs/` files were left untouched.
