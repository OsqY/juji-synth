#ifndef JUJIDAW_ARRANGEMENT_SCHEDULE_H
#define JUJIDAW_ARRANGEMENT_SCHEDULE_H

#include <array>
#include <cstddef>
#include <cstdint>

namespace jujidaw {

enum class ScheduleEventKind : uint8_t {
    NoteOn = 0,
    NoteOff = 1,
    PadTrigger = 2,
    PadRelease = 3,
    Automation = 4,
    AudioClipStart = 5,
    AudioClipStop = 6,
};

struct ScheduleEvent {
    int64_t tick = 0;
    ScheduleEventKind kind = ScheduleEventKind::NoteOn;
    uint8_t trackIndex = 0;
    int16_t data1 = 0; // MIDI note / padIndex / paramIndex / audioClipSlot
    float value = 0.0f; // velocity or normalized automation value
    uint64_t triggerId = 0;
    int32_t audioOffsetSamples = 0;
};

/**
 * Flat, pre-allocated, tick-sorted arrangement/pattern schedule snapshot
 * published from Kotlin into C++ via TripleBuffer<ArrangementSchedule>.
 */
struct ArrangementSchedule {
    static constexpr size_t kMaxEvents = 8192;

    uint32_t generation = 0;
    size_t count = 0;
    int64_t patternLoopLengthTicks = 0; // >0 for repeating sequencer launcher pattern
    std::array<ScheduleEvent, kMaxEvents> events{};
};

} // namespace jujidaw

#endif // JUJIDAW_ARRANGEMENT_SCHEDULE_H
