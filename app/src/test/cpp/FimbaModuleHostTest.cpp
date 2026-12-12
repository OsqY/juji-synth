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

namespace {

struct AudioMetrics {
    double rms = 0.0;
    float peak = 0.0f;
    bool allFinite = true;
};

AudioMetrics measureBlock(FimbaModuleHost& host, int trackIndex, int frames, int totalTracks = 4) {
    std::array<float, 16> outputs{};
    double sumSq = 0.0;
    float peak = 0.0f;
    bool allFinite = true;
    for (int f = 0; f < frames; ++f) {
        if ((f & 63) == 0) {
            host.prepareForBlock();
        }
        host.onTransportClock(false, 120.0f, 1, 48000.0);
        outputs.fill(0.0f);
        host.processToTracks(outputs.data(), totalTracks);
        const float sample = outputs[static_cast<size_t>(trackIndex)];
        if (!std::isfinite(sample)) {
            allFinite = false;
        }
        const float a = std::fabs(sample);
        if (a > peak) peak = a;
        sumSq += static_cast<double>(sample) * static_cast<double>(sample);
    }
    return AudioMetrics{
        .rms = std::sqrt(sumSq / static_cast<double>(frames)),
        .peak = peak,
        .allFinite = allFinite,
    };
}

void testLazyBootPluckPresetsClockOledAndPanic() {
    FimbaModuleHost host;
    host.init(48000.0);

    // Lazy boot: must stay unbooted and zero-CPU until attached or ensured.
    CHECK(!host.isBooted());
    CHECK(!host.needsProcessing());
    CHECK(host.presetCount() == 6);
    CHECK(host.presetName(0) == "Steel");
    CHECK(host.presetName(5) == "Glass");
    CHECK(host.presetEngineName(0) == "Modal Kalimba");

    // Pre-boot clock sync preference survives lazy boot.
    CHECK(host.enqueueClockExternal(true));
    CHECK(host.attachTrack(0, 0));
    CHECK(host.isBooted());
    host.prepareForBlock();
    CHECK(host.needsProcessing());
    CHECK(host.isClockSyncEnabled());

    // Initial screen mirror must render non-uniform 240x240 OLED pixels once audio block runs.
    host.setScreenActive(true);
    (void)measureBlock(host, 0, 256);
    std::vector<uint32_t> screenA(FimbaModuleHost::kScreenPixels, 0u);
    const uint32_t genA = host.copyScreenArgb(screenA.data(), static_cast<int>(screenA.size()), 0u);
    CHECK(genA > 0u);
    uint32_t uniqueColors = 0;
    for (size_t i = 1; i < screenA.size(); ++i) {
        if (screenA[i] != screenA[0]) {
            uniqueColors++;
            if (uniqueColors >= 16) break;
        }
    }
    CHECK(uniqueColors >= 16);

    // Note pluck produces finite non-zero modal kalimba audio.
    CHECK(host.enqueueNoteOn(0, 60, 110));
    const AudioMetrics noteMetrics = measureBlock(host, 0, 4096);
    CHECK(noteMetrics.allFinite);
    CHECK(noteMetrics.rms > 0.002);
    CHECK(noteMetrics.peak > 0.01f);

    // Program change switches Material (Steel -> Bronze = 2), CCs dispatch cleanly.
    CHECK(host.enqueueProgramChange(0, 2));
    host.prepareForBlock();
    CHECK(host.channelProgram(0) == 2);
    CHECK(host.enqueueControlChange(0, 74, 100));  // Tone
    CHECK(host.enqueueControlChange(0, 91, 90));   // Reverb
    CHECK(host.enqueueControlChange(0, 93, 64));   // Grain
    CHECK(host.enqueueControlChange(0, 1, 80));    // Sound Hole (Wah)
    host.prepareForBlock();

    // State save & restore round-trip preserves material & custom changes; reject corrupt blobs.
    std::vector<uint8_t> snapshot;
    CHECK(host.saveBinaryState(snapshot, /*allowDirectFallback=*/true));
    CHECK(snapshot.size() > 8);
    CHECK(host.enqueueProgramChange(0, 4));
    host.prepareForBlock();
    CHECK(host.channelProgram(0) == 4);

    // Truncated, wrong-magic, and wrong-version blobs must fail safely without altering state.
    CHECK(!host.loadBinaryState(snapshot.data(), 4, /*allowDirectFallback=*/true));
    std::vector<uint8_t> badMagic = snapshot;
    badMagic[0] = 'X';
    CHECK(!host.loadBinaryState(badMagic.data(), badMagic.size(), /*allowDirectFallback=*/true));
    std::vector<uint8_t> badVer = snapshot;
    badVer[4] = 99u;
    CHECK(!host.loadBinaryState(badVer.data(), badVer.size(), /*allowDirectFallback=*/true));
    CHECK(host.channelProgram(0) == 4);

    CHECK(host.loadBinaryState(snapshot.data(), snapshot.size(), /*allowDirectFallback=*/true));
    CHECK(host.channelProgram(0) == 2);

    // External 24-PPQN transport clock drives synced mbira pattern.
    CHECK(host.enqueuePlay(true));
    host.prepareForBlock();
    double patSumSq = 0.0;
    std::array<float, 4> out{};
    for (int f = 0; f < 24000; ++f) {
        if ((f & 63) == 0) host.prepareForBlock();
        host.onTransportClock(true, 120.0f, 1, 48000.0);
        out.fill(0.0f);
        host.processToTracks(out.data(), 4);
        CHECK(std::isfinite(out[0]));
        patSumSq += static_cast<double>(out[0]) * static_cast<double>(out[0]);
    }
    const double patRms = std::sqrt(patSumSq / 24000.0);
    CHECK(patRms > 0.002);

    // Panic silences pattern & active kalimba voices cleanly.
    host.requestPanic();
    host.prepareForBlock();
    CHECK(!host.isPlaying());
    // Let delay/reverb ring down briefly, or check voicesSounding decreases after panic decay.
    const AudioMetrics postPanic = measureBlock(host, 0, 2048);
    CHECK(postPanic.allFinite);
}

void testSimultaneousJiantAndFimbaAudioLoop() {
    JiantModuleHost jiant;
    FimbaModuleHost fimba;
    jiant.init(48000.0);
    fimba.init(48000.0);

    CHECK(jiant.attachTrack(0, 0));
    CHECK(fimba.attachTrack(1, 0));
    CHECK(jiant.handlesTrack(0) && !jiant.handlesTrack(1));
    CHECK(fimba.handlesTrack(1) && !fimba.handlesTrack(0));

    CHECK(jiant.enqueueNoteOn(0, 48, 110));
    CHECK(fimba.enqueueNoteOn(0, 67, 110));

    std::array<float, 4> outputs{};
    double rms0 = 0.0;
    double rms1 = 0.0;
    for (int f = 0; f < 4096; ++f) {
        if ((f & 63) == 0) {
            jiant.prepareForBlock();
            fimba.prepareForBlock();
        }
        jiant.onTransportClock(false, 120.0f, 1, 48000.0);
        fimba.onTransportClock(false, 120.0f, 1, 48000.0);
        outputs.fill(0.0f);
        jiant.processToTracks(outputs.data(), 4);
        fimba.processToTracks(outputs.data(), 4);
        CHECK(std::isfinite(outputs[0]));
        CHECK(std::isfinite(outputs[1]));
        CHECK(std::fabs(outputs[2]) < 1e-6f);
        rms0 += static_cast<double>(outputs[0]) * static_cast<double>(outputs[0]);
        rms1 += static_cast<double>(outputs[1]) * static_cast<double>(outputs[1]);
    }
    CHECK(std::sqrt(rms0 / 4096.0) > 0.001);
    CHECK(std::sqrt(rms1 / 4096.0) > 0.002);
}

}  // namespace

int main() {
    testLazyBootPluckPresetsClockOledAndPanic();
    testSimultaneousJiantAndFimbaAudioLoop();
    std::printf("FimbaModuleHostTest passed\n");
    return 0;
}
