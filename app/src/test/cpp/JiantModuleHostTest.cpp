#include "JiantModuleHost.h"
#include "jiant_bridge.h"

#include <array>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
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

    // 1. Boot + re-init across 44.1 kHz and 48 kHz without failing on jiant_boot.
    host.init(44100.0);
    CHECK(host.isBooted());
    host.init(48000.0);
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

    std::printf("JiantModuleHostTest: PASS (ch1_rms=%.4f, ch6_rms=%.4f, state=%zuB)\n",
                ch1Note.rms,
                ch6Note.rms,
                sizeA);
    return 0;
}
