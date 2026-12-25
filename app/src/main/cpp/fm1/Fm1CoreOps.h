#ifndef JUJIDAW_FM1_CORE_OPS_H
#define JUJIDAW_FM1_CORE_OPS_H

#include <cstddef>
#include <cstdint>

namespace jujidaw::fm1 {

/**
 * C-ABI dispatch table adapting any vendored M-VAVE FM-1 firmware core
 * (JIANT, FiMba-1, X0X, Hortator, sloopDX) to the lock-free [Fm1ModuleHost].
 *
 * Threading contract:
 * - Audio-thread safe (called inside [Fm1ModuleHost::prepareForBlock],
 *   [onTransportClock], [onMidiFromAudioThread], [processToTracks]):
 *   `booted`, `render`, `dispatchMidiNow`, `enqueueClockMidi`, `allNotesOff`,
 *   `setButtons`, `setKeys`, `turnEncoder`, `setMaster`, `setPlay`,
 *   `setClockExternal`, `generate`, `selectSong`, `selectTrack`,
 *   `resetChannelDefault`, `selectedTrack`, `channelEngPreset`,
 *   `channelProgram`, `screen`, `screenDraws`, `ledButtons`, `ledKeys`,
 *   `isPlaying`, `bpm`, `voicesSounding`, `stateSave`, `stateLoad`.
 * - Non-audio / boot-time safe (called under `producerMutex_` + `stateOpMutex_`):
 *   `boot`, `configureHost`, `version`, `stateMax`, `presetCount`, `presetInfo`,
 *   `genreCount`, `genreName`.
 */
struct Fm1CoreOps {
    static constexpr int kMaxSubBuses = 8;
    static constexpr const char* kPluginEntrySymbol = "fm1_core_get_ops";

    const char* moduleId = "fm1";
    const char* libraryName = nullptr;
    int maxChannels = 1;
    int busCount = 1;
    double nativeSampleRate = 44100.0;
    int encoderCount = 7;
    int keyCount = 27;
    bool rgb565BigEndian = true;

    int (*booted)() = nullptr;
    int (*boot)(uint32_t seed, int skipSplash) = nullptr;
    void (*configureHost)() = nullptr;
    const char* (*version)() = nullptr;

    void (*render)(float* left, float* right, uint32_t frames) = nullptr;
    void (*renderMultiBus)(float* masterL, float* masterR,
                           float* const* busL, float* const* busR,
                           uint32_t busCount, uint32_t frames) = nullptr;
    void (*dispatchMidiNow)(uint8_t status, uint8_t d1, uint8_t d2) = nullptr;
    int (*enqueueClockMidi)(uint8_t status, uint8_t d1, uint8_t d2) = nullptr;
    void (*allNotesOff)() = nullptr;

    void (*setButtons)(uint32_t heldMask) = nullptr;
    void (*setKeys)(uint32_t heldMask) = nullptr;
    void (*turnEncoder)(int role, int32_t steps) = nullptr;
    void (*setMaster)(uint32_t level) = nullptr;
    void (*setPlay)(int on) = nullptr;
    void (*setClockExternal)(int on) = nullptr;

    void (*generate)(uint32_t genre, uint32_t seed, uint32_t energy, uint32_t form) = nullptr;
    int (*selectSong)(uint32_t songIndex) = nullptr;
    void (*selectTrack)(uint32_t channel) = nullptr;
    void (*resetChannelDefault)(uint32_t channel) = nullptr;
    int (*selectedTrack)() = nullptr;
    int (*channelEngPreset)(uint32_t channel, int* outEngine, int* outPreset) = nullptr;
    int (*channelProgram)(uint32_t channel) = nullptr;

    const uint16_t* (*screen)() = nullptr;
    uint32_t (*screenDraws)() = nullptr;
    uint32_t (*ledButtons)() = nullptr;
    uint32_t (*ledKeys)() = nullptr;
    int (*isPlaying)() = nullptr;
    uint32_t (*bpm)() = nullptr;
    uint32_t (*voicesSounding)() = nullptr;

    size_t (*stateMax)() = nullptr;
    size_t (*stateSave)(uint8_t* dst, size_t cap) = nullptr;
    int (*stateLoad)(const uint8_t* src, size_t len) = nullptr;

    uint32_t (*presetCount)() = nullptr;
    int (*presetInfo)(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) = nullptr;
    uint32_t (*genreCount)() = nullptr;
    const char* (*genreName)(uint32_t index) = nullptr;

    // Optional user PCM sample loader (off-audio-thread via state handoff).
    int (*loadUserSample)(
        uint32_t slot,
        const int16_t* pcm,
        uint32_t frames,
        uint32_t sampleRate,
        const char* name) = nullptr;
    // Preferred two-phase O(1) audio-thread user sample handoff:
    // prepareUserSample runs off the audio thread (peak extraction/validation);
    // commitUserSample swaps pointers/metadata strictly O(1) on the audio thread.
    int (*prepareUserSample)(
        uint32_t slot,
        const int16_t* pcm,
        uint32_t frames,
        uint32_t sampleRate,
        const char* name) = nullptr;
    int (*commitUserSample)() = nullptr;
};

using Fm1CoreGetOpsFn = bool (*)(Fm1CoreOps* outOps);

}  // namespace jujidaw::fm1

#endif  // JUJIDAW_FM1_CORE_OPS_H
