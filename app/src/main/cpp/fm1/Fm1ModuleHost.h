#ifndef JUJIDAW_FM1_MODULE_HOST_H
#define JUJIDAW_FM1_MODULE_HOST_H

#include "Fm1CoreOps.h"
#include "../modules/MidiEventRing.h"
#include "../modules/RateAdapter.h"
#include "../modules/SoundModuleHost.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace jujidaw::fm1 {

/**
 * Parameterized, lock-free C++20 SoundModuleHost wrapping any FM-1 firmware core
 * described by [Fm1CoreOps].
 *
 * Audio-thread contract (`prepareForBlock`, `onTransportClock`, `needsProcessing`,
 * `handlesTrack`, `onMidiFromAudioThread`, `processToTracks`, `requestPanic`):
 * strictly lock-free, zero heap allocations, zero JNI, zero logging, and never
 * triggers lazy firmware boot on the audio thread.
 */
class Fm1ModuleHost : public jujidaw::modules::SoundModuleHost {
public:
    static constexpr int kMaxTracks = 16;
    static constexpr int kMaxChannelsCap = 16;
    static constexpr int kRateBlockFrames = 64;
    /** `-6 dB` headroom (`0.5f`) per stereo channel, matching centered unity loudness. */
    static constexpr float kStereoOutputGain = 0.5f;

    static constexpr int kScreenW = 240;
    static constexpr int kScreenH = 240;
    static constexpr int kScreenPixels = kScreenW * kScreenH;
    static constexpr int kMaxResampleSeconds = 60;
    static constexpr size_t kStateEnvelopeSize = 20u;
    static constexpr int kStateFadeSamples = kRateBlockFrames;
    static constexpr int kScreenPublishIntervalFrames = 735;
    static constexpr int kMaxUserSampleSlots = 2;
    static constexpr size_t kMaxUserSampleFrames = 10584000u;

    enum class StateHandoff : int {
        IDLE = 0,
        SAVE_REQUESTED = 1,
        SAVE_READY = 2,
        LOAD_READY = 3,
        SAMPLE_LOAD_READY = 4,
    };

    enum class LifecycleState : int {
        UNINITIALIZED = 0,
        ACTIVE = 1,
        SLEEPING = 2,
    };

    struct PresetEntry {
        std::string name;
        std::string engine;
    };

    struct PanelCommand {
        enum class Type : uint8_t {
            SetButtons = 0,
            SetKeys = 1,
            TurnEncoder = 2,
            SetMaster = 3,
            SetPlay = 4,
            SetClockExternal = 5,
            Generate = 6,
            SelectSong = 7,
            SelectTrack = 8,
            ResetChannelDefault = 9,
        };

        Type type = Type::SetButtons;
        uint32_t u0 = 0;
        int32_t i0 = 0;
        int32_t i1 = 0;
        int32_t i2 = 0;
        int32_t i3 = 0;
    };

    explicit Fm1ModuleHost(Fm1CoreOps ops, bool eagerBootOnInit = false) noexcept;
    ~Fm1ModuleHost() override;

    Fm1ModuleHost(const Fm1ModuleHost&) = delete;
    Fm1ModuleHost& operator=(const Fm1ModuleHost&) = delete;

    // ---- SoundModuleHost interface ----
    const char* moduleId() const noexcept override { return ops_.moduleId; }
    void init(double hostSampleRate) override;
    void updateHostSampleRate(double hostSampleRate) override;
    void prepareForBlock() noexcept override;
    void onTransportClock(bool playing, float bpm, int numFrames, double sampleRate) noexcept override;
    bool needsProcessing() const noexcept override;
    bool handlesTrack(int trackIndex) const noexcept override;
    void onMidiFromAudioThread(int trackIndex, uint8_t status, uint8_t d1, uint8_t d2) noexcept override;
    void turnEncoderFromAudioThread(int role, int steps) noexcept override;
    void processToTracks(float* outputs, int trackCount) noexcept override;
    void processToTracksStereo(
        float* leftOutputs, float* rightOutputs, int trackCount) noexcept override;
    void requestPanic() noexcept override;

    // ---- Producer thread API: Lifecycle & Capabilities ----
    /** Synchronously boot the C core if not yet booted (off the audio thread). */
    bool ensureBooted();
    int channelCount() const noexcept { return std::clamp(ops_.maxChannels, 1, kMaxChannelsCap); }

    // ---- Producer thread API: Track & MIDI ----
    bool attachTrack(int trackIndex, int channel);
    void detachTrack(int trackIndex);
    int channelForTrack(int trackIndex) const noexcept;
    bool isChannelOccupied(int channel, int excludingTrackIndex = -1) const noexcept;

    bool enqueueMidi(uint8_t status, uint8_t d1, uint8_t d2);
    bool enqueueNoteOn(int channel, int note, int velocity);
    bool enqueueNoteOff(int channel, int note);
    bool enqueueControlChange(int channel, int ccNumber, int value7Bit);
    bool enqueuePitchBend(int channel, float valueMinus1To1);
    bool enqueueProgramChange(int channel, int program);
    bool enqueueChannelAllNotesOff(int channel);

    // ---- Producer thread API: Groovebox panel, GENE, transport clock ----
    bool enqueueButtons(uint32_t heldMask);
    bool enqueueKeys(uint32_t heldMask);
    bool enqueueEncoder(int role, int steps);
    bool enqueueMaster(int level);
    bool enqueuePlay(bool on);
    bool enqueueClockExternal(bool on);
    bool enqueueGenerate(int genre, int seed, int energy, int form);
    bool enqueueSelectSong(int songIndex);
    bool enqueueSelectTrack(int channel);
    bool enqueueResetChannelDefault(int channel);

    // ---- Producer thread API: OLED mirror & live telemetry ----
    void setScreenActive(bool active) noexcept;
    void setUiFocused(bool focused) noexcept;
    bool isUiFocused() const noexcept { return uiFocused_.load(std::memory_order_acquire); }
    LifecycleState lifecycleState() const noexcept {
        return static_cast<LifecycleState>(lifecycleState_.load(std::memory_order_acquire));
    }
    /**
     * Copy current 240x240 OLED frame (decoded from RGB565 into ARGB_8888)
     * if newer than [lastGeneration]. Returns updated generation, or `0` if unchanged / unavailable.
     */
    uint32_t copyScreenArgb(uint32_t* outArgb, int maxPixels, uint32_t lastGeneration) const noexcept;

    uint32_t ledButtons() const noexcept { return ledButtons_.load(std::memory_order_acquire); }
    uint32_t ledKeys() const noexcept { return ledKeys_.load(std::memory_order_acquire); }
    bool isPlaying() const noexcept { return playing_.load(std::memory_order_acquire); }
    uint32_t bpm() const noexcept { return bpm_.load(std::memory_order_acquire); }
    uint32_t voicesSounding() const noexcept { return voicesSounding_.load(std::memory_order_acquire); }
    bool isClockSyncEnabled() const noexcept { return clockSyncEnabled_.load(std::memory_order_acquire); }
    int channelProgram(int channel) const noexcept;
    int selectedTrack() const noexcept;

    // ---- Producer thread API: Binary state save/load ----
    bool saveBinaryState(std::vector<uint8_t>& out, bool allowDirectFallback = false);
    bool loadBinaryState(const uint8_t* data, size_t len, bool allowDirectFallback = false);
    bool loadUserSample(
        int slot,
        const int16_t* pcm,
        size_t frames,
        int sampleRate,
        const char* name,
        bool allowDirectFallback = false);
    StateHandoff stateHandoff() const noexcept {
        return static_cast<StateHandoff>(stateHandoff_.load(std::memory_order_acquire));
    }

    // ---- Producer thread API: Lock-free audio resample capture ----
    bool startResample(int targetFrames);
    void stopResample();
    bool isResampling() const noexcept { return resampleActive_.load(std::memory_order_acquire); }
    int resampleProgressFrames() const noexcept { return resampleWrittenFrames_.load(std::memory_order_acquire); }
    int resampleTargetFrames() const noexcept { return resampleTargetFrames_.load(std::memory_order_acquire); }
    bool finishResampleToWav(const std::string& wavPath);

    // ---- Metadata & diagnostics (non-audio) ----
    bool isBooted() const noexcept { return booted_.load(std::memory_order_acquire); }
    const char* firmwareVersion() const noexcept;
    int presetCount();
    std::string presetName(int index);
    std::string presetEngineName(int index);
    int genreCount();
    std::string genreName(int index);
    uint64_t droppedEventCount() const noexcept { return midiRing_.droppedCount(); }

private:
    enum class LoadFadePhase : uint8_t {
        None = 0,
        FadeOut = 1,
        MutedApplyPending = 2,
        FadeIn = 3,
    };

    void bootCoreLocked(double hostSampleRate);
    bool loadDynamicCoreLocked();
    void refreshRoutingCacheOnAudio(int limit) noexcept;
    void publishTelemetryAndScreenLockedOnAudio(bool allowScreenCopy = true) noexcept;
    bool servicePendingStateRequestOnAudio() noexcept;
    bool isDemandActive() const noexcept;
    bool waitStateAudioQuiescent() const noexcept;
    bool waitResampleQuiescent() const noexcept;
    static uint32_t computeCrc32(const uint8_t* data, size_t len) noexcept;
    static uint32_t computeModuleTag(const char* moduleId) noexcept;
    bool encodeEnvelope(const uint8_t* raw, size_t rawLen, std::vector<uint8_t>& out) const;
    bool decodeAndVerifyEnvelope(
        const uint8_t* data, size_t len, const uint8_t*& outPayload, size_t& outPayloadLen) const noexcept;

    Fm1CoreOps ops_;
    bool eagerBootOnInit_ = false;
    void* dlHandle_ = nullptr;

    std::array<std::atomic<int>, kMaxTracks> trackChannel_{};
    std::atomic<int> attachedCount_{0};
    std::atomic<uint32_t> routingRevision_{1};
    uint32_t cachedRoutingRevision_ = 0;
    int cachedRoutingTrackLimit_ = 0;
    std::array<int, kMaxTracks> cachedTrackChannel_{};
    int cachedPrimaryTrack_ = -1;
    int cachedAttachedOnHost_ = 0;
    uint32_t cachedActiveBusMask_ = 0u;
    bool cachedHasOutOfBoundsChannel_ = false;
    std::atomic<bool> booted_{false};
    std::atomic<int> lifecycleState_{static_cast<int>(LifecycleState::UNINITIALIZED)};
    std::atomic<bool> uiFocused_{false};
    std::atomic<bool> panicPending_{false};

    mutable std::mutex producerMutex_;
    std::vector<PresetEntry> cachedPresets_;
    std::vector<std::string> cachedGenres_;

    jujidaw::modules::MidiEventRing<512> midiRing_;
    std::mutex panelMutex_;
    jujidaw::felucca::SpscRing<PanelCommand, 128> panelRing_;

    jujidaw::modules::RateAdapter<kRateBlockFrames> rateAdapter_;
    jujidaw::modules::MultiBusRateAdapter<kRateBlockFrames, Fm1CoreOps::kMaxSubBuses> multiBusRateAdapter_;
    std::array<float, kRateBlockFrames> renderL_{};
    std::array<float, kRateBlockFrames> renderR_{};
    std::array<std::array<float, kRateBlockFrames>, Fm1CoreOps::kMaxSubBuses> busRenderL_{};
    std::array<std::array<float, kRateBlockFrames>, Fm1CoreOps::kMaxSubBuses> busRenderR_{};
    std::array<float*, Fm1CoreOps::kMaxSubBuses> busPtrL_{};
    std::array<float*, Fm1CoreOps::kMaxSubBuses> busPtrR_{};
    bool prevMultiBusActive_ = false;

    // OLED triple-buffer + live telemetry (allocated lazily off audio thread in bootCoreLocked)
    std::atomic<bool> screenActive_{false};
    std::atomic<uint32_t> screenGeneration_{0};
    std::atomic<int> screenReadSlot_{0};
    std::unique_ptr<uint16_t[]> screenBuffers_;
    uint32_t lastScreenDraws_ = 0;
    int screenCooldownFrames_ = 0;

    std::atomic<uint32_t> ledButtons_{0};
    std::atomic<uint32_t> ledKeys_{0};
    std::atomic<bool> playing_{false};
    std::atomic<uint32_t> bpm_{120};
    std::atomic<uint32_t> voicesSounding_{0};
    std::atomic<bool> clockSyncEnabled_{false};
    std::atomic<int> selectedTrack_{0};
    std::atomic<uint64_t> pendingSelectTrackPack_{0};
    std::atomic<uint32_t> nextSelectTrackSeq_{0};
    std::array<std::atomic<int>, kMaxChannelsCap> channelPrograms_{};
    std::array<std::atomic<uint64_t>, kMaxChannelsCap> pendingProgramPack_{};
    std::array<std::atomic<uint32_t>, kMaxChannelsCap> nextProgramSeq_{};
    std::array<int, kMaxChannelsCap> lastChannelEng_{};
    std::array<int, kMaxChannelsCap> lastChannelPreset_{};

    bool prevTransportPlaying_ = false;
    bool prevClockSyncEnabled_ = false;
    double clockPhaseSamples_ = 0.0;

    // Audio-thread binary state save/load handshake (pre-allocated in bootCoreLocked)
    mutable std::mutex stateOpMutex_;
    std::vector<uint8_t> stateBuf_;
    std::array<std::vector<int16_t>, kMaxUserSampleSlots> activeUserSamplePcm_;
    std::vector<int16_t> pendingSamplePcm_;
    int pendingSampleSlot_ = 0;
    int pendingSampleRate_ = 44100;
    std::array<char, 32> pendingSampleName_{};
    std::atomic<int> stateHandoff_{static_cast<int>(StateHandoff::IDLE)};
    std::atomic<bool> stateAudioInFlight_{false};
    std::atomic<size_t> stateLen_{0};
    std::atomic<int> stateResult_{0};
    LoadFadePhase loadFadePhase_ = LoadFadePhase::None;
    float loadFadeGain_ = 1.0f;

    // Audio resample capture (pre-allocated in startResample)
    std::mutex resampleMutex_;
    std::vector<float> resampleBuf_;
    std::atomic<bool> resampleActive_{false};
    std::atomic<bool> audioInResample_{false};
    std::atomic<int> resampleTargetFrames_{0};
    std::atomic<int> resampleWrittenFrames_{0};
    std::atomic<double> hostSampleRate_{48000.0};
};

}  // namespace jujidaw::fm1

#endif  // JUJIDAW_FM1_MODULE_HOST_H
