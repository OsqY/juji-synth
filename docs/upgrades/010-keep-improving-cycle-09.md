# Upgrade 010 — `keep-improving` Cycle 9 (`SampleBuffer` & `WavWriter` Hardening)

_Date: 2026-12-26 · Branch: `feat/ui-soot-refactor` · Base commit: `746552e` · Status: **Applied, uncommitted** (alongside Cycles 4–8 per `keep-improving` commit rule)_

## Researched

- **RIFF/WAV odd-size chunk word-alignment & C++ UBSan float-to-int `NaN` safety:** Every RIFF chunk payload must skip an extra pad byte when `chunkSize` is odd (`chunkSize + (chunkSize & 1u)`), header-declared chunk lengths must be validated against remaining file bytes before seeking or allocating, and float samples must be checked with `std::isfinite()` before casting to integers.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | Corrupt or odd-aligned WAV samples could crash the sampler or fail to load valid files containing metadata (`JUNK`/`LIST`/`INFO`) chunks. | Safe → applied |
| **PO** | `SampleBuffer::loadFromWav()` now also supports 8-bit unsigned PCM and sanitizes `NaN`/`Inf` float32 samples to `0.0f`. | Safe → applied |
| **Dev Jr** | Added `WavWriter.cpp` to `juji_dsp_host_test` in `app/src/test/cpp/CMakeLists.txt` so `WavWriter` is directly linked and tested on Linux host. | Safe → applied |
| **Dev Pleno** | Standardized 64-bit bounds checks and RIFF pad-byte skipping matching `Fm1WavStream.h`. | Safe → applied |
| **Dev Sr** | Fixed 7 real bugs in `SampleBuffer.cpp`: null path deref, SIGFPE on `0` channels / `0` bitsPerSample, missing odd-byte chunk pad skip, 32-bit negative `numBytes` / lying `data` over-allocation, `fmt `-after-`data` uninitialized assumptions, `NaN` poisoning float32 buffers, and UBSan float-to-int UB in `getSampleInterpolated()`. Also guarded `WavWriter.cpp` against `NaN`/`Inf`, invalid dimensions, and 32-bit `dataBytes` overflow. | Safe → applied |
| **Arquiteto de Software** | Consider atomic temp-and-rename writes inside `WavWriter::write()`. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Engenheiro de Software** | Existing CI `ctest` + `.so` size budget item remains queued in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added `testSampleBufferWavHardeningAndWavWriterNaNSafety()` (7 assertions) to `SynthVoiceGainTest.cpp` under ASan/UBSan. | Safe → applied |
| **UI** | Nothing to flag (native C++ DSP/IO layer). | — |
| **UX** | Audio imports and WAV exports handle malformed inputs safely without crashing or corrupting downstream DSP filters. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/cpp/SampleBuffer.cpp`](../../app/src/main/cpp/SampleBuffer.cpp) — null path guard, up-front `fileSize` check, overflow-safe `uint64_t` chunk skipping with odd-byte RIFF padding, `haveFmt` requirement, `bitsPerSample in {8,16,24,32}` and `channels in 1..8` validation, 256 MB cap & remaining-file clamping, 8-bit PCM decode, UBSan-safe 24-bit sign extension, float32 `NaN`/`Inf` sanitization, and `getSampleInterpolated()` finite/bounds guards.
- [`app/src/main/cpp/WavWriter.cpp`](../../app/src/main/cpp/WavWriter.cpp) — `std::isfinite()` guard in `clampSample()`, invalid `sampleRate`/`numFrames`/`channels` guards, and 64-bit `dataBytes` overflow check (100% bit-exact for valid finite audio).
- [`app/src/test/cpp/SynthVoiceGainTest.cpp`](../../app/src/test/cpp/SynthVoiceGainTest.cpp) — added `testSampleBufferWavHardeningAndWavWriterNaNSafety()` covering null path, odd `JUNK` chunk, `0` ch / `0` bps / `0xFFFFFFFF` chunk / lying 500 MB `data`, float32 `NaN`/`Inf`, 8-bit PCM, `getSampleInterpolated` guards, and `WavWriter` `NaN`/`Inf` round-trip.
- [`app/src/test/cpp/CMakeLists.txt`](../../app/src/test/cpp/CMakeLists.txt) — linked `../../main/cpp/WavWriter.cpp` into `juji_dsp_host_test`.
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued atomic temp-and-rename for `WavWriter::write()` (12 items total).

## Verification

- **Sanitized C++ host suite (`ASan/UBSan`):** `41/41` passed (including `juji_dsp_host`, `realtime_safety`, and bit-exact `golden_master_render`).
- **Non-sanitized C++ host suite:** `41/41` passed (3.45s).
- **Gradle 4-ABI build & gates (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`):** `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (27s).
- No git staging or commit performed (Cycles 4–9 remain uncommitted per `keep-improving` commit rule).
