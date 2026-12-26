# Upgrade 009 — `keep-improving` Cycle 8 (`Fm1WavStream.h` Overflow/OOM Hardening & `JniBridge.cpp` Null Safety)

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor` · Base commit: `746552e` · Status: **Applied, uncommitted** (alongside Cycles 4–7 per `keep-improving` commit rule)_

## Researched

- **Android NDK JNI null safety & C++ RIFF/WAV chunk-parsing overflow hardening:** Check every `Get*ArrayElements` / `GetStringUTFChars` return value for `nullptr` (releasing only non-null acquisitions), validate WAV chunk boundaries with overflow-safe 64-bit arithmetic, and clamp header-declared sizes against actual file length before allocating or reserving buffers.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | Malformed WAV files loaded into SCREW-1 could crash with >1 GB OOM allocations or freeze the import worker indefinitely. | Safe → applied |
| **PO** | Clamped `data` chunk sizes ensure truncated WAVs import only the valid audio bytes actually present on disk. | Safe → applied |
| **Dev Jr** | Extracting pure `Fm1WavStream.h` cleanly decouples WAV decoding from JNI boilerplate in `Fm1Jni.cpp` (-176 lines). | Safe → applied |
| **Dev Pleno** | Standardized `nullptr` checks on acquired JNI array/string pointers before use and release. | Safe → applied |
| **Dev Sr** | Found 3 real bugs in `streamWavToMono22050`: `channels = 65535` → >1 GB `rawBuf` allocation; 32-bit `chunkSize = 0xFFFFFFFF` wrap-to-zero infinite loop on 32-bit ABIs; lying `data` chunk causing excessive `outMono.reserve()`. Also missing `nullptr` checks in `JniBridge.cpp` (`nativeGetWaveform`, `nativeApplySynthState`, `nativeSetSequencerSteps`, `nativeLoadAudioClip`, `nativeUnloadAudioClip`, `nativeStartAudioClip`). | Safe → applied |
| **Arquiteto de Software** | Introduce RAII `JniUtfChars` / `JniArrayView` helpers across the remaining ~20 `JniBridge.cpp` entrypoints. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Engenheiro de Software** | Existing CI `ctest` + `.so` budget item remains queued in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added 5 ASan/UBSan C++ host tests in `ScrewModuleHostTest.cpp` (`testStreamWavHardening`). | Safe → applied |
| **UI** | Nothing to flag (native C++/JNI layer). | — |
| **UX** | Corrupt user WAV imports fail promptly and safely instead of crashing or hanging the app. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/cpp/fm1/Fm1WavStream.h`](../../app/src/main/cpp/fm1/Fm1WavStream.h) — extracted pure zero-JNI WAV streaming/resampling header with up-front `fileSize` check, `channels in 1..8`, `frameStride in 1..64`, overflow-safe `uint64_t` chunk skipping, and `dataBytes` clamped to remaining file bytes.
- [`app/src/main/cpp/fm1/Fm1Jni.cpp`](../../app/src/main/cpp/fm1/Fm1Jni.cpp) — replaced inline WAV parser with `#include "Fm1WavStream.h"` (-173 net lines).
- [`app/src/main/cpp/JniBridge.cpp`](../../app/src/main/cpp/JniBridge.cpp) — added `nullptr` checks (and safe partial-release cleanup) in `nativeGetWaveform`, `nativeApplySynthState`, `nativeSetSequencerSteps`, `nativeLoadAudioClip`, `nativeUnloadAudioClip`, and `nativeStartAudioClip`.
- [`app/src/test/cpp/ScrewModuleHostTest.cpp`](../../app/src/test/cpp/ScrewModuleHostTest.cpp) — added `testStreamWavHardening()` (48 kHz stereo resample, float32 `NaN`/over-range, `channels = 65535`, `chunkSize = 0xFFFFFFFF`, lying 100 MB `data` chunk).
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued RAII JNI wrappers refactor (11 items total).

## Verification

- **Sanitized C++ host suite (`ASan/UBSan`):** `41/41` passed.
- **Non-sanitized C++ host suite:** `41/41` passed.
- **Gradle 4-ABI build & gates (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`):** `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (6s).
- No git staging or commit performed (Cycles 4–8 remain uncommitted per `keep-improving` commit rule).
