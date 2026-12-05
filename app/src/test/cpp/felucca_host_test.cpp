// Host tests for SpscRing and FeluccaSynthHost (including global operator new zero-alloc gate).
#include "FeluccaSynthHost.h"
#include "SpscRing.h"

#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <new>
#include <thread>
#include <vector>

namespace {

thread_local bool g_forbidAllocations = false;
std::atomic<uint64_t> g_forbiddenAllocCount{0};

int g_fail = 0;
int g_checks = 0;

#define CHECK(cond)                                                                              \
    do {                                                                                         \
        g_checks++;                                                                              \
        if (!(cond)) {                                                                           \
            g_fail++;                                                                            \
            std::printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond);                          \
        }                                                                                        \
    } while (0)

struct AllocGuard {
    AllocGuard() { g_forbidAllocations = true; }
    ~AllocGuard() { g_forbidAllocations = false; }
    AllocGuard(const AllocGuard&) = delete;
    AllocGuard& operator=(const AllocGuard&) = delete;
};

}  // namespace

void* operator new(std::size_t size) {
    if (g_forbidAllocations) {
        g_forbiddenAllocCount.fetch_add(1, std::memory_order_relaxed);
    }
    if (size == 0) size = 1;
    void* p = std::malloc(size);
    if (!p) throw std::bad_alloc();
    return p;
}

void* operator new[](std::size_t size) {
    return ::operator new(size);
}

void operator delete(void* ptr) noexcept {
    std::free(ptr);
}

void operator delete[](void* ptr) noexcept {
    std::free(ptr);
}

void operator delete(void* ptr, std::size_t) noexcept {
    std::free(ptr);
}

void operator delete[](void* ptr, std::size_t) noexcept {
    std::free(ptr);
}

namespace {

using jujidaw::felucca::FeluccaSynthHost;
using jujidaw::felucca::SpscRing;

void testSpscRingFifoWrapAndDrops() {
    SpscRing<int, 8> ring;  // usable capacity = 7
    CHECK(ring.empty());
    for (int i = 1; i <= 7; ++i) {
        CHECK(ring.push(i));
    }
    CHECK(!ring.push(8));
    CHECK(ring.droppedCount() == 1);
    CHECK(!ring.empty());

    for (int i = 1; i <= 4; ++i) {
        int val = 0;
        CHECK(ring.pop(val));
        CHECK(val == i);
    }
    for (int i = 8; i <= 11; ++i) {
        CHECK(ring.push(i));  // wraps cleanly
    }
    CHECK(!ring.push(12));
    CHECK(ring.droppedCount() == 2);

    for (int i = 5; i <= 11; ++i) {
        int val = 0;
        CHECK(ring.pop(val));
        CHECK(val == i);
    }
    int extra = 0;
    CHECK(!ring.pop(extra));
    CHECK(ring.empty());
}

void testSpscRingConcurrentStress() {
    constexpr int kCount = 100000;
    SpscRing<int, 256> ring;
    std::atomic<bool> done{false};
    int64_t consumedSum = 0;
    int consumedCount = 0;
    bool orderOk = true;

    std::thread consumer([&]() {
        int expected = 0;
        int val = 0;
        while (!done.load(std::memory_order_acquire) || !ring.empty()) {
            if (ring.pop(val)) {
                if (val != expected) {
                    orderOk = false;
                }
                ++expected;
                consumedSum += val;
                ++consumedCount;
            }
        }
    });

    for (int i = 0; i < kCount; ++i) {
        while (!ring.push(i)) {
            std::this_thread::yield();
        }
    }
    done.store(true, std::memory_order_release);
    consumer.join();

    CHECK(orderOk);
    CHECK(consumedCount == kCount);
    CHECK(consumedSum == static_cast<int64_t>(kCount - 1) * kCount / 2);
}

void renderSamples(FeluccaSynthHost& host, float* trackBufs, int trackCount, int frames) {
    AllocGuard guard;
    for (int i = 0; i < frames; ++i) {
        for (int t = 0; t < trackCount; ++t) {
            trackBufs[t] = 0.0f;
        }
        host.processToTracks(trackBufs, trackCount);
    }
}

double measureSineHz(FeluccaSynthHost& host, uint64_t handle, double sampleRate) {
    host.selectEngine(handle, FE_ENGINE_ANALOG);
    host.setParam(handle, FE_P_E0, 3.0f / 6.0f);  // SIN (index 3 in 0..6)
    host.setParam(handle, FE_P_E1, 0.0f);         // no detune
    host.setParam(handle, FE_P_E3, 0.0f);         // no noise
    host.setParam(handle, FE_P_E4, 1.0f);         // filter fully open
    host.setParam(handle, FE_P_E5, 0.0f);         // no resonance
    host.setParam(handle, FE_P_E6, 0.0f);         // no drive
    host.setParam(handle, FE_P_ATK, 0.0f);
    host.setParam(handle, FE_P_SUS, 1.0f);
    host.noteOn(handle, 69, 127);                 // A4 = 440 Hz

    float tracks[4]{};
    // Settle 512 samples
    renderSamples(host, tracks, 4, 512);

    const int frames = static_cast<int>(sampleRate);
    int crossings = 0;
    float prev = 0.0f;
    {
        AllocGuard guard;
        for (int i = 0; i < frames; ++i) {
            tracks[0] = 0.0f;
            host.processToTracks(tracks, 4);
            if (prev <= 0.0f && tracks[0] > 0.0f) {
                ++crossings;
            }
            prev = tracks[0];
        }
    }
    return static_cast<double>(crossings) * sampleRate / static_cast<double>(frames);
}

void testRateSelectionAndResamplerPitch() {
    const double nativeRates[] = {44100.0, 48000.0, 96000.0};
    for (double rate : nativeRates) {
        FeluccaSynthHost host;
        host.init(rate);
        CHECK(!host.isResampling());
        CHECK(host.getBankSampleRate() == static_cast<int32_t>(rate));
        uint64_t h = host.acquirePart(0);
        CHECK(h != 0);
        double hz = measureSineHz(host, h, rate);
        CHECK(hz > 440.0 * 0.99 && hz < 440.0 * 1.01);
    }

    const double oddRates[] = {32000.0, 88200.0};
    for (double rate : oddRates) {
        FeluccaSynthHost host;
        host.init(rate);
        CHECK(host.isResampling());
        CHECK(host.getBankSampleRate() == 48000);
        uint64_t h = host.acquirePart(0);
        CHECK(h != 0);
        double hz = measureSineHz(host, h, rate);
        CHECK(hz > 440.0 * 0.985 && hz < 440.0 * 1.015);
    }
}

void testLeasePoolAndStaleHandles() {
    FeluccaSynthHost host;
    host.init(48000.0);
    CHECK(!host.needsProcessing());

    uint64_t handles[FE_NPART]{};
    for (int i = 0; i < FE_NPART; ++i) {
        handles[i] = host.acquirePart(i);
        CHECK(handles[i] != 0);
    }
    CHECK(host.getActivePartCount() == FE_NPART);
    CHECK(host.needsProcessing());
    CHECK(host.acquirePart(0) == 0);   // pool exhausted
    CHECK(host.acquirePart(-1) == 0);  // invalid track
    CHECK(host.acquirePart(FeluccaSynthHost::kMaxTracks) == 0);

    host.releasePart(handles[2]);
    CHECK(host.getActivePartCount() == FE_NPART - 1);
    // Stale handle operations must fail cleanly without touching the re-leased slot.
    CHECK(!host.selectEngine(handles[2], FE_ENGINE_WHEEL));
    CHECK(!host.noteOn(handles[2], 60, 100));
    CHECK(!host.setParam(handles[2], FE_P_E0, 0.5f));
    CHECK(!host.bindTrack(handles[2], 3));

    uint64_t reacquired = host.acquirePart(5);
    CHECK(reacquired != 0);
    CHECK(reacquired != handles[2]);  // generation incremented
    CHECK(!host.noteOn(handles[2], 60, 100));
    CHECK(host.noteOn(reacquired, 60, 100));
}

void testCommandAndParamOrdering() {
    FeluccaSynthHost host;
    host.init(48000.0);
    uint64_t h = host.acquirePart(1);
    CHECK(h != 0);

    // NaN / Inf param setters must be rejected cleanly.
    CHECK(!host.setParam(h, FE_P_E4, NAN));
    CHECK(!host.setParam(h, FE_P_E4, INFINITY));
    CHECK(!host.setParam(h, FE_P_COUNT, 0.5f));

    // Set param BEFORE loadPreset, then loadPreset, then set another param, then noteOn.
    // Earlier dirty param must not overwrite the loaded preset; later param must win.
    CHECK(host.selectEngine(h, FE_ENGINE_ANALOG));
    CHECK(host.setParam(h, FE_P_E4, 0.0f));  // dark cutoff before preset
    CHECK(host.loadPreset(h, 0));            // SAW LEAD (CUT is open)
    CHECK(host.setParam(h, FE_P_ATK, 0.0f));
    CHECK(host.noteOn(h, 48, 127));

    float tracks[4]{};
    double energy = 0.0;
    {
        AllocGuard guard;
        for (int i = 0; i < 1024; ++i) {
            for (float& x : tracks) x = 0.0f;
            host.processToTracks(tracks, 4);
            CHECK(tracks[0] == 0.0f);
            CHECK(tracks[2] == 0.0f);
            CHECK(tracks[3] == 0.0f);
            energy += static_cast<double>(tracks[1]) * tracks[1];
        }
    }
    CHECK(energy > 0.01);
}

void testEngineSwitchFadeSmoothness() {
    FeluccaSynthHost host;
    host.init(48000.0);
    uint64_t h = host.acquirePart(0);
    host.selectEngine(h, FE_ENGINE_PHASE);
    host.loadPreset(h, 0);
    host.setParam(h, FE_P_ATK, 0.0f);
    host.noteOn(h, 48, 127);

    float tracks[2]{};
    float lastSample = 0.0f;
    // Render until we capture a strong non-zero sample.
    for (int i = 0; i < 512; ++i) {
        tracks[0] = 0.0f;
        host.processToTracks(tracks, 2);
        lastSample = tracks[0];
        if (std::fabs(lastSample) > 0.05f) {
            break;
        }
    }
    CHECK(std::fabs(lastSample) > 0.05f);

    // Live switch while sounding: first output sample must fade smoothly from lastSample, not snap to 0.
    CHECK(host.selectEngine(h, FE_ENGINE_NOISE));
    {
        AllocGuard guard;
        tracks[0] = 0.0f;
        host.processToTracks(tracks, 2);
    }
    CHECK(std::fabs(tracks[0] - lastSample) < std::fabs(lastSample) * 0.2f);
}

void testStreamRestartPreservesLeasesAndPatches() {
    FeluccaSynthHost host;
    host.init(48000.0);
    uint64_t h = host.acquirePart(2);
    host.selectEngine(h, FE_ENGINE_TRIO);
    host.loadPreset(h, 0);
    host.setParam(h, FE_P_ATK, 0.0f);

    // Restart stream at 96 kHz
    host.init(96000.0);
    CHECK(host.getActivePartCount() == 1);
    CHECK(host.noteOn(h, 52, 127));

    float tracks[4]{};
    double energy = 0.0;
    {
        AllocGuard guard;
        for (int i = 0; i < 1024; ++i) {
            for (float& x : tracks) x = 0.0f;
            host.processToTracks(tracks, 4);
            energy += static_cast<double>(tracks[2]) * tracks[2];
        }
    }
    CHECK(energy > 0.01);
}

void testZeroAllocationsOnAudioThreadPaths() {
    FeluccaSynthHost host;
    host.init(48000.0);
    uint64_t h = host.acquirePart(0);
    host.selectEngine(h, FE_ENGINE_WHEEL);
    host.loadPreset(h, 0);

    float tracks[4]{};
    const uint64_t before = g_forbiddenAllocCount.load(std::memory_order_relaxed);
    {
        AllocGuard guard;
        host.noteOnFromAudioThread(0, 60, 127, 0);
        for (int i = 0; i < 256; ++i) {
            for (float& x : tracks) x = 0.0f;
            host.processToTracks(tracks, 4);
        }
        host.noteOffFromAudioThread(0, 60);
        for (int i = 0; i < 256; ++i) {
            for (float& x : tracks) x = 0.0f;
            host.processToTracks(tracks, 4);
        }
        host.panic();
        host.processToTracks(tracks, 4);
    }
    const uint64_t after = g_forbiddenAllocCount.load(std::memory_order_relaxed);
    CHECK(after == before);
}

void testAudioPartForTrackLookupAndRebind() {
    FeluccaSynthHost host;
    host.init(48000.0);
    CHECK(host.audioPartForTrack(-1) == -1);
    CHECK(host.audioPartForTrack(0) == -1);
    CHECK(host.audioPartForTrack(FeluccaSynthHost::kMaxTracks) == -1);

    uint64_t h0 = host.acquirePart(2);
    uint64_t h1 = host.acquirePart(5);
    CHECK(h0 != 0 && h1 != 0);

    {
        AllocGuard guard;
        host.prepareForBlock();
        CHECK(host.audioPartForTrack(2) == 0);
        CHECK(host.audioPartForTrack(5) == 1);
        CHECK(host.audioPartForTrack(0) == -1);
    }

    // Rebinding part 0 from track 2 -> track 7 clears track 2 cleanly.
    CHECK(host.bindTrack(h0, 7));
    {
        AllocGuard guard;
        host.prepareForBlock();
        CHECK(host.audioPartForTrack(2) == -1);
        CHECK(host.audioPartForTrack(7) == 0);
        CHECK(host.audioPartForTrack(5) == 1);

        // Trigger audio-thread note on track 7 and verify it sounds on track 7 only.
        host.noteOnFromAudioThread(0, 60, 127, 7);
        float tracks[8]{};
        double e7 = 0.0;
        double eOther = 0.0;
        for (int i = 0; i < 256; ++i) {
            for (float& x : tracks) x = 0.0f;
            host.processToTracks(tracks, 8);
            e7 += static_cast<double>(tracks[7]) * tracks[7];
            for (int t = 0; t < 8; ++t) {
                if (t != 7) eOther += static_cast<double>(tracks[t]) * tracks[t];
            }
        }
        CHECK(e7 > 0.01);
        CHECK(eOther == 0.0);
    }

    // Stream restart preserves trackToPart_ mapping.
    host.init(44100.0);
    CHECK(host.audioPartForTrack(7) == 0);
    CHECK(host.audioPartForTrack(5) == 1);

    // Releasing part clears its track mapping.
    host.releasePart(h0);
    host.prepareForBlock();
    CHECK(host.audioPartForTrack(7) == -1);
    CHECK(host.audioPartForTrack(5) == 1);

    // Panic preserves remaining active track mappings.
    host.panic();
    host.prepareForBlock();
    CHECK(host.audioPartForTrack(5) == 1);
}

void testDetachedPartAndOutputGain() {
    FeluccaSynthHost host;
    host.init(48000.0);

    // Track 1 already holds a track-bound part (e.g. a sequencer track).
    uint64_t trackPart = host.acquirePart(1);
    CHECK(trackPart != 0);
    host.prepareForBlock();
    CHECK(host.audioPartForTrack(1) == 0);

    // Two detached synth pads route to Mixer Row 2 (outputTrack = 1) without
    // clobbering trackToPart_[1] or acquiring each other's slot.
    uint64_t padPartA = host.acquireDetachedPart(1);
    uint64_t padPartB = host.acquireDetachedPart(1);
    CHECK(padPartA != 0 && padPartB != 0 && padPartA != padPartB);

    int partIdxA = host.partIndexForHandle(padPartA);
    int partIdxB = host.partIndexForHandle(padPartB);
    CHECK(partIdxA == 1);
    CHECK(partIdxB == 2);

    host.prepareForBlock();
    CHECK(host.audioPartForTrack(1) == 0);

    CHECK(host.selectEngine(padPartA, FE_ENGINE_ANALOG));
    CHECK(host.loadPreset(padPartA, 0));
    CHECK(host.setParam(padPartA, FE_P_ATK, 0.0f));
    CHECK(host.setPartOutputGain(padPartA, 1.0f));

    CHECK(host.noteOnPart(partIdxA, 60, 127));
    float tracks[4]{};
    double fullEnergy = 0.0;
    {
        AllocGuard guard;
        for (int i = 0; i < 512; ++i) {
            for (float& x : tracks) x = 0.0f;
            host.processToTracks(tracks, 4);
            CHECK(tracks[0] == 0.0f);
            CHECK(tracks[2] == 0.0f);
            fullEnergy += static_cast<double>(tracks[1]) * tracks[1];
        }
    }
    CHECK(fullEnergy > 0.01);

    // Zeroing output gain mutes live output on that detached part cleanly.
    CHECK(host.setPartOutputGain(padPartA, 0.0f));
    double mutedEnergy = 0.0;
    {
        AllocGuard guard;
        for (int i = 0; i < 256; ++i) {
            for (float& x : tracks) x = 0.0f;
            host.processToTracks(tracks, 4);
            mutedEnergy += static_cast<double>(tracks[1]) * tracks[1];
        }
    }
    CHECK(mutedEnergy == 0.0);
    CHECK(host.noteOffPart(partIdxA, 60));

    // Panic before drain must preserve detached trackBound == false and track-bound routing.
    uint64_t padPartC = host.acquireDetachedPart(1);
    CHECK(padPartC != 0);
    const int partIdxC = host.partIndexForHandle(padPartC);
    host.panic();
    host.prepareForBlock();
    CHECK(host.audioPartForTrack(1) == 0);

    // Audio-thread note on detached pad with another clip trackIndex keeps fixed outputTrack == 1.
    CHECK(host.selectEngine(padPartC, FE_ENGINE_ANALOG));
    CHECK(host.loadPreset(padPartC, 0));
    CHECK(host.setParam(padPartC, FE_P_ATK, 0.0f));
    CHECK(host.setPartOutputGain(padPartC, 1.0f));
    host.prepareForBlock();
    host.noteOnFromAudioThread(partIdxC, 60, 127, 3);
    double padCEnergy = 0.0;
    double track3Energy = 0.0;
    for (int i = 0; i < 256; ++i) {
        for (float& x : tracks) x = 0.0f;
        host.processToTracks(tracks, 4);
        padCEnergy += static_cast<double>(tracks[1]) * tracks[1];
        track3Energy += static_cast<double>(tracks[3]) * tracks[3];
    }
    CHECK(padCEnergy > 0.01);
    CHECK(track3Energy == 0.0);

    // Releasing detached parts preserves track-bound part on track 1, and released part rejects resurrection.
    host.releasePart(padPartA);
    host.releasePart(padPartB);
    host.releasePart(padPartC);
    host.prepareForBlock();
    CHECK(host.audioPartForTrack(1) == 0);
    CHECK(host.partIndexForHandle(padPartA) == -1);
    host.noteOnFromAudioThread(partIdxC, 64, 127, 2);
    double staleEnergy = 0.0;
    for (int i = 0; i < 128; ++i) {
        for (float& x : tracks) x = 0.0f;
        host.processToTracks(tracks, 4);
        staleEnergy += static_cast<double>(tracks[2]) * tracks[2] + static_cast<double>(tracks[1]) * tracks[1];
    }
    CHECK(staleEnergy == 0.0);
}

}  // namespace

int main() {
    testSpscRingFifoWrapAndDrops();
    testSpscRingConcurrentStress();
    testRateSelectionAndResamplerPitch();
    testLeasePoolAndStaleHandles();
    testCommandAndParamOrdering();
    testEngineSwitchFadeSmoothness();
    testStreamRestartPreservesLeasesAndPatches();
    testZeroAllocationsOnAudioThreadPaths();
    testAudioPartForTrackLookupAndRebind();
    testDetachedPartAndOutputGain();
    std::printf("felucca_host_test: %d checks, %d failures (forbidden allocs=%llu)\n",
                g_checks, g_fail,
                static_cast<unsigned long long>(g_forbiddenAllocCount.load()));
    return g_fail == 0 ? 0 : 1;
}
