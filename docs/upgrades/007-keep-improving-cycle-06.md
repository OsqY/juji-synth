# Upgrade 007 — `keep-improving` Cycle 6 (`AudioConverter` Codec Leaks, EOS Hang, 8-Bit PCM & WAV Alignment)

_Date: 2026-12-25 · Branch: `feat/ui-soot-refactor` · Base commit: `746552e` · Status: **Applied, uncommitted** (alongside Cycles 4 & 5 per `keep-improving` commit rule)_

## Researched

- **Android `MediaCodec` + `MediaExtractor` resource leak prevention & EOS timeout handling:** Release codecs before extractors inside `finally` (guarded with `stop()` only after `start()`), bound dequeue loops waiting for output EOS with finite timeouts, and handle all declared PCM encodings safely.

## 10-Role Panel Findings

| Role | Finding | Triage |
| --- | --- | --- |
| **PM** | Corrupt or truncated audio imports could hang the decode loop forever after input EOS without ever emitting output EOS. | Safe → applied |
| **PO** | 8-bit unsigned PCM (`ENCODING_PCM_8BIT`) sources fell through to the 16-bit `else` branch and imported as noise; empty decodes wrote 0-sample 44-byte WAVs. | Safe → applied |
| **Dev Jr** | Updated `convertPcmToInt16Le` KDoc to include `ENCODING_PCM_8BIT`. | Safe → applied |
| **Dev Pleno** | Standardized `finally` stop/release ordering matching `ScrewWavPicker.kt`. | Safe → applied |
| **Dev Sr** | Exceptions mid-decode leaked scarce hardware `MediaCodec` instances and `MediaExtractor` file descriptors; odd-byte mono inputs wrote unaligned `dataSize` values and unclamped `sampleRate` values. | Safe → applied |
| **Arquiteto de Software** | Refactor `convertToWav()` from `ByteArrayOutputStream` to streaming `FileOutputStream` + 44-byte header patching to avoid OOM on long imports. | Sensitive → queued in `TODO IMPROVEMENTS.md` |
| **Engenheiro de Software** | Existing CI/dependency items stay tracked in `TODO IMPROVEMENTS.md`. | Queued |
| **QA** | Added unit tests in `AudioConverterTest.kt` for `ENCODING_PCM_8BIT`, non-finite/over-range `ENCODING_PCM_FLOAT`, odd-byte mono alignment, and `sampleRate` clamping. | Safe → applied |
| **UI** | Nothing to flag (audio utility layer). | — |
| **UX** | Failed/corrupt audio imports now terminate promptly with an error instead of stalling or producing silent/garbled pads. | Safe → applied |

## Applied (Uncommitted)

- [`app/src/main/java/com/jujidaw/audio/AudioConverter.kt`](../../app/src/main/java/com/jujidaw/audio/AudioConverter.kt):
  - Released `MediaCodec` (calling `stop()` only if `decoderStarted`) and `MediaExtractor` in `finally`.
  - Added `eosIdleLoops > 500` post-input-EOS timeout guard and rejected 0-byte PCM decodes.
  - Added `AudioFormat.ENCODING_PCM_8BIT` conversion in `convertPcmToInt16Le()`.
  - Clamped `sampleRate` to `[8000, 192000]` and aligned odd-length mono input to `blockAlign = 2` in `writeWavFile()`.
- [`app/src/test/java/com/jujidaw/audio/AudioConverterTest.kt`](../../app/src/test/java/com/jujidaw/audio/AudioConverterTest.kt) — added 2 unit test groups (`convertPcmToInt16Le_decodes8BitAndClampsNonFiniteAndOverrangeFloats`, `writeWavFile_alignsOddMonoInputAndClampsSampleRate`).
- [`TODO IMPROVEMENTS.md`](../../TODO%20IMPROVEMENTS.md) — queued streaming `AudioConverter.convertToWav()` refactor (9 items total).

## Verification

- `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` — **BUILD SUCCESSFUL** (39s; 62 actionable tasks: 25 executed, 37 up-to-date).
- Zero Kotlin compiler warnings reported.
- No git staging or commit performed (Cycles 4, 5, & 6 remain uncommitted per `keep-improving` commit rule).
