#include "screw/ScrewModuleHost.h"

#include <array>
#include <atomic>
#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <thread>
#include <vector>

int main() {
    jujidaw::screw::ScrewModuleHost host;
    host.updateHostSampleRate(48000.0);
    assert(host.ensureBooted());
    host.setScreenActive(true);
    assert(host.attachTrack(0, 0));
    host.prepareForBlock();

    // 16 Chopped & Screwed starter patterns
    assert(host.presetCount() == 16);

    // Trigger slice 1 and render audio
    assert(host.enqueueNoteOn(0, 36, 118));
    host.prepareForBlock();

    double sumSq = 0.0;
    for (int f = 0; f < 1024; ++f) {
        std::array<float, 2> l{};
        std::array<float, 2> r{};
        host.processToTracksStereo(l.data(), r.data(), 2);
        assert(std::isfinite(l[0]) && std::isfinite(r[0]));
        sumSq += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
    }
    assert(sumSq > 1e-4);

    // Screen has non-zero Houston Purple Tape pixels
    std::array<uint32_t, 240 * 240> screen{};
    assert(host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u) > 0u);
    bool anyNonZero = false;
    for (uint32_t px : screen) {
        if ((px & 0x00FFFFFFu) != 0u) { anyNonZero = true; break; }
    }
    assert(anyNonZero);

    // Upload custom user PCM sample and trigger playback
    std::vector<int16_t> userPcm(22050);
    for (size_t i = 0; i < userPcm.size(); ++i) {
        userPcm[i] = static_cast<int16_t>(20000.0 * std::sin(2.0 * 3.14159265 * 220.0 * static_cast<double>(i) / 44100.0));
    }
    assert(host.loadUserSample(0, userPcm.data(), userPcm.size(), 44100, "USER CHOP", /*allowDirectFallback=*/true));
    // Upload full-song (> 10s) PCM sample into USER 2 (slot 1) and verify playback
    std::vector<int16_t> fullSongPcm(330750);
    for (size_t i = 0; i < fullSongPcm.size(); ++i) {
        fullSongPcm[i] = static_cast<int16_t>(18000.0 * std::sin(2.0 * 3.14159265 * 110.0 * static_cast<double>(i) / 22050.0));
    }
    assert(host.loadUserSample(1, fullSongPcm.data(), fullSongPcm.size(), 22050, "FULL SONG", /*allowDirectFallback=*/true));
    assert(host.enqueueNoteOn(0, 36, 120));
    host.prepareForBlock();

    double userSumSq = 0.0;
    for (int f = 0; f < 1024; ++f) {
        std::array<float, 2> l{};
        std::array<float, 2> r{};
        host.processToTracksStereo(l.data(), r.data(), 2);
        assert(std::isfinite(l[0]) && std::isfinite(r[0]));
        userSumSq += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
    }
    assert(userSumSq > 1e-4);

    // Regression: switching away from USER 2 (330,750 frames > 65,536) via EN_ALGO (role 1)
    // to factory bank 0 and back to USER 2 (bank 13) must keep g_active_pcm pointing at the
    // external buffer (no OOB into g_user[1].pcm under ASan).
    auto pumpFrames = [&](int frames) {
        host.prepareForBlock();
        for (int f = 0; f < frames; ++f) {
            std::array<float, 2> l{};
            std::array<float, 2> r{};
            host.processToTracksStereo(l.data(), r.data(), 2);
            assert(std::isfinite(l[0]) && std::isfinite(r[0]));
        }
    };
    assert(host.enqueueEncoder(1, -13));
    pumpFrames(128);
    assert(host.enqueueEncoder(1, 13));
    pumpFrames(128);
    assert(host.enqueueNoteOn(0, 51, 120)); // slice 15 reads well past frame 65,536
    host.prepareForBlock();
    double user2SwitchSumSq = 0.0;
    for (int f = 0; f < 1024; ++f) {
        std::array<float, 2> l{};
        std::array<float, 2> r{};
        host.processToTracksStereo(l.data(), r.data(), 2);
        assert(std::isfinite(l[0]) && std::isfinite(r[0]));
        user2SwitchSumSq += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
    }
    assert(user2SwitchSumSq > 1e-4);

    // Switch to MELO mode (CC 22 = 64), trigger pitched note (+7st) + 808 hit
    assert(host.enqueueControlChange(0, 22, 64));
    assert(host.enqueueNoteOn(0, 43, 120));
    assert(host.enqueueNoteOn(0, 60, 120));
    host.prepareForBlock();
    double meloSumSq = 0.0;
    for (int f = 0; f < 1024; ++f) {
        std::array<float, 2> l{};
        std::array<float, 2> r{};
        host.processToTracksStereo(l.data(), r.data(), 2);
        assert(std::isfinite(l[0]) && std::isfinite(r[0]));
        meloSumSq += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
    }
    assert(meloSumSq > 1e-4);

    // Bounds checks on loadUserSample API
    assert(!host.loadUserSample(0, userPcm.data(), 0u, 22050, "EMPTY", /*allowDirectFallback=*/true));
    assert(!host.loadUserSample(0, userPcm.data(), jujidaw::fm1::Fm1ModuleHost::kMaxUserSampleFrames + 1u, 22050, "BIG", /*allowDirectFallback=*/true));
    assert(!host.loadUserSample(2, userPcm.data(), userPcm.size(), 22050, "BAD SLOT", /*allowDirectFallback=*/true));

    // Real threaded SAMPLE_LOAD_READY audio-thread handoff (allowDirectFallback = false)
    {
        std::vector<int16_t> handoffPcm(22050);
        for (size_t i = 0; i < handoffPcm.size(); ++i) {
            handoffPcm[i] = static_cast<int16_t>(
                22000.0 * std::sin(2.0 * 3.14159265 * 330.0 * static_cast<double>(i) / 22050.0));
        }
        std::atomic<bool> stopPump{false};
        std::thread audioPump([&]() {
            while (!stopPump.load(std::memory_order_acquire)) {
                host.prepareForBlock();
                for (int f = 0; f < 64; ++f) {
                    std::array<float, 2> l{};
                    std::array<float, 2> r{};
                    host.processToTracksStereo(l.data(), r.data(), 2);
                    assert(std::isfinite(l[0]) && std::isfinite(r[0]));
                }
                std::this_thread::sleep_for(std::chrono::microseconds(200));
            }
        });
        const bool loaded = host.loadUserSample(
            0, handoffPcm.data(), handoffPcm.size(), 22050, "HANDOFF", /*allowDirectFallback=*/false);
        stopPump.store(true, std::memory_order_release);
        audioPump.join();
        assert(loaded);

        // Verify audio plays after handoff
        assert(host.enqueueNoteOn(0, 36, 120));
        host.prepareForBlock();
        double handoffSumSq = 0.0;
        for (int f = 0; f < 1024; ++f) {
            std::array<float, 2> l{};
            std::array<float, 2> r{};
            host.processToTracksStereo(l.data(), r.data(), 2);
            assert(std::isfinite(l[0]) && std::isfinite(r[0]));
            handoffSumSq += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
        }
        assert(handoffSumSq > 1e-4);

        // Verify switching away to factory bank 0 and back to USER 1 (bank 12) via EN_ALGO
        // preserves the external buffer.
        assert(host.enqueueEncoder(1, -12));
        pumpFrames(128);
        assert(host.enqueueEncoder(1, 12));
        pumpFrames(128);
        assert(host.enqueueNoteOn(0, 36, 120));
        host.prepareForBlock();
        double restoredSumSq = 0.0;
        for (int f = 0; f < 1024; ++f) {
            std::array<float, 2> l{};
            std::array<float, 2> r{};
            host.processToTracksStereo(l.data(), r.data(), 2);
            assert(std::isfinite(l[0]) && std::isfinite(r[0]));
            restoredSumSq += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
        }
        assert(restoredSumSq > 1e-4);
    }

    // State save/load round-trip
    std::vector<uint8_t> saved;
    assert(host.saveBinaryState(saved, true));
    assert(!saved.empty());
    assert(host.loadBinaryState(saved.data(), saved.size(), true));
    return 0;
}
