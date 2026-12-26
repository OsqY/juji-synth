# Upgrade 008 — `keep-improving` Cycle 7 (`MidiController` AMidi/Telemetry Races & `WavTrimWriter` Hardening)

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor` · Base commit: `746552e` · Status: **Applied, uncommitted** (alongside Cycles 4–6 per `keep-improving` commit rule)_

## Researched

- **Android AMidi (`AMidiDevice_fromJava` / `MidiDevice.close`) hot-plug disconnect lifecycle:** Detach/release native AMidi devices strictly before closing the Java `MidiDevice`, keep JNI detach calls outside local synchronization locks to avoid lock-order inversions, and synchronize polling coroutine lifecycle with open device state.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | Unplugging a USB MIDI device mid-open could leave a dangling native AMidi device attached after closing the Java `MidiDevice`. | Safe → applied |
| **PO** | `WavTrimWriter.readMetadata()` accepted non-byte-aligned/unsupported PCM bit depths (e.g., 12-bit), risking bogus frame counts. | Safe → applied |
| **Dev Jr** | Replaced deprecated `createTempDir` with `kotlin.io.path.createTempDirectory` in the new `Fm1ResampleHelpersTest.kt` test. | Safe → applied |
| **Dev Pleno** | Reused `ProjectRepository.writeFileAtomically()` in `WavTrimWriter.trimStereoWav()` instead of duplicating temp-write logic. | Safe → applied |
| **Dev Sr** | `MidiController.telemetryJob` could race between `openDevice` and `disconnect()`; `readPcmSliceBytes()` multiplied `Int`s without overflow check. | Safe → applied |
| **Arquiteto de Software** | Add explicit lifecycle `close()`/`destroy()` to `MidiController` to cancel `telemetryScope`. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Engenheiro de Software** | Existing CI/dependency items stay tracked in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added unit tests for `WavTrimWriter` (12-bit rejection, atomic trim, invalid source leaves `dst` untouched) and `MidiByteStreamFramer` (oversized SysEx suppression, interleaved `0xF8` clock bytes preserving running status). | Safe → applied |
| **UI** | Nothing to flag (MIDI/file utility layer). | — |
| **UX** | USB MIDI hot-plug reconnects/disconnects are safer and failed trims never leave corrupt WAV files behind. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/java/com/jujidaw/midi/MidiController.kt`](../../app/src/main/java/com/jujidaw/midi/MidiController.kt) — detached native AMidi outside `portLock` on the open-abort path; guarded `telemetryJob` start/stop inside `portLock` via `startTelemetryPollingLocked()` / `stopTelemetryPollingLocked()`.
- [`app/src/main/java/com/jujidaw/ui/fm1/Fm1ResampleHelpers.kt`](../../app/src/main/java/com/jujidaw/ui/fm1/Fm1ResampleHelpers.kt) — restricted `bitsPerSample` to `{8, 16, 24, 32}`; added `Long` overflow guard in `readPcmSliceBytes()`; wrote trimmed WAV atomically via `ProjectRepository.writeFileAtomically()`.
- [`app/src/test/java/com/jujidaw/ui/fm1/Fm1ResampleHelpersTest.kt`](../../app/src/test/java/com/jujidaw/ui/fm1/Fm1ResampleHelpersTest.kt) — added `WavTrimWriter` bit-depth & atomic-write test (using `kotlin.io.path.createTempDirectory`).
- [`app/src/test/java/com/jujidaw/midi/MidiMessageParserTest.kt`](../../app/src/test/java/com/jujidaw/midi/MidiMessageParserTest.kt) — added oversized SysEx & interleaved `0xF8` clock running-status test.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued `MidiController.close()`/`destroy()` lifecycle entry (10 items total).

## Verification

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (41s).
- `./gradlew testDebugUnitTest --tests com.jujidaw.ui.fm1.Fm1ResampleHelpersTest` (after `createTempDirectory` fix) — verified warning-free.
- No git staging or commit performed (Cycles 4–7 remain uncommitted per `keep-improving` commit rule).
