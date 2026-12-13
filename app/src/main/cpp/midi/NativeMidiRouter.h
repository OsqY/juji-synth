#ifndef JUJIDAW_NATIVE_MIDI_ROUTER_H
#define JUJIDAW_NATIVE_MIDI_ROUTER_H

#include "MidiStreamParser.h"
#include "MidiTelemetryRing.h"
#include "../TripleBuffer.h"
#include <array>
#include <cstdint>
#include <mutex>

class AudioEngine;

namespace jujidaw::midi {

enum class NativeMidiInputKind : uint8_t {
    ControlChange = 0,
    Note = 1,
    PitchBend = 2,
    ChannelPressure = 3,
    ProgramChange = 4,
};

enum class NativeMidiTargetKind : uint8_t {
    SynthParam = 0,
    MixerTrackFader = 1,
    MixerTrackPan = 2,
    MixerTrackMute = 3,
    MixerTrackSolo = 4,
    MixerTrackArm = 5,
    MixerSendA = 6,
    MixerSendB = 7,
    MixerMasterFader = 8,
    FeluccaParam = 9,
    Fm1Encoder = 10,
    Fm1Button = 11,
    Fm1Cc = 12,
};

enum class NativeNoteTargetKind : uint8_t {
    SubtractiveTrack = 0,
    FeluccaTrack = 1,
    ModuleTrack = 2,
    SamplerPad = 3,
    SynthPad = 4,
};

struct NativeMidiMappingEntry {
    uint8_t inputKind = 0;
    int8_t channel = -1; // -1 = any channel, 0..15 = specific channel
    uint8_t ccOrNote = 0;
    uint8_t targetKind = 0;
    int16_t targetTrackOrModule = 0;
    int16_t targetParamOrBit = 0;
    float minVal = 0.0f;
    float maxVal = 1.0f;
    uint8_t flags = 0; // bit 0: relative encoder, bit 1: pulse button
};

struct NativeMidiRoutingSnapshot {
    static constexpr size_t kMaxMappings = 256;

    uint8_t noteTargetKind = 0;
    int8_t activeTrack = 0;
    int8_t activePadIndex = 0;
    int8_t activeModuleIndex = -1;
    uint8_t learnModeActive = 0;
    uint16_t mappingCount = 0;
    std::array<NativeMidiMappingEntry, kMaxMappings> mappings{};
};

/**
 * Lock-free native MIDI router consuming [MidiStreamParser] messages on the
 * dedicated AMidi reader thread, dispatching audio-critical events to [AudioEngine]'s
 * dedicated MIDI SPSC queues, and emitting [MidiTelemetryEvent]s for UI mirroring.
 */
class NativeMidiRouter {
public:
    NativeMidiRouter() = default;

    /** Called from JNI/UI thread to publish a new routing & bank snapshot. */
    void updateRoutingSnapshot(const NativeMidiRoutingSnapshot& snapshot);

    /** Called on the dedicated AMidi reader thread for each framed message. */
    void handleMessage(const MidiMessage& msg, AudioEngine& engine, MidiTelemetryRing& telemetry);

    /** Release all sustained notes cleanly on device disconnect. */
    void releaseSustainedNotes(AudioEngine& engine);

private:
    const NativeMidiMappingEntry* findMapping(
        const NativeMidiRoutingSnapshot& snap,
        NativeMidiInputKind inputKind,
        uint8_t channel,
        uint8_t ccOrNote) const;

    bool dispatchMappedTarget(
        const NativeMidiMappingEntry& entry,
        float normalizedValue,
        bool isNoteOff,
        AudioEngine& engine);

    void dispatchNoteOn(const NativeMidiRoutingSnapshot& snap, uint8_t note, uint8_t velocity, AudioEngine& engine);
    void dispatchNoteOff(const NativeMidiRoutingSnapshot& snap, uint8_t note, AudioEngine& engine);

    std::mutex writerMutex_;
    jujidaw::TripleBuffer<NativeMidiRoutingSnapshot> routingBuffer_;

    uint16_t sustainMask_ = 0;
    std::array<std::array<uint64_t, 2>, 16> sustainedNotes_{};
};

} // namespace jujidaw::midi

#endif // JUJIDAW_NATIVE_MIDI_ROUTER_H
