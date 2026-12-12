#include "X0xModuleHost.h"
#include "FimbaModuleHost.h"
#include "JiantModuleHost.h"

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

using jujidaw::fimba::FimbaModuleHost;
using jujidaw::jiant::JiantModuleHost;
using jujidaw::modules::SoundModuleHost;
using jujidaw::x0x::X0xModuleHost;

namespace {

struct AudioMetrics {
    double rms = 0.0;
    float peak = 0.0f;
    bool allFinite = true;
};

AudioMetrics renderAndMeasure(SoundModuleHost& host, int trackIndex, int frames, int totalTracks = 6) {
    std::array<float, 16> outputs{};
    double sumSq = 0.0;
    float peak = 0.0f;
    bool allFinite = true;
    for (int f = 0; f < frames; ++f) {
        if ((f & 63) == 0) {
            host.prepareForBlock();
        }
        host.onTransportClock(false, 125.0f, 1, 48000.0);
        outputs.fill(0.0f);
        host.processToTracks(outputs.data(), totalTracks);
        const float s = outputs[static_cast<size_t>(trackIndex)];
        if (!std::isfinite(s)) {
            allFinite = false;
        }
        const float a = std::fabs(s);
        if (a > peak) peak = a;
        sumSq += static_cast<double>(s) * static_cast<double>(s);
    }
    return AudioMetrics{
        .rms = std::sqrt(sumSq / static_cast<double>(frames)),
        .peak = peak,
        .allFinite = allFinite,
    };
}

void testLazyBootMultiPartAudioOledClockAndStateSaveLoad() {
    X0xModuleHost host;
    host.init(48000.0);

    CHECK(!host.isBooted());
    CHECK(!host.needsProcessing());
    CHECK(host.channelCount() == 5);
    CHECK(host.presetCount() == 32);
    CHECK(host.presetName(0) == "Pattern 01");
    CHECK(host.presetName(31) == "Pattern 32");

    // Pre-boot clock sync preference survives lazy boot on attach.
    CHECK(host.enqueueClockExternal(true));
    CHECK(host.attachTrack(0, 0));  // ch 0: 909
    CHECK(host.attachTrack(1, 2));  // ch 2: 303A
    CHECK(host.attachTrack(2, 4));  // ch 4: BREAK
    CHECK(!host.attachTrack(3, 0)); // channel 0 already owned by track 0
    CHECK(host.isBooted());
    host.prepareForBlock();
    CHECK(host.needsProcessing());
    CHECK(host.isClockSyncEnabled());

    // OLED mirror renders non-uniform 240x240 frame.
    host.setScreenActive(true);
    (void)renderAndMeasure(host, 0, 512);
    std::vector<uint32_t> screen(X0xModuleHost::kScreenPixels, 0u);
    const uint32_t gen = host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u);
    CHECK(gen > 0u);
    int distinct = 0;
    for (size_t i = 1; i < screen.size(); ++i) {
        if (screen[i] != screen[0]) {
            if (++distinct >= 16) break;
        }
    }
    CHECK(distinct >= 16);

    // Trigger 909 kick (ch 0, note 36).
    CHECK(host.enqueueNoteOn(0, 36, 120));
    const AudioMetrics kick909 = renderAndMeasure(host, 0, 4096);
    CHECK(kick909.allFinite);
    CHECK(kick909.peak > 0.01f);

    // Trigger 303 A bass note (ch 2, note 45) + cutoff CC.
    CHECK(host.enqueueControlChange(2, 16, 110));
    CHECK(host.enqueueNoteOn(2, 45, 115));
    const AudioMetrics bass303 = renderAndMeasure(host, 0, 4096);
    CHECK(bass303.allFinite);
    CHECK(bass303.peak > 0.005f);
    CHECK(host.enqueueNoteOff(2, 45));

    // Trigger BREAK slice (ch 4, note 36).
    CHECK(host.enqueueNoteOn(4, 36, 120));
    const AudioMetrics brkMetrics = renderAndMeasure(host, 0, 4096);
    CHECK(brkMetrics.allFinite);
    CHECK(brkMetrics.peak > 0.005f);
    CHECK(host.enqueueNoteOff(4, 36));

    // Wait for UI frame cadence so cc_in_drain drains cleanly, then select track & pattern.
    CHECK(host.enqueueSelectTrack(2));
    host.prepareForBlock();
    CHECK(host.selectedTrack() == 2);
    CHECK(host.enqueueProgramChange(2, 5));
    host.prepareForBlock();
    CHECK(host.channelProgram(2) == 5);

    // Binary state save/load round-trip + corrupt blob guards.
    std::vector<uint8_t> snapshot;
    CHECK(host.saveBinaryState(snapshot, /*allowDirectFallback=*/true));
    CHECK(snapshot.size() > 32);

    CHECK(host.enqueueSelectTrack(1));
    CHECK(host.enqueueProgramChange(2, 9));
    host.prepareForBlock();
    CHECK(host.selectedTrack() == 1);
    CHECK(host.channelProgram(2) == 9);

    CHECK(!host.loadBinaryState(snapshot.data(), 8, /*allowDirectFallback=*/true));
    std::vector<uint8_t> badMagic = snapshot;
    badMagic[0] = 'Z';
    CHECK(!host.loadBinaryState(badMagic.data(), badMagic.size(), /*allowDirectFallback=*/true));
    std::vector<uint8_t> truncBlob = snapshot;
    truncBlob.resize(snapshot.size() - 4);
    CHECK(!host.loadBinaryState(truncBlob.data(), truncBlob.size(), /*allowDirectFallback=*/true));

    CHECK(host.loadBinaryState(snapshot.data(), snapshot.size(), /*allowDirectFallback=*/true));
    CHECK(host.selectedTrack() == 2);
    CHECK(host.channelProgram(2) == 5);

    // Internal sequencer play + external 24-PPQN transport clock.
    CHECK(host.enqueuePlay(true));
    host.prepareForBlock();
    CHECK(host.isPlaying());
    // Queue a pending pattern cue while playing, then restore earlier snapshot (pattern 5) and render.
    // Verifies stale seq.pcue[] does not overwrite restored ppat after loadBinaryState().
    CHECK(host.enqueueProgramChange(2, 7));
    host.prepareForBlock();
    CHECK(host.loadBinaryState(snapshot.data(), snapshot.size(), /*allowDirectFallback=*/true));
    (void)renderAndMeasure(host, 0, 512);
    CHECK(host.channelProgram(2) == 5);

    // Reset all 5 parts back-to-back in a single block (verifies cq[] does not overflow).
    for (int ch = 0; ch < 5; ++ch) {
        CHECK(host.enqueueProgramChange(ch, 3 + ch));
    }
    host.prepareForBlock();
    for (int ch = 0; ch < 5; ++ch) {
        CHECK(host.enqueueResetChannelDefault(ch));
    }
    host.prepareForBlock();
    (void)renderAndMeasure(host, 0, 512);
    for (int ch = 0; ch < 5; ++ch) {
        CHECK(host.channelProgram(ch) == 0);
    }

    CHECK(host.enqueuePlay(true));
    host.prepareForBlock();
    std::array<float, 4> outputs{};
    for (int f = 0; f < 4096; ++f) {
        if ((f & 63) == 0) host.prepareForBlock();
        host.onTransportClock(true, 128.0f, 1, 48000.0);
        outputs.fill(0.0f);
        host.processToTracks(outputs.data(), 4);
        CHECK(std::isfinite(outputs[0]));
    }

    host.requestPanic();
    host.prepareForBlock();
    const AudioMetrics afterPanic = renderAndMeasure(host, 0, 1024);
    CHECK(afterPanic.allFinite);
    CHECK(!host.isPlaying());
}

void testConcurrentJiantFimbaAndX0xAudioLoop() {
    JiantModuleHost jiant;
    FimbaModuleHost fimba;
    X0xModuleHost x0x;

    jiant.init(48000.0);
    fimba.init(48000.0);
    x0x.init(48000.0);

    CHECK(jiant.attachTrack(0, 0));
    CHECK(fimba.attachTrack(1, 0));
    CHECK(x0x.attachTrack(2, 0));

    CHECK(jiant.enqueueNoteOn(0, 48, 110));
    CHECK(fimba.enqueueNoteOn(0, 64, 110));
    CHECK(x0x.enqueueNoteOn(0, 36, 127));

    std::array<float, 6> outputs{};
    double e0 = 0.0, e1 = 0.0, e2 = 0.0;
    for (int f = 0; f < 4096; ++f) {
        if ((f & 63) == 0) {
            jiant.prepareForBlock();
            fimba.prepareForBlock();
            x0x.prepareForBlock();
        }
        jiant.onTransportClock(false, 120.0f, 1, 48000.0);
        fimba.onTransportClock(false, 120.0f, 1, 48000.0);
        x0x.onTransportClock(false, 120.0f, 1, 48000.0);
        outputs.fill(0.0f);
        jiant.processToTracks(outputs.data(), 6);
        fimba.processToTracks(outputs.data(), 6);
        x0x.processToTracks(outputs.data(), 6);
        CHECK(std::isfinite(outputs[0]));
        CHECK(std::isfinite(outputs[1]));
        CHECK(std::isfinite(outputs[2]));
        CHECK(std::fabs(outputs[4]) < 1e-6f);
        e0 += outputs[0] * outputs[0];
        e1 += outputs[1] * outputs[1];
        e2 += outputs[2] * outputs[2];
    }
    CHECK(std::sqrt(e0 / 4096.0) > 0.001);
    CHECK(std::sqrt(e1 / 4096.0) > 0.002);
    CHECK(std::sqrt(e2 / 4096.0) > 0.002);
}

}  // namespace

int main() {
    testLazyBootMultiPartAudioOledClockAndStateSaveLoad();
    testConcurrentJiantFimbaAndX0xAudioLoop();
    std::printf("X0xModuleHostTest passed\n");
    return 0;
}
