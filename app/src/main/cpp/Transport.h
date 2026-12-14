#ifndef JUJIDAW_TRANSPORT_H
#define JUJIDAW_TRANSPORT_H

#include "ArrangementSchedule.h"
#include "EventQueue.h"
#include "TripleBuffer.h"
#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <mutex>

class AudioEngine;

namespace jujidaw {

struct TransportSnapshot {
    int64_t currentSample = 0;
    int64_t currentTick = 0;
    float tempoBpm = 120.0f;
    bool playing = false;
    bool recording = false;
    bool loopEnabled = false;
};

/**
 * Authoritative sample-accurate DAW transport and arrangement scheduler.
 *
 * Owned by AudioEngine. Both live Oboe callbacks and offline WAV rendering
 * execute the exact same beginBlock() / processFrame() / endBlock() path.
 */
class Transport {
public:
    static constexpr size_t kMaxPendingEvents = 4096;
    static constexpr double kPpq = 480.0;

    Transport() = default;

    void init(int sampleRate);

    /** Update sample rate in place without resetting transport playhead, tempo, or loop state. */
    void updateSampleRate(int sampleRate) { sampleRate_ = (sampleRate > 0) ? sampleRate : 48000; }

    /** Off-thread: publish a sorted arrangement/pattern schedule snapshot into the TripleBuffer. */
    void loadArrangementSchedule(const ArrangementSchedule& schedule);

    /** Audio-thread: drain JNI & MIDI SPSC queues, handle reset barriers, fire ASAP events, and sync schedule. */
    void beginBlock(AudioEngine& engine, EventQueue& jniQueue, EventQueue& midiQueue);

    /** Audio-thread: advance 1 sample and fire any sample-accurate queued or scheduled events. */
    void processFrame(AudioEngine& engine);

    /** Audio-thread: publish atomic TransportSnapshot for UI polling. */
    void endBlock();

    // Direct position / state control
    void setPlaying(bool playing) { playing_ = playing; }
    void setRecording(bool recording) { recording_ = recording; }
    void setTempo(float bpm) { if (bpm > 0.0f) tempoBpm_ = bpm; }
    void setLoop(bool enabled, int64_t startSample, int64_t endSample);
    void setLoopTicks(bool enabled, int64_t startTick, int64_t endTick);

    void setCurrentSample(int64_t sample);
    int64_t getCurrentSample() const { return snapSample_.load(std::memory_order_acquire); }
    int64_t getCurrentTick() const { return snapTick_.load(std::memory_order_acquire); }
    TransportSnapshot getSnapshot() const;

    void clearPendingEvents() { pendingCount_ = 0; }

    void setAutomationWriteTouch(int trackIndex, int paramIndex, bool active) noexcept;
    void clearAutomationWriteTouches() noexcept;
    bool isAutomationWriteTouched(int trackIndex, int paramIndex) const noexcept;
    void resetAutomationPlaybackState() noexcept;

    bool isPlaying() const { return playing_; }
    bool isRecording() const { return recording_; }
    float getTempo() const { return tempoBpm_; }
    bool isLoopEnabled() const { return loopEnabled_; }
    int64_t getLoopStartTick() const { return loopStartTick_; }
    int64_t getLoopEndTick() const { return loopEndTick_; }

    /** Offline render lifecycle (called off-audio-thread while Oboe is stopped). */
    void prepareOfflineRender();
    void restoreAfterOfflineRender(bool prevLoopEnabled, int64_t prevLoopStartTick, int64_t prevLoopEndTick);

private:
    void fireImmediateEvent(AudioEngine& engine, const ScheduledEvent& event);
    void fireScheduleRange(AudioEngine& engine, double startTick, double endTick);
    void fireScheduleEvent(AudioEngine& engine, const ScheduleEvent& ev);
    void releaseActiveScheduledNotes(AudioEngine& engine);
    void seekScheduleCursorToTick(double tick);
    double sampleToTick(int64_t sample) const;
    int64_t tickToSample(int64_t tick) const;

    int sampleRate_ = 48000;
    int64_t currentSample_ = 0;
    double currentTick_ = 0.0;
    bool playing_ = false;
    bool recording_ = false;
    float tempoBpm_ = 120.0f;

    bool loopEnabled_ = false;
    int64_t loopStartTick_ = 0;
    int64_t loopEndTick_ = 0;

    // Atomic UI snapshot
    std::atomic<int64_t> snapSample_{0};
    std::atomic<int64_t> snapTick_{0};
    std::atomic<float> snapTempoBpm_{120.0f};
    std::atomic<bool> snapPlaying_{false};
    std::atomic<bool> snapRecording_{false};
    std::atomic<bool> snapLoopEnabled_{false};

    // Pre-allocated pending event buffer (zero audio-thread allocations)
    std::array<ScheduledEvent, kMaxPendingEvents> pendingEvents_{};
    size_t pendingCount_ = 0;

    // Triple-buffered arrangement/pattern schedule
    std::mutex scheduleWriterMutex_;
    TripleBuffer<ArrangementSchedule> scheduleBuffer_;
    size_t scheduleCursor_ = 0;
    uint32_t lastScheduleGeneration_ = 0;

    // Active scheduled notes per track (128-bit mask per track) for clean loop/stop release
    std::array<std::array<uint64_t, 2>, 16> activeScheduledNotes_{};

    static constexpr int kMaxActiveWriteSlots = 8;
    std::array<std::atomic<int32_t>, kMaxActiveWriteSlots> activeWriteSlots_{};

    static constexpr int8_t kFm1EncoderNeutralStep = 64;
    std::array<std::array<int8_t, 7>, 16> fm1EncoderLastStep_{};
};

} // namespace jujidaw

#endif // JUJIDAW_TRANSPORT_H
