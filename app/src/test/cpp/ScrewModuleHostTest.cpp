#include "fm1/Fm1WavStream.h"
#include "screw/ScrewModuleHost.h"

#include <array>
#include <atomic>
#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>
#include <thread>
#include <vector>

namespace {

void writeLe16(std::vector<uint8_t>& out, uint16_t v) {
    out.push_back(static_cast<uint8_t>(v & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFFu));
}

void writeLe32(std::vector<uint8_t>& out, uint32_t v) {
    out.push_back(static_cast<uint8_t>(v & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 16) & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 24) & 0xFFu));
}

void writeFileBytes(const char* path, const std::vector<uint8_t>& bytes) {
    std::ofstream out(path, std::ios::binary);
    assert(out.is_open());
    out.write(reinterpret_cast<const char*>(bytes.data()), static_cast<std::streamsize>(bytes.size()));
    assert(out.good());
}

void testStreamWavHardening() {
    // 1. Valid 48 kHz stereo 16-bit WAV resamples cleanly to 22050 Hz mono.
    {
        const char* path = "/tmp/juji_wav_stereo48.wav";
        const uint32_t frames = 480u;
        const uint32_t dataBytes = frames * 4u;
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 36u + dataBytes);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 2u);
        writeLe32(bytes, 48000u);
        writeLe32(bytes, 48000u * 4u);
        writeLe16(bytes, 4u);
        writeLe16(bytes, 16u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, dataBytes);
        for (uint32_t i = 0u; i < frames; ++i) {
            const int16_t s = static_cast<int16_t>(16000.0 * std::sin(2.0 * 3.14159265 * 440.0 * i / 48000.0));
            writeLe16(bytes, static_cast<uint16_t>(s));
            writeLe16(bytes, static_cast<uint16_t>(s));
        }
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(jujidaw::fm1::streamWavToMono22050(path, mono));
        assert(mono.size() >= 215u && mono.size() <= 225u);
        double sumSq = 0.0;
        for (int16_t s : mono) sumSq += static_cast<double>(s) * s;
        assert(sumSq > 1e6);
        std::remove(path);
    }

    // 2. Valid 32-bit IEEE float WAV with NaN and over-range samples decodes cleanly.
    {
        const char* path = "/tmp/juji_wav_float32.wav";
        const float samples[4] = {0.5f, std::numeric_limits<float>::quiet_NaN(), -2.0f, 2.0f};
        const uint32_t dataBytes = sizeof(samples);
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 36u + dataBytes);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 3u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 22050u);
        writeLe32(bytes, 22050u * 4u);
        writeLe16(bytes, 4u);
        writeLe16(bytes, 32u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, dataBytes);
        const uint8_t* raw = reinterpret_cast<const uint8_t*>(samples);
        bytes.insert(bytes.end(), raw, raw + dataBytes);
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(jujidaw::fm1::streamWavToMono22050(path, mono));
        assert(mono.size() == 4u);
        assert(mono[1] == 0);
        assert(mono[2] == -32767);
        assert(mono[3] == 32767);
        std::remove(path);
    }

    // 3. Malformed WAV with channels = 65535 must fail cleanly (no huge allocation).
    {
        const char* path = "/tmp/juji_wav_bad_ch.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 40u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 65535u);
        writeLe32(bytes, 44100u);
        writeLe32(bytes, 44100u * 2u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 16u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 4u);
        writeLe32(bytes, 0u);
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(!jujidaw::fm1::streamWavToMono22050(path, mono));
        std::remove(path);
    }

    // 4. Malformed WAV with chunkSize = 0xFFFFFFFF must fail promptly (no infinite loop).
    {
        const char* path = "/tmp/juji_wav_bad_chunk.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 16u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'J', 'U', 'N', 'K'});
        writeLe32(bytes, 0xFFFFFFFFu);
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(!jujidaw::fm1::streamWavToMono22050(path, mono));
        std::remove(path);
    }

    // 5. Lying data chunk (100 MB claimed on tiny file) clamps to actual bytes without OOM.
    {
        const char* path = "/tmp/juji_wav_lying_data.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 44u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 22050u);
        writeLe32(bytes, 44100u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 16u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 100u * 1024u * 1024u);
        for (int i = 0; i < 8; ++i) writeLe16(bytes, 1000u);
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(jujidaw::fm1::streamWavToMono22050(path, mono));
        assert(mono.size() == 8u);
        std::remove(path);
    }

    // 6. Multi-chunk (> 2 x 4096) linear ramp preserves smooth interpolation across chunk seams.
    {
        const char* path = "/tmp/juji_wav_ramp_seam.wav";
        const uint32_t frames = 10000u;
        const uint32_t dataBytes = frames * 2u;
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 36u + dataBytes);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 44100u);
        writeLe32(bytes, 44100u * 2u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 16u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, dataBytes);
        for (uint32_t i = 0u; i < frames; ++i) {
            const int16_t s = static_cast<int16_t>(-20000 + static_cast<int32_t>(i) * 4);
            writeLe16(bytes, static_cast<uint16_t>(s));
        }
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(jujidaw::fm1::streamWavToMono22050(path, mono));
        assert(mono.size() >= 4990u && mono.size() <= 5010u);
        for (size_t i = 1u; i < mono.size(); ++i) {
            const int32_t diff = static_cast<int32_t>(mono[i]) - static_cast<int32_t>(mono[i - 1u]);
            assert(diff >= 5 && diff <= 11);
        }
        std::remove(path);
    }

    // 7. WAVE_FORMAT_EXTENSIBLE (0xFFFE) 24-bit PCM decodes cleanly.
    {
        const char* path = "/tmp/juji_wav_ext24.wav";
        static const uint8_t kGuidPcm[16] = {
            0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00,
            0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71
        };
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 4u + 48u + 8u + 6u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 40u);
        writeLe16(bytes, 0xFFFEu);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 22050u);
        writeLe32(bytes, 22050u * 3u);
        writeLe16(bytes, 3u);
        writeLe16(bytes, 24u);
        writeLe16(bytes, 22u);
        writeLe16(bytes, 24u);
        writeLe32(bytes, 0x4u);
        bytes.insert(bytes.end(), kGuidPcm, kGuidPcm + 16);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 6u);
        bytes.insert(bytes.end(), {0x00, 0x00, 0x40, 0x00, 0x00, 0xC0});
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(jujidaw::fm1::streamWavToMono22050(path, mono));
        assert(mono.size() == 2u);
        assert(mono[0] > 16000 && mono[1] < -16000);
        std::remove(path);
    }

    // 8. WAVE_FORMAT_EXTENSIBLE with unknown GUID is rejected cleanly.
    {
        const char* path = "/tmp/juji_wav_ext_bad.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 4u + 48u + 8u + 4u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 40u);
        writeLe16(bytes, 0xFFFEu);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 22050u);
        writeLe32(bytes, 44100u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 16u);
        writeLe16(bytes, 22u);
        writeLe16(bytes, 16u);
        writeLe32(bytes, 0x4u);
        for (int i = 0; i < 16; ++i) bytes.push_back(0x99u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 4u);
        writeLe32(bytes, 0u);
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(!jujidaw::fm1::streamWavToMono22050(path, mono));
        std::remove(path);
    }

    // 9. RF64 container with ds64 chunk decodes cleanly.
    {
        const char* path = "/tmp/juji_wav_rf64.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'F', '6', '4'});
        writeLe32(bytes, 0xFFFFFFFFu);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'd', 's', '6', '4'});
        writeLe32(bytes, 28u);
        writeLe32(bytes, 80u); writeLe32(bytes, 0u);   // riffSize
        writeLe32(bytes, 8u);  writeLe32(bytes, 0u);   // dataSize
        writeLe32(bytes, 4u);  writeLe32(bytes, 0u);   // sampleCount
        writeLe32(bytes, 0u);                          // tableLength
        bytes.insert(bytes.end(), {'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 22050u);
        writeLe32(bytes, 44100u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 16u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 0xFFFFFFFFu);
        writeLe16(bytes, 0u);
        writeLe16(bytes, 12000u);
        writeLe16(bytes, static_cast<uint16_t>(-12000));
        writeLe16(bytes, 6000u);
        writeFileBytes(path, bytes);
        std::vector<int16_t> mono;
        assert(jujidaw::fm1::streamWavToMono22050(path, mono));
        assert(mono.size() == 4u);
        assert(mono[1] > 11000 && mono[2] < -11000);
        std::remove(path);
    }
}

}  // namespace

int main() {
    testStreamWavHardening();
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

    // Regression: loading a >10 s full-song sample while MELO mode is active clears melody_mode
    // cleanly so SONG mode renders slice 15 without conflicting state.
    assert(host.loadUserSample(1, fullSongPcm.data(), fullSongPcm.size(), 22050, "FULL SONG 2", /*allowDirectFallback=*/true));
    assert(host.enqueueNoteOn(0, 51, 120));
    host.prepareForBlock();
    double songAfterMeloSumSq = 0.0;
    for (int f = 0; f < 1024; ++f) {
        std::array<float, 2> l{};
        std::array<float, 2> r{};
        host.processToTracksStereo(l.data(), r.data(), 2);
        assert(std::isfinite(l[0]) && std::isfinite(r[0]));
        songAfterMeloSumSq += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
    }
    assert(songAfterMeloSumSq > 1e-4);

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
