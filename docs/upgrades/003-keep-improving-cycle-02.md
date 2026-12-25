# Upgrade 003 — `keep-improving` Cycle 2 (Automation Drag Bug Fix, Compose Perf & Lint Hygiene)

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor` · Base commit: `f57a3e0` · Status: **Applied, uncommitted** (per `keep-improving` commit rule)_

## Researched

- **Jetpack Compose `Modifier.offset` lambda overload & primitive state containers (`mutableFloatStateOf` / `mutableLongStateOf`):** Deferring offset reads to the Layout phase via `Modifier.offset { IntOffset(...) }` skips Composition on every drag frame; primitive state holders eliminate autoboxing allocations on high-frequency updates.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | Automation-point dragging in **Arrange** inverted Y values on every drag (e.g., 0px drag on `0.8f` jumped to `0.2f`), breaking edit usability. | Safe → applied |
| **PO** | `docs/app-architecture.md` still had `—` placeholders for TastyWaves and Tessera channel counts (`1` and `4`). | Safe → applied |
| **Dev Jr** | `colors.xml` (11 unused colors) and `strings.xml` (9 unused strings) carried dead legacy template resources. | Safe → applied |
| **Dev Pleno** | 17 composables trigger `ModifierParameter` ordering warnings (changing them alters positional call sites). | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Dev Sr** | Automation-point drag lacked `onDragCancel` (leaving stuck visual offsets) and `remember(p.id)` / `pointerInput(p.id, transform, hPx, p.point)` keys; `AudioEngineManager.kt` had a redundant `SDK_INT >= S` guard (`minSdk = 31`). | Safe → applied |
| **Arquiteto de Software** | Pure `computeDraggedAutomationValue(...)` helper isolates the coordinate math cleanly for deterministic JVM unit testing. | Safe → applied |
| **Engenheiro de Software** | `androidx.navigation` triggers 3 `ObsoleteLintCustomCheck` warnings; `AndroidManifest.xml:12` triggers `DataExtractionRules` (`android:allowBackup`). | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **QA** | Added `TimelineAutomationDragMathTest.kt` covering 0px non-inversion, up/down direction, `[0f, 1f]` clamping, and invalid `laneHeightPx` handling. | Safe → applied |
| **UI** | `Modifier.offset(x, y)` on automation points triggered `UseOfNonLambdaOffsetOverload`; `TimelineScreen.kt` and `ShapePreviewBar.kt` triggered `AutoboxingStateCreation`. | Safe → applied |
| **UX** | Automation handles now move smoothly in the layout phase and snap back cleanly when a drag is cancelled. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/java/com/jujidaw/ui/timeline/TimelineScreen.kt`](../../app/src/main/java/com/jujidaw/ui/timeline/TimelineScreen.kt) — extracted `computeDraggedAutomationValue(...)` fixing the Y-inversion bug; switched automation-point dragging to pixel-based `Modifier.offset { IntOffset(...) }`, `remember(p.id)`, `pointerInput(p.id, transform, hPx, p.point)`, and `onDragCancel`; changed `scrollX` to `mutableFloatStateOf(0f)`.
- [`app/src/main/java/com/jujidaw/ui/synth/ShapePreviewBar.kt`](../../app/src/main/java/com/jujidaw/ui/synth/ShapePreviewBar.kt) — changed `quickTapGeneration` to `mutableLongStateOf(0L)`.
- [`app/src/main/java/com/jujidaw/audio/AudioEngineManager.kt`](../../app/src/main/java/com/jujidaw/audio/AudioEngineManager.kt) — removed redundant `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S` branch.
- [`docs/app-architecture.md`](../app-architecture.md) — updated TastyWaves (`1` ch) and Tessera (`4` ch).
- [`app/src/main/res/values/colors.xml`](../../app/src/main/res/values/colors.xml) — removed 11 unused colors (kept `purple_dark`).
- [`app/src/main/res/values/strings.xml`](../../app/src/main/res/values/strings.xml) — removed 9 unused strings (kept `app_name`).
- [`app/src/test/java/com/jujidaw/ui/timeline/TimelineAutomationDragMathTest.kt`](../../app/src/test/java/com/jujidaw/ui/timeline/TimelineAutomationDragMathTest.kt) — added 4 regression unit tests.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued 3 sensitive entries (`ModifierParameter`, `androidx.navigation`/Gradle upgrades, `dataExtractionRules` migration).

## Verification & Lint Delta

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (45s; 62 actionable tasks: 32 executed, 30 up-to-date).
- **Android Lint total issues:** **61 → 37** (-24)
  - `UseOfNonLambdaOffsetOverload`: `1 → 0`
  - `AutoboxingStateCreation`: `2 → 0`
  - `ObsoleteSdkInt`: `2 → 1` (`AudioEngineManager.kt` cleared; `mipmap-anydpi-v26` remains)
  - `UnusedResources`: `21 → 1` (`ic_launcher_foreground.xml` remains)
- No git staging or commit performed (per `keep-improving` commit rule).
