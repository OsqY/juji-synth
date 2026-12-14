#include "AudioEngine.h"
#include "fm1/Fm1CoreOps.h"
#include "fm1/Fm1ModuleHost.h"
#include "hortator/HortatorModuleHost.h"
#include "jiant/JiantModuleHost.h"
#include "zp12/Zp12ModuleHost.h"

#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <vector>

namespace {

int g_mockBooted = 0;
uint32_t g_phase = 0;

int mockBooted() { return g_mockBooted; }
int mockBoot(uint32_t, int) {
    g_mockBooted = 1;
    g_phase = 0;
    return 0;
}

void mockRenderSingle(float* left, float* right, uint32_t frames) {
    for (uint32_t i = 0; i < frames; ++i) {
        const float s = 0.25f * std::sin(0.1f * static_cast<float>(g_phase + i));
        left[i] = s;
        right[i] = -s;
    }
    g_phase += frames;
}

void mockRenderMultiBus(
    float* masterL,
    float* masterR,
    float* const* busL,
    float* const* busR,
    uint32_t busCount,
    uint32_t frames) {
    for (uint32_t i = 0; i < frames; ++i) {
        const float ph = static_cast<float>(g_phase + i);
        const float b0L = 0.30f * std::sin(0.07f * ph);
        const float b0R = 0.20f * std::cos(0.11f * ph);
        const float b1L = 0.40f * std::sin(0.19f * ph);
        const float b1R = 0.0f;

        if (masterL) masterL[i] = b0L + b1L;
        if (masterR) masterR[i] = b0R + b1R;

        if (busCount > 0 && busL[0] && busR[0]) {
            busL[0][i] = b0L;
            busR[0][i] = b0R;
        }
        if (busCount > 1 && busL[1] && busR[1]) {
            busL[1][i] = b1L;
            busR[1][i] = b1R;
        }
        for (uint32_t b = 2; b < busCount; ++b) {
            if (busL[b]) busL[b][i] = 0.0f;
            if (busR[b]) busR[b][i] = 0.0f;
        }
    }
    g_phase += frames;
}

jujidaw::fm1::Fm1CoreOps makeMockMultiBusOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = "mock_multibus";
    ops.maxChannels = 4;
    ops.busCount = 4;
    ops.nativeSampleRate = 44100.0;
    ops.booted = mockBooted;
    ops.boot = mockBoot;
    ops.render = mockRenderSingle;
    ops.renderMultiBus = mockRenderMultiBus;
    return ops;
}

float rms(const std::vector<float>& buf) {
    double sum = 0.0;
    for (float v : buf) {
        assert(std::isfinite(v));
        sum += static_cast<double>(v) * static_cast<double>(v);
    }
    return static_cast<float>(std::sqrt(sum / static_cast<double>(std::max<size_t>(1, buf.size()))));
}

void testMockMultiBusIsolation(double hostSampleRate) {
    g_mockBooted = 0;
    g_phase = 0;
    jujidaw::fm1::Fm1ModuleHost host(makeMockMultiBusOps(), /*eagerBootOnInit=*/true);
    host.updateHostSampleRate(hostSampleRate);
    assert(host.ensureBooted());

    // Attach Track 0 -> Bus 0 (L+R active), Track 2 -> Bus 1 (L active, R silent).
    host.attachTrack(0, 0);
    host.attachTrack(2, 1);
    host.prepareForBlock();

    constexpr int kTracks = 4;
    constexpr int kFrames = 256;
    std::array<std::vector<float>, kTracks> outL;
    std::array<std::vector<float>, kTracks> outR;
    for (int t = 0; t < kTracks; ++t) {
        outL[t].assign(kFrames, 0.0f);
        outR[t].assign(kFrames, 0.0f);
    }

    for (int f = 0; f < kFrames; ++f) {
        std::array<float, kTracks> frameL{};
        std::array<float, kTracks> frameR{};
        host.processToTracksStereo(frameL.data(), frameR.data(), kTracks);
        for (int t = 0; t < kTracks; ++t) {
            outL[t][f] = frameL[t];
            outR[t][f] = frameR[t];
        }
    }

    // Track 0 receives Bus 0 (both L and R non-zero).
    assert(rms(outL[0]) > 0.05f);
    assert(rms(outR[0]) > 0.05f);

    // Track 2 receives Bus 1 (L non-zero, R zero — zero crosstalk).
    assert(rms(outL[2]) > 0.05f);
    assert(rms(outR[2]) < 1e-6f);

    // Unattached Tracks 1 and 3 remain silent.
    assert(rms(outL[1]) < 1e-6f);
    assert(rms(outR[1]) < 1e-6f);
    assert(rms(outL[3]) < 1e-6f);
    assert(rms(outR[3]) < 1e-6f);

    // Detach Track 2 -> falls back to single-stereo ops_.render() on Track 0 without clicks/NaNs.
    host.detachTrack(2);
    host.prepareForBlock();
    std::vector<float> singleL(kFrames, 0.0f);
    std::vector<float> singleR(kFrames, 0.0f);
    for (int f = 0; f < kFrames; ++f) {
        std::array<float, kTracks> frameL{};
        std::array<float, kTracks> frameR{};
        host.processToTracksStereo(frameL.data(), frameR.data(), kTracks);
        singleL[f] = frameL[0];
        singleR[f] = frameR[0];
        assert(std::abs(frameL[2]) < 1e-6f);
        assert(std::abs(frameR[2]) < 1e-6f);
    }
    assert(rms(singleL) > 0.05f);
    assert(rms(singleR) > 0.05f);

    // Out-of-bounds channel guardrail: maxChannels = 4, busCount = 2, Track 1 -> Bus 3 (>= busCount) falls back safely to master.
    jujidaw::fm1::Fm1CoreOps oobOps = makeMockMultiBusOps();
    oobOps.busCount = 2;
    jujidaw::fm1::Fm1ModuleHost oobHost(oobOps, /*eagerBootOnInit=*/true);
    oobHost.updateHostSampleRate(hostSampleRate);
    assert(oobHost.ensureBooted());
    assert(oobHost.attachTrack(0, 0));
    assert(oobHost.attachTrack(1, 3));
    oobHost.prepareForBlock();
    std::vector<float> oobL(kFrames, 0.0f);
    std::vector<float> oobR(kFrames, 0.0f);
    for (int f = 0; f < kFrames; ++f) {
        std::array<float, kTracks> frameL{};
        std::array<float, kTracks> frameR{};
        oobHost.processToTracksStereo(frameL.data(), frameR.data(), kTracks);
        oobL[f] = frameL[1];
        oobR[f] = frameR[1];
    }
    assert(rms(oobL) > 0.05f);
    assert(rms(oobR) > 0.05f);
}

void testRealModuleMultiBusSmoke(
    std::unique_ptr<jujidaw::fm1::Fm1ModuleHost> host,
    const char* name) {
    assert(host != nullptr);
    host->updateHostSampleRate(48000.0);
    assert(host->ensureBooted());

    host->attachTrack(0, 0);
    host->attachTrack(1, 1);
    host->prepareForBlock();

    // Trigger a note on track 0 (channel 0) only.
    host->onMidiFromAudioThread(0, 0x90, 60, 110);

    constexpr int kTracks = 4;
    constexpr int kFrames = 2048;
    std::vector<float> t0L(kFrames, 0.0f);
    std::vector<float> t0R(kFrames, 0.0f);
    std::vector<float> t1L(kFrames, 0.0f);
    std::vector<float> t1R(kFrames, 0.0f);

    for (int f = 0; f < kFrames; ++f) {
        if ((f % 128) == 0) {
            host->prepareForBlock();
        }
        std::array<float, kTracks> frameL{};
        std::array<float, kTracks> frameR{};
        host->processToTracksStereo(frameL.data(), frameR.data(), kTracks);
        t0L[f] = frameL[0];
        t0R[f] = frameR[0];
        t1L[f] = frameL[1];
        t1R[f] = frameR[1];
    }

    const float r0 = rms(t0L) + rms(t0R);
    const float r1 = rms(t1L) + rms(t1R);
    if (r0 <= 1e-4f || r1 >= r0 * 0.25f) {
        std::fprintf(stderr, "Unexpected RMS on %s: r0=%f r1=%f\n", name, r0, r1);
        std::abort();
    }
}

} // namespace

int main() {
    testMockMultiBusIsolation(44100.0);
    testMockMultiBusIsolation(48000.0);

    testRealModuleMultiBusSmoke(std::make_unique<jujidaw::zp12::Zp12ModuleHost>(), "zp12");
    testRealModuleMultiBusSmoke(std::make_unique<jujidaw::jiant::JiantModuleHost>(), "jiant");
    testRealModuleMultiBusSmoke(std::make_unique<jujidaw::hortator::HortatorModuleHost>(), "hortator");
    return 0;
}
