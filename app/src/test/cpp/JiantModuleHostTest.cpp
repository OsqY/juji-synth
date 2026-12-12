#include "JiantModuleHost.h"
#include "jiant_bridge.h"

#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <thread>
#include <vector>

#define CHECK(cond)                                                                                \
    do {                                                                                           \
        if (!(cond)) {                                                                             \
            std::fprintf(stderr, "CHECK FAILED at %s:%d: %s\n", __FILE__, __LINE__, #cond);        \
            std::abort();                                                                          \
        }                                                                                          \
    } while (0)

using jujidaw::jiant::JiantModuleHost;

namespace {

struct Metrics {
    double rms = 0.0;
    float peak = 0.0f;
    bool allFinite = true;
};

Metrics renderHostFrames(JiantModuleHost& host, int frames, int expectedPrimaryTrack) {
    std::array<float, JiantModuleHost::kMaxTracks> outputs{};
    double sumSq = 0.0;
    float peak = 0.0f;
    bool allFinite = true;

    for (int i = 0; i < frames; ++i) {
        if ((i % 64) == 0) {
            host.prepareForBlock();
        }
        outputs.fill(0.0f);
        host.processToTracks(outputs.data(), JiantModuleHost::kMaxTracks);
        for (int t = 0; t < JiantModuleHost::kMaxTracks; ++t) {
            const float s = outputs[t];
            if (!std::isfinite(s)) {
                allFinite = false;
            }
            if (t != expectedPrimaryTrack) {
                CHECK(s == 0.0f);
            }
        }
        const float mainSample = outputs[expectedPrimaryTrack];
        const float absSample = std::fabs(mainSample);
        if (absSample > peak) {
            peak = absSample;
        }
        sumSq += static_cast<double>(mainSample) * static_cast<double>(mainSample);
    }

    return Metrics{
        std::sqrt(sumSq / static_cast<double>(frames)),
        peak,
        allFinite,
    };
}

}  // namespace

int main() {
    JiantModuleHost host;

    // 1. Lazy boot: init() stays UNINITIALIZED until ensureBooted() / attachTrack().
    host.init(44100.0);
    CHECK(!host.isBooted());
    CHECK(host.lifecycleState() == jujidaw::fm1::Fm1ModuleHost::LifecycleState::UNINITIALIZED);
    host.init(48000.0);
    CHECK(!host.isBooted());
    CHECK(host.ensureBooted());
    CHECK(host.isBooted());
    CHECK(!host.needsProcessing());
    CHECK(!host.handlesTrack(0));

    // 2. Factory preset catalog populated cleanly.
    const int presetCount = host.presetCount();
    CHECK(presetCount > 10);
    CHECK(!host.presetName(0).empty());
    CHECK(!host.presetEngineName(0).empty());
    std::printf("JIANT presets: %d (v=%s, first=%s / %s)\n",
                presetCount,
                host.firmwareVersion(),
                host.presetEngineName(0).c_str(),
                host.presetName(0).c_str());

    // 3. Channel 0 (CH1) audio + requestPanic silence check at 48 kHz.
    CHECK(host.attachTrack(0, 0));
    host.prepareForBlock();
    CHECK(host.needsProcessing());
    CHECK(host.handlesTrack(0));
    CHECK(!host.handlesTrack(1));

    const Metrics baseline = renderHostFrames(host, 2048, 0);
    CHECK(baseline.allFinite);

    host.prepareForBlock();
    host.onMidiFromAudioThread(0, 0x90u, 60u, 110u);
    const Metrics ch1Note = renderHostFrames(host, 12000, 0);
    CHECK(ch1Note.allFinite);
    CHECK(ch1Note.rms > 0.001);
    CHECK(ch1Note.peak <= 1.0f);

    host.requestPanic();
    const Metrics ch1Decay = renderHostFrames(host, 24000, 0);
    CHECK(ch1Decay.allFinite);
    CHECK(ch1Decay.rms < ch1Note.rms * 0.5);

    // 4. Channel collision rejection + switching to Track 5 / Channel 5 (CH6).
    CHECK(!host.attachTrack(3, 0));  // Channel 0 already owned by Track 0.
    host.detachTrack(0);
    CHECK(!host.needsProcessing());

    CHECK(host.attachTrack(5, 5));  // Channel 6 (index 5) enabled via trks_put(1).
    CHECK(host.handlesTrack(5));
    CHECK(!host.isChannelOccupied(0));
    CHECK(host.isChannelOccupied(5));
    CHECK(!host.isChannelOccupied(5, 5));

    // Trigger Program Change + CC + Pitch Bend + Note-On in the same block; verify queued CCs hold.
    CHECK(host.enqueueProgramChange(5, 1));
    CHECK(host.enqueueControlChange(5, 74, 110));
    CHECK(host.enqueueControlChange(5, 7, 127));
    CHECK(host.enqueuePitchBend(5, 0.25f));
    CHECK(host.enqueueNoteOn(5, 48, 115));
    const Metrics ch6Note = renderHostFrames(host, 12000, 5);
    CHECK(ch6Note.allFinite);
    CHECK(ch6Note.rms > 0.001);

    // Same-block Program Change immediately followed by CC7=0 must mute instead of reverting CC7 to preset level.
    CHECK(host.enqueueProgramChange(5, 2));
    CHECK(host.enqueueControlChange(5, 7, 0));
    CHECK(host.enqueueNoteOn(5, 52, 115));
    const Metrics ch6MutedByCc = renderHostFrames(host, 4096, 5);
    CHECK(ch6MutedByCc.allFinite);
    CHECK(ch6MutedByCc.rms < ch6Note.rms * 0.25);

    // Reverse same-block chronological order (CC7=0 -> PC=0 -> NoteOn) must restore preset 0 level cleanly.
    CHECK(host.enqueueChannelAllNotesOff(5));
    renderHostFrames(host, 48000, 5);
    const Metrics preReverseSilence = renderHostFrames(host, 4800, 5);
    CHECK(preReverseSilence.allFinite);
    CHECK(preReverseSilence.rms < ch6Note.rms * 0.25);

    CHECK(host.enqueueControlChange(5, 7, 0));
    CHECK(host.enqueueProgramChange(5, 0));
    CHECK(host.enqueueNoteOn(5, 60, 115));
    const Metrics ch6AfterPcRestoresLevel = renderHostFrames(host, 12000, 5);
    CHECK(ch6AfterPcRestoresLevel.allFinite);
    CHECK(ch6AfterPcRestoresLevel.rms > 0.001);

    // Burst >64 messages (144 messages across all 6 channels) in one single block must drain with zero overflow.
    for (int ch = 0; ch < 6; ++ch) {
        CHECK(host.enqueueProgramChange(ch, 0));
        for (int ccIdx = 0; ccIdx < 23; ++ccIdx) {
            CHECK(host.enqueueControlChange(ch, 16 + (ccIdx % 8), 64));
        }
    }
    CHECK(host.enqueueControlChange(5, 7, 120));
    CHECK(host.enqueueNoteOn(5, 60, 115));
    const Metrics postBurstNote = renderHostFrames(host, 8192, 5);
    CHECK(postBurstNote.allFinite);
    CHECK(postBurstNote.rms > 0.001);
    CHECK(host.droppedEventCount() == 0);

    // Restore level to full before clean release check (flush delay/reverb tail for 1s like core_test.c).
    CHECK(host.enqueueControlChange(5, 7, 127));
    CHECK(host.enqueueChannelAllNotesOff(5));
    renderHostFrames(host, 48000, 5);
    const Metrics ch6After = renderHostFrames(host, 4800, 5);
    CHECK(ch6After.allFinite);
    CHECK(ch6After.rms < ch6Note.rms * 0.25);

    // 5. Direct jiant_state_save / jiant_state_load binary state round-trip.
    const size_t sizeA = jiant_state_save(nullptr, 0);
    CHECK(sizeA > 16);
    std::vector<uint8_t> snapA(sizeA);
    CHECK(jiant_state_save(snapA.data(), snapA.size()) == sizeA);

    jiant_midi(0xB0u | 5u, 7u, 40u);
    jiant_generate(0u, 9876u, 80u, 0u);
    renderHostFrames(host, 1024, 5);

    CHECK(jiant_state_load(snapA.data(), snapA.size()) == 0);
    renderHostFrames(host, 1024, 5);
    const size_t sizeB = jiant_state_save(nullptr, 0);
    CHECK(sizeB == sizeA);
    std::vector<uint8_t> snapB(sizeB);
    CHECK(jiant_state_save(snapB.data(), snapB.size()) == sizeB);
    CHECK(snapA == snapB);

    // 6. Genre catalog + OLED 240x240 triple-buffered mirror & panel button/encoder commands.
    const int genres = host.genreCount();
    CHECK(genres > 3);
    CHECK(!host.genreName(0).empty());

    host.setScreenActive(true);
    CHECK(host.enqueueButtons(1u << JIANT_B_SEQ));
    CHECK(host.enqueueEncoder(JIANT_E_SELECT, 1));
    CHECK(host.enqueueGenerate(0, 1234, 75, 0));
    renderHostFrames(host, 4096, 5);

    std::vector<uint32_t> argb(JiantModuleHost::kScreenPixels, 0u);
    const uint32_t gen1 = host.copyScreenArgb(argb.data(), JiantModuleHost::kScreenPixels, 0u);
    CHECK(gen1 > 0u);
    CHECK(host.copyScreenArgb(argb.data(), JiantModuleHost::kScreenPixels, gen1) == 0u);
    int nonUniformPixels = 0;
    const uint32_t corner = argb[0];
    for (int i = 0; i < JiantModuleHost::kScreenPixels; ++i) {
        CHECK((argb[static_cast<size_t>(i)] & 0xFF000000u) == 0xFF000000u);
        if (argb[static_cast<size_t>(i)] != corner) {
            ++nonUniformPixels;
        }
    }
    CHECK(nonUniformPixels > 500);
    CHECK(host.enqueueButtons(0u));
    renderHostFrames(host, 1024, 5);

    // 7. 24-PPQN DAW transport clock sync starts & stops JIANT cleanly.
    CHECK(host.enqueueClockExternal(true));
    CHECK(host.isClockSyncEnabled());
    host.prepareForBlock();

    std::array<float, JiantModuleHost::kMaxTracks> clockOut{};
    double clockSumSq = 0.0;
    int clockFrames = 0;
    for (int blk = 0; blk < 1500; ++blk) {  // 1500 * 64 = 96000 frames (2.0s @ 48 kHz)
        host.prepareForBlock();
        host.onTransportClock(true, 120.0f, 64, 48000.0);
        for (int s = 0; s < 64; ++s) {
            clockOut.fill(0.0f);
            host.processToTracks(clockOut.data(), JiantModuleHost::kMaxTracks);
            CHECK(std::isfinite(clockOut[5]));
            clockSumSq += static_cast<double>(clockOut[5]) * static_cast<double>(clockOut[5]);
            ++clockFrames;
        }
    }
    const double clockRms = std::sqrt(clockSumSq / static_cast<double>(clockFrames));
    CHECK(host.isPlaying());
    CHECK(clockRms > 0.001);

    // Trigger stop via transport clock false.
    host.prepareForBlock();
    host.onTransportClock(false, 120.0f, 64, 48000.0);
    renderHostFrames(host, 4096, 5);
    CHECK(!host.isPlaying());

    // 8. Lock-free audio-thread-safe binary state save/load across concurrent producer + audio threads.
    std::vector<uint8_t> rtSavedA;
    std::vector<uint8_t> rtSavedB;
    {
        std::atomic<bool> runAudio{true};
        std::thread audioThread([&]() {
            std::array<float, JiantModuleHost::kMaxTracks> tmpOut{};
            while (runAudio.load(std::memory_order_acquire)) {
                host.prepareForBlock();
                for (int s = 0; s < 64; ++s) {
                    tmpOut.fill(0.0f);
                    host.processToTracks(tmpOut.data(), JiantModuleHost::kMaxTracks);
                }
                std::this_thread::sleep_for(std::chrono::milliseconds(1));
            }
        });
        CHECK(host.saveBinaryState(rtSavedA, /*allowDirectFallback=*/false));
        CHECK(rtSavedA.size() > 16u);
        CHECK(host.enqueueGenerate(1, 777, 90, 0));
        std::this_thread::sleep_for(std::chrono::milliseconds(15));
        for (int ch = 0; ch < 6; ++ch) {
            CHECK(host.enqueueProgramChange(ch, 0));
        }
        CHECK(host.enqueueControlChange(0, 74, 12));
        CHECK(host.loadBinaryState(rtSavedA.data(), rtSavedA.size(), /*allowDirectFallback=*/false));
        std::this_thread::sleep_for(std::chrono::milliseconds(15));
        CHECK(host.saveBinaryState(rtSavedB, /*allowDirectFallback=*/false));
        runAudio.store(false, std::memory_order_release);
        audioThread.join();
    }
    CHECK(rtSavedA == rtSavedB);

    // Verify stale pre-load MIDI packets cannot overwrite loadBinaryState in a parked single block.
    for (int ch = 0; ch < 6; ++ch) {
        CHECK(host.enqueueProgramChange(ch, 3));
    }
    CHECK(host.enqueueControlChange(0, 74, 99));
    CHECK(host.loadBinaryState(rtSavedA.data(), rtSavedA.size(), /*allowDirectFallback=*/true));
    renderHostFrames(host, 64, 5);
    std::vector<uint8_t> rtSavedAfterStale;
    CHECK(host.saveBinaryState(rtSavedAfterStale, /*allowDirectFallback=*/true));
    CHECK(rtSavedA == rtSavedAfterStale);

    // 9. Lock-free resample capture + WAV export.
    const std::string wavPath = "/tmp/jiant_resample_test.wav";
    std::remove(wavPath.c_str());
    CHECK(host.enqueuePlay(true));
    CHECK(host.startResample(4800));
    CHECK(host.isResampling());
    renderHostFrames(host, 5000, 5);
    CHECK(!host.isResampling());
    CHECK(host.resampleProgressFrames() == 4800);
    CHECK(host.finishResampleToWav(wavPath));
    FILE* wf = std::fopen(wavPath.c_str(), "rb");
    CHECK(wf != nullptr);
    std::fseek(wf, 0, SEEK_END);
    const long wavSize = std::ftell(wf);
    std::fseek(wf, 0, SEEK_SET);
    char hdr[12]{};
    CHECK(std::fread(hdr, 1, sizeof(hdr), wf) == sizeof(hdr));
    std::fclose(wf);
    std::remove(wavPath.c_str());
    CHECK(wavSize == 44L + 4800L * 4L);
    CHECK(hdr[0] == 'R' && hdr[1] == 'I' && hdr[2] == 'F' && hdr[3] == 'F');
    CHECK(hdr[8] == 'W' && hdr[9] == 'A' && hdr[10] == 'V' && hdr[11] == 'E');

    // 10. Distinct per-channel default sounds (T1 != T2 != T6), selectTrack, and panic/SYNC stops playback.
    CHECK(host.enqueueResetChannelDefault(0));
    CHECK(host.enqueueResetChannelDefault(1));
    CHECK(host.enqueueResetChannelDefault(5));
    CHECK(host.enqueueSelectTrack(4));
    renderHostFrames(host, 256, 5);
    const int progCh0 = host.channelProgram(0);
    const int progCh1 = host.channelProgram(1);
    const int progCh5 = host.channelProgram(5);
    CHECK(progCh0 >= 0);
    CHECK(progCh1 >= 0);
    CHECK(progCh5 >= 0);
    CHECK(progCh0 != progCh1);
    CHECK(progCh1 != progCh5);
    CHECK(progCh0 != progCh5);

    // Optimistic programChange readback must settle cleanly to live firmware program & never shadow loadBinaryState.
    CHECK(host.enqueueProgramChange(5, 0));
    CHECK(host.channelProgram(5) == 0);
    renderHostFrames(host, 256, 5);
    CHECK(host.channelProgram(5) == 0);
    // Reset back to T6 default via ResetChannelDefault; optimistic slot must not shadow it.
    CHECK(host.enqueueResetChannelDefault(5));
    renderHostFrames(host, 256, 5);
    CHECK(host.channelProgram(5) == progCh5);

    // Panic must stop running internal playback immediately.
    CHECK(host.enqueueClockExternal(false));
    CHECK(host.enqueuePlay(true));
    renderHostFrames(host, 512, 5);
    CHECK(host.isPlaying());
    host.requestPanic();
    renderHostFrames(host, 256, 5);
    CHECK(!host.isPlaying());

    // Enabling clock sync while DAW transport is stopped must also halt free-running playback.
    CHECK(host.enqueuePlay(true));
    renderHostFrames(host, 512, 5);
    CHECK(host.isPlaying());
    CHECK(host.enqueueClockExternal(true));
    host.prepareForBlock();
    host.onTransportClock(false, 120.0f, 64, 48000.0);
    renderHostFrames(host, 256, 5);
    CHECK(!host.isPlaying());

    // 11. Live selectedTrack telemetry (optimistic + settled + ALGO encoder + binary load reset)
    // and in-place channel rebind preserving sequencer playback.
    // Dismiss any confirmation dialog left open by Test 6's SEQ+SELECT combo.
    CHECK(host.enqueueButtons(1u << JIANT_B_OCTDN));
    renderHostFrames(host, 1024, 5);
    CHECK(host.enqueueButtons(0u));
    renderHostFrames(host, 1024, 5);

    std::vector<uint8_t> selSnapshot;
    CHECK(host.enqueueSelectTrack(2));
    CHECK(host.selectedTrack() == 2);
    renderHostFrames(host, 1024, 5);
    CHECK(host.selectedTrack() == 2);
    CHECK(host.saveBinaryState(selSnapshot, /*allowDirectFallback=*/true));

    CHECK(host.enqueueEncoder(JIANT_E_ALGO, 1));
    renderHostFrames(host, 1024, 5);
    CHECK(host.selectedTrack() == 3);

    CHECK(host.enqueueSelectTrack(5));
    CHECK(host.selectedTrack() == 5);
    CHECK(host.loadBinaryState(selSnapshot.data(), selSnapshot.size(), /*allowDirectFallback=*/true));
    CHECK(host.selectedTrack() == 2);

    // Rebind the sole attached track in place while sequencer is playing: playback must stay active.
    host.setScreenActive(false);
    host.detachTrack(5);
    renderHostFrames(host, 128, 0);
    CHECK(!host.needsProcessing());
    CHECK(host.attachTrack(0, 0));
    host.prepareForBlock();
    CHECK(host.needsProcessing());
    CHECK(host.enqueueClockExternal(false));
    CHECK(host.enqueuePlay(true));
    renderHostFrames(host, 512, 0);
    CHECK(host.isPlaying());
    CHECK(host.attachTrack(0, 1));
    renderHostFrames(host, 512, 0);
    CHECK(host.channelForTrack(0) == 1);
    CHECK(!host.isChannelOccupied(0));
    CHECK(host.isPlaying());

    std::printf(
        "JiantModuleHostTest: PASS (ch1_rms=%.4f, ch6_rms=%.4f, oled_diff=%d, clock_rms=%.4f, state=%zuB)\n",
        ch1Note.rms,
        ch6Note.rms,
        nonUniformPixels,
        clockRms,
        sizeA);
    return 0;
}
