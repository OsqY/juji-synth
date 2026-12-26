# Upgrade 005 — `keep-improving` Cycle 4 (Piano Roll Hit-Testing, Bounds, Stale `numSteps` & Pitch-Bend Semantics)

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor` · Base commit: `746552e` · Status: **Applied, uncommitted** (per `keep-improving` commit rule)_

## Researched

- **Mobile piano-roll MIDI editor touch hit-testing, half-step snapping, and accessibility best practices:** Use fractional column coordinates for hit-testing sub-step notes, clamp pitch mapping strictly to the visible MIDI range, keep snapping consistent across drag/resize, and expose descriptive semantics for non-button continuous touch strips.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | Tapping a half-step (`.5f`) note in the Piano Roll failed hit-testing and created an overlapping note instead of deleting it. | Safe → applied |
| **PO** | Switching pattern length (16 → 32/64 steps) left drag/resize `pointerInput(Unit)` clamped to the initial `numSteps`. | Safe → applied |
| **Dev Jr** | Duplicated inline hit-test loops across `onTap`, `onLongPress`, and `onDragStart` in `SequencerScreen.kt`. | Safe → applied |
| **Dev Pleno** | Centralized note hit-testing and Y-to-MIDI mapping in `SequencerEditingMath.kt` matching existing pure-helper style. | Safe → applied |
| **Dev Sr** | Raw `endNote - row` allowed creating invisible out-of-range MIDI notes when tapping at/past top or bottom borders. | Safe → applied |
| **Arquiteto de Software** | Piano Roll drag still emits `onNotesChange` per drag frame instead of coalescing into one undo transaction on `onDragEnd`. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Engenheiro de Software** | Existing CI/dependency items remain tracked in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added unit tests for `pianoRollNoteFromY` and `findPianoRollNoteHitIndex` in `SequencerEditingMathTest.kt`. | Safe → applied |
| **UI** | `PitchBendStrip` in `KeyboardView.kt` lacked a `contentDescription` for screen readers. | Safe → applied |
| **UX** | Half-step deletion, pattern-length switching during drag/resize, and border taps now behave predictably. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/java/com/jujidaw/ui/sequencer/SequencerEditingMath.kt`](../../app/src/main/java/com/jujidaw/ui/sequencer/SequencerEditingMath.kt) — added pure `internal` helpers `pianoRollNoteFromY(...)` and `findPianoRollNoteHitIndex(...)` (existing public signatures untouched).
- [`app/src/main/java/com/jujidaw/ui/sequencer/SequencerScreen.kt`](../../app/src/main/java/com/jujidaw/ui/sequencer/SequencerScreen.kt) — added `currentNumSteps by rememberUpdatedState(numSteps)`; used `pianoRollNoteFromY`, `findPianoRollNoteHitIndex`, and fractional `touchCol` across `onTap`, `onLongPress`, `onDragStart`, and `onDrag` (`MOVE`/`RESIZE`).
- [`app/src/main/java/com/jujidaw/ui/KeyboardView.kt`](../../app/src/main/java/com/jujidaw/ui/KeyboardView.kt) — added `semantics { contentDescription = "Pitch bend strip" }` on `PitchBendStrip`.
- [`app/src/test/java/com/jujidaw/ui/sequencer/SequencerEditingMathTest.kt`](../../app/src/test/java/com/jujidaw/ui/sequencer/SequencerEditingMathTest.kt) — added 2 unit test groups covering `pianoRollNoteFromY` clamping/invalid height and `findPianoRollNoteHitIndex` half-step hit, exclusive right edge, pitch miss, and `NaN` safety.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued Piano Roll drag coalescing into a single `StudioSessionStore` undo transaction (7 items total).

## Verification

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (40s; 62 actionable tasks: 26 executed, 36 up-to-date).
- Zero Kotlin compiler warnings reported in `compileDebugKotlin`.
- No git staging or commit performed for Cycle 4 (per `keep-improving` commit rule).
