# Upgrade 002 — `keep-improving` Cycle 1 (Architecture Docs, Boxes Accessibility & Tests)

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor` · Base commit: `f57a3e0` · Status: **Applied, uncommitted** (per `keep-improving` commit rule)_

## Researched

- **Jetpack Compose accessibility best practices (2025/2026):** 48dp minimum touch targets (`defaultMinSize`), explicit `contentDescription` on glyph/icon-only controls (never decorative `null` on interactive buttons), `stateDescription` for dynamic toggles.
- **Android Oboe real-time audio safety:** Zero heap allocations, locks, blocking I/O, or `dlopen`/`dlsym` inside `onAudioReady()`; lock-free atomic/SPSC producer-consumer handoffs and off-thread deferred deallocation.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | `docs/app-architecture.md` was stale (9 boxes, mono −6 dB, static link, 26 tests; missing AMidi, C++ transport, automation, stereo metering, resample sheet, multi-bus, MPC pad grid, Rack Picker). | Safe → applied |
| **PO** | All 13 FM-1 cores and current workspace capabilities now match the codebase in `docs/app-architecture.md`. | Safe → applied |
| **Dev Jr** | Single-character `‹` / `›` stepper glyphs in `BoxesScreen.kt` had no `contentDescription` semantics. | Safe → applied |
| **Dev Pleno** | `Fm1GrooveboxView.kt` `HIDE`/`SHOW` toggle lacked `stateDescription` semantics. | Safe → applied |
| **Dev Sr** | Two `Condition is always 'true'` warnings in `SynthScreen.kt:165, 637`. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Arquiteto de Software** | Pure WAV header/downmix helpers in `ScrewWavPicker.kt` can be extracted for direct JVM unit testing. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Engenheiro de Software** | Add Linux host `ctest` + `libjujisynth.so` size budget gate to `.github/workflows/ci.yml`. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **QA** | Missing boundary/empty-state unit tests in `Fm1PadGridAndPickerTest.kt` (`ACTIVE` with empty maps, `F3..G5` note labels). | Safe → applied |
| **UI** | `boxes-picker-close` used `minHeight = 36.dp` (below `TouchTargetMin`). | Safe → applied |
| **UX** | Run real TalkBack & Accessibility Scanner pass on device across Boxes and Mixer. | Sensitive → queued in `TODO IMPROVEMENTS.md` |

## Applied (Uncommitted)

- [`docs/app-architecture.md`](../app-architecture.md) — updated to current codebase (13 FM-1 cores, dynamic `libfm1_*.so`, stereo & multi-bus pipeline, `StudioSessionDocument`, native AMidi, C++ transport, automation, stereo metering, resample sheet, MPC pad grid & Rack Picker, 41 C++ host tests).
- [`app/src/main/java/com/jujidaw/ui/fm1/BoxesScreen.kt`](../../app/src/main/java/com/jujidaw/ui/fm1/BoxesScreen.kt) — added `contentDescription` on `boxes-prev-module` (`"Previous FM-1 box"`), `boxes-next-module` (`"Next FM-1 box"`), and `boxes-picker-close` (`"Close firmware rack picker"`), and raised `boxes-picker-close` min height to `TouchTargetMin`.
- [`app/src/main/java/com/jujidaw/ui/fm1/Fm1GrooveboxView.kt`](../../app/src/main/java/com/jujidaw/ui/fm1/Fm1GrooveboxView.kt) — added `stateDescription` (`"Expanded"` / `"Collapsed"`) to `$p-keys-toggle`.
- [`app/src/test/java/com/jujidaw/ui/fm1/Fm1PadGridAndPickerTest.kt`](../../app/src/test/java/com/jujidaw/ui/fm1/Fm1PadGridAndPickerTest.kt) — added empty-state `ACTIVE` filter test and `F3` / `G#4` / `E4` / `G5` note-label boundary test.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued 4 sensitive improvements (CI `ctest` + `.so` size budget, `SynthScreen.kt` warning cleanup, `ScrewWavPicker.kt` pure helper extraction + JVM tests, on-device TalkBack pass).

## Verification

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (45s; 62 actionable tasks: 26 executed, 36 up-to-date).
- Lint HTML report: `app/build/reports/lint-results-debug.html`.
- C++ host suite: unchanged from Stage 1 (`41/41` sanitized & non-sanitized).
- No git staging or commit performed for Cycle 1 (per `keep-improving` commit rule).
