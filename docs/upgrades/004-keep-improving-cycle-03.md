# Upgrade 004 — `keep-improving` Cycle 3 (`AutomationLaneOverlay` Stale-Write & Drag Fix + `SynthScreen` Warnings)

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor` · Base commit: `86e8212` · Status: **Applied, uncommitted** (per `keep-improving` commit rule)_

## Researched

- **Jetpack Compose `pointerInput` stale lambda capture & drag gesture best practices:** Keep `pointerInput` keys stable (so active drags aren't cancelled mid-gesture), wrap changing callbacks/state in `rememberUpdatedState`, commit once in `onDragEnd`, and restore cleanly in `onDragCancel`.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | Switching parameter tabs in `MixerScreen` (`fader_0`, `pan_0`, `cutoff_0`, `res_0`, `master`) could silently write automation edits into the previously selected parameter because `pointerInput(Unit)` captured stale `onPointsChange`. | Safe → applied |
| **PO** | Tapping empty space at an occupied step could create duplicate `AutomationPoint` entries at the same `position`. | Safe → applied |
| **Dev Jr** | Unused `scrollState`, `existingIdx`, draw-block `stepWidth`, and unused imports (`rememberScrollState`, `verticalScroll`, `Stroke`, `TextMuted`). | Safe → applied |
| **Dev Pleno** | Cleared both `Condition is always 'true'` warnings in `SynthScreen.kt:165, 637` and removed the resolved entry from `TODO IMPROVEMENTS.md`. | Safe → applied |
| **Dev Sr** | `AutomationLaneOverlay` emitted `onPointsChange` on every drag frame, used hardcoded `LANE_HEIGHT_DP.dp.toPx()` instead of `size.height.toFloat()`, lacked `onDragStart`/`onDragEnd`/`onDragCancel` state tracking, and risked `LaunchedEffect(points)` clobbering an active drag. | Safe → applied |
| **Arquiteto de Software** | Extracted pure `internal` helpers (`automationPointFromTouch`, `findNearestAutomationPointIndex`, `upsertSortedAutomationPoint`) keeping the public signature unchanged. | Safe → applied |
| **Engenheiro de Software** | Remaining CI/dependency items stay queued in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added `AutomationLaneOverlayMathTest.kt` covering corner mapping, clamping, invalid dimensions, nearest-point hit testing, sorted insertion, and duplicate replacement. | Safe → applied |
| **UI** | `AutomationLaneOverlay` Canvas now carries `semantics { contentDescription = "$label automation lane" }`. | Safe → applied |
| **UX** | Dragging an automation point now tracks the originally grabbed point smoothly, commits once on release, and restores on cancel. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/java/com/jujidaw/ui/sequencer/AutomationLaneOverlay.kt`](../../app/src/main/java/com/jujidaw/ui/sequencer/AutomationLaneOverlay.kt) — extracted pure helpers, fixed stale `onPointsChange` capture via `rememberUpdatedState` + `pointerInput(numSteps)`, added `draggedIndex` tracking with `onDragStart`/`onDrag`/`onDragEnd`/`onDragCancel`, replaced hardcoded height with `size.height.toFloat()`, removed dead code/imports, and added accessibility `contentDescription`.
- [`app/src/main/java/com/jujidaw/ui/synth/SynthScreen.kt`](../../app/src/main/java/com/jujidaw/ui/synth/SynthScreen.kt) — cleared both `Condition is always 'true'` compiler warnings.
- [`app/src/test/java/com/jujidaw/ui/sequencer/AutomationLaneOverlayMathTest.kt`](../../app/src/test/java/com/jujidaw/ui/sequencer/AutomationLaneOverlayMathTest.kt) — added 3 unit test groups covering all new pure helpers.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — removed the resolved `SynthScreen.kt` warning item.

## Verification

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (41s; 62 actionable tasks: 26 executed, 36 up-to-date).
- `SynthScreen.kt` compiler warnings: **2 → 0**.
- Remaining `TODO IMPROVEMENTS.md` items: 6 (CI `ctest` + `.so` budget, `ScrewWavPicker.kt` pure helper extraction, on-device TalkBack pass, `ModifierParameter` ordering, `androidx.navigation`/Gradle upgrades, `dataExtractionRules` migration).
- Note: `AutomationLaneOverlay.kt` still references 4 deprecated theme color aliases (`KnobAmber`, `BgPanel`, `BgGunmetal`) — untouched to avoid unrequested visual changes.
- No git staging or commit performed for Cycle 3 (per `keep-improving` commit rule).
