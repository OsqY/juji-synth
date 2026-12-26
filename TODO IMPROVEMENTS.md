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

### Coalesce Piano Roll note drags into a single `StudioSessionStore` undo transaction
- **Category:** Refactor
- **Flagged by:** Arquiteto de Software, UX
- **What:** Keep a local preview list during Piano Roll `MOVE`/`RESIZE` drags in `SequencerScreen.kt` and emit `onNotesChange` once on `onDragEnd` (restoring on `onDragCancel`) rather than updating state on every drag frame.
- **Where:** `app/src/main/java/com/jujidaw/ui/sequencer/SequencerScreen.kt`, `SequencerViewModel.kt`
- **Why:** Matches the single-gesture = single-undo-transaction contract and eliminates unnecessary recompositions during rapid drags.
- **Risk:** Touches `SequencerScreen` live preview state and `SequencerViewModel` persistence/undo path; requires Compose gesture verification.
- **Effort:** Medium

### Clean up partial stem WAV files and consider fsync on `saveProject`
- **Category:** UI-UX / Refactor
- **Flagged by:** PO, Dev Sr
- **What:** Decide whether `exportStems()` should delete already-written `stem_track_*.wav` files when a later track fails, and whether `ProjectRepository.writeFileAtomically()` should call `FileOutputStream.fd.sync()` before rename.
- **Where:** `app/src/main/java/com/jujidaw/project/ProjectRepository.kt`
- **Why:** Avoids misleading partial stem folders on failed exports and strengthens power-loss durability on Android flash storage.
- **Risk:** Behavioral change on failed exports (users might or might not want partial stems kept); `fsync` adds minor I/O latency on saves.
- **Effort:** Low

### Stream `AudioConverter.convertToWav()` directly to disk with WAV header patching
- **Category:** Refactor
- **Flagged by:** Dev Sr, Arquiteto de Software
- **What:** Replace the in-memory `ByteArrayOutputStream` accumulation in `AudioConverter.convertToWav()` with streaming `FileOutputStream` writes and a final 44-byte header patch (matching `ScrewWavPicker.kt`), while preserving `writeWavFile()` for callers/tests.
- **Where:** `app/src/main/java/com/jujidaw/audio/AudioConverter.kt`
- **Why:** Prevents OOM spikes when importing very long uncompressed/FLAC audio files on low-RAM Android devices.
- **Risk:** Changes the decode/write architecture of the main audio import path; requires device testing with mono/stereo/multi-channel MP3/AAC/FLAC/WAV imports.
- **Effort:** Medium

### Add lifecycle `close()` / `destroy()` to cancel `MidiController.telemetryScope`
- **Category:** Refactor
- **Flagged by:** Engenheiro de Software, Arquiteto de Software
- **What:** Expose an explicit `close()`/`destroy()` method on `MidiController` that calls `stopScanning()` and cancels `telemetryScope` (and `MidiRouter` scopes if owned) when recreated in tests or future multi-session lifecycles.
- **Where:** `app/src/main/java/com/jujidaw/midi/MidiController.kt`
- **Why:** Eliminates long-lived coroutine scope retention if `MidiController` is ever instantiated outside a process-lifetime singleton.
- **Risk:** Adds lifecycle contract on `MidiController`; callers must avoid reusing a destroyed instance.
- **Effort:** Low

### Introduce RAII `JniUtfChars` / `JniArrayView` helpers across remaining `JniBridge.cpp` entrypoints
- **Category:** Refactor
- **Flagged by:** Dev Sr, Arquiteto de Software
- **What:** Wrap remaining `GetStringUTFChars` and `Get*ArrayElements` calls in `JniBridge.cpp` in tiny scoped RAII wrappers with null checks and guaranteed release on early return.
- **Where:** `app/src/main/cpp/JniBridge.cpp`
- **Why:** Eliminates repetitive manual release boilerplate and guarantees zero JNI local-ref/pin leaks across ~20 remaining native entrypoints.
- **Risk:** Touches many JNI entrypoints in `JniBridge.cpp`; best done in one focused reviewed refactor.
- **Effort:** Low

### Write `WavWriter::write()` atomically via same-directory temp file and rename
- **Category:** Refactor
- **Flagged by:** Dev Sr, Engenheiro de Software
- **What:** Write exported WAV output in `WavWriter::write()` to a temporary file in the same directory and rename it into `path` on success (removing the temp file on failure).
- **Where:** `app/src/main/cpp/WavWriter.cpp`
- **Why:** Prevents truncated/corrupt output WAV files if offline export fails or the app is killed mid-write.
- **Risk:** Minor behavior difference when overwriting an existing file on platforms where `rename` semantics differ; requires verifying offline render export tests.
- **Effort:** Low

### Refactor `AudioRecorder::onAudioReady()` to lock-free SPSC ring buffer
- **Category:** Refactor
- **Flagged by:** Arquiteto de Software, Dev Sr
- **What:** Replace `std::mutex` + `std::vector::resize()` inside `AudioRecorder::onAudioReady()` with a pre-allocated lock-free SPSC ring drained by a background recording thread.
- **Where:** `app/src/main/cpp/AudioRecorder.h`, `app/src/main/cpp/AudioRecorder.cpp`
- **Why:** Eliminates priority-inversion locks and heap allocations on the Oboe real-time input callback thread.
- **Risk:** Introduces a dedicated worker thread and ring-buffer lifecycle; requires physical-device mic recording verification.
- **Effort:** Medium

### Add explicit `close()` / `destroy()` to cancel `AutomationRecorder` coroutine scope
- **Category:** Refactor
- **Flagged by:** Engenheiro de Software, Arquiteto de Software
- **What:** Add a `close()` method on `AutomationRecorder` that flushes pending gestures and cancels its internal `CoroutineScope` when torn down outside the app singleton.
- **Where:** `app/src/main/java/com/jujidaw/engine/AutomationRecorder.kt`
- **Why:** Prevents retaining the idle-timer scope when `AutomationRecorder` instances are created and discarded in tests or future multi-session flows.
- **Risk:** Adds lifecycle contract on `AutomationRecorder`.
- **Effort:** Low

### Wire `MixerViewModel.togglePerformFx()` and `reorderInsert()` to native engine APIs
- **Category:** Feature
- **Flagged by:** PM, PO
- **What:** Connect `MixerViewModel.togglePerformFx()` and `reorderInsert()` to the C++ `AudioEngine` instead of showing placeholder toast messages / UI-only swapping.
- **Where:** `app/src/main/java/com/jujidaw/ui/mixer/MixerViewModel.kt`, `app/src/main/cpp/AudioEngine.cpp`
- **Why:** Eliminates the gap between Mix Console UI controls and live audio processing.
- **Risk:** New JNI/audio-engine surface requiring C++ tests and on-device listening verification.
- **Effort:** Medium
