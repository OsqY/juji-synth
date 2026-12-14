#ifndef JUJIDAW_FELUCCA_SYNTH_HOST_H
#define JUJIDAW_FELUCCA_SYNTH_HOST_H

#include "Instrument.h"
#include "SpscRing.h"
#include "felucca_bank.h"
#include "../modules/SoundModuleHost.h"

#include <array>
#include <atomic>
#include <cstdint>
#include <mutex>

namespace jujidaw::felucca {

/**
 * C++20 host bridging the multi-rate C Felucca bank to JujiDAW's AudioEngine.
 *
 * Threading contract:
 *  - Audio thread (`processToTracks`, `process`, `noteOnFromAudioThread`,
 *    `noteOffFromAudioThread`, `panic`, `requestPanic`): strictly lock-free,
 *    zero heap allocations, zero logging, zero JNI.
 *  - Producer threads (UI / MIDI): serialized internally by `producerMutex_`
 *    before pushing discrete events to the SPSC ring and managing part leases.
 *  - `init(sampleRate)`: called off the audio thread at stream start/restart.
 */
class FeluccaSynthHost final : public Instrument, public jujidaw::modules::SoundModuleHost {
public:
    static constexpr int kMaxParts = FE_NPART;
    static constexpr int kMaxTracks = 16;
    static constexpr std::size_t kEventQueueCapacity = 256;

    FeluccaSynthHost() noexcept;
    ~FeluccaSynthHost() override = default;

    FeluccaSynthHost(const FeluccaSynthHost&) = delete;
    FeluccaSynthHost& operator=(const FeluccaSynthHost&) = delete;

    // ---- SoundModuleHost / Instrument interface ----
    const char* moduleId() const noexcept override { return "felucca"; }
    void init(double sampleRate) override;
    float process() override;
    void noteOn(int note, int velocity) override;
    void noteOff(int note) override;
    void panic() override;
    bool isActive() const override;

    // ---- Audio-thread / mixer integration ----
    /** Drain pending panic and ring events once per audio buffer before Transport dispatches notes. */
    void prepareForBlock() noexcept override;
    /** O(1) audio-thread lookup of the Felucca part bound to `trackIndex`, or -1 if none. */
    int audioPartForTrack(int trackIndex) const noexcept;
    bool handlesTrack(int trackIndex) const noexcept override { return audioPartForTrack(trackIndex) >= 0; }
    void onMidiFromAudioThread(int trackIndex, uint8_t status, uint8_t d1, uint8_t d2) noexcept override;
    void processToTracks(float* outputs, int trackCount) noexcept override;
    void noteOnFromAudioThread(int part, int note, int velocity, int trackIndex = -1) noexcept;
    void noteOffFromAudioThread(int part, int note) noexcept;
    void requestPanic() noexcept override;
    bool needsProcessing() const noexcept override;

    // ---- Producer lease & control API (UI / MIDI threads) ----
    /** Acquire a part bound to `trackIndex` (0..kMaxTracks-1). Returns 0 on failure. */
    uint64_t acquirePart(int trackIndex);
    /** Acquire a part whose audio routes to `outputTrack` without claiming `trackToPart_[outputTrack]`. */
    uint64_t acquireDetachedPart(int outputTrack = 1);
    void releasePart(uint64_t handle);
    int partIndexForHandle(uint64_t handle) const;
    bool bindTrack(uint64_t handle, int trackIndex);
    bool selectEngine(uint64_t handle, int engineId);
    bool loadPreset(uint64_t handle, int presetIndex);
    bool setParam(uint64_t handle, int paramId, float normalizedValue);
    void setParamFromAudioThread(int trackIndex, int paramId, float normalizedValue) noexcept;
    bool setPartOutputGain(uint64_t handle, float gain);
    bool noteOn(uint64_t handle, int note, int velocity);
    bool noteOff(uint64_t handle, int note);
    bool allNotesOff(uint64_t handle, bool hard = false);
    /** Producer-thread note trigger targeting an explicit part slot (e.g. a synth pad). */
    bool noteOnPart(int part, int note, int velocity, int trackIndex = -1);
    /** Producer-thread note release targeting an explicit part slot. */
    bool noteOffPart(int part, int note);

    // ---- Diagnostics ----
    double getSampleRate() const noexcept { return sampleRate_.load(std::memory_order_acquire); }
    int32_t getBankSampleRate() const noexcept { return bankSampleRate_.load(std::memory_order_acquire); }
    bool isResampling() const noexcept { return resampling_.load(std::memory_order_acquire); }
    uint64_t getDroppedEventCount() const noexcept { return eventRing_.droppedCount(); }
    int getActivePartCount() const noexcept { return leasedCount_.load(std::memory_order_acquire); }

    // ---- Read-only descriptor metadata (rate-independent) ----
    static int32_t engineCount() noexcept { return fe48000_engine_count(); }
    static const char* engineName(int32_t engine) noexcept { return fe48000_engine_name(engine); }
    static const char* enginePageTitle(int32_t engine, int32_t page) noexcept {
        return fe48000_engine_page_title(engine, page);
    }
    static int32_t engineHomeKnob(int32_t engine, int32_t slot) noexcept {
        return fe48000_engine_home_knob(engine, slot);
    }
    static int32_t enginePresetCount(int32_t engine) noexcept {
        return fe48000_engine_preset_count(engine);
    }
    static const char* enginePresetName(int32_t engine, int32_t preset) noexcept {
        return fe48000_engine_preset_name(engine, preset);
    }
    static int32_t enginePresetFx(int32_t engine, int32_t preset, int32_t slot) noexcept {
        return fe48000_engine_preset_fx(engine, preset, slot);
    }
    static const char* paramLabel(int32_t engine, int32_t p) noexcept {
        return fe48000_param_label(engine, p);
    }
    static int32_t paramFmt(int32_t engine, int32_t p) noexcept {
        return fe48000_param_fmt(engine, p);
    }
    static const char* paramEnumName(int32_t engine, int32_t p, int32_t index) noexcept {
        return fe48000_param_enum_name(engine, p, index);
    }
    static const char* paramUnit(int32_t engine, int32_t p) noexcept {
        return fe48000_param_unit(engine, p);
    }
    static int32_t paramMin(int32_t engine, int32_t p) noexcept {
        return fe48000_param_min(engine, p);
    }
    static int32_t paramMax(int32_t engine, int32_t p) noexcept {
        return fe48000_param_max(engine, p);
    }
    static int32_t paramDef(int32_t engine, int32_t p) noexcept {
        return fe48000_param_def(engine, p);
    }

private:
    enum class EventType : uint8_t {
        BindTrack,
        SelectEngine,
        LoadPreset,
        NoteOn,
        NoteOff,
        AllOff,
    };

    struct Event {
        EventType type{};
        uint8_t part = 0;
        int16_t arg1 = 0;
        int16_t arg2 = 0;
    };

    struct BankVTable {
        void (*bank_reset)(void) = nullptr;
        int32_t (*sample_rate)(void) = nullptr;
        int32_t (*param_min)(int32_t, int32_t) = nullptr;
        int32_t (*param_max)(int32_t, int32_t) = nullptr;
        int32_t (*param_def)(int32_t, int32_t) = nullptr;
        void (*part_set_engine)(int32_t, int32_t) = nullptr;
        int32_t (*part_get_engine)(int32_t) = nullptr;
        void (*part_set_param)(int32_t, int32_t, int32_t) = nullptr;
        void (*part_load_preset)(int32_t, int32_t) = nullptr;
        void (*part_note_on)(int32_t, int32_t, int32_t) = nullptr;
        void (*part_note_off)(int32_t, int32_t) = nullptr;
        void (*part_all_off)(int32_t, int32_t) = nullptr;
        uint32_t (*part_render)(int32_t, int32_t*) = nullptr;
        int32_t (*part_active_voices)(int32_t) = nullptr;
    };

    struct ProducerPartState {
        bool leased = false;
        bool trackBound = true;
        uint32_t generation = 1;
        int32_t trackIndex = -1;
        int32_t engineId = FE_ENGINE_ANALOG;
        int32_t lastPreset = -1;
        uint32_t overriddenMask = 0;
    };

    struct AudioPartState {
        std::array<float, FE_CTL> blockCache{};
        int cachePos = FE_CTL;
        bool bankSounding = false;
        bool trackBound = true;
        float prevSample = 0.0f;
        float currSample = 0.0f;
        double resamplePhase = 1.0;
        bool resamplerPrimed = false;
        float lastOutput = 0.0f;
        float fadeStart = 0.0f;
        int fadeRemaining = 0;
        int32_t trackIndex = -1;
    };

    uint64_t acquirePartInternal(int trackIndex, bool trackBound);

    static BankVTable makeBankVTable(int32_t rate) noexcept;
    static constexpr float kOutputScale = 0.5f / 32768.0f;
    static constexpr int kSwitchFadeSamples = FE_CTL;

    int decodeHandleLocked(uint64_t handle) const noexcept;
    void resetNormalizedDefaultsLocked(int part, int engineId) noexcept;
    void drainEvents() noexcept;
    void applyDirtyParams(int part) noexcept;
    void applySingleParam(int part, int paramId, float normalized) noexcept;
    void executePanic() noexcept;
    float pullBankSample(int part) noexcept;
    float renderPartSample(int part) noexcept;

    // Rate & bank selection (updated off audio thread in init())
    BankVTable bank_{};
    std::atomic<double> sampleRate_{48000.0};
    std::atomic<int32_t> bankSampleRate_{48000};
    std::atomic<bool> resampling_{false};
    double resampleStep_{1.0};

    // Producer-side state (never accessed by audio thread)
    mutable std::mutex producerMutex_;
    std::array<ProducerPartState, kMaxParts> producerParts_{};
    std::atomic<int32_t> leasedCount_{0};

    // Lock-free cross-thread transport
    SpscRing<Event, kEventQueueCapacity> eventRing_;
    std::array<std::array<std::atomic<float>, FE_P_COUNT>, kMaxParts> normalizedParams_{};
    std::array<std::atomic<uint32_t>, kMaxParts> paramDirtyMask_{};
    std::array<std::atomic<float>, kMaxParts> partOutputGains_{};
    std::atomic<bool> pendingPanic_{false};
    std::atomic<bool> anySounding_{false};

    // Audio-thread-only rendering state
    std::array<AudioPartState, kMaxParts> audioParts_{};
    std::array<int8_t, kMaxTracks> trackToPart_{};
    std::array<int32_t, FE_CTL> scratchBlock_{};
};

}  // namespace jujidaw::felucca

#endif  // JUJIDAW_FELUCCA_SYNTH_HOST_H
