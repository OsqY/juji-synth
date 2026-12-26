#include "AudioClipPlayer.h"
#include "WavWriter.h"
#include <cstdio>
#include <fstream>
#include <limits>
#include "Envelope.h"
#include "Filter.h"
#include "MasterBus.h"
#include "MixerChannel.h"
#include "SampleBuffer.h"
#include "SamplerVoice.h"
#include "SynthInstrument.h"
#include "SynthParams.h"
#include "SynthVoice.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iostream>
#include <memory>
#include <vector>

#define REQUIRE(cond) \
    do { \
        if (!(cond)) { \
            std::fprintf(stderr, "REQUIRE failed at line %d: %s\n", __LINE__, #cond); \
            std::abort(); \
        } \
    } while (0)

namespace {

// Helper to write a minimal 40-byte WAVEFORMATEXTENSIBLE PCM or IEEE float WAV file.
bool writeExtensibleWav(const char* path, bool ieeeFloat, int sampleRate, const std::vector<float>& monoSamples) {
    std::ofstream out(path, std::ios::binary);
    if (!out.is_open()) return false;

    const uint16_t bps = ieeeFloat ? 32 : 16;
    const uint16_t blockAlign = bps / 8;
    const uint32_t dataSize = static_cast<uint32_t>(monoSamples.size()) * blockAlign;
    const uint32_t fmtSize = 40;
    const uint32_t riffSize = 4 + (8 + fmtSize) + (8 + dataSize);

    auto writeU32 = [&](uint32_t v) { out.write(reinterpret_cast<const char*>(&v), 4); };
    auto writeU16 = [&](uint16_t v) { out.write(reinterpret_cast<const char*>(&v), 2); };

    out.write("RIFF", 4);
    writeU32(riffSize);
    out.write("WAVE", 4);

    out.write("fmt ", 4);
    writeU32(fmtSize);
    writeU16(0xFFFE); // WAVE_FORMAT_EXTENSIBLE
    writeU16(1);      // mono
    writeU32(static_cast<uint32_t>(sampleRate));
    writeU32(static_cast<uint32_t>(sampleRate) * blockAlign);
    writeU16(blockAlign);
    writeU16(bps);
    writeU16(22); // cbSize
    writeU16(bps); // wValidBitsPerSample
    writeU32(4); // SPEAKER_FRONT_CENTER
    const uint8_t guidPcm[16] = {
        0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00,
        0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71
    };
    const uint8_t guidFloat[16] = {
        0x03, 0x00, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00,
        0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71
    };
    out.write(reinterpret_cast<const char*>(ieeeFloat ? guidFloat : guidPcm), 16);

    out.write("data", 4);
    writeU32(dataSize);
    for (float s : monoSamples) {
        if (ieeeFloat) {
            out.write(reinterpret_cast<const char*>(&s), 4);
        } else {
            int16_t pcm = static_cast<int16_t>(std::clamp(s, -1.0f, 1.0f) * 32767.0f);
            out.write(reinterpret_cast<const char*>(&pcm), 2);
        }
    }
    return true;
}

void testZeroOscNoiseDrumDecaysToSilenceAndFilters() {
    SynthInstrument inst;
    inst.init(48000.0);

    // Closed Hi-Hat style patch: osc1Level=0, osc2Level=0, noise=1.0, HPF, sustain=0
    SynthParams p{};
    p.oscillators.osc1.level = 0.0f;
    p.oscillators.osc2.level = 0.0f;
    p.oscillators.osc1.waveform = 0;
    p.oscillators.osc2.waveform = 0;
    p.oscillators.noiseLevel = 1.0f;
    p.filter.mode = 1; // HPF
    p.filter.cutoff = 0.78f;
    p.filter.resonance = 0.1f;
    p.envelopes.attack = 0.0f;
    p.envelopes.decay = 0.03f;
    p.envelopes.sustain = 0.0f;
    p.envelopes.release = 0.02f;
    p.effects.bypass = true;
    p.master.volume = 0.7f;
    inst.setParams(p);

    inst.noteOn(60, 100);
    // Warm up attack and decay; confirm early energy is non-zero, then settles to zero while STILL held.
    double earlyEnergy = 0.0;
    std::array<float, 16> out{};
    for (int i = 0; i < 4000; ++i) {
        out.fill(0.0f);
        inst.processToTracks(out.data(), 16);
        REQUIRE(std::isfinite(out[0]));
        if (i >= 100 && i < 600) {
            earlyEnergy += out[0] * out[0];
        }
    }
    REQUIRE(earlyEnergy > 1e-4);

    // After 1 second held (48000 samples) with sustain=0, both tone and noise must be silent.
    double lateEnergy = 0.0;
    for (int i = 0; i < 48000; ++i) {
        out.fill(0.0f);
        inst.processToTracks(out.data(), 16);
        if (i >= 47000) {
            lateEnergy += out[0] * out[0];
        }
    }
    REQUIRE(lateEnergy < 1e-6);

    // Also confirm a zero-oscillator low-pass filtered voice at cutoff=0.0 attenuates noise heavily.
    SynthParams lpfNoise = p;
    lpfNoise.filter.mode = 0; // LPF
    lpfNoise.filter.cutoff = 0.0f;
    lpfNoise.envelopes.sustain = 1.0f;
    lpfNoise.envelopes.decay = 0.2f;
    inst.setParams(lpfNoise);
    inst.noteOn(64, 127);

    double lpEnergy = 0.0;
    for (int i = 0; i < 2000; ++i) {
        out.fill(0.0f);
        inst.processToTracks(out.data(), 16);
        if (i >= 1000) lpEnergy += out[0] * out[0];
    }
    double lpRms = std::sqrt(lpEnergy / 1000.0);
    // Fully open cutoff vs closed LPF: closed LPF noise RMS must be heavily attenuated (< 0.05)
    REQUIRE(lpRms < 0.05);
}

void testOsc1LevelZeroRespectsOsc2Only() {
    SynthVoice v;
    v.init(48000.0);
    v.setOsc1Waveform(1); // square
    v.setOsc2Waveform(3); // sine
    v.setOsc1Level(0.0f);
    v.setOsc2Level(0.0f);
    v.setFilterCutoff(1.0f);
    v.setFilterMode(0);
    v.setAmpEnvelope(0.0f, 0.2f, 1.0f, 0.2f);
    v.noteOn(60, 127);

    double energy = 0.0;
    for (int i = 0; i < 512; ++i) {
        float s = v.process();
        energy += s * s;
    }
    REQUIRE(energy < 1e-9);
}

void testFilterEnvAmountModulatesCutoff() {
    SynthVoice lowEnv;
    lowEnv.init(48000.0);
    lowEnv.setOsc1Waveform(0); // saw
    lowEnv.setOsc1Level(1.0f);
    lowEnv.setOsc2Level(0.0f);
    lowEnv.setOscMix(0.0f);
    lowEnv.setFilterCutoff(0.05f);
    lowEnv.setFilterResonance(0.1f);
    lowEnv.setFilterEnvAmount(0.0f);
    lowEnv.setFilterEnvelope(0.0f, 0.5f, 1.0f, 0.2f);
    lowEnv.setAmpEnvelope(0.0f, 0.5f, 1.0f, 0.2f);
    lowEnv.noteOn(60, 127);

    SynthVoice highEnv;
    highEnv.init(48000.0);
    highEnv.setOsc1Waveform(0); // saw
    highEnv.setOsc1Level(1.0f);
    highEnv.setOsc2Level(0.0f);
    highEnv.setOscMix(0.0f);
    highEnv.setFilterCutoff(0.05f);
    highEnv.setFilterResonance(0.1f);
    highEnv.setFilterEnvAmount(0.85f);
    highEnv.setFilterEnvelope(0.0f, 0.5f, 1.0f, 0.2f);
    highEnv.setAmpEnvelope(0.0f, 0.5f, 1.0f, 0.2f);
    highEnv.noteOn(60, 127);

    double energyNoEnv = 0.0;
    double energyWithEnv = 0.0;
    for (int i = 0; i < 1024; ++i) {
        float s0 = lowEnv.process();
        float s1 = highEnv.process();
        energyNoEnv += s0 * s0;
        energyWithEnv += s1 * s1;
    }
    REQUIRE(energyWithEnv > energyNoEnv * 2.0);
}

void testSamplerVoiceOneShotAndFullSustain() {
    std::vector<float> bufData(48000, 0.8f); // 1 second DC 0.8f
    auto buf = std::make_shared<SampleBuffer>(bufData, 48000, 1);

    SamplerVoice v;
    v.init(48000.0);
    v.oneShot = true;
    v.volume = 1.0f;
    v.attack = 0.0f;
    v.release = 0.0f;
    v.start(buf.get(), 0, 127);

    // Release key immediately; one-shot must keep playing past frame 20000 at -6 dB headroom (~0.4f).
    v.stop();
    for (int i = 0; i < 20000; ++i) {
        float out = v.process();
        if (i == 19999) {
            REQUIRE(v.isActive());
            REQUIRE(std::abs(out - 0.4f) < 0.02f);
        }
    }

    // Gated sample (oneShot = false) must obey stop() and turn idle.
    SamplerVoice gated;
    gated.init(48000.0);
    gated.oneShot = false;
    gated.volume = 1.0f;
    gated.attack = 0.0f;
    gated.release = 0.0f;
    gated.start(buf.get(), 0, 127);
    for (int i = 0; i < 100; ++i) gated.process();
    gated.stop();
    for (int i = 0; i < 200; ++i) gated.process();
    REQUIRE(!gated.isActive());
}

void testExtensibleWavLoadsWithoutOvershoot() {
    const char* pcmPath = "/tmp/juji_extensible_pcm_test.wav";
    std::vector<float> expected = {0.25f, -0.5f, 0.75f, -0.25f};
    REQUIRE(writeExtensibleWav(pcmPath, false, 48000, expected));

    SampleBuffer buf;
    REQUIRE(buf.loadFromWav(pcmPath));
    REQUIRE(buf.getSampleRate() == 48000);
    REQUIRE(buf.getChannels() == 1);
    REQUIRE(buf.getNumFrames() == 4);
    REQUIRE(std::abs(buf.getSample(0, 0) - 0.25f) < 0.002f);
    REQUIRE(std::abs(buf.getSample(2, 0) - 0.75f) < 0.002f);
    std::remove(pcmPath);
}

void testMixerPostFaderSendsAndUnityPanAndSoftLimiter() {
    MixerChannel ch;
    ch.init(48000.0);
    ch.setFader(-60.0f); // -inf dB
    ch.setPan(0.0f);
    ch.setSendA(0.8f);
    ch.setSendB(0.5f);

    float sendA = 1.0f;
    float sendB = 1.0f;
    float out = ch.processInput(0.9f, sendA, sendB);
    REQUIRE(std::abs(out) < 1e-6f);
    REQUIRE(std::abs(sendA) < 1e-6f);
    REQUIRE(std::abs(sendB) < 1e-6f);

    // At 0 dB center pan, mono path must deliver 1.0 unity gain (not -3 dB pan-law drop)
    ch.setFader(0.0f);
    ch.setPan(0.0f);
    out = ch.processInput(0.5f, sendA, sendB);
    REQUIRE(std::abs(out - 0.5f) < 0.01f);
    REQUIRE(std::abs(sendA - 0.4f) < 0.01f);
    REQUIRE(std::abs(sendB - 0.25f) < 0.01f);

    // MasterBus soft limiter stays transparent below 0.90 (-1 dBFS) and preserves monotonic ordering above threshold.
    MasterBus master;
    master.init(48000.0);
    master.setFader(0.0f);
    float linearOut = master.process(0.85f);
    REQUIRE(std::abs(linearOut - 0.85f) < 1e-5f);
    float lim1 = master.process(1.0f);
    float lim2 = master.process(2.0f);
    REQUIRE(lim1 > 0.90f && lim1 < 0.99f);
    REQUIRE(lim2 > lim1 && lim2 <= 0.99f);
}

void testSamplerAndAudioClipHeadroomParity() {
    std::vector<float> bufData(4096, 0.8f);
    auto buf = std::make_shared<SampleBuffer>(bufData, 48000, 1);

    SamplerVoice sampler;
    sampler.init(48000.0);
    sampler.volume = 1.0f;
    sampler.attack = 0.0f;
    sampler.release = 0.0f;
    sampler.start(buf.get(), 0, 200); // > 127 velocity must clamp to 127

    AudioClipPlayer clip;
    clip.init(48000.0);
    clip.setBuffer(buf);
    clip.setGain(1.0f);
    clip.start(0, 0, 0);

    float samplerSample = 0.0f;
    float clipSample = 0.0f;
    for (int i = 0; i < 64; ++i) {
        samplerSample = sampler.process();
        clipSample = clip.process();
    }
    // Both deliver matched -6 dB headroom (0.8f * 0.5f = 0.4f) without overdrive.
    REQUIRE(std::abs(samplerSample - 0.4f) < 0.01f);
    REQUIRE(std::abs(clipSample - 0.4f) < 0.01f);
    REQUIRE(std::abs(samplerSample - clipSample) < 0.01f);
}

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

void writeBytes(const char* path, const std::vector<uint8_t>& bytes) {
    std::ofstream out(path, std::ios::binary | std::ios::trunc);
    REQUIRE(out.is_open());
    out.write(reinterpret_cast<const char*>(bytes.data()), static_cast<std::streamsize>(bytes.size()));
    REQUIRE(out.good());
}

void testSampleBufferWavHardeningAndWavWriterNaNSafety() {
    // 1. Null path must fail cleanly.
    SampleBuffer nullBuf;
    REQUIRE(!nullBuf.loadFromWav(nullptr));

    // 2. Odd-sized JUNK chunk (5 bytes + 1 pad byte) before data must stay aligned.
    {
        const char* path = "/tmp/juji_sb_odd_junk.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 54u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 44100u);
        writeLe32(bytes, 88200u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 16u);
        bytes.insert(bytes.end(), {'J', 'U', 'N', 'K'});
        writeLe32(bytes, 5u);
        bytes.insert(bytes.end(), {1, 2, 3, 4, 5, 0}); // 5 payload + 1 RIFF pad byte
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 8u);
        writeLe16(bytes, 0x2000u);
        writeLe16(bytes, 0x4000u);
        writeLe16(bytes, 0x6000u);
        writeLe16(bytes, 0x0000u);
        writeBytes(path, bytes);
        SampleBuffer buf;
        REQUIRE(buf.loadFromWav(path));
        REQUIRE(buf.getNumFrames() == 4);
        REQUIRE(std::abs(buf.getSample(1, 0) - 0.5f) < 1e-4f);
        std::remove(path);
    }

    // 3. Malformed WAVs: 0 channels, 0 bits, chunkSize = 0xFFFFFFFF, lying 500 MB data chunk.
    {
        const char* path = "/tmp/juji_sb_zero_ch.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 40u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 0u);
        writeLe32(bytes, 44100u);
        writeLe32(bytes, 88200u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 16u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 4u);
        writeLe32(bytes, 0u);
        writeBytes(path, bytes);
        SampleBuffer buf;
        REQUIRE(!buf.loadFromWav(path));
        std::remove(path);
    }
    {
        const char* path = "/tmp/juji_sb_zero_bps.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 40u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 44100u);
        writeLe32(bytes, 88200u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 0u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 4u);
        writeLe32(bytes, 0u);
        writeBytes(path, bytes);
        SampleBuffer buf;
        REQUIRE(!buf.loadFromWav(path));
        std::remove(path);
    }
    {
        const char* path = "/tmp/juji_sb_bad_chunk.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 16u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'J', 'U', 'N', 'K'});
        writeLe32(bytes, 0xFFFFFFFFu);
        writeBytes(path, bytes);
        SampleBuffer buf;
        REQUIRE(!buf.loadFromWav(path));
        std::remove(path);
    }
    {
        const char* path = "/tmp/juji_sb_lying_data.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 44u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 44100u);
        writeLe32(bytes, 88200u);
        writeLe16(bytes, 2u);
        writeLe16(bytes, 16u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 500u * 1024u * 1024u);
        for (int i = 0; i < 4; ++i) writeLe16(bytes, 0x1000u);
        writeBytes(path, bytes);
        SampleBuffer buf;
        REQUIRE(buf.loadFromWav(path));
        REQUIRE(buf.getNumFrames() == 4);
        std::remove(path);
    }

    // 4. Float32 WAV with NaN and +Inf must sanitize to 0.0f.
    {
        const char* path = "/tmp/juji_sb_float_nan.wav";
        const float samples[4] = {0.5f, std::numeric_limits<float>::quiet_NaN(), std::numeric_limits<float>::infinity(), -2.0f};
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 36u + sizeof(samples));
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 3u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 48000u);
        writeLe32(bytes, 48000u * 4u);
        writeLe16(bytes, 4u);
        writeLe16(bytes, 32u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, sizeof(samples));
        const uint8_t* raw = reinterpret_cast<const uint8_t*>(samples);
        bytes.insert(bytes.end(), raw, raw + sizeof(samples));
        writeBytes(path, bytes);
        SampleBuffer buf;
        REQUIRE(buf.loadFromWav(path));
        REQUIRE(buf.getNumFrames() == 4);
        REQUIRE(std::abs(buf.getSample(0, 0) - 0.5f) < 1e-6f);
        REQUIRE(buf.getSample(1, 0) == 0.0f);
        REQUIRE(buf.getSample(2, 0) == 0.0f);
        REQUIRE(buf.getSample(3, 0) == -1.0f);
        std::remove(path);
    }

    // 5. 8-bit unsigned PCM WAV decodes accurately.
    {
        const char* path = "/tmp/juji_sb_pcm8.wav";
        std::vector<uint8_t> bytes;
        bytes.insert(bytes.end(), {'R', 'I', 'F', 'F'});
        writeLe32(bytes, 39u);
        bytes.insert(bytes.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        writeLe32(bytes, 16u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 1u);
        writeLe32(bytes, 22050u);
        writeLe32(bytes, 22050u);
        writeLe16(bytes, 1u);
        writeLe16(bytes, 8u);
        bytes.insert(bytes.end(), {'d', 'a', 't', 'a'});
        writeLe32(bytes, 3u);
        bytes.insert(bytes.end(), {0x00u, 0x80u, 0xFFu});
        writeBytes(path, bytes);
        SampleBuffer buf;
        REQUIRE(buf.loadFromWav(path));
        REQUIRE(buf.getNumFrames() == 3);
        REQUIRE(std::abs(buf.getSample(0, 0) - (-1.0f)) < 1e-4f);
        REQUIRE(std::abs(buf.getSample(1, 0) - 0.0f) < 1e-4f);
        REQUIRE(std::abs(buf.getSample(2, 0) - (127.0f / 128.0f)) < 1e-4f);
        std::remove(path);
    }

    // 6. getSampleInterpolated guards NaN and negative frame indices.
    {
        SampleBuffer buf({0.25f, 0.75f}, 48000, 1);
        REQUIRE(buf.getSampleInterpolated(std::numeric_limits<float>::quiet_NaN(), 0) == 0.0f);
        REQUIRE(buf.getSampleInterpolated(-1.5f, 0) == 0.0f);
        REQUIRE(buf.getSampleInterpolated(2.0f, 0) == 0.0f);
        REQUIRE(std::abs(buf.getSampleInterpolated(0.5f, 0) - 0.5f) < 1e-5f);
    }

    // 7. WavWriter::write handles NaN/Inf without UBSan float-to-int UB.
    {
        const char* path = "/tmp/juji_ww_nan.wav";
        SampleBuffer buf({0.5f, std::numeric_limits<float>::quiet_NaN(), std::numeric_limits<float>::infinity(), -0.5f}, 48000, 1);
        REQUIRE(WavWriter::write(buf, path));
        SampleBuffer roundTrip;
        REQUIRE(roundTrip.loadFromWav(path));
        REQUIRE(roundTrip.getNumFrames() == 4);
        REQUIRE(std::abs(roundTrip.getSample(0, 0) - 0.5f) < 1e-3f);
        REQUIRE(roundTrip.getSample(1, 0) == 0.0f);
        REQUIRE(roundTrip.getSample(2, 0) == 0.0f);
        REQUIRE(std::abs(roundTrip.getSample(3, 0) - (-0.5f)) < 1e-3f);
        std::remove(path);
    }
}

void testAudioClipPlayerEdgeCases() {
    AudioClipPlayer player;
    player.init(48000.0);
    player.setGain(1.0f);

    // Empty buffer or past-end offset deactivates cleanly with 0.0f output.
    auto emptyBuf = std::make_shared<SampleBuffer>();
    player.setBuffer(emptyBuf);
    player.start(0, 0, 0);
    REQUIRE(!player.isActive());

    auto stereoBuf = std::make_shared<SampleBuffer>(
        std::vector<float>{0.8f, -0.4f, 0.8f, -0.4f}, 48000, 2);
    player.setBuffer(stereoBuf);
    player.start(10, 0, 0);
    float outL = 1.0f, outR = 1.0f;
    player.processStereo(outL, outR);
    REQUIRE(outL == 0.0f && outR == 0.0f);
    REQUIRE(!player.isActive());

    // Stereo preserves distinct L/R with matched -6 dB headroom.
    player.start(0, 0, 0);
    player.processStereo(outL, outR);
    REQUIRE(std::abs(outL - 0.4f) < 1e-5f);
    REQUIRE(std::abs(outR - (-0.2f)) < 1e-5f);

    // Mono duplicates cleanly to L and R.
    auto monoBuf = std::make_shared<SampleBuffer>(std::vector<float>{0.6f, 0.6f}, 48000, 1);
    player.setBuffer(monoBuf);
    player.start(0, 0, 0);
    player.processStereo(outL, outR);
    REQUIRE(std::abs(outL - 0.3f) < 1e-5f);
    REQUIRE(std::abs(outR - 0.3f) < 1e-5f);
}

} // namespace

int main() {
    testOsc1LevelZeroRespectsOsc2Only();
    testZeroOscNoiseDrumDecaysToSilenceAndFilters();
    testFilterEnvAmountModulatesCutoff();
    testSamplerVoiceOneShotAndFullSustain();
    testExtensibleWavLoadsWithoutOvershoot();
    testMixerPostFaderSendsAndUnityPanAndSoftLimiter();
    testSamplerAndAudioClipHeadroomParity();
    testSampleBufferWavHardeningAndWavWriterNaNSafety();
    testAudioClipPlayerEdgeCases();
    std::cout << "Juji DSP host tests passed\n";
    return 0;
}
