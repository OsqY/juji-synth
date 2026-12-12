#include "DxsloopModuleHost.h"
#include "FimbaModuleHost.h"
#include "HortatorModuleHost.h"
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

using jujidaw::dxsloop::DxsloopModuleHost;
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

AudioMetrics renderAndMeasure(SoundModuleHost& host, int trackIndex, int frames, int totalTracks = 6) {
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

void testLazyBootDx7DrumsOledClockAndStateSaveLoad() {
    DxsloopModuleHost host;
    host.init(48000.0);

    CHECK(!host.isBooted());
    CHECK(!host.needsProcessing());
    CHECK(host.channelCount() == 4);
    CHECK(host.presetCount() == 20);
    CHECK(host.presetName(0) == "EPIANO 1");
    CHECK(host.presetEngineName(0) == "KEYS");

    // Pre-boot clock sync persists across lazy boot on attach.
    CHECK(host.enqueueClockExternal(true));
    for (int ch = 0; ch < 4; ++ch) {
        CHECK(host.attachTrack(ch, ch));
    }
    CHECK(!host.attachTrack(4, 0));  // channel 0 already attached to track 0
    CHECK(host.isBooted());
    host.prepareForBlock();
    CHECK(host.needsProcessing());
    CHECK(host.isClockSyncEnabled());

    // OLED mirror renders non-uniform 240x240 image.
    host.setScreenActive(true);
    (void)renderAndMeasure(host, 0, 1024);
    std::vector<uint32_t> screen(DxsloopModuleHost::kScreenPixels, 0u);
    const uint32_t gen = host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u);
    CHECK(gen > 0u);
    int distinct = 0;
    for (size_t i = 1; i < screen.size(); ++i) {
        if (screen[i] != screen[0] && ++distinct >= 16) break;
    }
    CHECK(distinct >= 16);

    // Track select updates selectedTrack telemetry.
    CHECK(host.enqueueSelectTrack(2));
    host.prepareForBlock();
    (void)renderAndMeasure(host, 2, 512);
    CHECK(host.selectedTrack() == 2);

    // DX7 note on ch 0 + Quick CC + pitch bend render finite audio.
    CHECK(host.enqueueControlChange(0, 16, 84));
    CHECK(host.enqueuePitchBend(0, 0.25f));
    CHECK(host.enqueueNoteOn(0, 48, 120));
    const AudioMetrics dxCh0 = renderAndMeasure(host, 0, 4096);
    CHECK(dxCh0.allFinite);
    CHECK(dxCh0.peak > 0.01f);
    CHECK(host.enqueueNoteOff(0, 48));
    (void)renderAndMeasure(host, 0, 8192);

    // FM drum channel (ch 3) note 36 (Kick) renders finite audio after kit PC change.
    CHECK(host.enqueueProgramChange(3, 1));  // 808 FM kit
    host.prepareForBlock();
    CHECK(host.enqueueNoteOn(3, 36, 127));
    const AudioMetrics drumCh3 = renderAndMeasure(host, 0, 4096);
    CHECK(drumCh3.allFinite);
    CHECK(drumCh3.peak > 0.01f);

    // Master attenuation set before save -> mutate -> restore preserves level.
    CHECK(host.enqueueProgramChange(0, 7));  // GLASS PAD
    CHECK(host.enqueueMaster(256));
    host.prepareForBlock();
    (void)renderAndMeasure(host, 0, 12288);
    CHECK(host.channelProgram(0) == 7);
    CHECK(host.enqueueNoteOn(0, 60, 120));
    const AudioMetrics quietDx = renderAndMeasure(host, 0, 2048);

    std::vector<uint8_t> saved;
    CHECK(host.saveBinaryState(saved, true));
    CHECK(saved.size() > 1024u);

    // Corrupt header, truncated, invalid master/dxBankCur, and corrupted FUN8 project_t rejection.
    const std::array<uint8_t, 4> badMagic = {0x42, 0x41, 0x44, 0x30};
    CHECK(!host.loadBinaryState(badMagic.data(), badMagic.size(), true));
    std::vector<uint8_t> truncated = saved;
    truncated.resize(saved.size() - 19u);
    CHECK(!host.loadBinaryState(truncated.data(), truncated.size(), true));

    std::vector<uint8_t> badMaster = saved;
    badMaster[12] = 0xFFu;
    badMaster[13] = 0x0Fu;  // masterRaw = 4095 (> 1023)
    CHECK(!host.loadBinaryState(badMaster.data(), badMaster.size(), true));

    std::vector<uint8_t> badSync = saved;
    badSync[16] = 9u;  // gSync = 9 (> 2)
    CHECK(!host.loadBinaryState(badSync.data(), badSync.size(), true));

    // Corrupt checksum/magic inside embedded liveProj ("FUN8").
    std::vector<uint8_t> badProj = saved;
    bool foundFun8 = false;
    for (size_t i = 0u; i + 4u <= badProj.size(); ++i) {
        if (badProj[i] == 0x38u && badProj[i + 1u] == 0x4Eu &&
            badProj[i + 2u] == 0x55u && badProj[i + 3u] == 0x46u) {
            badProj[i + 8u] ^= 0xFFu;  // break checksum/contents of FUN8
            foundFun8 = true;
            break;
        }
    }
    CHECK(foundFun8);
    CHECK(!host.loadBinaryState(badProj.data(), badProj.size(), true));
    CHECK(host.channelProgram(0) == 7);

    // Reset channel 0 restores TRK_DEF (FM BASS = program 2) and raise master.
    CHECK(host.enqueueMaster(1023));
    CHECK(host.enqueueResetChannelDefault(0));
    host.prepareForBlock();
    (void)renderAndMeasure(host, 0, 12288);
    CHECK(host.channelProgram(0) == 2);
    CHECK(host.enqueueNoteOn(0, 60, 120));
    const AudioMetrics loudDx = renderAndMeasure(host, 0, 2048);
    CHECK(loudDx.peak > quietDx.peak * 2.0f);

    // Restore saved state brings back program 7, selectedTrack 2, and master 256.
    CHECK(host.loadBinaryState(saved.data(), saved.size(), true));
    CHECK(host.channelProgram(0) == 7);
    CHECK(host.selectedTrack() == 2);
    (void)renderAndMeasure(host, 0, 512);
    CHECK(host.enqueueNoteOn(0, 60, 120));
    const AudioMetrics restoredDx = renderAndMeasure(host, 0, 2048);
    CHECK(restoredDx.peak < loudDx.peak * 0.6f);

    // Internal play + panic stop + external clock transport.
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
    std::array<float, 6> outputs{};
    for (int f = 0; f < 4096; ++f) {
        if ((f & 63) == 0) host.prepareForBlock();
        host.onTransportClock(true, 128.0f, 1, 48000.0);
        outputs.fill(0.0f);
        host.processToTracks(outputs.data(), 6);
        CHECK(std::isfinite(outputs[0]));
    }

    // Restore clean C-core defaults before testConcurrent constructs its own host instance.
    CHECK(host.enqueueClockExternal(false));
    CHECK(host.enqueueMaster(800));
    CHECK(host.enqueueResetChannelDefault(0));
    host.prepareForBlock();
    (void)renderAndMeasure(host, 0, 12288);
}

void testConcurrentAllFiveFm1BoxesAudioLoop() {
    JiantModuleHost jiant;
    FimbaModuleHost fimba;
    X0xModuleHost x0x;
    HortatorModuleHost hortator;
    DxsloopModuleHost dxsloop;

    jiant.init(48000.0);
    fimba.init(48000.0);
    x0x.init(48000.0);
    hortator.init(48000.0);
    dxsloop.init(48000.0);

    CHECK(jiant.attachTrack(0, 0));
    CHECK(fimba.attachTrack(1, 0));
    CHECK(x0x.attachTrack(2, 0));
    CHECK(hortator.attachTrack(3, 0));
    CHECK(dxsloop.attachTrack(4, 0));

    CHECK(jiant.enqueueNoteOn(0, 48, 110));
    CHECK(fimba.enqueueNoteOn(0, 64, 110));
    CHECK(x0x.enqueueNoteOn(0, 36, 127));
    CHECK(hortator.enqueueNoteOn(0, 60, 127));
    CHECK(dxsloop.enqueueNoteOn(0, 48, 120));

    std::array<float, 8> outputs{};
    std::array<double, 5> energy{};
    for (int f = 0; f < 4096; ++f) {
        if ((f & 63) == 0) {
            jiant.prepareForBlock();
            fimba.prepareForBlock();
            x0x.prepareForBlock();
            hortator.prepareForBlock();
            dxsloop.prepareForBlock();
        }
        jiant.onTransportClock(false, 120.0f, 1, 48000.0);
        fimba.onTransportClock(false, 120.0f, 1, 48000.0);
        x0x.onTransportClock(false, 120.0f, 1, 48000.0);
        hortator.onTransportClock(false, 120.0f, 1, 48000.0);
        dxsloop.onTransportClock(false, 120.0f, 1, 48000.0);

        outputs.fill(0.0f);
        jiant.processToTracks(outputs.data(), 8);
        fimba.processToTracks(outputs.data(), 8);
        x0x.processToTracks(outputs.data(), 8);
        hortator.processToTracks(outputs.data(), 8);
        dxsloop.processToTracks(outputs.data(), 8);

        for (int t = 0; t < 5; ++t) {
            CHECK(std::isfinite(outputs[static_cast<size_t>(t)]));
            energy[static_cast<size_t>(t)] += outputs[static_cast<size_t>(t)] * outputs[static_cast<size_t>(t)];
        }
        CHECK(std::fabs(outputs[6]) < 1e-6f);
    }
    for (int t = 0; t < 5; ++t) {
        CHECK(std::sqrt(energy[static_cast<size_t>(t)] / 4096.0) > 0.001);
    }
}

}  // namespace

int main() {
    testLazyBootDx7DrumsOledClockAndStateSaveLoad();
    testConcurrentAllFiveFm1BoxesAudioLoop();
    std::printf("DxsloopModuleHostTest passed\n");
    return 0;
}
