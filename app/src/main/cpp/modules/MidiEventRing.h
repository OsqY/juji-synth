#ifndef JUJIDAW_MODULES_MIDI_EVENT_RING_H
#define JUJIDAW_MODULES_MIDI_EVENT_RING_H

#include "../felucca/SpscRing.h"

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <mutex>

namespace jujidaw::modules {

/**
 * Fixed-size, trivially copyable 3-byte MIDI 1.0 channel message plus DAW track hint.
 */
struct MidiPacket {
    uint8_t status = 0;
    uint8_t d1 = 0;
    uint8_t d2 = 0;
    int8_t trackIndex = -1;

    static MidiPacket noteOn(int channel, int note, int velocity, int trackIndex = -1) noexcept {
        return MidiPacket{
            static_cast<uint8_t>(0x90u | (std::clamp(channel, 0, 15) & 0x0Fu)),
            static_cast<uint8_t>(std::clamp(note, 0, 127) & 0x7Fu),
            static_cast<uint8_t>(std::clamp(velocity, 0, 127) & 0x7Fu),
            static_cast<int8_t>(trackIndex),
        };
    }

    static MidiPacket noteOff(int channel, int note, int trackIndex = -1) noexcept {
        return MidiPacket{
            static_cast<uint8_t>(0x80u | (std::clamp(channel, 0, 15) & 0x0Fu)),
            static_cast<uint8_t>(std::clamp(note, 0, 127) & 0x7Fu),
            0u,
            static_cast<int8_t>(trackIndex),
        };
    }

    static MidiPacket cc(int channel, int ccNumber, int value7Bit, int trackIndex = -1) noexcept {
        return MidiPacket{
            static_cast<uint8_t>(0xB0u | (std::clamp(channel, 0, 15) & 0x0Fu)),
            static_cast<uint8_t>(std::clamp(ccNumber, 0, 127) & 0x7Fu),
            static_cast<uint8_t>(std::clamp(value7Bit, 0, 127) & 0x7Fu),
            static_cast<int8_t>(trackIndex),
        };
    }

    static MidiPacket programChange(int channel, int program, int trackIndex = -1) noexcept {
        return MidiPacket{
            static_cast<uint8_t>(0xC0u | (std::clamp(channel, 0, 15) & 0x0Fu)),
            static_cast<uint8_t>(std::clamp(program, 0, 127) & 0x7Fu),
            0u,
            static_cast<int8_t>(trackIndex),
        };
    }

    static MidiPacket pitchBend(int channel, int bend14Bit, int trackIndex = -1) noexcept {
        const int clamped = std::clamp(bend14Bit, 0, 16383);
        return MidiPacket{
            static_cast<uint8_t>(0xE0u | (std::clamp(channel, 0, 15) & 0x0Fu)),
            static_cast<uint8_t>(clamped & 0x7Fu),
            static_cast<uint8_t>((clamped >> 7) & 0x7Fu),
            static_cast<int8_t>(trackIndex),
        };
    }

    static MidiPacket allSoundOff(int channel, int trackIndex = -1) noexcept {
        return cc(channel, 120, 0, trackIndex);
    }
};

/**
 * Multi-producer-safe, audio-thread lock-free MIDI ring buffer.
 *
 * Producer threads serialize under `producerMutex_` while pushing into a wait-free
 * SPSC ring; the audio callback pops without locks, allocations, or blocking.
 */
template <std::size_t Capacity = 256>
class MidiEventRing {
public:
    MidiEventRing() noexcept = default;
    MidiEventRing(const MidiEventRing&) = delete;
    MidiEventRing& operator=(const MidiEventRing&) = delete;

    bool push(const MidiPacket& packet) {
        std::lock_guard<std::mutex> lock(producerMutex_);
        return ring_.push(packet);
    }

    bool pop(MidiPacket& out) noexcept {
        return ring_.pop(out);
    }

    bool empty() const noexcept {
        return ring_.empty();
    }

    uint64_t droppedCount() const noexcept {
        return ring_.droppedCount();
    }

    void drainDiscard() noexcept {
        MidiPacket discarded{};
        while (ring_.pop(discarded)) {
        }
    }

private:
    std::mutex producerMutex_;
    jujidaw::felucca::SpscRing<MidiPacket, Capacity> ring_;
};

}  // namespace jujidaw::modules

#endif  // JUJIDAW_MODULES_MIDI_EVENT_RING_H
