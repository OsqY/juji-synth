# Upgrade 011 — `keep-improving` Cycle 10 (`AudioRecorder`, `TimeStretchWorker` & `AudioClipPlayer` Hardening)

_Date: 2026-12-26 · Branch: `feat/ui-soot-refactor` · Base commit: `746552e` · Status: **Applied, uncommitted** (alongside Cycles 4–9 per `keep-improving` commit rule)_

## Researched

- **Android Oboe `Direction::Input` `onAudioReady` & `onErrorAfterClose` lifecycle:** Do not skip stream cleanup if `onErrorAfterClose` already cleared `recording_`, validate input buffer pointers/strides, bound memory growth in recording callbacks, and synchronize teardown state with worker callbacks.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | `AudioRecorder::writeToWav()` wrote `channels_` into the WAV header while capturing mono channel 0 — causing double-speed recordings on multi-channel mic inputs. | Safe → applied |
| **PO** | Long unattended recordings had no memory ceiling and could OOM the app. | Safe → applied |
| **Dev Jr** | Added inline comment explaining why `writeToWav()` passes `1` (mono). | Safe → applied |
| **Dev Pleno** | Standardized `capturedCount` read under `bufferMutex_` in `AudioRecorder::stop()` (avoiding unlocked `samples_.size()` log read). | Safe → applied |
| **Dev Sr** | Fixed `samplesRecorded_` reset race (moved before `requestStart()`), `stop()` stream cleanup after `onErrorAfterClose()`, `onAudioReady()` null/stride/`NaN`/10-min cap guards, `TimeStretchWorker` `setCompletionCallback` / shutdown race, and `AudioClipPlayer` invalid-buffer guards. | Safe → applied |
| **Arquiteto de Software** | Refactor `AudioRecorder::onAudioReady()` from `std::mutex` + `std::vector::resize()` to a lock-free SPSC ring drained by a background thread. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Engenheiro de Software** | Existing CI `ctest` + `.so` size budget item remains queued in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added `testAudioClipPlayerEdgeCases()` in `SynthVoiceGainTest.cpp` (empty buffer, past-end offset, stereo L/R separation with −6 dB headroom, mono duplication). | Safe → applied |
| **UI** | Nothing to flag (native C++ DSP/recording layer). | — |
| **UX** | Mic recordings save at the correct speed/pitch, cap safely at 10 minutes, and never crash on hardware disconnect. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/cpp/AudioRecorder.cpp`](../../app/src/main/cpp/AudioRecorder.cpp) — passed `1` (mono) in `writeToWav()`, reset `samplesRecorded_` before `requestStart()`, closed non-null `stream_` in `stop()` even after `onErrorAfterClose()`, guarded `capturedCount` read under `bufferMutex_`, and added `onAudioReady()` null/stride/`NaN`/10-minute cap guards.
- [`app/src/main/cpp/TimeStretchWorker.h`](../../app/src/main/cpp/TimeStretchWorker.h) & [`TimeStretchWorker.cpp`](../../app/src/main/cpp/TimeStretchWorker.cpp) — guarded `setCompletionCallback` and callback snapshot under `mutex_`, and checked `running_` before invoking callback.
- [`app/src/main/cpp/AudioClipPlayer.cpp`](../../app/src/main/cpp/AudioClipPlayer.cpp) — guarded `frames <= 0 || channels <= 0 || readPos_ >= frames` in both `processStereo()` and `process()`.
- [`app/src/test/cpp/SynthVoiceGainTest.cpp`](../../app/src/test/cpp/SynthVoiceGainTest.cpp) — added `testAudioClipPlayerEdgeCases()`.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued lock-free SPSC `AudioRecorder` refactor (13 items total).

## Verification

- **Sanitized C++ host suite (`ASan/UBSan`):** `41/41` passed (including `juji_dsp_host`, `realtime_safety`, and bit-exact `golden_master_render`).
- **Non-sanitized C++ host suite:** `41/41` passed (3.44s).
- **Gradle 4-ABI build & gates (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`):** `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (24s).
- No git staging or commit performed (Cycles 4–10 remain uncommitted per `keep-improving` commit rule).
