#ifndef JUJIDAW_JIANT_MODULE_HOST_H
#define JUJIDAW_JIANT_MODULE_HOST_H

#include "../modules/MidiEventRing.h"
#include "../modules/RateAdapter.h"
#include "../modules/SoundModuleHost.h"

#include <array>
#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

namespace jujidaw::jiant {

/**
 * C++20 SoundModuleHost wrapping JIANT's single-instance C firmware core.
 *
 * Audio-thread contract (`prepareForBlock`, `needsProcessing`, `handlesTrack`,
 * `onMidiFromAudioThread`, `processToTracks`, `requestPanic`): strictly lock-free,
 * zero heap allocations, zero JNI, zero logging. All producer calls use a mutex
 * solely among non-audio threads to push into the lock-free SPSC `midiRing_`.
 */
class JiantModuleHost final : public jujidaw::modules::SoundModuleHost {
public:
    static constexpr int kMaxTracks = 16;
    static constexpr int kMaxChannels = 6;
    static constexpr int kRateBlockFrames = 64;
    static constexpr double kNativeSampleRate = 44100.0;
    /** Stereo-to-mono sum (`0.5 * (L + R)`) scaled by `-6 dB` (`0.5`) = `0.25f`. */
    static constexpr float kOutputGain = 0.25f;

    struct PresetEntry {
        std::string name;
        std::string engine;
    };

    JiantModuleHost() noexcept;
    ~JiantModuleHost() override = default;

    JiantModuleHost(const JiantModuleHost&) = delete;
    JiantModuleHost& operator=(const JiantModuleHost&) = delete;

    // ---- SoundModuleHost interface ----
    const char* moduleId() const noexcept override { return "jiant"; }
    void init(double hostSampleRate) override;
    void prepareForBlock() noexcept override;
    bool needsProcessing() const noexcept override;
    bool handlesTrack(int trackIndex) const noexcept override;
    void onMidiFromAudioThread(int trackIndex, uint8_t status, uint8_t d1, uint8_t d2) noexcept override;
    void processToTracks(float* outputs, int trackCount) noexcept override;
    void requestPanic() noexcept override;

    // ---- Producer thread API (UI / MIDI / JNI) ----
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

    // ---- Metadata & diagnostics (non-audio) ----
    bool isBooted() const noexcept { return booted_.load(std::memory_order_acquire); }
    const char* firmwareVersion() const noexcept;
    int presetCount() const;
    std::string presetName(int index) const;
    std::string presetEngineName(int index) const;
    uint64_t droppedEventCount() const noexcept { return midiRing_.droppedCount(); }

private:
    std::array<std::atomic<int>, kMaxTracks> trackChannel_{};
    std::atomic<int> attachedCount_{0};
    std::atomic<bool> booted_{false};
    std::atomic<bool> panicPending_{false};

    mutable std::mutex producerMutex_;
    std::vector<PresetEntry> cachedPresets_;

    jujidaw::modules::MidiEventRing<512> midiRing_;
    jujidaw::modules::RateAdapter<kRateBlockFrames> rateAdapter_;
    std::array<float, kRateBlockFrames> renderL_{};
    std::array<float, kRateBlockFrames> renderR_{};
};

}  // namespace jujidaw::jiant

#endif  // JUJIDAW_JIANT_MODULE_HOST_H
