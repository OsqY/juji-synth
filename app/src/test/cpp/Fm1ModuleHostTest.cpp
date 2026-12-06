#include "Fm1ModuleHost.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <thread>
#include <unistd.h>
#include <vector>

#define CHECK(cond)                                                                                \
    do {                                                                                           \
        if (!(cond)) {                                                                             \
            std::fprintf(stderr, "CHECK FAILED at %s:%d: %s\n", __FILE__, __LINE__, #cond);        \
            std::abort();                                                                          \
        }                                                                                          \
    } while (0)

namespace {

using jujidaw::fm1::Fm1CoreOps;
using jujidaw::fm1::Fm1ModuleHost;

struct FakeCoreState {
    bool isBooted = false;
    int bootCalls = 0;
    int configureCalls = 0;
    int selected = 0;
    bool playing = false;
    bool clockExt = false;
    uint32_t clockTicks = 0;
    uint32_t midiNotesOn = 0;
    uint32_t allNotesOffCalls = 0;
    uint8_t patchByte = 0x11;
    float signalLevel = 0.4f;
    uint32_t drawCount = 1;
    std::array<uint16_t, Fm1ModuleHost::kScreenPixels> oled{};
    std::array<int, 16> programs{};
};

FakeCoreState gStateA;
FakeCoreState gStateB;

template <FakeCoreState* S, uint16_t RawPixel, uint8_t Tag>
struct FakeCore {
    static int booted() { return S->isBooted ? 1 : 0; }
    static int boot(uint32_t /*seed*/, int /*skipSplash*/) {
        S->isBooted = true;
        S->bootCalls++;
        S->oled.fill(RawPixel);
        return 0;
    }
    static void configureHost() { S->configureCalls++; }
    static const char* version() { return "fake-1.0"; }
    static void render(float* left, float* right, uint32_t frames) {
        const float amp = (S->playing || S->midiNotesOn > 0) ? S->signalLevel : 0.0f;
        for (uint32_t i = 0; i < frames; ++i) {
            left[i] = amp;
            right[i] = amp;
        }
    }
    static void dispatchMidiNow(uint8_t status, uint8_t /*d1*/, uint8_t d2) {
        const uint8_t type = status & 0xF0u;
        if (type == 0x90u && d2 > 0) {
            S->midiNotesOn++;
        } else if (type == 0x80u || (type == 0x90u && d2 == 0)) {
            if (S->midiNotesOn > 0) S->midiNotesOn--;
        } else if (type == 0xC0u) {
            S->programs[status & 0x0Fu] = d2;
        }
    }
    static int enqueueClockMidi(uint8_t status, uint8_t /*d1*/, uint8_t /*d2*/) {
        if (status == 0xF8u) {
            S->clockTicks++;
        }
        return 1;
    }
    static void allNotesOff() {
        S->midiNotesOn = 0;
        S->allNotesOffCalls++;
    }
    static void setButtons(uint32_t /*heldMask*/) {}
    static void setKeys(uint32_t /*heldMask*/) {}
    static void turnEncoder(int /*role*/, int32_t /*steps*/) {}
    static void setMaster(uint32_t /*level*/) {}
    static void setPlay(int on) { S->playing = (on != 0); }
    static void setClockExternal(int on) { S->clockExt = (on != 0); }
    static void generate(uint32_t genre, uint32_t /*seed*/, uint32_t /*energy*/, uint32_t /*form*/) {
        S->patchByte = static_cast<uint8_t>(genre & 0xFFu);
    }
    static int selectSong(uint32_t songIndex) {
        S->patchByte = static_cast<uint8_t>(songIndex & 0xFFu);
        return 0;
    }
    static void selectTrack(uint32_t channel) { S->selected = static_cast<int>(channel); }
    static void resetChannelDefault(uint32_t channel) { S->programs[channel & 0x0Fu] = 0; }
    static int selectedTrack() { return S->selected; }
    static int channelEngPreset(uint32_t channel, int* outEngine, int* outPreset) {
        if (outEngine) *outEngine = Tag;
        if (outPreset) *outPreset = S->programs[channel & 0x0Fu];
        return 1;
    }
    static int channelProgram(uint32_t channel) { return S->programs[channel & 0x0Fu]; }
    static const uint16_t* screen() { return S->oled.data(); }
    static uint32_t screenDraws() { return S->drawCount; }
    static uint32_t ledButtons() { return S->playing ? 1u : 0u; }
    static uint32_t ledKeys() { return S->midiNotesOn > 0 ? 1u : 0u; }
    static int isPlaying() { return S->playing ? 1 : 0; }
    static uint32_t bpm() { return 120; }
    static uint32_t voicesSounding() { return S->midiNotesOn; }
    static size_t stateMax() { return 4; }
    static size_t stateSave(uint8_t* dst, size_t cap) {
        if (cap < 4) return 0;
        dst[0] = Tag;
        dst[1] = S->patchByte;
        dst[2] = static_cast<uint8_t>(S->selected);
        dst[3] = S->playing ? 1 : 0;
        return 4;
    }
    static int stateLoad(const uint8_t* src, size_t len) {
        if (len < 4 || src[0] != Tag) return -1;
        S->patchByte = src[1];
        S->selected = src[2];
        S->playing = (src[3] != 0);
        return 0;
    }
    static uint32_t presetCount() { return 1; }
    static int presetInfo(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) {
        if (index != 0) return 0;
        std::snprintf(nameBuf, nameCap, "Preset0");
        std::snprintf(engBuf, engCap, "Eng%u", Tag);
        return 1;
    }
    static uint32_t genreCount() { return 1; }
    static const char* genreName(uint32_t /*index*/) { return "Default"; }

    static Fm1CoreOps makeOps(const char* id, int maxChannels, bool bigEndian) {
        Fm1CoreOps ops;
        ops.moduleId = id;
        ops.maxChannels = maxChannels;
        ops.nativeSampleRate = 44100.0;
        ops.rgb565BigEndian = bigEndian;
        ops.booted = &booted;
        ops.boot = &boot;
        ops.configureHost = &configureHost;
        ops.version = &version;
        ops.render = &render;
        ops.dispatchMidiNow = &dispatchMidiNow;
        ops.enqueueClockMidi = &enqueueClockMidi;
        ops.allNotesOff = &allNotesOff;
        ops.setButtons = &setButtons;
        ops.setKeys = &setKeys;
        ops.turnEncoder = &turnEncoder;
        ops.setMaster = &setMaster;
        ops.setPlay = &setPlay;
        ops.setClockExternal = &setClockExternal;
        ops.generate = &generate;
        ops.selectSong = &selectSong;
        ops.selectTrack = &selectTrack;
        ops.resetChannelDefault = &resetChannelDefault;
        ops.selectedTrack = &selectedTrack;
        ops.channelEngPreset = &channelEngPreset;
        ops.channelProgram = &channelProgram;
        ops.screen = &screen;
        ops.screenDraws = &screenDraws;
        ops.ledButtons = &ledButtons;
        ops.ledKeys = &ledKeys;
        ops.isPlaying = &isPlaying;
        ops.bpm = &bpm;
        ops.voicesSounding = &voicesSounding;
        ops.stateMax = &stateMax;
        ops.stateSave = &stateSave;
        ops.stateLoad = &stateLoad;
        ops.presetCount = &presetCount;
        ops.presetInfo = &presetInfo;
        ops.genreCount = &genreCount;
        ops.genreName = &genreName;
        return ops;
    }
};

// Red in big-endian RGB565: 0xF800 byteswap -> 0x00F8
using CoreA = FakeCore<&gStateA, 0x00F8u, 0xAAu>;
// Green in little-endian RGB565: 0x07E0
using CoreB = FakeCore<&gStateB, 0x07E0u, 0xBBu>;

void testLazyBootZeroIdleCpu() {
    gStateA = FakeCoreState{};
    Fm1ModuleHost lazyHost(CoreA::makeOps("box-a", 1, true), /*eagerBootOnInit=*/false);
    lazyHost.init(48000.0);

    CHECK(!lazyHost.isBooted());
    CHECK(!lazyHost.needsProcessing());
    CHECK(gStateA.bootCalls == 0);

    std::array<float, 4> outputs{};
    for (int f = 0; f < 128; ++f) {
        lazyHost.prepareForBlock();
        lazyHost.onTransportClock(true, 120.0f, 1, 48000.0);
        lazyHost.onMidiFromAudioThread(0, 0x90u, 60, 100);
        lazyHost.processToTracks(outputs.data(), 4);
    }
    CHECK(!lazyHost.isBooted());
    CHECK(gStateA.bootCalls == 0);
    for (float v : outputs) {
        CHECK(std::fabs(v) < 1e-6f);
    }

    CHECK(lazyHost.enqueueClockExternal(true));
    CHECK(lazyHost.attachTrack(1, 0));
    CHECK(lazyHost.isBooted());
    CHECK(lazyHost.needsProcessing());
    CHECK(gStateA.bootCalls == 1);
    CHECK(gStateA.configureCalls == 1);
    CHECK(gStateA.clockExt);
    CHECK(lazyHost.presetCount() == 1);
    CHECK(lazyHost.presetName(0) == "Preset0");

    lazyHost.detachTrack(1);
    CHECK(!lazyHost.needsProcessing());
}

void testThreadedStateSaveLoadHandshake() {
    gStateA = FakeCoreState{};
    gStateA.patchByte = 0x5Au;
    Fm1ModuleHost host(CoreA::makeOps("box-a", 1, /*bigEndian=*/true), /*eagerBootOnInit=*/false);
    host.init(44100.0);

    std::atomic<bool> running{true};
    std::thread audioThread([&]() {
        std::array<float, 4> outputs{};
        while (running.load(std::memory_order_acquire)) {
            host.prepareForBlock();
            host.onTransportClock(true, 120.0f, 1, 44100.0);
            outputs.fill(0.0f);
            host.processToTracks(outputs.data(), 4);
            std::this_thread::sleep_for(std::chrono::microseconds(250));
        }
    });

    // Attach (lazy boot) while audio thread is already spinning concurrently.
    std::this_thread::sleep_for(std::chrono::milliseconds(2));
    CHECK(host.attachTrack(0, 0));
    CHECK(host.isBooted());

    std::vector<uint8_t> snapshot;
    CHECK(host.saveBinaryState(snapshot, /*allowDirectFallback=*/false));
    CHECK(snapshot.size() == 4 && snapshot[0] == 0xAAu && snapshot[1] == 0x5Au);

    CHECK(host.enqueueGenerate(0x12, 0, 0, 0));
    std::this_thread::sleep_for(std::chrono::milliseconds(2));
    CHECK(host.loadBinaryState(snapshot.data(), snapshot.size(), /*allowDirectFallback=*/false));

    running.store(false, std::memory_order_release);
    audioThread.join();
    CHECK(gStateA.patchByte == 0x5Au);
}

void testDualConcurrentBoxesAndIsolation() {
    gStateA = FakeCoreState{};
    gStateA.signalLevel = 0.4f;
    gStateB = FakeCoreState{};
    gStateB.signalLevel = 0.2f;

    Fm1ModuleHost hostA(CoreA::makeOps("box-a", 1, /*bigEndian=*/true), /*eagerBootOnInit=*/false);
    Fm1ModuleHost hostB(CoreB::makeOps("box-b", 4, /*bigEndian=*/false), /*eagerBootOnInit=*/false);

    hostA.init(44100.0);
    hostB.init(44100.0);

    CHECK(hostA.attachTrack(2, 0));
    CHECK(hostB.attachTrack(5, 2));
    CHECK(hostA.channelCount() == 1);
    CHECK(hostB.channelCount() == 4);
    CHECK(hostA.handlesTrack(2) && !hostA.handlesTrack(5));
    CHECK(hostB.handlesTrack(5) && !hostB.handlesTrack(2));

    CHECK(hostA.enqueueClockExternal(true));
    CHECK(hostA.enqueuePlay(true));
    CHECK(hostB.enqueueSelectTrack(2));
    CHECK(hostB.selectedTrack() == 2);
    CHECK(hostB.enqueueNoteOn(2, 64, 120));

    // Render 2205 frames at 44.1 kHz (~50ms) with DAW transport running at 120 BPM.
    // 120 BPM * 24 PPQN = 48 ticks/sec -> ~2 clock pulses during 2205 frames.
    std::array<float, 8> outputs{};
    hostA.prepareForBlock();
    hostB.prepareForBlock();
    for (int f = 0; f < 2205; ++f) {
        hostA.onTransportClock(true, 120.0f, 1, 44100.0);
        hostB.onTransportClock(true, 120.0f, 1, 44100.0);
        outputs.fill(0.0f);
        hostA.processToTracks(outputs.data(), 8);
        hostB.processToTracks(outputs.data(), 8);
    }

    // Track 2 should carry hostA (0.25 * (0.4 + 0.4) = 0.20f) and track 5 should carry hostB (0.25 * (0.2 + 0.2) = 0.10f).
    CHECK(std::fabs(outputs[2] - 0.20f) < 0.01f);
    CHECK(std::fabs(outputs[5] - 0.10f) < 0.01f);
    CHECK(std::fabs(outputs[0]) < 1e-6f);
    CHECK(std::fabs(outputs[3]) < 1e-6f);
    CHECK(std::fabs(outputs[7]) < 1e-6f);

    // Clock sync enabled only on A at first.
    CHECK(gStateA.clockTicks >= 2);
    CHECK(gStateB.clockTicks == 0);

    // Enable clock sync on B and confirm B receives ticks while A also keeps ticking.
    const uint32_t prevA = gStateA.clockTicks;
    CHECK(hostB.enqueueClockExternal(true));
    hostB.prepareForBlock();
    for (int f = 0; f < 2205; ++f) {
        hostA.onTransportClock(true, 120.0f, 1, 44100.0);
        hostB.onTransportClock(true, 120.0f, 1, 44100.0);
        outputs.fill(0.0f);
        hostA.processToTracks(outputs.data(), 8);
        hostB.processToTracks(outputs.data(), 8);
    }
    CHECK(gStateA.clockTicks > prevA);
    CHECK(gStateB.clockTicks >= 2);

    // Verify independent RGB565 endianness OLED decoding.
    hostA.setScreenActive(true);
    hostB.setScreenActive(true);
    gStateA.drawCount++;
    gStateB.drawCount++;
    hostA.prepareForBlock();
    hostB.prepareForBlock();
    outputs.fill(0.0f);
    hostA.processToTracks(outputs.data(), 8);
    hostB.processToTracks(outputs.data(), 8);

    std::vector<uint32_t> argbA(Fm1ModuleHost::kScreenPixels, 0);
    std::vector<uint32_t> argbB(Fm1ModuleHost::kScreenPixels, 0);
    CHECK(hostA.copyScreenArgb(argbA.data(), static_cast<int>(argbA.size()), 0) > 0);
    CHECK(hostB.copyScreenArgb(argbB.data(), static_cast<int>(argbB.size()), 0) > 0);
    CHECK(argbA[0] == 0xFFFF0000u);  // Red from big-endian 0x00F8
    CHECK(argbB[0] == 0xFF00FF00u);  // Green from little-endian 0x07E0

    // Verify isolated binary state save/load.
    gStateA.patchByte = 0x33u;
    gStateB.patchByte = 0x77u;
    std::vector<uint8_t> savedA;
    std::vector<uint8_t> savedB;
    CHECK(hostA.saveBinaryState(savedA, /*allowDirectFallback=*/true));
    CHECK(hostB.saveBinaryState(savedB, /*allowDirectFallback=*/true));
    CHECK(savedA.size() == 4 && savedA[0] == 0xAAu && savedA[1] == 0x33u);
    CHECK(savedB.size() == 4 && savedB[0] == 0xBBu && savedB[1] == 0x77u);
    // Reject cross-loading A's blob into B.
    CHECK(!hostB.loadBinaryState(savedA.data(), savedA.size(), /*allowDirectFallback=*/true));
    gStateB.patchByte = 0x01u;
    CHECK(hostB.loadBinaryState(savedB.data(), savedB.size(), /*allowDirectFallback=*/true));
    CHECK(gStateB.patchByte == 0x77u);

    // Verify independent WAV resampling.
    std::string wavPathA = "/tmp/fm1_host_test_a_" + std::to_string(getpid()) + ".wav";
    std::string wavPathB = "/tmp/fm1_host_test_b_" + std::to_string(getpid()) + ".wav";
    CHECK(hostA.startResample(128));
    CHECK(hostB.startResample(128));
    for (int f = 0; f < 256; ++f) {
        outputs.fill(0.0f);
        hostA.processToTracks(outputs.data(), 8);
        hostB.processToTracks(outputs.data(), 8);
    }
    CHECK(hostA.finishResampleToWav(wavPathA));
    CHECK(hostB.finishResampleToWav(wavPathB));
    FILE* fa = std::fopen(wavPathA.c_str(), "rb");
    FILE* fb = std::fopen(wavPathB.c_str(), "rb");
    CHECK(fa != nullptr && fb != nullptr);
    char hdr[4]{};
    CHECK(std::fread(hdr, 1, 4, fa) == 4 && std::memcmp(hdr, "RIFF", 4) == 0);
    CHECK(std::fread(hdr, 1, 4, fb) == 4 && std::memcmp(hdr, "RIFF", 4) == 0);
    std::fclose(fa);
    std::fclose(fb);
    std::remove(wavPathA.c_str());
    std::remove(wavPathB.c_str());

    // Verify requestPanic acts on both cores cleanly on audio thread.
    hostA.requestPanic();
    hostB.requestPanic();
    hostA.prepareForBlock();
    hostB.prepareForBlock();
    outputs.fill(0.0f);
    hostA.processToTracks(outputs.data(), 8);
    hostB.processToTracks(outputs.data(), 8);
    CHECK(gStateA.allNotesOffCalls == 1);
    CHECK(gStateB.allNotesOffCalls == 1);
    CHECK(gStateB.midiNotesOn == 0);
}

}  // namespace

int main() {
    testLazyBootZeroIdleCpu();
    testThreadedStateSaveLoadHandshake();
    testDualConcurrentBoxesAndIsolation();
    std::printf("Fm1ModuleHostTest passed\n");
    return 0;
}
