# Upgrade 012 — `keep-improving` Cycle 11 (`AutomationRecorder` & `TransportController` Safety)

_Date: 2026-12-26 · Branch: `feat/ui-soot-refactor` · Base commit: `746552e` · Status: **Applied, uncommitted** (alongside Cycles 4–10 per `keep-improving` commit rule)_

## Researched

- **Kotlin `Float.NaN.coerceIn` pitfall & coroutine debounce generation-token concurrency:** Guard `isFinite()` before `coerceIn(min, max)` because `NaN.coerceIn(...)` returns `NaN`; pair debounced idle timers with a monotonic generation token checked inside the lock before committing.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | Seeking or restarting mid-recording did not flush open automation gestures, risking stray diagonal automation segments across the timeline. | Safe → applied |
| **PO** | `TransportController.setTempo(bpm)` accepted `NaN` / `Infinity` / `<= 0f`, risking corrupted tick↔sample math. | Safe → applied |
| **Dev Jr** | Updated test assertions in `AutomationRecorderTest.kt` to use the `StudioSessionStore` singleton cleanly. | Safe → applied |
| **Dev Pleno** | Kept `commitGestures(...)` strictly outside `AutomationRecorder.lock` to prevent lock-order inversions with `StudioSessionStore`. | Safe → applied |
| **Dev Sr** | `beginGesture()` / `recordSample()` let `Float.NaN` slip past `coerceIn(0f, 1f)`; MIDI idle-commit timers lacked generation guards and ran outside `lock`; `writeTouchSink(..., false)` and `clearTouchesSink()` ran outside `lock`. | Safe → applied |
| **Arquiteto de Software** | Add explicit `close()` / `destroy()` to cancel `AutomationRecorder`'s internal `CoroutineScope`. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Engenheiro de Software** | Existing CI `ctest` + `.so` size budget item remains queued in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added unit tests in `AutomationRecorderTest.kt` (`NaN`/`+Inf` filtering, balanced `writeTouchSink`, MIDI idle-timer single-undo coalescing) and `TransportControllerTest.kt` (`setTempo` guards). | Safe → applied |
| **UI** | Nothing to flag (engine/scheduler layer). | — |
| **UX** | Rapid MIDI knob sweeps reliably commit as one undoable automation gesture and never break playback tempo math. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/java/com/jujidaw/engine/AutomationRecorder.kt`](../../app/src/main/java/com/jujidaw/engine/AutomationRecorder.kt) — added `isFinite()` guards in `beginGesture()` and `recordSample()`, added `idleGeneration` + `endGestureIfGenerationMatches()`, synchronized `idleJobs` and `writeTouchSink(..., false)` / `clearTouchesSink()` inside `lock` (keeping `commitGestures()` outside `lock`).
- [`app/src/main/java/com/jujidaw/engine/TransportController.kt`](../../app/src/main/java/com/jujidaw/engine/TransportController.kt) — flushed `AutomationRecorderHub.flushAll()` in `restart()` and recording `seek()`, and guarded `setTempo()` against non-finite/non-positive BPM.
- [`app/src/test/java/com/jujidaw/engine/AutomationRecorderTest.kt`](../../app/src/test/java/com/jujidaw/engine/AutomationRecorderTest.kt) — added 2 unit test groups.
- [`app/src/test/java/com/jujidaw/engine/TransportControllerTest.kt`](../../app/src/test/java/com/jujidaw/engine/TransportControllerTest.kt) — added `setTempoIgnoresNaNAndNonPositiveValues()`.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued `AutomationRecorder.close()`/`destroy()` lifecycle entry (14 items total).

## Verification

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (24s; 62 actionable tasks: 17 executed, 45 up-to-date).
- Zero Kotlin compiler warnings reported.
- No git staging or commit performed (Cycles 4–11 remain uncommitted per `keep-improving` commit rule).
