#include "HortatorModuleHost.h"
#include "FimbaModuleHost.h"
#include "JiantModuleHost.h"
#include "X0xModuleHost.h"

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
using jujidaw::hortator::HortatorModuleHost;
using jujidaw::jiant::JiantModuleHost;
using jujidaw::modules::SoundModuleHost;
using jujidaw::x0x::X0xModuleHost;

namespace {

struct AudioMetrics {
    double rms = 0.0;
    float peak = 0.0f;
    bool allFinite = true;
};

AudioMetrics renderAndMeasure(SoundModuleHost& host, int trackIndex, int frames, int totalTracks = 10) {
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

void testLazyBootEightTracksAcidOledClockAndStateSaveLoad() {
    HortatorModuleHost host;
    host.init(48000.0);

    CHECK(!host.isBooted());
    CHECK(!host.needsProcessing());
    CHECK(host.channelCount() == 8);
    CHECK(host.presetCount() == 128);
    CHECK(host.presetName(0) == "SUBTHUMP");
    CHECK(host.presetEngineName(0) == "MACHINEDRUM");

    // Pre-boot external clock flag persists through lazy boot on attach.
    CHECK(host.enqueueClockExternal(true));
    for (int ch = 0; ch < 8; ++ch) {
        CHECK(host.attachTrack(ch, ch));
    }
    CHECK(!host.attachTrack(8, 0));  // ch 0 already occupied
    CHECK(host.isBooted());
    host.prepareForBlock();
    CHECK(host.needsProcessing());
    CHECK(host.isClockSyncEnabled());

    // OLED mirror produces a non-uniform 240x240 image.
    host.setScreenActive(true);
    (void)renderAndMeasure(host, 0, 1024);
    std::vector<uint32_t> screen(HortatorModuleHost::kScreenPixels, 0u);
    const uint32_t gen = host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u);
    CHECK(gen > 0u);
    int distinct = 0;
    for (size_t i = 1; i < screen.size(); ++i) {
        if (screen[i] != screen[0] && ++distinct >= 16) break;
    }
    CHECK(distinct >= 16);

    // Track selection updates selectedTrack telemetry.
    CHECK(host.enqueueSelectTrack(5));
    host.prepareForBlock();
    (void)renderAndMeasure(host, 5, 512);
    CHECK(host.selectedTrack() == 5);

    // Channel 0 (BDTRX) and channel 6 (RSTRX -> load ACID preset if present or trigger hit) render finite audio.
    CHECK(host.enqueueNoteOn(0, 60, 120));
    const AudioMetrics ch0Kick = renderAndMeasure(host, 0, 4096);
    CHECK(ch0Kick.allFinite);
    CHECK(ch0Kick.peak > 0.01f);

    // Wait until kick tail settles cleanly, then trigger ch 4 (OHTRX) and verify Quick CCs + mixed output on primary track 0.
    (void)renderAndMeasure(host, 0, 8192);
    CHECK(host.enqueueControlChange(4, 16, 80));   // P_E0 TUNE
    CHECK(host.enqueueControlChange(4, 74, 96));   // P_FCUT
    CHECK(host.enqueueNoteOn(4, 67, 115));
    const AudioMetrics ch4Hat = renderAndMeasure(host, 0, 2048);
    CHECK(ch4Hat.allFinite);
    CHECK(ch4Hat.peak > 0.005f);

    // Program change selects factory preset and updates channelProgram.
    CHECK(host.enqueueProgramChange(2, 19));  // POPSNARE / WIDECLAP etc.
    host.prepareForBlock();
    (void)renderAndMeasure(host, 2, 512);
    CHECK(host.channelProgram(2) == 19);

    // Master attenuation set before state save must survive save -> mutate -> restore + configureHost().
    CHECK(host.enqueueMaster(256));
    host.prepareForBlock();
    (void)renderAndMeasure(host, 0, 12288);
    CHECK(host.enqueueNoteOn(0, 60, 120));
    const AudioMetrics quietKick = renderAndMeasure(host, 0, 2048);

    // Binary state save & corrupt blob rejection + valid restore.
    std::vector<uint8_t> saved;
    CHECK(host.saveBinaryState(saved, true));
    CHECK(saved.size() > 1024u);
    const std::array<uint8_t, 4> badHeader = {0x42, 0x41, 0x44, 0x30};
    CHECK(!host.loadBinaryState(badHeader.data(), badHeader.size(), true));
    std::vector<uint8_t> truncated = saved;
    truncated.resize(saved.size() - 17u);
    CHECK(!host.loadBinaryState(truncated.data(), truncated.size(), true));

    auto findTag = [](const std::vector<uint8_t>& buf, const char* tag4) -> size_t {
        for (size_t i = 0u; i + 4u <= buf.size(); ++i) {
            if (buf[i] == static_cast<uint8_t>(tag4[0]) &&
                buf[i + 1u] == static_cast<uint8_t>(tag4[1]) &&
                buf[i + 2u] == static_cast<uint8_t>(tag4[2]) &&
                buf[i + 3u] == static_cast<uint8_t>(tag4[3])) {
                return i;
            }
        }
        return static_cast<size_t>(-1);
    };

    // Corrupted lockBank (out-of-range key param id with count=1) must be rejected without mutating live state.
    const size_t lockOff = findTag(saved, "LKB1");
    CHECK(lockOff != static_cast<size_t>(-1));
    std::vector<uint8_t> badLock = saved;
    badLock[lockOff + 6u] = 1u;   // count = 1 (little-endian uint16)
    badLock[lockOff + 7u] = 0u;
    badLock[lockOff + 8u] = 127u; // key[0] low byte: param id 127 >= P_COUNT
    CHECK(!host.loadBinaryState(badLock.data(), badLock.size(), true));

    // Corrupted activeVarBank (invalid used > VAR_CAP) must be rejected without mutating live state.
    const size_t varOff = findTag(saved, "VAR1");
    CHECK(varOff != static_cast<size_t>(-1));
    std::vector<uint8_t> badVar = saved;
    badVar[varOff + 6u] = 0xFFu;  // used > VAR_CAP
    badVar[varOff + 7u] = 0x1Fu;
    CHECK(!host.loadBinaryState(badVar.data(), badVar.size(), true));

    // Corrupted trackParams (P_SLEN = 0 at offset +22 int16s after 3584-byte var_bank_t) must be rejected.
    std::vector<uint8_t> badParams = saved;
    const size_t trkParamsOff = varOff + 3584u;
    CHECK(trkParamsOff + 46u <= badParams.size());
    badParams[trkParamsOff + 22u * 2u] = 0u;  // P_SLEN = 0 (< 1)
    badParams[trkParamsOff + 22u * 2u + 1u] = 0u;
    CHECK(!host.loadBinaryState(badParams.data(), badParams.size(), true));

    CHECK(host.channelProgram(2) == 19);

    // Reset channel 2 to default restores factory default kit voice for track 2, and raise master.
    CHECK(host.enqueueMaster(1023));
    CHECK(host.enqueueResetChannelDefault(2));
    host.prepareForBlock();
    (void)renderAndMeasure(host, 2, 12288);
    CHECK(host.channelProgram(2) != 19);
    CHECK(host.enqueueNoteOn(0, 60, 120));
    const AudioMetrics loudKick = renderAndMeasure(host, 0, 2048);
    CHECK(loudKick.peak > quietKick.peak * 2.0f);

    // Restore saved snapshot brings back program 19 on channel 2 AND restored master attenuation.
    (void)renderAndMeasure(host, 0, 4096);
    CHECK(host.loadBinaryState(saved.data(), saved.size(), true));
    CHECK(host.channelProgram(2) == 19);
    CHECK(host.selectedTrack() == 5);
    (void)renderAndMeasure(host, 0, 512);
    CHECK(host.enqueueNoteOn(0, 60, 120));
    const AudioMetrics restoredKick = renderAndMeasure(host, 0, 2048);
    CHECK(restoredKick.peak < loudKick.peak * 0.6f);

    // Internal + external 24-PPQN clock play & stop.
    CHECK(host.enqueueClockExternal(false));
    CHECK(host.enqueuePlay(true));
    host.prepareForBlock();
    (void)renderAndMeasure(host, 0, 2048);
    CHECK(host.isPlaying());

    host.requestPanic();
    host.prepareForBlock();
    const AudioMetrics postPanic = renderAndMeasure(host, 0, 1024);
    CHECK(postPanic.allFinite);
    CHECK(!host.isPlaying());

    CHECK(host.enqueueClockExternal(true));
    std::array<float, 10> outputs{};
    for (int f = 0; f < 4096; ++f) {
        if ((f & 63) == 0) host.prepareForBlock();
        host.onTransportClock(true, 132.0f, 1, 48000.0);
        outputs.fill(0.0f);
        host.processToTracks(outputs.data(), 10);
        CHECK(std::isfinite(outputs[0]));
    }
}

void testConcurrentFourFm1BoxesAudioLoop() {
    JiantModuleHost jiant;
    FimbaModuleHost fimba;
    X0xModuleHost x0x;
    HortatorModuleHost hortator;

    jiant.init(48000.0);
    fimba.init(48000.0);
    x0x.init(48000.0);
    hortator.init(48000.0);

    CHECK(jiant.attachTrack(0, 0));
    CHECK(fimba.attachTrack(1, 0));
    CHECK(x0x.attachTrack(2, 0));
    CHECK(hortator.attachTrack(3, 0));

    CHECK(jiant.enqueueNoteOn(0, 48, 110));
    CHECK(fimba.enqueueNoteOn(0, 64, 110));
    CHECK(x0x.enqueueNoteOn(0, 36, 127));
    CHECK(hortator.enqueueNoteOn(0, 60, 127));

    std::array<float, 6> outputs{};
    double e0 = 0.0, e1 = 0.0, e2 = 0.0, e3 = 0.0;
    for (int f = 0; f < 4096; ++f) {
        if ((f & 63) == 0) {
            jiant.prepareForBlock();
            fimba.prepareForBlock();
            x0x.prepareForBlock();
            hortator.prepareForBlock();
        }
        jiant.onTransportClock(false, 120.0f, 1, 48000.0);
        fimba.onTransportClock(false, 120.0f, 1, 48000.0);
        x0x.onTransportClock(false, 120.0f, 1, 48000.0);
        hortator.onTransportClock(false, 120.0f, 1, 48000.0);

        outputs.fill(0.0f);
        jiant.processToTracks(outputs.data(), 6);
        fimba.processToTracks(outputs.data(), 6);
        x0x.processToTracks(outputs.data(), 6);
        hortator.processToTracks(outputs.data(), 6);

        for (int t = 0; t < 4; ++t) {
            CHECK(std::isfinite(outputs[static_cast<size_t>(t)]));
        }
        CHECK(std::fabs(outputs[5]) < 1e-6f);
        e0 += outputs[0] * outputs[0];
        e1 += outputs[1] * outputs[1];
        e2 += outputs[2] * outputs[2];
        e3 += outputs[3] * outputs[3];
    }
    CHECK(std::sqrt(e0 / 4096.0) > 0.001);
    CHECK(std::sqrt(e1 / 4096.0) > 0.002);
    CHECK(std::sqrt(e2 / 4096.0) > 0.002);
    CHECK(std::sqrt(e3 / 4096.0) > 0.002);
}

}  // namespace

int main() {
    testLazyBootEightTracksAcidOledClockAndStateSaveLoad();
    testConcurrentFourFm1BoxesAudioLoop();
    std::printf("HortatorModuleHostTest passed\n");
    return 0;
}
