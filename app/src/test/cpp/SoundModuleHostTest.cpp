// Host unit tests for SoundModuleHost, MidiEventRing, RateAdapter, and FeluccaSynthHost adapter.
#include "FeluccaSynthHost.h"
#include "modules/MidiEventRing.h"
#include "modules/RateAdapter.h"
#include "modules/SoundModuleHost.h"

#include <array>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <new>
#include <thread>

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

void operator delete(void* ptr, std::size_t) noexcept {
    std::free(ptr);
}

void operator delete[](void* ptr) noexcept {
    std::free(ptr);
}

void operator delete[](void* ptr, std::size_t) noexcept {
    std::free(ptr);
}

namespace {

using jujidaw::modules::MidiEventRing;
using jujidaw::modules::MidiPacket;
using jujidaw::modules::RateAdapter;
using jujidaw::modules::SoundModuleHost;

void testMidiEventRingOrderingDropsAndConcurrency() {
    MidiEventRing<8> smallRing;
    // Usable capacity = Capacity - 1 = 7
    for (int i = 0; i < 7; ++i) {
        CHECK(smallRing.push(MidiPacket::noteOn(i % 6, 48 + i, 100, i)));
    }
    CHECK(!smallRing.push(MidiPacket::cc(2, 74, 64, 1)));
    CHECK(smallRing.droppedCount() == 1);

    {
        AllocGuard guard;
        for (int i = 0; i < 7; ++i) {
            MidiPacket pkt{};
            CHECK(smallRing.pop(pkt));
            CHECK(pkt.status == static_cast<uint8_t>(0x90u | (i % 6)));
            CHECK(pkt.d1 == static_cast<uint8_t>(48 + i));
            CHECK(pkt.d2 == 100u);
            CHECK(pkt.trackIndex == static_cast<int8_t>(i));
        }
        MidiPacket empty{};
        CHECK(!smallRing.pop(empty));
        CHECK(smallRing.empty());
    }

    // Packet builders encode channel, clamping, 14-bit bend, PC, and CC120 cleanly.
    const MidiPacket pc = MidiPacket::programChange(19, 130, 3);
    CHECK(pc.status == 0xCFu);
    CHECK(pc.d1 == 127u);
    CHECK(pc.trackIndex == 3);

    const MidiPacket bend = MidiPacket::pitchBend(2, 0x2000, 0);
    CHECK(bend.status == 0xE2u);
    CHECK(bend.d1 == 0x00u);
    CHECK(bend.d2 == 0x40u);

    const MidiPacket panic = MidiPacket::allSoundOff(4, 5);
    CHECK(panic.status == 0xB4u);
    CHECK(panic.d1 == 120u);
    CHECK(panic.d2 == 0u);

    // Multi-producer push -> single audio consumer stress test
    MidiEventRing<256> stressRing;
    constexpr int kPerThread = 200;
    std::atomic<bool> start{false};
    std::atomic<int> pushed{0};

    auto producer = [&](int channel) {
        while (!start.load(std::memory_order_acquire)) {
        }
        for (int i = 0; i < kPerThread; ++i) {
            while (!stressRing.push(MidiPacket::cc(channel, 74, i & 0x7F, channel))) {
                std::this_thread::yield();
            }
            pushed.fetch_add(1, std::memory_order_relaxed);
        }
    };

    std::thread t1(producer, 0);
    std::thread t2(producer, 1);

    std::atomic<int> consumed{0};
    std::thread consumer([&]() {
        AllocGuard guard;
        start.store(true, std::memory_order_release);
        while (consumed.load(std::memory_order_relaxed) < 2 * kPerThread) {
            MidiPacket pkt{};
            if (stressRing.pop(pkt)) {
                consumed.fetch_add(1, std::memory_order_relaxed);
            } else {
                std::this_thread::yield();
            }
        }
    });

    t1.join();
    t2.join();
    consumer.join();
    CHECK(pushed.load() == 2 * kPerThread);
    CHECK(consumed.load() == 2 * kPerThread);
    CHECK(stressRing.droppedCount() == 0);
}

template <std::size_t N>
int countPositiveZeroCrossings(const std::array<float, N>& buf) {
    int crossings = 0;
    for (std::size_t i = 1; i < N; ++i) {
        if (buf[i - 1] <= 0.0f && buf[i] > 0.0f) {
            crossings++;
        }
    }
    return crossings;
}

void testRateAdapterBypassUpsampleDownsampleAndZeroAlloc() {
    // 1. Identity pass-through (44100 -> 44100)
    RateAdapter<64> identity;
    identity.init(44100.0, 44100.0);
    CHECK(!identity.isResampling());
    int srcIdx = 0;
    {
        AllocGuard guard;
        for (int i = 0; i < 128; ++i) {
            float sample = identity.nextSample([&](float* dst, int frames) {
                for (int k = 0; k < frames; ++k) {
                    dst[k] = static_cast<float>(srcIdx++);
                }
            });
            CHECK(std::fabs(sample - static_cast<float>(i)) < 1e-6f);
        }
    }

    // 2. Upsample 44100 -> 48000 Hz preserves 440 Hz sine frequency (0.1 s = 4800 samples => ~44 cycles)
    constexpr double kPi = 3.14159265358979323846;
    RateAdapter<64> upsampler;
    upsampler.init(44100.0, 48000.0);
    CHECK(upsampler.isResampling());
    uint64_t genFrameUp = 0;
    std::array<float, 4800> outUp{};
    {
        AllocGuard guard;
        for (int i = 0; i < 4800; ++i) {
            outUp[static_cast<std::size_t>(i)] = upsampler.nextSample([&](float* dst, int frames) {
                for (int k = 0; k < frames; ++k) {
                    const double t = static_cast<double>(genFrameUp++) / 44100.0;
                    dst[k] = static_cast<float>(std::sin(2.0 * kPi * 440.0 * t));
                }
            });
        }
    }
    const int upCycles = countPositiveZeroCrossings(outUp);
    CHECK(upCycles >= 43 && upCycles <= 45);

    // 3. Downsample 96000 -> 48000 Hz preserves 440 Hz sine frequency (0.1 s = 4800 samples => ~44 cycles)
    RateAdapter<64> downsampler;
    downsampler.init(96000.0, 48000.0);
    CHECK(downsampler.isResampling());
    uint64_t genFrameDown = 0;
    std::array<float, 4800> outDown{};
    {
        AllocGuard guard;
        for (int i = 0; i < 4800; ++i) {
            outDown[static_cast<std::size_t>(i)] = downsampler.nextSample([&](float* dst, int frames) {
                for (int k = 0; k < frames; ++k) {
                    const double t = static_cast<double>(genFrameDown++) / 96000.0;
                    dst[k] = static_cast<float>(std::sin(2.0 * kPi * 440.0 * t));
                }
            });
        }
    }
    const int downCycles = countPositiveZeroCrossings(outDown);
    CHECK(downCycles >= 43 && downCycles <= 45);

    // 4. Invalid / non-finite rates clamp cleanly without NaN
    RateAdapter<32> badRates;
    badRates.init(0.0 / 0.0, -50.0);
    CHECK(badRates.sourceRate() == 44100.0);
    CHECK(badRates.hostRate() == 48000.0);
    float safe = badRates.nextSample([](float* dst, int frames) {
        std::memset(dst, 0, sizeof(float) * static_cast<std::size_t>(frames));
    });
    CHECK(std::isfinite(safe));
}

void testFeluccaThroughSoundModuleHostInterface() {
    jujidaw::felucca::FeluccaSynthHost felucca;
    SoundModuleHost* host = &felucca;

    CHECK(std::strcmp(host->moduleId(), "felucca") == 0);
    host->init(48000.0);

    const uint64_t handle = felucca.acquirePart(3);
    CHECK(handle != 0);
    CHECK(felucca.selectEngine(handle, FE_ENGINE_ANALOG));
    CHECK(felucca.loadPreset(handle, 0));
    CHECK(felucca.setParam(handle, FE_P_ATK, 0.0f));

    float tracks[6]{};
    const uint64_t before = g_forbiddenAllocCount.load(std::memory_order_relaxed);
    double energy3 = 0.0;
    double energyOther = 0.0;

    {
        AllocGuard guard;
        host->prepareForBlock();
        CHECK(host->handlesTrack(3));
        CHECK(!host->handlesTrack(0));
        CHECK(!host->handlesTrack(1));

        host->onMidiFromAudioThread(3, 0x90u, 60u, 127u);
        CHECK(host->needsProcessing());

        for (int i = 0; i < 512; ++i) {
            for (float& x : tracks) x = 0.0f;
            host->processToTracks(tracks, 6);
            energy3 += static_cast<double>(tracks[3]) * tracks[3];
            for (int t = 0; t < 6; ++t) {
                if (t != 3) energyOther += static_cast<double>(tracks[t]) * tracks[t];
            }
        }
        CHECK(energy3 > 0.01);
        CHECK(energyOther == 0.0);

        // MIDI CC 120 (All Sound Off) silences voices cleanly.
        host->onMidiFromAudioThread(3, 0xB0u, 120u, 0u);
        for (float& x : tracks) x = 0.0f;
        host->processToTracks(tracks, 6);
        CHECK(tracks[3] == 0.0f);

        // Trigger again, then requestPanic() clears on next prepareForBlock().
        host->onMidiFromAudioThread(3, 0x90u, 64u, 120u);
        for (int i = 0; i < 128; ++i) {
            for (float& x : tracks) x = 0.0f;
            host->processToTracks(tracks, 6);
        }
        host->requestPanic();
        CHECK(host->needsProcessing());
        host->prepareForBlock();
        for (float& x : tracks) x = 0.0f;
        host->processToTracks(tracks, 6);
        CHECK(tracks[3] == 0.0f);
    }

    const uint64_t after = g_forbiddenAllocCount.load(std::memory_order_relaxed);
    CHECK(after == before);
}

}  // namespace

int main() {
    testMidiEventRingOrderingDropsAndConcurrency();
    testRateAdapterBypassUpsampleDownsampleAndZeroAlloc();
    testFeluccaThroughSoundModuleHostInterface();
    std::printf("sound_module_host_test: %d checks, %d failures (forbidden allocs=%llu)\n",
                g_checks, g_fail,
                static_cast<unsigned long long>(g_forbiddenAllocCount.load()));
    return g_fail == 0 ? 0 : 1;
}
