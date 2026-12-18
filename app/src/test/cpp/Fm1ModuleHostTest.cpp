#include "Fm1ModuleHost.h"
#include "../SampleBuffer.h"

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
    uint32_t renderCalls = 0;
    uint32_t stateSaveCalls = 0;
    uint32_t stateLoadCalls = 0;
    uint8_t patchByte = 0x11;
    float signalLevel = 0.4f;
    float signalLevelL = 0.4f;
    float signalLevelR = 0.4f;
    bool useDistinctStereo = false;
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
        S->renderCalls++;
        const bool active = (S->playing || S->midiNotesOn > 0);
        const float ampL = active ? (S->useDistinctStereo ? S->signalLevelL : S->signalLevel) : 0.0f;
        const float ampR = active ? (S->useDistinctStereo ? S->signalLevelR : S->signalLevel) : 0.0f;
        for (uint32_t i = 0; i < frames; ++i) {
            left[i] = ampL;
            right[i] = ampR;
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
        S->stateSaveCalls++;
        dst[0] = Tag;
        dst[1] = S->patchByte;
        dst[2] = static_cast<uint8_t>(S->selected);
        dst[3] = S->playing ? 1 : 0;
        return 4;
    }
    static int stateLoad(const uint8_t* src, size_t len) {
        S->stateLoadCalls++;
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
    CHECK(lazyHost.lifecycleState() == Fm1ModuleHost::LifecycleState::UNINITIALIZED);
    CHECK(!lazyHost.needsProcessing());
    CHECK(gStateA.bootCalls == 0);
    CHECK(gStateA.renderCalls == 0);

    std::array<float, 4> outputs{};
    std::vector<uint32_t> probeScreen(Fm1ModuleHost::kScreenPixels, 0u);
    CHECK(lazyHost.copyScreenArgb(probeScreen.data(), static_cast<int>(probeScreen.size()), 0u) == 0u);
    for (int f = 0; f < 128; ++f) {
        lazyHost.prepareForBlock();
        lazyHost.onTransportClock(true, 120.0f, 1, 48000.0);
        lazyHost.onMidiFromAudioThread(0, 0x90u, 60, 100);
        lazyHost.processToTracks(outputs.data(), 4);
    }
    CHECK(!lazyHost.isBooted());
    CHECK(lazyHost.lifecycleState() == Fm1ModuleHost::LifecycleState::UNINITIALIZED);
    CHECK(gStateA.bootCalls == 0);
    CHECK(gStateA.renderCalls == 0);
    for (float v : outputs) {
        CHECK(std::fabs(v) < 1e-6f);
    }

    CHECK(lazyHost.enqueueClockExternal(true));
    CHECK(lazyHost.attachTrack(1, 0));
    CHECK(lazyHost.isBooted());
    CHECK(lazyHost.lifecycleState() == Fm1ModuleHost::LifecycleState::SLEEPING);
    lazyHost.prepareForBlock();
    CHECK(lazyHost.lifecycleState() == Fm1ModuleHost::LifecycleState::ACTIVE);
    CHECK(lazyHost.needsProcessing());
    CHECK(gStateA.bootCalls == 1);
    CHECK(gStateA.configureCalls == 1);
    CHECK(gStateA.clockExt);
    CHECK(lazyHost.presetCount() == 1);
    CHECK(lazyHost.presetName(0) == "Preset0");

    lazyHost.detachTrack(1);
    lazyHost.prepareForBlock();
    CHECK(lazyHost.lifecycleState() == Fm1ModuleHost::LifecycleState::SLEEPING);
    CHECK(!lazyHost.needsProcessing());
}

void testAutoSleepWakePreservesState() {
    gStateA = FakeCoreState{};
    gStateA.playing = true;
    gStateA.signalLevel = 0.4f;
    Fm1ModuleHost host(CoreA::makeOps("box-a", 1, /*bigEndian=*/true), /*eagerBootOnInit=*/false);
    host.init(48000.0);
    CHECK(host.lifecycleState() == Fm1ModuleHost::LifecycleState::UNINITIALIZED);

    // Wake via UI focus (off-thread boot + focus flag; prepareForBlock is sole writer of ACTIVE).
    CHECK(host.ensureBooted());
    host.setUiFocused(true);
    host.setScreenActive(true);
    CHECK(host.lifecycleState() == Fm1ModuleHost::LifecycleState::SLEEPING);
    host.prepareForBlock();
    CHECK(host.lifecycleState() == Fm1ModuleHost::LifecycleState::ACTIVE);
    CHECK(host.needsProcessing());

    // Mutate in-memory firmware state & render audio + screen.
    CHECK(host.enqueueGenerate(0x42u, 0, 0, 0));
    host.prepareForBlock();
    std::array<float, 4> outputs{};
    host.processToTracks(outputs.data(), 4);
    CHECK(gStateA.patchByte == 0x42u);
    CHECK(gStateA.renderCalls > 0);
    std::vector<uint32_t> screen(Fm1ModuleHost::kScreenPixels, 0u);
    const uint32_t gen1 = host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u);
    CHECK(gen1 > 0u);

    // Clear focus & screen -> next prepareForBlock transitions to SLEEPING and skips DSP/clock/screen.
    host.setUiFocused(false);
    host.setScreenActive(false);
    host.prepareForBlock();
    CHECK(host.lifecycleState() == Fm1ModuleHost::LifecycleState::SLEEPING);
    CHECK(!host.needsProcessing());

    const uint32_t renderBeforeSleep = gStateA.renderCalls;
    const uint32_t clockBeforeSleep = gStateA.clockTicks;
    gStateA.drawCount++;
    for (int b = 0; b < 64; ++b) {
        host.prepareForBlock();
        host.onTransportClock(true, 120.0f, 64, 48000.0);
        outputs.fill(0.0f);
        host.processToTracks(outputs.data(), 4);
        CHECK(std::fabs(outputs[0]) < 1e-6f);
    }
    CHECK(gStateA.renderCalls == renderBeforeSleep);
    CHECK(gStateA.clockTicks == clockBeforeSleep);
    CHECK(host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), gen1) == 0u);

    // Wake again: no re-boot, in-memory state preserved, DSP resumes.
    host.setUiFocused(true);
    CHECK(host.lifecycleState() == Fm1ModuleHost::LifecycleState::SLEEPING);
    host.prepareForBlock();
    CHECK(host.lifecycleState() == Fm1ModuleHost::LifecycleState::ACTIVE);
    CHECK(gStateA.bootCalls == 1);
    CHECK(gStateA.patchByte == 0x42u);
    for (int s = 0; s < 128; ++s) {
        host.processToTracks(outputs.data(), 4);
    }
    CHECK(gStateA.renderCalls > renderBeforeSleep);
}

void testThreadedStateSaveLoadHandshake() {
    gStateA = FakeCoreState{};
    gStateA.patchByte = 0x5Au;
    gStateA.playing = true;
    gStateA.signalLevel = 0.4f;
    Fm1ModuleHost host(CoreA::makeOps("box-a", 1, /*bigEndian=*/true), /*eagerBootOnInit=*/false);
    host.init(44100.0);

    std::atomic<bool> running{true};
    std::atomic<bool> observeFade{false};
    std::atomic<bool> sawMutedOrFadedSample{false};
    std::atomic<float> lastSample{0.0f};
    std::thread audioThread([&]() {
        std::array<float, 4> outputs{};
        while (running.load(std::memory_order_acquire)) {
            host.prepareForBlock();
            host.onTransportClock(true, 120.0f, 1, 44100.0);
            for (int s = 0; s < 16; ++s) {
                outputs.fill(0.0f);
                host.processToTracks(outputs.data(), 4);
                lastSample.store(outputs[0], std::memory_order_relaxed);
                if (observeFade.load(std::memory_order_acquire) && std::fabs(outputs[0]) < 0.15f) {
                    sawMutedOrFadedSample.store(true, std::memory_order_release);
                }
            }
            std::this_thread::sleep_for(std::chrono::microseconds(250));
        }
    });

    // Attach (lazy boot) while audio thread is already spinning concurrently.
    std::this_thread::sleep_for(std::chrono::milliseconds(2));
    CHECK(host.attachTrack(0, 0));
    CHECK(host.isBooted());
    CHECK(host.stateHandoff() == Fm1ModuleHost::StateHandoff::IDLE);

    std::vector<uint8_t> snapshot;
    CHECK(host.saveBinaryState(snapshot, /*allowDirectFallback=*/false));
    CHECK(host.stateHandoff() == Fm1ModuleHost::StateHandoff::IDLE);
    CHECK(snapshot.size() == Fm1ModuleHost::kStateEnvelopeSize + 4u);
    CHECK(std::memcmp(snapshot.data(), "FM1S", 4) == 0);
    CHECK(snapshot[Fm1ModuleHost::kStateEnvelopeSize] == 0xAAu);
    CHECK(snapshot[Fm1ModuleHost::kStateEnvelopeSize + 1u] == 0x5Au);

    CHECK(host.enqueueGenerate(0x12, 0, 0, 0));
    std::this_thread::sleep_for(std::chrono::milliseconds(2));
    observeFade.store(true, std::memory_order_release);
    CHECK(host.loadBinaryState(snapshot.data(), snapshot.size(), /*allowDirectFallback=*/false));
    CHECK(host.stateHandoff() == Fm1ModuleHost::StateHandoff::IDLE);
    std::this_thread::sleep_for(std::chrono::milliseconds(5));

    running.store(false, std::memory_order_release);
    audioThread.join();
    CHECK(gStateA.patchByte == 0x5Au);
    CHECK(sawMutedOrFadedSample.load(std::memory_order_acquire));
    CHECK(std::fabs(lastSample.load(std::memory_order_relaxed) - 0.20f) < 0.01f);
}

void testOffThreadCrcAndEnvelopeRejection() {
    gStateA = FakeCoreState{};
    gStateA.patchByte = 0x5Au;
    gStateB = FakeCoreState{};
    gStateB.patchByte = 0x77u;
    Fm1ModuleHost hostA(CoreA::makeOps("box-a", 1, /*bigEndian=*/true), /*eagerBootOnInit=*/false);
    Fm1ModuleHost hostB(CoreB::makeOps("box-b", 1, /*bigEndian=*/false), /*eagerBootOnInit=*/false);
    hostA.init(44100.0);
    hostB.init(44100.0);
    CHECK(hostB.ensureBooted());

    std::atomic<bool> running{true};
    std::thread audioThread([&]() {
        std::array<float, 4> outputs{};
        while (running.load(std::memory_order_acquire)) {
            hostA.prepareForBlock();
            outputs.fill(0.0f);
            hostA.processToTracks(outputs.data(), 4);
            std::this_thread::sleep_for(std::chrono::microseconds(250));
        }
    });

    CHECK(hostA.attachTrack(0, 0));
    std::vector<uint8_t> validA;
    CHECK(hostA.saveBinaryState(validA, /*allowDirectFallback=*/false));
    std::vector<uint8_t> validB;
    CHECK(hostB.saveBinaryState(validB, /*allowDirectFallback=*/true));

    // Mutate live state and record stateLoad call count before testing rejections.
    CHECK(hostA.enqueueGenerate(0x99u, 0, 0, 0));
    std::this_thread::sleep_for(std::chrono::milliseconds(3));
    const uint32_t loadCallsBefore = gStateA.stateLoadCalls;

    // 1. Corrupted payload byte (CRC mismatch).
    std::vector<uint8_t> badPayload = validA;
    badPayload.back() ^= 0x01u;
    CHECK(!hostA.loadBinaryState(badPayload.data(), badPayload.size(), /*allowDirectFallback=*/false));

    // 2. Corrupted CRC field in header.
    std::vector<uint8_t> badCrc = validA;
    badCrc[16] ^= 0xFFu;
    CHECK(!hostA.loadBinaryState(badCrc.data(), badCrc.size(), /*allowDirectFallback=*/false));

    // 3. Legacy un-enveloped raw payload (no "FM1S" header) must be strictly rejected.
    const std::array<uint8_t, 4> legacyRaw = {0xAAu, 0x5Au, 0x00u, 0x00u};
    CHECK(!hostA.loadBinaryState(legacyRaw.data(), legacyRaw.size(), /*allowDirectFallback=*/false));

    // 4. Bad magic, bad version, truncated, and oversized envelope.
    std::vector<uint8_t> badMagic = validA;
    badMagic[0] = 'B';
    CHECK(!hostA.loadBinaryState(badMagic.data(), badMagic.size(), /*allowDirectFallback=*/false));

    std::vector<uint8_t> badVersion = validA;
    badVersion[4] = 2u;
    CHECK(!hostA.loadBinaryState(badVersion.data(), badVersion.size(), /*allowDirectFallback=*/false));

    CHECK(!hostA.loadBinaryState(validA.data(), validA.size() - 1u, /*allowDirectFallback=*/false));

    std::vector<uint8_t> trailingByte = validA;
    trailingByte.push_back(0x00u);
    CHECK(!hostA.loadBinaryState(trailingByte.data(), trailingByte.size(), /*allowDirectFallback=*/false));

    // 5. Cross-module envelope (valid "FM1S" for box-b rejected by box-a).
    CHECK(!hostA.loadBinaryState(validB.data(), validB.size(), /*allowDirectFallback=*/false));

    running.store(false, std::memory_order_release);
    audioThread.join();

    // Every invalid payload was rejected off-thread without ever calling ops_.stateLoad or mutating live state.
    CHECK(gStateA.stateLoadCalls == loadCallsBefore);
    CHECK(gStateA.patchByte == 0x99u);
    CHECK(hostA.stateHandoff() == Fm1ModuleHost::StateHandoff::IDLE);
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
    CHECK(savedA.size() == Fm1ModuleHost::kStateEnvelopeSize + 4u);
    CHECK(savedA[Fm1ModuleHost::kStateEnvelopeSize] == 0xAAu);
    CHECK(savedA[Fm1ModuleHost::kStateEnvelopeSize + 1u] == 0x33u);
    CHECK(savedB.size() == Fm1ModuleHost::kStateEnvelopeSize + 4u);
    CHECK(savedB[Fm1ModuleHost::kStateEnvelopeSize] == 0xBBu);
    CHECK(savedB[Fm1ModuleHost::kStateEnvelopeSize + 1u] == 0x77u);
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

void testStereoSeparationAndRateAdapter() {
    for (double hostRate : {44100.0, 48000.0}) {
        gStateA = FakeCoreState{};
        gStateA.playing = true;
        gStateA.useDistinctStereo = true;
        Fm1ModuleHost host(CoreA::makeOps("box-a", 1, /*bigEndian=*/true), /*eagerBootOnInit=*/false);
        host.init(hostRate);
        CHECK(host.attachTrack(0, 0));
        host.prepareForBlock();

        std::array<float, 4> outL{};
        std::array<float, 4> outR{};

        // 1. L-only signal (0.6f L, 0.0f R) -> outL settles near 0.30f, outR stays 0.0f.
        gStateA.signalLevelL = 0.6f;
        gStateA.signalLevelR = 0.0f;
        for (int f = 0; f < 256; ++f) {
            outL.fill(0.0f);
            outR.fill(0.0f);
            host.processToTracksStereo(outL.data(), outR.data(), 4);
        }
        CHECK(std::fabs(outL[0] - 0.30f) < 0.02f);
        CHECK(std::fabs(outR[0]) < 1e-6f);

        // 2. R-only signal (0.0f L, -0.6f R) -> outR settles near -0.30f, outL settles to 0.0f.
        gStateA.signalLevelL = 0.0f;
        gStateA.signalLevelR = -0.6f;
        for (int f = 0; f < 256; ++f) {
            outL.fill(0.0f);
            outR.fill(0.0f);
            host.processToTracksStereo(outL.data(), outR.data(), 4);
        }
        CHECK(std::fabs(outL[0]) < 1e-6f);
        CHECK(std::fabs(outR[0] - (-0.30f)) < 0.02f);

        // 3. Simultaneous distinct L (+0.5f) and R (-0.3f) -> outL ≈ +0.25f, outR ≈ -0.15f.
        gStateA.signalLevelL = 0.5f;
        gStateA.signalLevelR = -0.3f;
        for (int f = 0; f < 256; ++f) {
            outL.fill(0.0f);
            outR.fill(0.0f);
            host.processToTracksStereo(outL.data(), outR.data(), 4);
        }
        CHECK(std::fabs(outL[0] - 0.25f) < 0.02f);
        CHECK(std::fabs(outR[0] - (-0.15f)) < 0.02f);
    }

    // 4. Stereo WAV resample capture writes 2 channels with distinct L (+0.30f) / R (-0.10f).
    gStateA = FakeCoreState{};
    gStateA.playing = true;
    gStateA.useDistinctStereo = true;
    gStateA.signalLevelL = 0.6f;
    gStateA.signalLevelR = -0.2f;
    Fm1ModuleHost host(CoreA::makeOps("box-a", 1, /*bigEndian=*/true), /*eagerBootOnInit=*/false);
    host.init(48000.0);
    CHECK(host.attachTrack(0, 0));
    host.prepareForBlock();
    std::array<float, 4> outL{};
    std::array<float, 4> outR{};
    for (int f = 0; f < 128; ++f) {
        outL.fill(0.0f);
        outR.fill(0.0f);
        host.processToTracksStereo(outL.data(), outR.data(), 4);
    }
    const std::string wavPath = "/tmp/fm1_stereo_resample_" + std::to_string(getpid()) + ".wav";
    CHECK(host.startResample(128));
    for (int f = 0; f < 160; ++f) {
        outL.fill(0.0f);
        outR.fill(0.0f);
        host.processToTracksStereo(outL.data(), outR.data(), 4);
    }
    CHECK(host.finishResampleToWav(wavPath));
    SampleBuffer loaded;
    CHECK(loaded.loadFromWav(wavPath.c_str()));
    CHECK(loaded.getChannels() == 2);
    CHECK(loaded.getNumFrames() == 128);
    CHECK(std::fabs(loaded.getSample(64, 0) - 0.30f) < 0.02f);
    CHECK(std::fabs(loaded.getSample(64, 1) - (-0.10f)) < 0.02f);
    std::remove(wavPath.c_str());
}

void testDynamicPluginLazyLoad() {
#ifdef JUJI_TEST_FM1_PLUGIN_PATH
    Fm1CoreOps metaOps{};
    metaOps.moduleId = "fimba";
    metaOps.libraryName = JUJI_TEST_FM1_PLUGIN_PATH;
    metaOps.maxChannels = 1;
    metaOps.nativeSampleRate = 44100.0;
    metaOps.encoderCount = 7;
    metaOps.keyCount = 27;
    metaOps.rgb565BigEndian = true;

    Fm1ModuleHost host(metaOps, /*eagerBootOnInit=*/false);
    host.init(48000.0);
    CHECK(!host.isBooted());
    CHECK(host.lifecycleState() == Fm1ModuleHost::LifecycleState::UNINITIALIZED);

    std::array<float, 4> outL{};
    std::array<float, 4> outR{};
    host.prepareForBlock();
    host.processToTracksStereo(outL.data(), outR.data(), 4);
    CHECK(outL[0] == 0.0f && outR[0] == 0.0f);

    CHECK(host.ensureBooted());
    CHECK(host.isBooted());
    CHECK(host.attachTrack(0, 0));
    host.setScreenActive(true);
    host.prepareForBlock();
    CHECK(host.lifecycleState() == Fm1ModuleHost::LifecycleState::ACTIVE);
    for (int i = 0; i < 64; ++i) {
        host.processToTracksStereo(outL.data(), outR.data(), 4);
    }
    std::vector<uint32_t> pixels(Fm1ModuleHost::kScreenPixels, 0u);
    CHECK(host.copyScreenArgb(pixels.data(), static_cast<int>(pixels.size()), 0u) > 0u);

    Fm1CoreOps badOps = metaOps;
    badOps.libraryName = "/nonexistent/libfm1_missing.so";
    Fm1ModuleHost badHost(badOps, /*eagerBootOnInit=*/false);
    badHost.init(48000.0);
    CHECK(!badHost.ensureBooted());
    CHECK(!badHost.isBooted());
    CHECK(badHost.lifecycleState() == Fm1ModuleHost::LifecycleState::UNINITIALIZED);
#endif
}

void testScreenCopyThrottling() {
    gStateA = FakeCoreState{};
    Fm1ModuleHost host(CoreA::makeOps("throttle_box", 1, true), /*eagerBootOnInit=*/false);
    host.init(44100.0);
    host.setScreenActive(true);
    CHECK(host.ensureBooted());
    CHECK(host.attachTrack(0, 0));

    std::vector<uint32_t> pixels(Fm1ModuleHost::kScreenPixels, 0u);
    const uint32_t genBoot =
        host.copyScreenArgb(pixels.data(), static_cast<int>(pixels.size()), 0u);
    CHECK(genBoot >= 1u);

    std::array<float, 4> outL{};
    std::array<float, 4> outR{};
    host.prepareForBlock();
    for (int i = 0; i < 128; ++i) {
        gStateA.drawCount += 1u;
        host.processToTracksStereo(outL.data(), outR.data(), 4);
    }
    // Within kScreenPublishIntervalFrames (~1470 frames), screen copy is throttled.
    const uint32_t genMid =
        host.copyScreenArgb(pixels.data(), static_cast<int>(pixels.size()), genBoot);
    CHECK(genMid == 0u || genMid == genBoot + 1u);

    const uint32_t baseline = (genMid != 0u) ? genMid : genBoot;
    for (int i = 0; i < Fm1ModuleHost::kScreenPublishIntervalFrames + 128; ++i) {
        gStateA.drawCount += 1u;
        host.processToTracksStereo(outL.data(), outR.data(), 4);
    }
    const uint32_t genAfter =
        host.copyScreenArgb(pixels.data(), static_cast<int>(pixels.size()), baseline);
    CHECK(genAfter > baseline);
}

void testRoutingCacheInvalidation() {
    gStateA = FakeCoreState{};
    gStateA.signalLevel = 0.5f;
    gStateA.playing = true;
    Fm1ModuleHost host(CoreA::makeOps("route_cache", 1, true), /*eagerBootOnInit=*/false);
    host.init(44100.0);
    CHECK(host.ensureBooted());
    CHECK(host.attachTrack(1, 0));

    std::array<float, 4> outL{};
    std::array<float, 4> outR{};
    host.prepareForBlock();
    for (int i = 0; i < 8; ++i) {
        outL.fill(0.0f);
        outR.fill(0.0f);
        host.processToTracksStereo(outL.data(), outR.data(), 4);
    }
    CHECK(std::fabs(outL[1]) > 0.1f);
    CHECK(outL[2] == 0.0f);

    host.detachTrack(1);
    CHECK(host.attachTrack(2, 0));
    outL.fill(0.0f);
    outR.fill(0.0f);
    host.prepareForBlock();
    for (int i = 0; i < 8; ++i) {
        outL.fill(0.0f);
        outR.fill(0.0f);
        host.processToTracksStereo(outL.data(), outR.data(), 4);
    }
    CHECK(outL[1] == 0.0f);
    CHECK(std::fabs(outL[2]) > 0.1f);
}

}  // namespace

int main() {
    testLazyBootZeroIdleCpu();
    testAutoSleepWakePreservesState();
    testThreadedStateSaveLoadHandshake();
    testOffThreadCrcAndEnvelopeRejection();
    testDualConcurrentBoxesAndIsolation();
    testStereoSeparationAndRateAdapter();
    testDynamicPluginLazyLoad();
    testScreenCopyThrottling();
    testRoutingCacheInvalidation();
    std::printf("Fm1ModuleHostTest passed\n");
    return 0;
}
