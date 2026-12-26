# Upgrade 013 — `keep-improving` Cycle 12 (`MixerViewModel` Bounds, `NaN`, Atomic State & `onCleared` Cleanup)

_Date: 2026-12-26 · Branch: `feat/ui-soot-refactor` · Base commit: `66f2988` · Status: **Applied, uncommitted** (per `keep-improving` commit rule)_

## Researched

- **Android Jetpack `ViewModel` `MutableStateFlow.update` thread safety & `onCleared()` cleanup:** Use atomic `update { ... }` to avoid lost read-modify-write updates across collectors/MIDI threads, validate external indices and finite floats at boundaries, and release external listener/learn state inside `onCleared()`.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | `togglePerformFx()` and `reorderInsert()` are currently toast/UI-only without native `AudioEngine` wiring. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **PO** | `StereoMeterSnapshot.rightLevel(16)` silently returned the **Master** right meter (`levels[33]`) because `channelIndex` wasn't bounded to `0..15` (caught by the new unit test!). | Safe → applied |
| **Dev Jr** | Consistent `getOrElse` and `in 0..15` / `in 0..3` boundary checks across `MixerViewModel.kt`. | Safe → applied |
| **Dev Pleno** | Replaced direct `_uiState.value = _uiState.value.copy(...)` mutations with atomic `_uiState.update { ... }`. | Safe → applied |
| **Dev Sr** | `setChannelFader`, `setChannelPan`, `setSendLevel`, and `setMasterFader` lacked `isFinite()` checks before `coerceIn(...)` (allowing `NaN` into `SynthEngine`/`StudioSessionStore`); `onCleared()` left `MidiRouter` stuck in Learn mode. | Safe → applied |
| **Arquiteto de Software** | Kept `MixerViewModelSafetyTest.kt` pure JVM (zero `kotlinx-coroutines-test` dependency added). | Safe → applied |
| **Engenheiro de Software** | Existing CI `ctest` + `.so` size budget item remains queued in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added `MixerViewModelSafetyTest.kt` covering empty/short arrays, populated track/master reads, and out-of-range channel indices (`-1`, `16`). | Safe → applied |
| **UI** | Nothing to flag (ViewModel layer). | — |
| **UX** | Navigating away while MIDI Learn is active now cleanly cancels Learn mode. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/java/com/jujidaw/ui/mixer/MixerViewModel.kt`](../../app/src/main/java/com/jujidaw/ui/mixer/MixerViewModel.kt) — bounded `StereoMeterSnapshot` track accessors to `0..15` and master accessors with `getOrElse`; added `trackIndex in 0..15`, `slot in 0..3`, and `isFinite()` guards across channel/master/insert mutators; switched state mutations to atomic `_uiState.update { ... }`; overrode `onCleared()` to stop active MIDI Learn.
- [`app/src/test/java/com/jujidaw/ui/mixer/MixerViewModelSafetyTest.kt`](../../app/src/test/java/com/jujidaw/ui/mixer/MixerViewModelSafetyTest.kt) — added 2 pure-JVM unit test groups for `StereoMeterSnapshot`.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued wiring `togglePerformFx()` and `reorderInsert()` to native `AudioEngine` (15 items total).

## Verification

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (2m 46s; all 333 unit tests passed, 0 Kotlin warnings).
- No git staging or commit performed for Cycle 12 (per `keep-improving` commit rule).
