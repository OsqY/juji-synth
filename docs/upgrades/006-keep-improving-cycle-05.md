# Upgrade 006 — `keep-improving` Cycle 5 (`ProjectRepository` Atomicity, Export Safety & Coroutine Cancellation)

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor` · Base commit: `746552e` · Status: **Applied, uncommitted** (alongside Cycle 4 per `keep-improving` commit rule)_

## Researched

- **Android Kotlin atomic file writes & coroutine `CancellationException` best practices:** Stage writes into a same-directory temp file before renaming over the target, never swallow `CancellationException` inside broad `catch (e: Exception)` blocks, and always perform resource restart/cleanup in `finally`.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | A failed/cancelled `exportMix()` or `exportStems()` could leave the Oboe audio engine permanently stopped until app restart. | Safe → applied |
| **PO** | `exportStems()` silently returned `Result.success(Unit)` even when individual `renderOfflineToWav()` stem renders failed. | Safe → applied |
| **Dev Jr** | Unused imports (`JiantNativeBridge`, `TransportPosition`, `kotlinx.coroutines.delay`) and stale KDoc claiming real-time playback recording fallback. | Safe → applied |
| **Dev Pleno** | All 8 `suspend` methods in `ProjectRepository` swallowed `CancellationException` in broad `catch (e: Exception)` blocks. | Safe → applied |
| **Dev Sr** | `saveProject()` wrote `project.json` directly instead of atomically via temp-and-rename; `writeFileAtomically` used a non-unique `.tmp` filename. | Safe → applied |
| **Arquiteto de Software** | Extracted tiny `internal inline` helpers (`runWithEngineStoppedForExport`, `runStemExportLoop`) so engine-restart and stem-failure paths are deterministically unit-testable without mocking JNI. | Safe → applied |
| **Engenheiro de Software** | Decide whether failed `exportStems()` should delete partial stems and whether `writeFileAtomically` should call `fd.sync()`. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **QA** | Added `ProjectRepositoryAtomicityTest.kt` covering atomic write/overwrite/rollback, engine restart across success/failure/`IOException`/`CancellationException`, and failing-track stem export. | Safe → applied |
| **UI** | Nothing to flag (data/persistence layer). | — |
| **UX** | Failed exports now surface accurate errors and never leave playback silently broken. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/java/com/jujidaw/project/ProjectRepository.kt`](../../app/src/main/java/com/jujidaw/project/ProjectRepository.kt):
  - Switched `saveProject()` `project.json` writes to `writeFileAtomically(...)` with unique `"${targetFile.name}.${System.nanoTime()}.tmp"` temp filenames (`internal` visibility for tests).
  - Wrapped `SynthEngine.stop()` → offline render in `runWithEngineStoppedForExport(...)` (`try { ... } finally { start() }`) in both `exportMix()` and `exportStems()`.
  - Checked every stem render in `exportStems()` via `runStemExportLoop(...)`, returning `Result.failure(IOException("Offline stem render failed for track ${track + 1}"))` on failure.
  - Rethrew `CancellationException` in all 8 `suspend` methods (`saveProject`, `loadProject`, `deleteProject`, `renameProject`, `importAudioClip`, `importPadSample`, `exportMix`, `exportStems`).
  - Removed unused imports and updated stale KDoc.
- [`app/src/test/java/com/jujidaw/project/ProjectRepositoryAtomicityTest.kt`](../../app/src/test/java/com/jujidaw/project/ProjectRepositoryAtomicityTest.kt) — added 4 deterministic unit test groups.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued partial-stem cleanup & `fd.sync()` consideration (8 items total).

## Verification

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (40s; 62 actionable tasks: 25 executed, 37 up-to-date).
- Zero Kotlin compiler warnings reported.
- No git staging or commit performed (Cycles 4 & 5 remain uncommitted per `keep-improving` commit rule).
