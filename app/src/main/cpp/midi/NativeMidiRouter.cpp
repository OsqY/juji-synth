#include "NativeMidiRouter.h"
#include "../AudioEngine.h"
#include "../MixerCommand.h"
#include "../ScheduledEvent.h"
#include <algorithm>
#include <cstring>

namespace jujidaw::midi {

void NativeMidiRouter::updateRoutingSnapshot(const NativeMidiRoutingSnapshot& snapshot) {
    std::lock_guard<std::mutex> lock(writerMutex_);
    NativeMidiRoutingSnapshot& dst = routingBuffer_.acquireWriteBuffer();
    dst = snapshot;
    routingBuffer_.publishWriteBuffer();
}

const NativeMidiMappingEntry* NativeMidiRouter::findMapping(
    const NativeMidiRoutingSnapshot& snap,
    NativeMidiInputKind inputKind,
    uint8_t channel,
    uint8_t ccOrNote) const {
    const uint16_t count = std::min<uint16_t>(snap.mappingCount, NativeMidiRoutingSnapshot::kMaxMappings);
    const NativeMidiMappingEntry* wildcardMatch = nullptr;
    for (uint16_t i = 0; i < count; ++i) {
        const auto& m = snap.mappings[i];
        if (m.inputKind != static_cast<uint8_t>(inputKind)) continue;
        if (inputKind == NativeMidiInputKind::ControlChange || inputKind == NativeMidiInputKind::Note) {
            if (m.ccOrNote != ccOrNote) continue;
        }
        if (m.channel == static_cast<int8_t>(channel)) {
            return &m;
        }
        if (m.channel < 0 && wildcardMatch == nullptr) {
            wildcardMatch = &m;
        }
    }
    return wildcardMatch;
}

bool NativeMidiRouter::dispatchMappedTarget(
    const NativeMidiMappingEntry& entry,
    float normalizedValue,
    bool isNoteOff,
    AudioEngine& engine) {
    const float clamped = std::clamp(normalizedValue, 0.0f, 1.0f);
    const float scaled = entry.minVal + clamped * (entry.maxVal - entry.minVal);
    const int track = std::clamp<int>(entry.targetTrackOrModule, 0, AudioEngine::MAX_TRACKS - 1);

    switch (static_cast<NativeMidiTargetKind>(entry.targetKind)) {
        case NativeMidiTargetKind::SynthParam:
            return engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeSynthParam(track, entry.targetParamOrBit, scaled));

        case NativeMidiTargetKind::MixerTrackFader: {
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetFader;
            cmd.track = static_cast<uint8_t>(track);
            cmd.value = -60.0f + clamped * 72.0f;
            return engine.pushMidiMixerCommand(cmd);
        }
        case NativeMidiTargetKind::MixerTrackPan: {
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetPan;
            cmd.track = static_cast<uint8_t>(track);
            cmd.value = clamped * 2.0f - 1.0f;
            return engine.pushMidiMixerCommand(cmd);
        }
        case NativeMidiTargetKind::MixerTrackMute: {
            if (isNoteOff) return true;
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetMute;
            cmd.track = static_cast<uint8_t>(track);
            cmd.booleanValue = clamped > 0.5f;
            return engine.pushMidiMixerCommand(cmd);
        }
        case NativeMidiTargetKind::MixerTrackSolo: {
            if (isNoteOff) return true;
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetSolo;
            cmd.track = static_cast<uint8_t>(track);
            cmd.booleanValue = clamped > 0.5f;
            return engine.pushMidiMixerCommand(cmd);
        }
        case NativeMidiTargetKind::MixerTrackArm: {
            if (isNoteOff) return true;
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetArm;
            cmd.track = static_cast<uint8_t>(track);
            cmd.booleanValue = clamped > 0.5f;
            return engine.pushMidiMixerCommand(cmd);
        }
        case NativeMidiTargetKind::MixerSendA: {
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetSendA;
            cmd.track = static_cast<uint8_t>(track);
            cmd.value = clamped;
            return engine.pushMidiMixerCommand(cmd);
        }
        case NativeMidiTargetKind::MixerSendB: {
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetSendB;
            cmd.track = static_cast<uint8_t>(track);
            cmd.value = clamped;
            return engine.pushMidiMixerCommand(cmd);
        }
        case NativeMidiTargetKind::MixerMasterFader: {
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetMasterFader;
            cmd.value = -60.0f + clamped * 72.0f;
            return engine.pushMidiMixerCommand(cmd);
        }
        case NativeMidiTargetKind::FeluccaParam:
            return engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeFeluccaParam(track, entry.targetParamOrBit, clamped));

        case NativeMidiTargetKind::Fm1Encoder:
        case NativeMidiTargetKind::Fm1Button:
            // Handled via MidiTelemetryRing -> Kotlin Fm1EncoderDeltaTracker / button bitmask (SPSC-safe).
            return false;

        case NativeMidiTargetKind::Fm1Cc:
            return engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeMidiCc(
                    track, entry.targetParamOrBit, static_cast<int>(clamped * 127.0f + 0.5f)));
    }
    return false;
}

void NativeMidiRouter::dispatchNoteOn(
    const NativeMidiRoutingSnapshot& snap,
    uint8_t note,
    uint8_t velocity,
    AudioEngine& engine) {
    const float velNorm = std::clamp(velocity / 127.0f, 1.0f / 127.0f, 1.0f);
    switch (static_cast<NativeNoteTargetKind>(snap.noteTargetKind)) {
        case NativeNoteTargetKind::SubtractiveTrack:
        case NativeNoteTargetKind::ModuleTrack:
            engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeNoteOn(snap.activeTrack, note, velNorm));
            break;
        case NativeNoteTargetKind::FeluccaTrack:
            engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeFeluccaNoteOn(snap.activeTrack, note, velocity));
            break;
        case NativeNoteTargetKind::SamplerPad: {
            const int pad = (note % 16) + (snap.activePadIndex >= 16 ? 16 : 0);
            engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeSamplerPadTrigger(pad, velocity));
            break;
        }
        case NativeNoteTargetKind::SynthPad:
            engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makePadSynthNoteOn(snap.activePadIndex, note, velNorm));
            break;
    }
}

void NativeMidiRouter::dispatchNoteOff(
    const NativeMidiRoutingSnapshot& snap,
    uint8_t note,
    AudioEngine& engine) {
    switch (static_cast<NativeNoteTargetKind>(snap.noteTargetKind)) {
        case NativeNoteTargetKind::SubtractiveTrack:
        case NativeNoteTargetKind::ModuleTrack:
            engine.pushMidiEvent(jujidaw::ScheduledEvent::makeNoteOff(snap.activeTrack, note));
            break;
        case NativeNoteTargetKind::FeluccaTrack:
            engine.pushMidiEvent(jujidaw::ScheduledEvent::makeFeluccaNoteOff(snap.activeTrack, note));
            break;
        case NativeNoteTargetKind::SamplerPad:
            break;
        case NativeNoteTargetKind::SynthPad:
            engine.pushMidiEvent(jujidaw::ScheduledEvent::makePadSynthNoteOff(snap.activePadIndex, note));
            break;
    }
}

void NativeMidiRouter::handleMessage(
    const MidiMessage& msg,
    AudioEngine& engine,
    MidiTelemetryRing& telemetry) {
    routingBuffer_.swapReadBufferIfDirty();
    const NativeMidiRoutingSnapshot& snap = routingBuffer_.readBuffer();

    MidiTelemetryEvent tel{};
    tel.kind = msg.kind;
    tel.channel = msg.channel;
    tel.data1 = msg.data1;
    tel.data2 = msg.data2;
    tel.status = msg.status;
    tel.pitchBend14 = msg.pitchBend14;
    tel.sysExLen = msg.sysExLen;
    if (msg.sysExLen > 0) {
        std::memcpy(tel.sysEx, msg.sysEx, std::min<size_t>(msg.sysExLen, sizeof(tel.sysEx)));
    }

    if (snap.learnModeActive != 0 &&
        msg.kind != MidiMessageKind::Clock &&
        msg.kind != MidiMessageKind::Start &&
        msg.kind != MidiMessageKind::Continue &&
        msg.kind != MidiMessageKind::Stop) {
        tel.handledNatively = 0;
        telemetry.push(tel);
        return;
    }

    bool handled = false;
    switch (msg.kind) {
        case MidiMessageKind::NoteOn: {
            const uint8_t ch = msg.channel & 0x0Fu;
            const uint8_t n = msg.data1 & 0x7Fu;
            sustainedNotes_[ch][n >> 6] &= ~(1ULL << (n & 63u));
            if (const auto* m = findMapping(snap, NativeMidiInputKind::Note, ch, n)) {
                handled = dispatchMappedTarget(*m, msg.data2 / 127.0f, false, engine);
            } else {
                dispatchNoteOn(snap, n, msg.data2, engine);
                handled = true;
            }
            break;
        }
        case MidiMessageKind::NoteOff: {
            const uint8_t ch = msg.channel & 0x0Fu;
            const uint8_t n = msg.data1 & 0x7Fu;
            if (const auto* m = findMapping(snap, NativeMidiInputKind::Note, ch, n)) {
                handled = dispatchMappedTarget(*m, 0.0f, true, engine);
            } else if ((sustainMask_ & (1u << ch)) != 0u) {
                sustainedNotes_[ch][n >> 6] |= (1ULL << (n & 63u));
                handled = true;
            } else {
                dispatchNoteOff(snap, n, engine);
                handled = true;
            }
            break;
        }
        case MidiMessageKind::ControlChange: {
            const uint8_t ch = msg.channel & 0x0Fu;
            const uint8_t cc = msg.data1 & 0x7Fu;
            const float norm = msg.data2 / 127.0f;
            if (cc == 64u) {
                if (norm > 0.5f) {
                    sustainMask_ |= static_cast<uint16_t>(1u << ch);
                } else {
                    sustainMask_ &= static_cast<uint16_t>(~(1u << ch));
                    for (int word = 0; word < 2; ++word) {
                        uint64_t bits = sustainedNotes_[ch][word];
                        sustainedNotes_[ch][word] = 0;
                        while (bits != 0) {
                            const int bit = __builtin_ctzll(bits);
                            bits &= (bits - 1);
                            const uint8_t note = static_cast<uint8_t>((word << 6) | bit);
                            dispatchNoteOff(snap, note, engine);
                        }
                    }
                }
                handled = true;
            } else if (const auto* m = findMapping(snap, NativeMidiInputKind::ControlChange, ch, cc)) {
                handled = dispatchMappedTarget(*m, norm, false, engine);
            } else if (snap.noteTargetKind == static_cast<uint8_t>(NativeNoteTargetKind::ModuleTrack)) {
                handled = engine.pushMidiEvent(jujidaw::ScheduledEvent::makeMidiCc(snap.activeTrack, cc, msg.data2));
            }
            break;
        }
        case MidiMessageKind::PitchBend: {
            if (const auto* m = findMapping(snap, NativeMidiInputKind::PitchBend, msg.channel, 0)) {
                const float norm = std::clamp(msg.pitchBend14 / 16383.0f, 0.0f, 1.0f);
                handled = dispatchMappedTarget(*m, norm, false, engine);
            } else {
                handled = engine.pushMidiEvent(
                    jujidaw::ScheduledEvent::makePitchBend(snap.activeTrack, msg.pitchBend14));
            }
            break;
        }
        case MidiMessageKind::ProgramChange: {
            if (const auto* m = findMapping(snap, NativeMidiInputKind::ProgramChange, msg.channel, 0)) {
                handled = dispatchMappedTarget(*m, 1.0f, false, engine);
            } else {
                handled = engine.pushMidiEvent(
                    jujidaw::ScheduledEvent::makeProgramChange(snap.activeTrack, msg.data1));
            }
            break;
        }
        case MidiMessageKind::ChannelPressure:
        case MidiMessageKind::PolyAftertouch:
            handled = engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeAftertouch(snap.activeTrack, msg.data1, msg.data2));
            break;
        case MidiMessageKind::Start:
            handled = engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeTransportReset(0, true, false));
            break;
        case MidiMessageKind::Continue:
            handled = engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeTransport(true, false, -1.0f));
            break;
        case MidiMessageKind::Stop:
            handled = engine.pushMidiEvent(
                jujidaw::ScheduledEvent::makeTransport(false, false, -1.0f));
            break;
        case MidiMessageKind::Clock:
        case MidiMessageKind::TuneRequest:
        case MidiMessageKind::SongSelect:
        case MidiMessageKind::Mmc:
        case MidiMessageKind::SysEx:
            handled = false;
            break;
    }

    tel.handledNatively = handled ? 1u : 0u;
    telemetry.push(tel);
}

void NativeMidiRouter::releaseSustainedNotes(AudioEngine& engine) {
    routingBuffer_.swapReadBufferIfDirty();
    const NativeMidiRoutingSnapshot& snap = routingBuffer_.readBuffer();
    sustainMask_ = 0;
    for (int ch = 0; ch < 16; ++ch) {
        for (int word = 0; word < 2; ++word) {
            uint64_t bits = sustainedNotes_[ch][word];
            sustainedNotes_[ch][word] = 0;
            while (bits != 0) {
                const int bit = __builtin_ctzll(bits);
                bits &= (bits - 1);
                const uint8_t note = static_cast<uint8_t>((word << 6) | bit);
                dispatchNoteOff(snap, note, engine);
            }
        }
    }
}

} // namespace jujidaw::midi
