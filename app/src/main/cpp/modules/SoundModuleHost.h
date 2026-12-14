#ifndef JUJIDAW_MODULES_SOUND_MODULE_HOST_H
#define JUJIDAW_MODULES_SOUND_MODULE_HOST_H

#include <cstdint>

namespace jujidaw::modules {

/**
 * Audio-thread contract implemented by pluggable C/C++ synth & firmware modules
 * (e.g. Felucca, JIANT FM-1) hosted by AudioEngine and scheduled by Transport.
 *
 * All audio-callback methods (`prepareForBlock`, `needsProcessing`, `handlesTrack`,
 * `onMidiFromAudioThread`, `processToTracks`, `requestPanic`) MUST be lock-free,
 * allocation-free, log-free, and exception-free.
 */
class SoundModuleHost {
public:
    virtual ~SoundModuleHost() = default;

    /** Stable lowercase identifier (e.g. `"felucca"`, `"jiant"`). */
    virtual const char* moduleId() const noexcept = 0;

    /** Called off the audio thread at stream init/restart or offline render start. */
    virtual void init(double hostSampleRate) = 0;

    /** Update host sample rate during a route-change reopen without wiping module/panel state. */
    virtual void updateHostSampleRate(double hostSampleRate) { init(hostSampleRate); }

    /** Drain lock-free command/MIDI queues and pending panic once at block start. */
    virtual void prepareForBlock() noexcept = 0;

    /** Return true when this module needs per-sample `processToTracks` mixing for this block. */
    virtual bool needsProcessing() const noexcept = 0;

    /** O(1) audio-thread query returning true if [trackIndex] currently renders via this module. */
    virtual bool handlesTrack(int trackIndex) const noexcept = 0;

    /** Dispatch a scheduled MIDI channel message (0x80..0xEF) on the audio thread. */
    virtual void onMidiFromAudioThread(int trackIndex, uint8_t status, uint8_t d1, uint8_t d2) noexcept = 0;
    virtual void turnEncoderFromAudioThread(int /*role*/, int /*steps*/) noexcept {}

    /** Advance optional external transport clock sync once per audio block on the audio thread. */
    virtual void onTransportClock(bool playing, float bpm, int numFrames, double sampleRate) noexcept {
        (void)playing;
        (void)bpm;
        (void)numFrames;
        (void)sampleRate;
    }

    /** Render/accumulate one audio sample across `outputs[0..trackCount-1]`. */
    virtual void processToTracks(float* outputs, int trackCount) noexcept = 0;

    /**
     * Render/accumulate one stereo audio frame across `leftOutputs[0..trackCount-1]`
     * and `rightOutputs[0..trackCount-1]`. Default fallback snaps `leftOutputs` on the
     * stack (zero heap allocations) and mirrors the mono delta into `rightOutputs`.
     */
    virtual void processToTracksStereo(
        float* leftOutputs, float* rightOutputs, int trackCount) noexcept {
        if (leftOutputs == nullptr || trackCount <= 0) return;
        constexpr int kMaxFallbackTracks = 32;
        const int limit = (trackCount < kMaxFallbackTracks) ? trackCount : kMaxFallbackTracks;
        float before[kMaxFallbackTracks];
        for (int i = 0; i < limit; ++i) {
            before[i] = leftOutputs[i];
        }
        processToTracks(leftOutputs, limit);
        if (rightOutputs != nullptr) {
            for (int i = 0; i < limit; ++i) {
                rightOutputs[i] += (leftOutputs[i] - before[i]);
            }
        }
    }

    /** Arm an immediate silence/panic reset to execute on the next audio block. */
    virtual void requestPanic() noexcept = 0;
};

}  // namespace jujidaw::modules

#endif  // JUJIDAW_MODULES_SOUND_MODULE_HOST_H
