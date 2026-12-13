/*
 * GoldenMasterRenderTest: Deterministic 2-bar, 48 kHz stereo offline WAV regression test.
 *
 * How to regenerate the pinned FNV-1a hash when DSP intentionally changes:
 *   1. Build and run `./build/cpp-host-test/golden_master_render_test`
 *   2. Note the printed `ACTUAL_MASTER_HASH=0x...`, `RMS_L=...`, `RMS_R=...`, `PEAK=...`
 *   3. Verify the rendered audio change is intentional, then update `kExpectedMasterPcmHash`
 *      and bounds below.
 */

#include "AudioEngine.h"
#include "ArrangementSchedule.h"
#include "MixerCommand.h"
#include "SampleBuffer.h"
#include "ScheduledEvent.h"
#include "SynthParams.h"
#include "WavWriter.h"

#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <memory>
#include <string>
#include <unistd.h>
#include <vector>

using namespace jujidaw;

namespace {

constexpr int kSampleRate = 48000;
constexpr int64_t kTotalFrames = 192000; // 2 bars at 120 BPM (4.0s)

// Pinned golden-master 64-bit FNV-1a hash of the 16-bit stereo PCM payload.
// Set to 0ULL on initial bootstrap if regenerating, then pin the observed hash.
constexpr uint64_t kExpectedMasterPcmHash = 0x79d7e9c5800faa36ULL;

uint64_t fnv1a64(const uint8_t* data, size_t len) {
    uint64_t h = 0xcbf29ce484222325ULL;
    for (size_t i = 0; i < len; ++i) {
        h ^= data[i];
        h *= 0x100000001b3ULL;
    }
    return h;
}

std::string makeTempPath(const char* tag) {
    return std::string("/tmp/") + tag + "_" + std::to_string(getpid()) + ".wav";
}

void createDeterministicPadWav(const std::string& path) {
    const int frames = 4800;
    std::vector<float> samples(static_cast<size_t>(frames), 0.0f);
    for (int i = 0; i < frames; ++i) {
        const float env = std::exp(-static_cast<float>(i) / 700.0f);
        samples[static_cast<size_t>(i)] =
            0.75f * env * std::sin(2.0f * 3.14159265f * 150.0f * i / kSampleRate);
    }
    SampleBuffer buf(std::move(samples), kSampleRate, 1);
    assert(WavWriter::write(buf, path.c_str()));
}

void setupDeterministicArrangement(AudioEngine& engine, const std::string& padWavPath) {
    engine.init(static_cast<double>(kSampleRate));

    engine.setOsc1Waveform(2); // Sawtooth
    engine.setOsc1Level(0.7f);
    engine.setOsc2Level(0.0f);
    engine.setFilterCutoff(0.65f);
    engine.setFilterResonance(0.25f);
    engine.setAmpAttack(0.005f);
    engine.setAmpDecay(0.15f);
    engine.setAmpSustain(0.6f);
    engine.setAmpRelease(0.08f);
    engine.setReverbMix(0.0f);
    engine.setDelayMix(0.0f);
    engine.setChorusMix(0.0f);
    engine.setMasterVolume(0.7f);

    auto padBuf = std::make_shared<SampleBuffer>();
    assert(padBuf->loadFromWav(padWavPath.c_str()));
    engine.getSampler().getPad(0).buffer = padBuf;

    const uint64_t feluccaPart = engine.getFelucca().acquirePart(2);
    assert(feluccaPart != 0);
    assert(engine.getFelucca().selectEngine(feluccaPart, 0));
    assert(engine.getFelucca().loadPreset(feluccaPart, 0));

    auto pushCmd = [&](MixerCommandType type, uint8_t track, float val) {
        MixerCommand cmd{};
        cmd.type = type;
        cmd.track = track;
        cmd.value = val;
        engine.pushMixerCommand(cmd);
    };
    pushCmd(MixerCommandType::SetPan, 0, -0.25f);
    pushCmd(MixerCommandType::SetPan, 2, 0.25f);
    pushCmd(MixerCommandType::SetSendA, 2, 0.25f);

    ArrangementSchedule sched{};
    sched.generation = 1;
    size_t idx = 0;
    const int arpNotes[4] = {60, 64, 67, 71};
    for (int step = 0; step < 8; ++step) {
        const int64_t tOn = static_cast<int64_t>(step) * 480;
        const int64_t tOff = tOn + 360;
        const int note = arpNotes[step % 4];
        sched.events[idx++] = ScheduleEvent{tOn, ScheduleEventKind::NoteOn, 0, static_cast<int16_t>(note), 0.8f, 0, 0};
        sched.events[idx++] = ScheduleEvent{tOff, ScheduleEventKind::NoteOff, 0, static_cast<int16_t>(note), 0.0f, 0, 0};
        sched.events[idx++] = ScheduleEvent{tOn, ScheduleEventKind::PadTrigger, 1, 0, 0.85f, static_cast<uint64_t>(step + 1), 0};
        sched.events[idx++] = ScheduleEvent{tOn, ScheduleEventKind::Automation, 0, 7, 0.35f + 0.07f * step, 0, 0};
    }
    // Track 2 Felucca bass half-notes across 2 bars
    const int bassNotes[4] = {36, 36, 43, 43};
    for (int half = 0; half < 4; ++half) {
        const int64_t tOn = static_cast<int64_t>(half) * 960;
        const int64_t tOff = tOn + 840;
        sched.events[idx++] = ScheduleEvent{tOn, ScheduleEventKind::NoteOn, 2, static_cast<int16_t>(bassNotes[half]), 0.85f, 0, 0};
        sched.events[idx++] = ScheduleEvent{tOff, ScheduleEventKind::NoteOff, 2, static_cast<int16_t>(bassNotes[half]), 0.0f, 0, 0};
    }
    sched.count = idx;
    engine.getTransport().loadArrangementSchedule(sched);
}

std::vector<uint8_t> readWavPcmAndVerifyHeader(const std::string& path, int64_t expectedFrames) {
    std::ifstream in(path, std::ios::binary | std::ios::ate);
    assert(in.is_open());
    const std::streamsize fileSize = in.tellg();
    assert(fileSize == 44 + expectedFrames * 4);
    in.seekg(0, std::ios::beg);
    std::vector<uint8_t> bytes(static_cast<size_t>(fileSize));
    assert(in.read(reinterpret_cast<char*>(bytes.data()), fileSize).good());

    assert(std::memcmp(bytes.data(), "RIFF", 4) == 0);
    assert(std::memcmp(bytes.data() + 8, "WAVE", 4) == 0);
    assert(std::memcmp(bytes.data() + 12, "fmt ", 4) == 0);
    assert(std::memcmp(bytes.data() + 36, "data", 4) == 0);

    const uint16_t channels = static_cast<uint16_t>(bytes[22] | (bytes[23] << 8));
    const uint32_t rate = static_cast<uint32_t>(bytes[24] | (bytes[25] << 8) | (bytes[26] << 16) | (bytes[27] << 24));
    const uint16_t bits = static_cast<uint16_t>(bytes[34] | (bytes[35] << 8));
    assert(channels == 2);
    assert(rate == static_cast<uint32_t>(kSampleRate));
    assert(bits == 16);

    return std::vector<uint8_t>(bytes.begin() + 44, bytes.end());
}

} // namespace

int main() {
    const std::string padWav = makeTempPath("juji_gm_pad");
    const std::string masterWav = makeTempPath("juji_gm_master");
    const std::string repeatWav = makeTempPath("juji_gm_repeat");
    const std::string dirtyWav = makeTempPath("juji_gm_dirty");
    const std::string stemWav = makeTempPath("juji_gm_stem");
    createDeterministicPadWav(padWav);

    // 1. Render master mix offline
    auto eng1 = std::make_unique<AudioEngine>();
    setupDeterministicArrangement(*eng1, padWav);
    assert(eng1->renderOfflineToWav(masterWav, -1, kTotalFrames));
    const std::vector<uint8_t> masterPcm = readWavPcmAndVerifyHeader(masterWav, kTotalFrames);
    const uint64_t masterHash = fnv1a64(masterPcm.data(), masterPcm.size());

    // 2. Signal health & stereo separation
    double sumSqL = 0.0, sumSqR = 0.0, sumSqDiff = 0.0;
    float peak = 0.0f;
    for (int64_t f = 0; f < kTotalFrames; ++f) {
        const size_t off = static_cast<size_t>(f) * 4;
        const int16_t iL = static_cast<int16_t>(masterPcm[off] | (masterPcm[off + 1] << 8));
        const int16_t iR = static_cast<int16_t>(masterPcm[off + 2] | (masterPcm[off + 3] << 8));
        const float sL = static_cast<float>(iL) / 32767.0f;
        const float sR = static_cast<float>(iR) / 32767.0f;
        assert(std::isfinite(sL) && std::isfinite(sR));
        peak = std::max(peak, std::max(std::abs(sL), std::abs(sR)));
        sumSqL += static_cast<double>(sL) * sL;
        sumSqR += static_cast<double>(sR) * sR;
        const double d = static_cast<double>(sL) - static_cast<double>(sR);
        sumSqDiff += d * d;
    }
    const double rmsL = std::sqrt(sumSqL / kTotalFrames);
    const double rmsR = std::sqrt(sumSqR / kTotalFrames);
    const double rmsDiff = std::sqrt(sumSqDiff / kTotalFrames);
    std::fprintf(stderr, "ACTUAL_MASTER_HASH=0x%016llx RMS_L=%.5f RMS_R=%.5f RMS_DIFF=%.5f PEAK=%.5f\n",
                 static_cast<unsigned long long>(masterHash), rmsL, rmsR, rmsDiff, peak);
    assert(peak <= 1.01f);
    assert(rmsL > 0.01 && rmsR > 0.01);
    assert(rmsDiff > 0.003);
    if (kExpectedMasterPcmHash != 0ULL) {
        assert(masterHash == kExpectedMasterPcmHash);
    }

    // 3. Repeatability on fresh AudioEngine
    auto eng2 = std::make_unique<AudioEngine>();
    setupDeterministicArrangement(*eng2, padWav);
    assert(eng2->renderOfflineToWav(repeatWav, -1, kTotalFrames));
    const std::vector<uint8_t> repeatPcm = readWavPcmAndVerifyHeader(repeatWav, kTotalFrames);
    assert(fnv1a64(repeatPcm.data(), repeatPcm.size()) == masterHash);

    // 4. Live-vs-offline bit-exact parity across variable block sizes (96, 128, 192)
    auto eng3 = std::make_unique<AudioEngine>();
    setupDeterministicArrangement(*eng3, padWav);
    eng3->getTransport().prepareOfflineRender();
    std::vector<uint8_t> varPcm(static_cast<size_t>(kTotalFrames) * 4u, 0);
    const int blockSizes[3] = {96, 128, 192};
    int64_t rendered = 0;
    int bIdx = 0;
    std::vector<float> chunkBuf(192 * 2, 0.0f);
    while (rendered < kTotalFrames) {
        const int chunk = static_cast<int>(std::min<int64_t>(blockSizes[bIdx % 3], kTotalFrames - rendered));
        eng3->renderBlock(chunkBuf.data(), chunk, /*isOffline=*/true);
        for (int i = 0; i < chunk * 2; ++i) {
            const float v = std::clamp(chunkBuf[static_cast<size_t>(i)], -1.0f, 1.0f);
            const int16_t s = static_cast<int16_t>(v * 32767.0f);
            const size_t dst = static_cast<size_t>(rendered) * 4u + static_cast<size_t>(i) * 2u;
            varPcm[dst] = static_cast<uint8_t>(s & 0xFF);
            varPcm[dst + 1] = static_cast<uint8_t>((s >> 8) & 0xFF);
        }
        rendered += chunk;
        ++bIdx;
    }
    assert(fnv1a64(varPcm.data(), varPcm.size()) == masterHash);

    // 5. Clean offline boundary (tail flush): trigger a loud note on a fresh engine before renderOfflineToWav()
    auto eng4 = std::make_unique<AudioEngine>();
    setupDeterministicArrangement(*eng4, padWav);
    eng4->noteOn(60, 127);
    std::vector<float> tailBuf(512 * 2, 0.0f);
    eng4->renderBlock(tailBuf.data(), 512, /*isOffline=*/false);
    assert(eng4->renderOfflineToWav(dirtyWav, -1, kTotalFrames));
    const std::vector<uint8_t> dirtyPcm = readWavPcmAndVerifyHeader(dirtyWav, kTotalFrames);
    assert(dirtyPcm.size() == masterPcm.size());
    assert(!eng4->getTransport().isPlaying());
    assert(eng4->getTransport().getCurrentTick() == 0);
    assert(eng4->getTransport().getCurrentSample() == 0);

    // 6. Per-track stem render (Track 2 Felucca bass)
    assert(eng2->renderOfflineToWav(stemWav, /*trackIndex=*/2, kTotalFrames));
    const std::vector<uint8_t> stemPcm = readWavPcmAndVerifyHeader(stemWav, kTotalFrames);
    assert(fnv1a64(stemPcm.data(), stemPcm.size()) != masterHash);

    std::remove(padWav.c_str());
    std::remove(masterWav.c_str());
    std::remove(repeatWav.c_str());
    std::remove(dirtyWav.c_str());
    std::remove(stemWav.c_str());
    return 0;
}
