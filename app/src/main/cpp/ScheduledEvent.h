#ifndef JUJIDAW_SCHEDULED_EVENT_H
#define JUJIDAW_SCHEDULED_EVENT_H

#include <algorithm>
#include <cstdint>
#include <cstring>

namespace jujidaw {

enum class ScheduledEventType : uint8_t {
    NOTE_ON = 0,
    NOTE_OFF = 1,
    PAD_TRIGGER = 2,
    AUTOMATION = 3,
    TRANSPORT = 4,
    PAD_RELEASE = 5,
    TRANSPORT_RESET = 6,
    MIDI_CC = 7,
    PITCH_BEND = 8,
    PROGRAM_CHANGE = 9,
    AFTERTOUCH = 10,
    SYNTH_PARAM = 11,
    FELUCCA_PARAM = 12,
    FM1_ENCODER = 13,
    FM1_BUTTON = 14,
    FELUCCA_NOTE_ON = 15,
    FELUCCA_NOTE_OFF = 16,
    PAD_SYNTH_NOTE_ON = 17,
    PAD_SYNTH_NOTE_OFF = 18,
    SAMPLER_PAD_TRIGGER = 19,
    TRANSPORT_LOOP = 20
};

/**
 * A lightweight event scheduled by the Kotlin transport and consumed on the
 * audio thread. Events with targetSample >= 0 fire at the exact sample
 * position (sample-accurate). Events with targetSample < 0 (default) fire
 * at buffer boundary for backward compatibility.
 *
 * targetSample represents the absolute sample offset on the transport clock
 * at which the event should fire. It is set by the Kotlin scheduler and
 * checked against the current buffer range in firePendingEvents.
 */
struct ScheduledEvent {
    ScheduledEventType type = ScheduledEventType::NOTE_ON;
    int trackIndex = 0; // 0..15 mixer channel

    /** Absolute sample at which this event should fire, or -1 for ASAP. */
    int64_t targetSample = -1;

    union EventData {
        struct {
            int note;
            float velocity;
        } noteEvent;
        struct {
            int padIndex;
            float velocity;
            uint64_t triggerId;
        } padTrigger;
        struct {
            int paramIndex;
            float value;
        } automation;
        struct {
            uint8_t playing;
            uint8_t recording;
            float tempoBpm;
        } transport;
        struct {
            int64_t sample;
            uint8_t playing;
            uint8_t recording;
        } reset;
        struct {
            uint8_t status;
            uint8_t d1;
            uint8_t d2;
        } midi;
        struct {
            int16_t targetIndex;
            int16_t paramOrBit;
            float value;
            uint8_t flag;
        } param;
        struct {
            int padIndex;
            int note;
            float velocity;
        } padSynthNote;
        struct {
            uint8_t enabled;
            int64_t startTick;
            int64_t endTick;
        } loop;

        EventData() { std::memset(this, 0, sizeof(*this)); }
        ~EventData() = default;
    } data;

    ScheduledEvent() = default;

    /** @param targetSample Absolute sample position, or -1 for ASAP (buffer boundary). */
    static ScheduledEvent makeNoteOn(int track, int note, float velocity,
                                     int64_t targetSample = -1) {
        ScheduledEvent e;
        e.type = ScheduledEventType::NOTE_ON;
        e.trackIndex = track;
        e.targetSample = targetSample;
        e.data.noteEvent.note = note;
        e.data.noteEvent.velocity = velocity;
        return e;
    }

    /** @param targetSample Absolute sample position, or -1 for ASAP (buffer boundary). */
    static ScheduledEvent makeNoteOff(int track, int note,
                                      int64_t targetSample = -1) {
        ScheduledEvent e;
        e.type = ScheduledEventType::NOTE_OFF;
        e.trackIndex = track;
        e.targetSample = targetSample;
        e.data.noteEvent.note = note;
        e.data.noteEvent.velocity = 0.0f;
        return e;
    }

    /** @param targetSample Absolute sample position, or -1 for ASAP (buffer boundary). */
    static ScheduledEvent makePadTrigger(int track, int padIndex, float velocity,
                                          int64_t targetSample = -1, uint64_t triggerId = 0) {
        ScheduledEvent e;
        e.type = ScheduledEventType::PAD_TRIGGER;
        e.trackIndex = track;
        e.targetSample = targetSample;
        e.data.padTrigger.padIndex = padIndex;
        e.data.padTrigger.velocity = velocity;
        e.data.padTrigger.triggerId = triggerId;
        return e;
    }

    static ScheduledEvent makeAutomation(int track, int paramIndex, float value,
                                          int64_t targetSample = -1) {
        ScheduledEvent e;
        e.type = ScheduledEventType::AUTOMATION;
        e.trackIndex = track;
        e.targetSample = targetSample;
        e.data.automation.paramIndex = paramIndex;
        e.data.automation.value = value;
        return e;
    }

    static ScheduledEvent makePadRelease(int track, int padIndex,
                                         int64_t targetSample = -1, uint64_t triggerId = 0) {
        ScheduledEvent e;
        e.type = ScheduledEventType::PAD_RELEASE;
        e.trackIndex = track;
        e.targetSample = targetSample;
        e.data.padTrigger.padIndex = padIndex;
        e.data.padTrigger.triggerId = triggerId;
        return e;
    }

    static ScheduledEvent makeTransportReset(int64_t sample = 0,
                                              bool playing = false,
                                              bool recording = false) {
        ScheduledEvent e;
        e.type = ScheduledEventType::TRANSPORT_RESET;
        e.targetSample = -1;
        e.data.reset.sample = sample;
        e.data.reset.playing = playing ? 1u : 0u;
        e.data.reset.recording = recording ? 1u : 0u;
        return e;
    }

    static ScheduledEvent makeTransport(bool playing, bool recording, float tempoBpm,
                                          int64_t targetSample = -1) {
        ScheduledEvent e;
        e.type = ScheduledEventType::TRANSPORT;
        e.targetSample = targetSample;
        e.data.transport.playing = playing ? 1u : 0u;
        e.data.transport.recording = recording ? 1u : 0u;
        e.data.transport.tempoBpm = tempoBpm;
        return e;
    }

    static ScheduledEvent makeMidiCc(int track, int ccNumber, int value7Bit,
                                     int64_t targetSample = -1) {
        ScheduledEvent e;
        e.type = ScheduledEventType::MIDI_CC;
        e.trackIndex = track;
        e.targetSample = targetSample;
        e.data.midi.status = 0xB0u;
        e.data.midi.d1 = static_cast<uint8_t>(ccNumber & 0x7F);
        e.data.midi.d2 = static_cast<uint8_t>(value7Bit & 0x7F);
        return e;
    }

    static ScheduledEvent makePitchBend(int track, int bend14Bit, int64_t targetSample = -1) {
        int clamped = std::clamp(bend14Bit, 0, 16383);
        ScheduledEvent e;
        e.type = ScheduledEventType::PITCH_BEND;
        e.trackIndex = track;
        e.targetSample = targetSample;
        e.data.midi.status = 0xE0u;
        e.data.midi.d1 = static_cast<uint8_t>(clamped & 0x7F);
        e.data.midi.d2 = static_cast<uint8_t>((clamped >> 7) & 0x7F);
        return e;
    }

    static ScheduledEvent makeProgramChange(int track, int program, int64_t targetSample = -1) {
        ScheduledEvent e;
        e.type = ScheduledEventType::PROGRAM_CHANGE;
        e.trackIndex = track;
        e.targetSample = targetSample;
        e.data.midi.status = 0xC0u;
        e.data.midi.d1 = static_cast<uint8_t>(program & 0x7F);
        e.data.midi.d2 = 0u;
        return e;
    }

    static ScheduledEvent makeAftertouch(int track, int d1, int d2) {
        ScheduledEvent e;
        e.type = ScheduledEventType::AFTERTOUCH;
        e.trackIndex = track;
        e.data.midi.d1 = static_cast<uint8_t>(d1 & 0x7F);
        e.data.midi.d2 = static_cast<uint8_t>(d2 & 0x7F);
        return e;
    }

    static ScheduledEvent makeSynthParam(int track, int paramId, float value) {
        ScheduledEvent e;
        e.type = ScheduledEventType::SYNTH_PARAM;
        e.trackIndex = track;
        e.data.param.targetIndex = static_cast<int16_t>(track);
        e.data.param.paramOrBit = static_cast<int16_t>(paramId);
        e.data.param.value = value;
        return e;
    }

    static ScheduledEvent makeFeluccaParam(int track, int paramId, float normalized) {
        ScheduledEvent e;
        e.type = ScheduledEventType::FELUCCA_PARAM;
        e.trackIndex = track;
        e.data.param.targetIndex = static_cast<int16_t>(track);
        e.data.param.paramOrBit = static_cast<int16_t>(paramId);
        e.data.param.value = normalized;
        return e;
    }

    static ScheduledEvent makeFm1Encoder(int moduleIndex, int encoderIdx, float normalized) {
        ScheduledEvent e;
        e.type = ScheduledEventType::FM1_ENCODER;
        e.data.param.targetIndex = static_cast<int16_t>(moduleIndex);
        e.data.param.paramOrBit = static_cast<int16_t>(encoderIdx);
        e.data.param.value = normalized;
        return e;
    }

    static ScheduledEvent makeFm1Button(int moduleIndex, int bit, bool pressed) {
        ScheduledEvent e;
        e.type = ScheduledEventType::FM1_BUTTON;
        e.data.param.targetIndex = static_cast<int16_t>(moduleIndex);
        e.data.param.paramOrBit = static_cast<int16_t>(bit);
        e.data.param.flag = pressed ? 1u : 0u;
        return e;
    }

    static ScheduledEvent makeFeluccaNoteOn(int track, int note, int velocity) {
        ScheduledEvent e;
        e.type = ScheduledEventType::FELUCCA_NOTE_ON;
        e.trackIndex = track;
        e.data.noteEvent.note = note;
        e.data.noteEvent.velocity = static_cast<float>(velocity);
        return e;
    }

    static ScheduledEvent makeFeluccaNoteOff(int track, int note) {
        ScheduledEvent e;
        e.type = ScheduledEventType::FELUCCA_NOTE_OFF;
        e.trackIndex = track;
        e.data.noteEvent.note = note;
        return e;
    }

    static ScheduledEvent makePadSynthNoteOn(int padIndex, int note, float velocity) {
        ScheduledEvent e;
        e.type = ScheduledEventType::PAD_SYNTH_NOTE_ON;
        e.trackIndex = 1;
        e.data.padSynthNote.padIndex = padIndex;
        e.data.padSynthNote.note = note;
        e.data.padSynthNote.velocity = velocity;
        return e;
    }

    static ScheduledEvent makePadSynthNoteOff(int padIndex, int note) {
        ScheduledEvent e;
        e.type = ScheduledEventType::PAD_SYNTH_NOTE_OFF;
        e.trackIndex = 1;
        e.data.padSynthNote.padIndex = padIndex;
        e.data.padSynthNote.note = note;
        e.data.padSynthNote.velocity = 0.0f;
        return e;
    }

    static ScheduledEvent makeSamplerPadTrigger(int padIndex, int velocity) {
        ScheduledEvent e;
        e.type = ScheduledEventType::SAMPLER_PAD_TRIGGER;
        e.trackIndex = 1;
        e.data.padTrigger.padIndex = padIndex;
        e.data.padTrigger.velocity = static_cast<float>(velocity);
        return e;
    }

    static ScheduledEvent makeTransportLoop(bool enabled, int64_t startTick, int64_t endTick) {
        ScheduledEvent e;
        e.type = ScheduledEventType::TRANSPORT_LOOP;
        e.data.loop.enabled = enabled ? 1u : 0u;
        e.data.loop.startTick = startTick;
        e.data.loop.endTick = endTick;
        return e;
    }
};

} // namespace jujidaw

#endif // JUJIDAW_SCHEDULED_EVENT_H
