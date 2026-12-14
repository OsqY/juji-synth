#include "Transport.h"
#include "AudioEngine.h"
#include "MixerChannel.h"
#include "SamplerInstrument.h"
#include "SynthInstrument.h"
#include <algorithm>
#include <cmath>

namespace jujidaw {

void Transport::init(int sampleRate) {
    sampleRate_ = (sampleRate > 0) ? sampleRate : 48000;
    currentSample_ = 0;
    currentTick_ = 0.0;
    playing_ = false;
    recording_ = false;
    tempoBpm_ = 120.0f;
    loopEnabled_ = false;
    loopStartTick_ = 0;
    loopEndTick_ = 0;
    pendingCount_ = 0;
    scheduleCursor_ = 0;
    lastScheduleGeneration_ = 0;
    for (auto& trackMask : activeScheduledNotes_) {
        trackMask[0] = 0;
        trackMask[1] = 0;
    }
    clearAutomationWriteTouches();
    resetAutomationPlaybackState();
    endBlock();
}

void Transport::setAutomationWriteTouch(int trackIndex, int paramIndex, bool active) noexcept {
    if (trackIndex < 0 || trackIndex >= 16 || paramIndex < 0) return;
    const int32_t key = (trackIndex << 16) | (paramIndex & 0xFFFF);
    if (active) {
        int freeSlot = -1;
        for (int i = 0; i < kMaxActiveWriteSlots; ++i) {
            const int32_t cur = activeWriteSlots_[i].load(std::memory_order_acquire);
            if (cur == key) return;
            if (cur == -1 && freeSlot < 0) freeSlot = i;
        }
        if (freeSlot >= 0) {
            activeWriteSlots_[freeSlot].store(key, std::memory_order_release);
        }
    } else {
        for (int i = 0; i < kMaxActiveWriteSlots; ++i) {
            if (activeWriteSlots_[i].load(std::memory_order_acquire) == key) {
                activeWriteSlots_[i].store(-1, std::memory_order_release);
            }
        }
    }
}

void Transport::clearAutomationWriteTouches() noexcept {
    for (int i = 0; i < kMaxActiveWriteSlots; ++i) {
        activeWriteSlots_[i].store(-1, std::memory_order_release);
    }
}

bool Transport::isAutomationWriteTouched(int trackIndex, int paramIndex) const noexcept {
    if (trackIndex < 0 || trackIndex >= 16 || paramIndex < 0) return false;
    const int32_t key = (trackIndex << 16) | (paramIndex & 0xFFFF);
    for (int i = 0; i < kMaxActiveWriteSlots; ++i) {
        if (activeWriteSlots_[i].load(std::memory_order_acquire) == key) {
            return true;
        }
    }
    return false;
}

void Transport::resetAutomationPlaybackState() noexcept {
    for (auto& trackEncoders : fm1EncoderLastStep_) {
        trackEncoders.fill(kFm1EncoderNeutralStep);
    }
}

void Transport::loadArrangementSchedule(const ArrangementSchedule& schedule) {
    std::lock_guard<std::mutex> lock(scheduleWriterMutex_);
    ArrangementSchedule& dst = scheduleBuffer_.acquireWriteBuffer();
    dst.generation = schedule.generation;
    dst.count = std::min(schedule.count, ArrangementSchedule::kMaxEvents);
    dst.patternLoopLengthTicks = schedule.patternLoopLengthTicks;
    for (size_t i = 0; i < dst.count; ++i) {
        dst.events[i] = schedule.events[i];
    }
    scheduleBuffer_.publishWriteBuffer();
}

void Transport::setLoop(bool enabled, int64_t startSample, int64_t endSample) {
    loopEnabled_ = enabled;
    loopStartTick_ = static_cast<int64_t>(std::llround(sampleToTick(std::max<int64_t>(0, startSample))));
    loopEndTick_ = static_cast<int64_t>(std::llround(sampleToTick(std::max<int64_t>(0, endSample))));
}

void Transport::setLoopTicks(bool enabled, int64_t startTick, int64_t endTick) {
    loopEnabled_ = enabled;
    loopStartTick_ = std::max<int64_t>(0, startTick);
    loopEndTick_ = std::max<int64_t>(0, endTick);
}

void Transport::setCurrentSample(int64_t sample) {
    const int64_t clamped = std::max<int64_t>(0, sample);
    currentSample_ = clamped;
    currentTick_ = sampleToTick(clamped);
    seekScheduleCursorToTick(currentTick_);
    snapSample_.store(currentSample_, std::memory_order_release);
    snapTick_.store(static_cast<int64_t>(std::llround(currentTick_)), std::memory_order_release);
}

TransportSnapshot Transport::getSnapshot() const {
    TransportSnapshot s;
    s.currentSample = snapSample_.load(std::memory_order_acquire);
    s.currentTick = snapTick_.load(std::memory_order_acquire);
    s.tempoBpm = snapTempoBpm_.load(std::memory_order_acquire);
    s.playing = snapPlaying_.load(std::memory_order_acquire);
    s.recording = snapRecording_.load(std::memory_order_acquire);
    s.loopEnabled = snapLoopEnabled_.load(std::memory_order_acquire);
    return s;
}

double Transport::sampleToTick(int64_t sample) const {
    if (sampleRate_ <= 0 || tempoBpm_ <= 0.0f) return 0.0;
    return static_cast<double>(sample) * (static_cast<double>(tempoBpm_) / 60.0) * (kPpq / static_cast<double>(sampleRate_));
}

int64_t Transport::tickToSample(int64_t tick) const {
    if (sampleRate_ <= 0 || tempoBpm_ <= 0.0f) return 0;
    return static_cast<int64_t>(std::llround(
        static_cast<double>(tick) * (60.0 / static_cast<double>(tempoBpm_)) * (static_cast<double>(sampleRate_) / kPpq)));
}

void Transport::seekScheduleCursorToTick(double tick) {
    resetAutomationPlaybackState();
    const ArrangementSchedule& sched = scheduleBuffer_.readBuffer();
    const size_t n = std::min(sched.count, ArrangementSchedule::kMaxEvents);
    size_t lo = 0;
    size_t hi = n;
    while (lo < hi) {
        const size_t mid = lo + (hi - lo) / 2;
        if (static_cast<double>(sched.events[mid].tick) < tick) {
            lo = mid + 1;
        } else {
            hi = mid;
        }
    }
    scheduleCursor_ = lo;
}

void Transport::releaseActiveScheduledNotes(AudioEngine& engine) {
    for (int track = 0; track < AudioEngine::MAX_TRACKS; ++track) {
        for (int word = 0; word < 2; ++word) {
            uint64_t bits = activeScheduledNotes_[track][word];
            activeScheduledNotes_[track][word] = 0;
            while (bits != 0) {
                const int bit = __builtin_ctzll(bits);
                bits &= (bits - 1);
                const int note = (word << 6) | bit;
                if (auto* mod = engine.findSoundModuleForTrack(track)) {
                    mod->onMidiFromAudioThread(track, 0x80u, static_cast<uint8_t>(note), 0u);
                } else {
                    engine.getSynth().noteOffFromAudioThread(note, track);
                }
            }
        }
    }
}

void Transport::beginBlock(AudioEngine& engine, EventQueue& jniQueue, EventQueue& midiQueue) {
    ScheduledEvent ev;
    while (pendingCount_ < kMaxPendingEvents && jniQueue.pop(ev)) {
        pendingEvents_[pendingCount_++] = ev;
    }
    while (pendingCount_ < kMaxPendingEvents && midiQueue.pop(ev)) {
        pendingEvents_[pendingCount_++] = ev;
    }

    // Check for TRANSPORT_RESET barrier
    for (size_t i = 0; i < pendingCount_; ++i) {
        if (pendingEvents_[i].type == ScheduledEventType::TRANSPORT_RESET) {
            const auto& reset = pendingEvents_[i].data.reset;
            releaseActiveScheduledNotes(engine);
            engine.panicAllAudio();
            currentSample_ = std::max<int64_t>(0, reset.sample);
            currentTick_ = sampleToTick(currentSample_);
            playing_ = (reset.playing != 0);
            recording_ = (reset.recording != 0);
            pendingCount_ = 0;
            scheduleBuffer_.swapReadBufferIfDirty();
            seekScheduleCursorToTick(currentTick_);
            return;
        }
    }

    if (scheduleBuffer_.swapReadBufferIfDirty()) {
        lastScheduleGeneration_ = scheduleBuffer_.readBuffer().generation;
        seekScheduleCursorToTick(currentTick_);
    }

    // Fire immediate (targetSample < 0) events at frame 0, keeping timed events for processFrame()
    size_t keepCount = 0;
    for (size_t i = 0; i < pendingCount_; ++i) {
        const ScheduledEvent& item = pendingEvents_[i];
        if (item.targetSample < 0) {
            fireImmediateEvent(engine, item);
        } else {
            pendingEvents_[keepCount++] = item;
        }
    }
    pendingCount_ = keepCount;
}

void Transport::processFrame(AudioEngine& engine) {
    // 1. Fire any sample-timed queued events whose targetSample <= currentSample_
    if (pendingCount_ > 0) {
        size_t keepCount = 0;
        for (size_t i = 0; i < pendingCount_; ++i) {
            const ScheduledEvent& item = pendingEvents_[i];
            if (item.targetSample <= currentSample_) {
                fireImmediateEvent(engine, item);
            } else {
                pendingEvents_[keepCount++] = item;
            }
        }
        pendingCount_ = keepCount;
    }

    if (!playing_) {
        return;
    }

    const double ticksPerSample =
        (static_cast<double>(tempoBpm_) / 60.0) * (kPpq / static_cast<double>(sampleRate_));
    double nextTick = currentTick_ + ticksPerSample;

    const ArrangementSchedule& sched = scheduleBuffer_.readBuffer();
    if (sched.patternLoopLengthTicks > 0) {
        const double patLen = static_cast<double>(sched.patternLoopLengthTicks);
        if (nextTick >= patLen) {
            fireScheduleRange(engine, currentTick_, patLen);
            releaseActiveScheduledNotes(engine);
            nextTick = std::fmod(nextTick, patLen);
            currentTick_ = 0.0;
            scheduleCursor_ = 0;
            fireScheduleRange(engine, 0.0, nextTick);
        } else {
            fireScheduleRange(engine, currentTick_, nextTick);
        }
        currentTick_ = nextTick;
        currentSample_ += 1;
        return;
    }

    if (loopEnabled_ && loopEndTick_ > loopStartTick_ && nextTick >= static_cast<double>(loopEndTick_)) {
        const double loopEndD = static_cast<double>(loopEndTick_);
        const double loopStartD = static_cast<double>(loopStartTick_);
        fireScheduleRange(engine, currentTick_, loopEndD);
        releaseActiveScheduledNotes(engine);
        for (int t = 0; t < AudioEngine::MAX_TRACKS; ++t) {
            engine.stopAudioClip(t);
        }
        const double overshoot = nextTick - loopEndD;
        currentTick_ = loopStartD + overshoot;
        currentSample_ = tickToSample(loopStartTick_);
        seekScheduleCursorToTick(loopStartD);
        fireScheduleRange(engine, loopStartD, currentTick_);
        currentSample_ += 1;
        return;
    }

    fireScheduleRange(engine, currentTick_, nextTick);
    currentTick_ = nextTick;
    currentSample_ += 1;
}

void Transport::fireScheduleRange(AudioEngine& engine, double startTick, double endTick) {
    const ArrangementSchedule& sched = scheduleBuffer_.readBuffer();
    const size_t n = std::min(sched.count, ArrangementSchedule::kMaxEvents);
    while (scheduleCursor_ < n) {
        const ScheduleEvent& ev = sched.events[scheduleCursor_];
        const double evTick = static_cast<double>(ev.tick);
        if (evTick >= endTick) {
            break;
        }
        if (evTick >= startTick) {
            fireScheduleEvent(engine, ev);
        }
        ++scheduleCursor_;
    }
}

void Transport::fireScheduleEvent(AudioEngine& engine, const ScheduleEvent& ev) {
    const int track = static_cast<int>(ev.trackIndex);
    if (track < 0 || track >= AudioEngine::MAX_TRACKS) return;
    engine.ensureTrackActive(track);

    switch (ev.kind) {
        case ScheduleEventKind::NoteOn: {
            const int note = std::clamp<int>(ev.data1, 0, 127);
            const int vel = std::clamp<int>(static_cast<int>(ev.value * 127.0f + 0.5f), 1, 127);
            activeScheduledNotes_[track][note >> 6] |= (1ULL << (note & 63));
            if (auto* mod = engine.findSoundModuleForTrack(track)) {
                mod->onMidiFromAudioThread(track, 0x90u, static_cast<uint8_t>(note), static_cast<uint8_t>(vel));
            } else {
                engine.getSynth().noteOnFromAudioThread(note, vel, track);
            }
            break;
        }
        case ScheduleEventKind::NoteOff: {
            const int note = std::clamp<int>(ev.data1, 0, 127);
            activeScheduledNotes_[track][note >> 6] &= ~(1ULL << (note & 63));
            if (auto* mod = engine.findSoundModuleForTrack(track)) {
                mod->onMidiFromAudioThread(track, 0x80u, static_cast<uint8_t>(note), 0u);
            } else {
                engine.getSynth().noteOffFromAudioThread(note, track);
            }
            break;
        }
        case ScheduleEventKind::PadTrigger: {
            const int vel = std::clamp<int>(static_cast<int>(ev.value * 127.0f + 0.5f), 1, 127);
            engine.getSampler().triggerPadFromAudioThread(ev.data1, vel, track, ev.triggerId);
            break;
        }
        case ScheduleEventKind::PadRelease: {
            engine.getSampler().releasePadFromAudioThread(ev.data1, track, ev.triggerId);
            break;
        }
        case ScheduleEventKind::Automation: {
            const int pi = ev.data1;
            if (isAutomationWriteTouched(track, pi)) {
                break;
            }
            const float val = ev.value;
            if (pi >= 0 && pi <= AUTOMATION_SYNTH_PARAM_MAX) {
                engine.getSynth().applyAutomationParam(pi, val);
            } else if (pi >= AUTOMATION_MIXER_PARAM_FIRST && pi <= AUTOMATION_MIXER_PARAM_LAST) {
                MixerCommand cmd;
                cmd.track = static_cast<uint8_t>(track);
                cmd.value = val;
                switch (pi) {
                    case AUTOMATION_FADER:
                        cmd.type = MixerCommandType::SetFader;
                        cmd.value = -60.0f + std::clamp(val, 0.0f, 1.0f) * 72.0f;
                        break;
                    case AUTOMATION_PAN:
                        cmd.type = MixerCommandType::SetPan;
                        cmd.value = std::clamp(val, 0.0f, 1.0f) * 2.0f - 1.0f;
                        break;
                    case AUTOMATION_MUTE:  cmd.type = MixerCommandType::SetMute; cmd.booleanValue = val > 0.5f; break;
                    case AUTOMATION_SOLO:  cmd.type = MixerCommandType::SetSolo; cmd.booleanValue = val > 0.5f; break;
                    case AUTOMATION_ARM:   cmd.type = MixerCommandType::SetArm; cmd.booleanValue = val > 0.5f; break;
                    case AUTOMATION_SENDA: cmd.type = MixerCommandType::SetSendA; break;
                    case AUTOMATION_SENDB: cmd.type = MixerCommandType::SetSendB; break;
                }
                engine.pushMixerCommand(cmd);
            } else if (pi >= AUTOMATION_FELUCCA_PARAM_BASE && pi <= AUTOMATION_FELUCCA_PARAM_MAX) {
                engine.getFelucca().setParamFromAudioThread(
                    track, pi - AUTOMATION_FELUCCA_PARAM_BASE, val);
            } else if (pi >= AUTOMATION_MODULE_CC_BASE && pi <= AUTOMATION_MODULE_CC_MAX) {
                if (auto* mod = engine.findSoundModuleForTrack(track)) {
                    const uint8_t cc = static_cast<uint8_t>(pi - AUTOMATION_MODULE_CC_BASE);
                    const uint8_t v = static_cast<uint8_t>(
                        std::clamp(static_cast<int>(std::lround(std::clamp(val, 0.0f, 1.0f) * 127.0f)), 0, 127));
                    mod->onMidiFromAudioThread(track, 0xB0u, cc, v);
                }
            } else if (pi >= AUTOMATION_FM1_ENCODER_BASE && pi <= AUTOMATION_FM1_ENCODER_MAX) {
                const int role = pi - AUTOMATION_FM1_ENCODER_BASE;
                const int targetStep = std::clamp(
                    static_cast<int>(std::lround(std::clamp(val, 0.0f, 1.0f) * 127.0f)), 0, 127);
                const int prevStep = fm1EncoderLastStep_[track][role];
                fm1EncoderLastStep_[track][role] = static_cast<int8_t>(targetStep);
                const int delta = targetStep - prevStep;
                if (delta != 0) {
                    if (auto* mod = engine.findSoundModuleForTrack(track)) {
                        mod->turnEncoderFromAudioThread(role, delta);
                    }
                }
            }
            break;
        }
        case ScheduleEventKind::AudioClipStart:
            engine.startAudioClipBySlot(ev.data1, track, ev.audioOffsetSamples);
            break;
        case ScheduleEventKind::AudioClipStop:
            engine.stopAudioClip(track);
            break;
    }
}

void Transport::fireImmediateEvent(AudioEngine& engine, const ScheduledEvent& event) {
    if (event.type == ScheduledEventType::TRANSPORT) {
        const bool nextPlaying = event.data.transport.playing != 0;
        if (nextPlaying && !playing_) {
            resetAutomationPlaybackState();
        } else if (!nextPlaying && playing_) {
            clearAutomationWriteTouches();
        }
        playing_ = nextPlaying;
        recording_ = event.data.transport.recording != 0;
        if (event.data.transport.tempoBpm > 0.0f) {
            tempoBpm_ = event.data.transport.tempoBpm;
        }
        return;
    }
    if (event.type == ScheduledEventType::TRANSPORT_LOOP) {
        setLoopTicks(event.data.loop.enabled != 0, event.data.loop.startTick, event.data.loop.endTick);
        return;
    }
    if (event.type == ScheduledEventType::TRANSPORT_RESET) {
        return;
    }

    const int track = event.trackIndex;
    if (track < 0 || track >= AudioEngine::MAX_TRACKS) return;
    engine.ensureTrackActive(track);

    switch (event.type) {
        case ScheduledEventType::NOTE_ON: {
            const int vel = std::clamp(static_cast<int>(event.data.noteEvent.velocity * 127.0f + 0.5f), 1, 127);
            if (auto* mod = engine.findSoundModuleForTrack(track)) {
                mod->onMidiFromAudioThread(
                    track, 0x90u, static_cast<uint8_t>(event.data.noteEvent.note & 0x7F), static_cast<uint8_t>(vel & 0x7F));
            } else {
                engine.getSynth().noteOnFromAudioThread(event.data.noteEvent.note, vel, track);
            }
            break;
        }
        case ScheduledEventType::NOTE_OFF: {
            if (auto* mod = engine.findSoundModuleForTrack(track)) {
                mod->onMidiFromAudioThread(
                    track, 0x80u, static_cast<uint8_t>(event.data.noteEvent.note & 0x7F), 0u);
            } else {
                engine.getSynth().noteOffFromAudioThread(event.data.noteEvent.note, track);
            }
            break;
        }
        case ScheduledEventType::MIDI_CC:
        case ScheduledEventType::PITCH_BEND:
        case ScheduledEventType::PROGRAM_CHANGE: {
            if (auto* mod = engine.findSoundModuleForTrack(track)) {
                mod->onMidiFromAudioThread(track, event.data.midi.status, event.data.midi.d1, event.data.midi.d2);
            } else if (event.type == ScheduledEventType::PITCH_BEND) {
                const int bend14 = (static_cast<int>(event.data.midi.d2) << 7) | event.data.midi.d1;
                const float norm = std::clamp((bend14 - 8192) / 8192.0f, -1.0f, 1.0f);
                engine.setPitchBend(norm);
            }
            break;
        }
        case ScheduledEventType::AFTERTOUCH: {
            if (auto* mod = engine.findSoundModuleForTrack(track)) {
                mod->onMidiFromAudioThread(track, 0xD0u, event.data.midi.d1, event.data.midi.d2);
            }
            break;
        }
        case ScheduledEventType::PAD_TRIGGER: {
            const int vel = static_cast<int>(event.data.padTrigger.velocity * 127.0f + 0.5f);
            engine.getSampler().triggerPadFromAudioThread(
                event.data.padTrigger.padIndex, vel, track, event.data.padTrigger.triggerId);
            break;
        }
        case ScheduledEventType::PAD_RELEASE: {
            engine.getSampler().releasePadFromAudioThread(
                event.data.padTrigger.padIndex, track, event.data.padTrigger.triggerId);
            break;
        }
        case ScheduledEventType::SAMPLER_PAD_TRIGGER: {
            const int vel = std::clamp(static_cast<int>(event.data.padTrigger.velocity), 1, 127);
            engine.getSampler().triggerPadFromAudioThread(event.data.padTrigger.padIndex, vel, 1, 0);
            break;
        }
        case ScheduledEventType::PAD_SYNTH_NOTE_ON: {
            if (auto* padSynth = engine.getExistingPadSynth(event.data.padSynthNote.padIndex)) {
                const int vel = std::clamp(static_cast<int>(event.data.padSynthNote.velocity * 127.0f + 0.5f), 1, 127);
                padSynth->noteOnFromAudioThread(event.data.padSynthNote.note, vel, 1);
            }
            break;
        }
        case ScheduledEventType::PAD_SYNTH_NOTE_OFF: {
            if (auto* padSynth = engine.getExistingPadSynth(event.data.padSynthNote.padIndex)) {
                padSynth->noteOffFromAudioThread(event.data.padSynthNote.note, 1);
            }
            break;
        }
        case ScheduledEventType::FELUCCA_NOTE_ON:
            engine.getFelucca().onMidiFromAudioThread(
                track, 0x90u, static_cast<uint8_t>(event.data.noteEvent.note & 0x7F),
                static_cast<uint8_t>(std::clamp(static_cast<int>(event.data.noteEvent.velocity), 1, 127)));
            break;
        case ScheduledEventType::FELUCCA_NOTE_OFF:
            engine.getFelucca().onMidiFromAudioThread(
                track, 0x80u, static_cast<uint8_t>(event.data.noteEvent.note & 0x7F), 0u);
            break;
        case ScheduledEventType::SYNTH_PARAM:
            engine.getSynth().applyAutomationParam(event.data.param.paramOrBit, event.data.param.value);
            break;
        case ScheduledEventType::FELUCCA_PARAM:
        case ScheduledEventType::FM1_ENCODER:
        case ScheduledEventType::FM1_BUTTON:
            break;
        case ScheduledEventType::AUTOMATION: {
            const int pi = event.data.automation.paramIndex;
            const float val = event.data.automation.value;
            if (pi <= AUTOMATION_SYNTH_PARAM_MAX) {
                engine.getSynth().applyAutomationParam(pi, val);
            }
            break;
        }
        case ScheduledEventType::TRANSPORT:
        case ScheduledEventType::TRANSPORT_LOOP:
        case ScheduledEventType::TRANSPORT_RESET:
            break;
    }
}

void Transport::endBlock() {
    snapSample_.store(currentSample_, std::memory_order_release);
    snapTick_.store(static_cast<int64_t>(std::llround(currentTick_)), std::memory_order_release);
    snapTempoBpm_.store(tempoBpm_, std::memory_order_release);
    snapPlaying_.store(playing_, std::memory_order_release);
    snapRecording_.store(recording_, std::memory_order_release);
    snapLoopEnabled_.store(loopEnabled_, std::memory_order_release);
}

void Transport::prepareOfflineRender() {
    pendingCount_ = 0;
    currentSample_ = 0;
    currentTick_ = 0.0;
    playing_ = true;
    recording_ = false;
    loopEnabled_ = false;
    scheduleBuffer_.swapReadBufferIfDirty();
    scheduleCursor_ = 0;
    for (auto& trackMask : activeScheduledNotes_) {
        trackMask[0] = 0;
        trackMask[1] = 0;
    }
    clearAutomationWriteTouches();
    resetAutomationPlaybackState();
    endBlock();
}

void Transport::restoreAfterOfflineRender(bool prevLoopEnabled, int64_t prevLoopStartTick, int64_t prevLoopEndTick) {
    pendingCount_ = 0;
    currentSample_ = 0;
    currentTick_ = 0.0;
    playing_ = false;
    recording_ = false;
    loopEnabled_ = prevLoopEnabled;
    loopStartTick_ = prevLoopStartTick;
    loopEndTick_ = prevLoopEndTick;
    scheduleCursor_ = 0;
    for (auto& trackMask : activeScheduledNotes_) {
        trackMask[0] = 0;
        trackMask[1] = 0;
    }
    endBlock();
}

} // namespace jujidaw
