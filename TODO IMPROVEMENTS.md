# TODO IMPROVEMENTS

> Last updated: 2026-12-25

## Pending Changes

### Add Linux host `ctest` and APK `.so` size budget gate to GitHub CI
- **Category:** Dependency / CI
- **Flagged by:** Engenheiro de Software
- **What:** Run `cmake -S app/src/test/cpp -B build/cpp-host-test -DFELUCCA_SANITIZE=ON && cmake --build build/cpp-host-test -j && ctest --test-dir build/cpp-host-test --output-on-failure` and fail if `libjujisynth.so` exceeds a size budget (e.g. 2.5 MB) in `.github/workflows/ci.yml`.
- **Where:** `.github/workflows/ci.yml`
- **Why:** Catches audio-thread regressions (`RealtimeSafetyTest`), symbol collisions, `.bss` bloat, and accidental static linking before merge.
- **Risk:** Adds CI runtime (~1–2 min) and modifies workflow configuration.
- **Effort:** Low

### Clean up always-true `Condition is always 'true'` warnings in `SynthScreen.kt`
- **Category:** Refactor
- **Flagged by:** Dev Sr
- **What:** Inspect and simplify the two redundant null/boolean checks reported by `compileDebugKotlin` in `SynthScreen.kt`.
- **Where:** `app/src/main/java/com/jujidaw/ui/synth/SynthScreen.kt:165, 637`
- **Why:** Keeps compiler output clean and avoids misleading control flow that looks nullable when it is not.
- **Risk:** Low, but touches the main `SynthScreen` composition path so requires visual/state review.
- **Effort:** Low

### Extract pure WAV header/downmix helpers from `ScrewWavPicker.kt` for unit tests
- **Category:** Test / Refactor
- **Flagged by:** Arquiteto de Software, QA
- **What:** Extract `writeMono16WavHeader`, `patchMono16WavHeader`, and PCM 8/16/float multi-channel downmix loops into pure `internal` helpers with JUnit coverage (including truncated/zero-frame/unsupported-encoding cases).
- **Where:** `app/src/main/java/com/jujidaw/ui/fm1/ScrewWavPicker.kt`
- **Why:** Currently verified only indirectly via build/review; pure JVM unit tests catch WAV byte-offset or clipping bugs immediately.
- **Risk:** Public/internal refactoring of a working audio import path.
- **Effort:** Low

### Run TalkBack & Accessibility Scanner pass on Boxes and Mixer on physical device
- **Category:** UI-UX
- **Flagged by:** UI, UX, QA
- **Source:** https://developer.android.com/guide/topics/ui/accessibility/testing
- **What:** Manually verify TalkBack focus order, `contentDescription` announcements, and 48dp touch targets across `BoxesScreen`, `Fm1GrooveboxView`, `Fm1FirmwarePickerDialog`, and `MixerScreen` on an Android device.
- **Where:** `app/src/main/java/com/jujidaw/ui/fm1/`, `app/src/main/java/com/jujidaw/ui/mixer/`
- **Why:** Ensures accessibility changes work end-to-end with real assistive technologies.
- **Risk:** None (verification task; fixes may lead to minor layout adjustments).
- **Effort:** Medium

### Standardize `ModifierParameter` ordering across 17 composables
- **Category:** Refactor
- **Flagged by:** Dev Pleno, Engenheiro de Software
- **What:** Move `modifier: Modifier = Modifier` to be the first optional parameter on the 17 composables flagged by Android Lint (`ModifierParameter`).
- **Where:** `AutomationLaneOverlay.kt`, `BoxesScreen.kt`, `FeluccaDeviceView.kt`, `Fm1GrooveboxView.kt`, `Fm1LayoutMetrics.kt`, `JiantGrooveboxView.kt`, `KeyboardView.kt`, `MixerScreen.kt`, `PadsScreen.kt`, `SequencerScreen.kt`, `SettingsScreen.kt`, `SoundCatalogueSheet.kt`, `StudioTransportBar.kt`, `SynthScreen.kt`, `TimelineActionChrome.kt`
- **Why:** Follows Compose API guidelines and clears 17 Lint warnings.
- **Risk:** Changes positional parameter ordering at call sites across the UI layer; requires updating all callers and careful review.
- **Effort:** Medium

### Upgrade `androidx.navigation`, Compose, and AGP dependencies
- **Category:** Dependency
- **Flagged by:** Engenheiro de Software
- **What:** Update outdated `androidx.navigation` libraries (currently triggering 3 `ObsoleteLintCustomCheck` warnings where lint API 14 checks are skipped under Lint API 16) and evaluate the 12 `GradleDependency` warnings.
- **Where:** `gradle/libs.versions.toml`, `app/build.gradle.kts`
- **Why:** Restores skipped Navigation lint checks and keeps security/bug fixes current.
- **Risk:** Dependency upgrades can introduce breaking API or build changes; should be done as a dedicated change with full verification.
- **Effort:** Medium

### Migrate `android:allowBackup` to `dataExtractionRules` / `fullBackupContent`
- **Category:** Refactor
- **Flagged by:** Dev Sr, Engenheiro de Software
- **What:** Replace deprecated `android:allowBackup` in `AndroidManifest.xml:12` with explicit `android:dataExtractionRules` and `android:fullBackupContent` XML configs covering project folders and DataStore preferences.
- **Where:** `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/`
- **Why:** Clears the `DataExtractionRules` Lint warning and ensures Android 12+ cloud/device-transfer backups behave intentionally for user audio projects.
- **Risk:** Product decision required on whether large user audio files/projects should be backed up to cloud storage or excluded.
- **Effort:** Low
