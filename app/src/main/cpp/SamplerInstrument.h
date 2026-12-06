#ifndef JUJIDAW_SAMPLER_INSTRUMENT_H
#define JUJIDAW_SAMPLER_INSTRUMENT_H

#include "Instrument.h"
#include "SampleBuffer.h"
#include "SamplerVoice.h"
#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <vector>

class SynthInstrument;
class AudioEngine;

constexpr int NUM_PADS = 32;     // 2 banks x 16 pads
constexpr int SAMPLER_POLYPHONY = 16;

// Configuration for one sampler pad.
struct PadConfig {
    // Owned by UI/worker threads under bufferMutex_; audio thread reads activeBuffer.
    std::shared_ptr<SampleBuffer> buffer;
    std::atomic<const SampleBuffer*> activeBuffer{nullptr};
    float pitch = 0.0f;          // semitones
    float pan = 0.0f;
    std::atomic<float> volume{1.0f};
    float attack = 0.0f;
    float release = 0.0f;
    float filterCutoff = 1.0f;
    float filterResonance = 0.0f;
    bool reverse = false;
    bool loop = false;
    bool oneShot = true;
    bool useFilter = false;
    std::atomic<bool> synthMode{false}; // if true, pad triggers synth instead
    std::atomic<int> feluccaPart{-1};   // >= 0 when synth pad routes to Felucca part
    int synthRootNote = 60;      // C4
};

class SamplerInstrument : public Instrument {
public:
    SamplerInstrument();

    void init(double sampleRate) override;
    float process() override;
    void noteOn(int midiNote, int velocity) override;
    void noteOff(int midiNote) override;
    void releasePad(int padIndex);
    /** Release only voices belonging to one mixer row. */
    void releasePadFromAudioThread(int padIndex, int trackIndex, uint64_t triggerId = 0);
    void panic() override;
    bool isActive() const override;

    // Pad management
    PadConfig& getPad(int index);
    const PadConfig& getPad(int index) const;
    std::shared_ptr<SampleBuffer> getPadBuffer(int index) const;
    void setPadBuffer(int index, std::shared_ptr<SampleBuffer> buffer);
    void clearPad(int index);
    void setPadFeluccaPart(int padIndex, int partIndex);
    int getPadFeluccaPart(int padIndex) const;

    // Apply SoundTouch time-stretch / pitch shift to a pad's buffer in place.
    // Returns true if the operation succeeded.
    bool timeStretchPad(int padIndex, double tempoChangePercent,
                        double pitchSemiTones, double rateChangePercent);

    // Chop a buffer into equal slices assigned to sequential pads starting at startPad.
    void chopSample(int sourcePad, int startPad, int numSlices);

    // Global controls
    void setMasterVolume(float volume);
    void setActiveBank(int bank); // 0 or 1
    int getActiveBank() const { return activeBank_; }

    // Forward synth-pad triggers to the per-pad synth pool via AudioEngine.
    // nullptr means synth-pad mode falls back to no-op.
    void setAudioEngine(AudioEngine* engine) { audioEngine_ = engine; }

    // Trigger a pad directly (used by the transport scheduler).
    void triggerPad(int padIndex, int velocity);
    /** Trigger from the audio callback without writing to the UI SPSC queue. */
    void triggerPadFromAudioThread(int padIndex, int velocity);
    /** Audio-callback trigger whose output is routed to `trackIndex`. */
    void triggerPadFromAudioThread(int padIndex, int velocity, int trackIndex, uint64_t triggerId = 0);

    // Add all active sampler and synth-pad voices to their destination rows.
    // The caller owns and clears `outputs`; this performs no allocation.
    void processToTracks(float* outputs, int trackCount);

private:
    double sampleRate_ = 48000.0;
    std::array<PadConfig, NUM_PADS> pads_;
    std::array<SamplerVoice, SAMPLER_POLYPHONY> voices_;
    float masterVolume_ = 1.0f;
    int activeBank_ = 0;
    std::atomic<int> activeVoiceCount_{0};
    AudioEngine* audioEngine_ = nullptr;  // for per-pad synth pool access
    uint64_t voiceAgeCounter_ = 0;

    struct RetiredBuffer {
        int padIndex = -1;
        uint64_t retiredEpoch = 0;
        std::shared_ptr<SampleBuffer> buffer;
    };
    mutable std::mutex bufferMutex_;
    std::vector<RetiredBuffer> retiredBuffers_;
    std::atomic<uint64_t> processEpoch_{0};
    std::atomic<uint32_t> pendingPadStopMask_{0};
    std::atomic<uint32_t> activePadMask_{0};

    void replacePadBufferLocked(int index, std::shared_ptr<SampleBuffer> buffer, bool stopVoices);
    void pruneRetiredBuffersLocked();

    int allocateVoice();
    int padIndexFromNote(int midiNote) const;
    void triggerPadInternal(int padIndex, int velocity, bool fromAudioThread, int trackIndex, uint64_t triggerId = 0);
    void releasePadInternal(int padIndex, int trackIndex, bool fromAudioThread, uint64_t triggerId = 0);
};

#endif // JUJIDAW_SAMPLER_INSTRUMENT_H
