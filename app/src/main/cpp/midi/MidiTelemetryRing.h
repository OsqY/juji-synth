#ifndef JUJIDAW_MIDI_TELEMETRY_RING_H
#define JUJIDAW_MIDI_TELEMETRY_RING_H

#include "MidiStreamParser.h"
#include <array>
#include <atomic>
#include <cstdint>

namespace jujidaw::midi {

struct MidiTelemetryEvent {
    MidiMessageKind kind = MidiMessageKind::NoteOn;
    uint8_t channel = 0;
    uint8_t data1 = 0;
    uint8_t data2 = 0;
    uint8_t status = 0;
    int16_t pitchBend14 = 8192;
    uint8_t sysExLen = 0;
    uint8_t sysEx[32]{};
    uint8_t handledNatively = 0;
};

/**
 * Lock-free SPSC telemetry ring: native MIDI reader thread produces,
 * Kotlin UI/MidiLearn polling thread consumes.
 */
class MidiTelemetryRing {
public:
    static constexpr int kCapacity = 256;

    bool push(const MidiTelemetryEvent& event) {
        const int write = writePos_.load(std::memory_order_relaxed);
        const int nextWrite = (write + 1) % kCapacity;
        const int read = readPos_.load(std::memory_order_acquire);
        if (nextWrite == read) {
            return false; // full: drop newest cleanly without blocking
        }
        buffer_[write] = event;
        writePos_.store(nextWrite, std::memory_order_release);
        return true;
    }

    bool pop(MidiTelemetryEvent& out) {
        const int read = readPos_.load(std::memory_order_relaxed);
        const int write = writePos_.load(std::memory_order_acquire);
        if (read == write) {
            return false;
        }
        out = buffer_[read];
        readPos_.store((read + 1) % kCapacity, std::memory_order_release);
        return true;
    }

    void clear() {
        readPos_.store(writePos_.load(std::memory_order_acquire), std::memory_order_release);
    }

private:
    std::array<MidiTelemetryEvent, kCapacity> buffer_{};
    std::atomic<int> writePos_{0};
    std::atomic<int> readPos_{0};
};

} // namespace jujidaw::midi

#endif // JUJIDAW_MIDI_TELEMETRY_RING_H
