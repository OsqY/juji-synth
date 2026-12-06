#include "JiantModuleHost.h"
#include "jiant_bridge.h"
#include "../SampleBuffer.h"
#include "../WavWriter.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <thread>

namespace jujidaw::jiant {

JiantModuleHost::JiantModuleHost() noexcept {
    for (auto& ch : trackChannel_) {
        ch.store(-1, std::memory_order_relaxed);
    }
    for (auto& prog : channelPrograms_) {
        prog.store(-1, std::memory_order_relaxed);
    }
    for (auto& pack : pendingProgramPack_) {
        pack.store(0u, std::memory_order_relaxed);
    }
    for (auto& seq : nextProgramSeq_) {
        seq.store(0u, std::memory_order_relaxed);
    }
    lastChannelEng_.fill(-1);
    lastChannelPreset_.fill(-1);
}

void JiantModuleHost::init(double hostSampleRate) {
    std::lock_guard<std::mutex> lock(producerMutex_);
    std::lock_guard<std::mutex> stateLock(stateOpMutex_);
    if (!jiant_booted()) {
        jiant_boot(1u, 1);
    }
    jiant_juji_configure_multitimbral();
    const double safeRate =
        (std::isfinite(hostSampleRate) && hostSampleRate > 0.0) ? hostSampleRate : 48000.0;
    hostSampleRate_.store(safeRate, std::memory_order_release);
    rateAdapter_.init(kNativeSampleRate, safeRate);

    if (cachedPresets_.empty()) {
        const uint32_t count = jiant_juji_preset_count();
        cachedPresets_.reserve(count);
        for (uint32_t i = 0; i < count; ++i) {
            char nameBuf[64]{};
            char engBuf[32]{};
            if (jiant_juji_preset_info(i, nameBuf, sizeof(nameBuf), engBuf, sizeof(engBuf)) != 0) {
                cachedPresets_.push_back(PresetEntry{nameBuf, engBuf});
            }
        }
    }

    if (cachedGenres_.empty()) {
        const uint32_t genres = jiant_genre_count();
        cachedGenres_.reserve(genres);
        for (uint32_t i = 0; i < genres; ++i) {
            const char* name = jiant_genre_name(i);
            cachedGenres_.emplace_back(name != nullptr ? name : "");
        }
    }

    if (stateBuf_.empty()) {
        const size_t maxBytes = jiant_state_max();
        stateBuf_.resize(maxBytes > 0u ? maxBytes : 262144u);
    }

    midiRing_.drainDiscard();
    {
        std::lock_guard<std::mutex> panelLock(panelMutex_);
        PanelCommand discarded{};
        while (panelRing_.pop(discarded)) {
        }
    }
    panicPending_.store(false, std::memory_order_release);
    stateReq_.store(static_cast<int>(StateReq::Idle), std::memory_order_release);
    prevTransportPlaying_ = false;
    prevClockSyncEnabled_ = clockSyncEnabled_.load(std::memory_order_acquire);
    clockPhaseSamples_ = 0.0;
    for (auto& pack : pendingProgramPack_) {
        pack.store(0u, std::memory_order_release);
    }
    pendingSelectTrackPack_.store(0u, std::memory_order_release);
    selectedTrack_.store(0, std::memory_order_release);
    lastChannelEng_.fill(-1);
    lastChannelPreset_.fill(-1);
    lastScreenDraws_ = 0;
    screenGeneration_.store(0, std::memory_order_release);
    booted_.store(true, std::memory_order_release);
    publishTelemetryAndScreenLockedOnAudio();
}

bool JiantModuleHost::servicePendingStateRequestOnAudio() noexcept {
    int saveReq = static_cast<int>(StateReq::SavePending);
    if (stateReq_.compare_exchange_strong(
            saveReq, static_cast<int>(StateReq::InFlight), std::memory_order_acq_rel)) {
        const size_t n = jiant_state_save(stateBuf_.data(), stateBuf_.size());
        stateLen_.store(n, std::memory_order_release);
        stateResult_.store((n > 0u && n <= stateBuf_.size()) ? 0 : -1, std::memory_order_release);
        stateReq_.store(static_cast<int>(StateReq::Done), std::memory_order_release);
        return false;
    }
    int loadReq = static_cast<int>(StateReq::LoadPending);
    if (stateReq_.compare_exchange_strong(
            loadReq, static_cast<int>(StateReq::InFlight), std::memory_order_acq_rel)) {
        const size_t len = stateLen_.load(std::memory_order_acquire);
        const int rc = jiant_state_load(stateBuf_.data(), len);
        if (rc == 0) {
            jiant_juji_configure_multitimbral();
            jiant_clock_external(clockSyncEnabled_.load(std::memory_order_acquire) ? 1 : 0);
        }
        stateResult_.store(rc, std::memory_order_release);
        stateReq_.store(static_cast<int>(StateReq::Done), std::memory_order_release);
        return rc == 0;
    }
    return false;
}

void JiantModuleHost::publishTelemetryAndScreenLockedOnAudio() noexcept {
    ledButtons_.store(jiant_led_buttons(), std::memory_order_release);
    ledKeys_.store(jiant_led_keys(), std::memory_order_release);
    playing_.store(jiant_playing() != 0, std::memory_order_release);
    bpm_.store(jiant_bpm(), std::memory_order_release);
    voicesSounding_.store(jiant_voices_sounding(), std::memory_order_release);
    selectedTrack_.store(jiant_juji_selected_track(), std::memory_order_release);
    for (int ch = 0; ch < kMaxChannels; ++ch) {
        int eng = -1;
        int pr = -1;
        if (jiant_juji_channel_eng_preset(static_cast<uint32_t>(ch), &eng, &pr) != 0 &&
            (eng != lastChannelEng_[static_cast<size_t>(ch)] ||
             pr != lastChannelPreset_[static_cast<size_t>(ch)])) {
            lastChannelEng_[static_cast<size_t>(ch)] = eng;
            lastChannelPreset_[static_cast<size_t>(ch)] = pr;
            channelPrograms_[static_cast<size_t>(ch)].store(
                jiant_juji_channel_program(static_cast<uint32_t>(ch)),
                std::memory_order_release);
        }
    }

    if (screenActive_.load(std::memory_order_acquire)) {
        const uint32_t draws = jiant_screen_draws();
        const uint32_t curGen = screenGeneration_.load(std::memory_order_relaxed);
        if (draws != lastScreenDraws_ || curGen == 0u) {
            const uint16_t* src = jiant_screen();
            if (src != nullptr) {
                const int readSlot = screenReadSlot_.load(std::memory_order_relaxed);
                const int writeSlot = (readSlot + 1) % 3;
                std::memcpy(
                    screenBuffers_[static_cast<size_t>(writeSlot)].data(),
                    src,
                    static_cast<size_t>(kScreenPixels) * sizeof(uint16_t));
                lastScreenDraws_ = draws;
                screenReadSlot_.store(writeSlot, std::memory_order_release);
                screenGeneration_.fetch_add(1u, std::memory_order_release);
            }
        }
    }
}

void JiantModuleHost::prepareForBlock() noexcept {
    if (!booted_.load(std::memory_order_acquire)) {
        return;
    }

    // Snapshot optimistic program tokens before draining rings so only entries pushed
    // prior to this block's drain are cleared after telemetry publishes the settled state.
    std::array<uint64_t, kMaxChannels> snapPacks{};
    for (int ch = 0; ch < kMaxChannels; ++ch) {
        snapPacks[static_cast<size_t>(ch)] =
            pendingProgramPack_[static_cast<size_t>(ch)].load(std::memory_order_acquire);
    }
    const uint64_t snapSelPack = pendingSelectTrackPack_.load(std::memory_order_acquire);

    PanelCommand cmd{};
    while (panelRing_.pop(cmd)) {
        switch (cmd.type) {
            case PanelCommand::Type::SetButtons:
                jiant_buttons(cmd.u0);
                break;
            case PanelCommand::Type::SetKeys:
                jiant_keys(cmd.u0);
                break;
            case PanelCommand::Type::TurnEncoder:
                if (cmd.i0 >= 0 && cmd.i0 < static_cast<int32_t>(JIANT_NENCODERS)) {
                    jiant_encoder(static_cast<enum jiant_encoder>(cmd.i0), cmd.i1);
                }
                break;
            case PanelCommand::Type::SetMaster:
                jiant_master(static_cast<uint32_t>(std::clamp(cmd.i0, 0, 1023)));
                break;
            case PanelCommand::Type::SetPlay:
                jiant_play(cmd.i0 != 0 ? 1 : 0);
                break;
            case PanelCommand::Type::SetClockExternal:
                jiant_clock_external(cmd.i0 != 0 ? 1 : 0);
                break;
            case PanelCommand::Type::Generate:
                jiant_generate(
                    static_cast<uint32_t>(std::max(0, cmd.i0)),
                    static_cast<uint32_t>(std::clamp(cmd.i1, 0, 9999)),
                    static_cast<uint32_t>(std::clamp(cmd.i2, 0, 100)),
                    static_cast<uint32_t>(std::clamp(cmd.i3, 0, 2)));
                break;
            case PanelCommand::Type::SelectSong:
                jiant_song_select(static_cast<uint32_t>(std::max(0, cmd.i0)));
                break;
            case PanelCommand::Type::SelectTrack:
                jiant_juji_select_track(static_cast<uint32_t>(std::max(0, cmd.i0)));
                break;
            case PanelCommand::Type::ResetChannelDefault:
                jiant_juji_reset_channel_default(static_cast<uint32_t>(std::max(0, cmd.i0)));
                break;
        }
    }

    jujidaw::modules::MidiPacket pkt{};
    while (midiRing_.pop(pkt)) {
        jiant_juji_dispatch_midi_now(pkt.status, pkt.d1, pkt.d2);
    }
    if (panicPending_.exchange(false, std::memory_order_acq_rel)) {
        jiant_juji_all_notes_off();
    }

    // Service SavePending / LoadPending AFTER draining panelRing_ and midiRing_ so
    // any pre-load programChange/CC commands cannot overwrite a restored binary snapshot,
    // and pre-save commands are included in saved state.
    const bool loadedBinary = servicePendingStateRequestOnAudio();

    publishTelemetryAndScreenLockedOnAudio();

    for (int ch = 0; ch < kMaxChannels; ++ch) {
        if (loadedBinary) {
            pendingProgramPack_[static_cast<size_t>(ch)].store(0u, std::memory_order_release);
        } else {
            uint64_t expected = snapPacks[static_cast<size_t>(ch)];
            if (expected != 0u) {
                pendingProgramPack_[static_cast<size_t>(ch)].compare_exchange_strong(
                    expected, 0u, std::memory_order_acq_rel);
            }
        }
    }
    if (loadedBinary) {
        pendingSelectTrackPack_.store(0u, std::memory_order_release);
    } else if (snapSelPack != 0u) {
        uint64_t expectedSel = snapSelPack;
        pendingSelectTrackPack_.compare_exchange_strong(
            expectedSel, 0u, std::memory_order_acq_rel);
    }
}

void JiantModuleHost::onTransportClock(
    bool playing, float bpm, int numFrames, double sampleRate) noexcept {
    if (!booted_.load(std::memory_order_acquire)) {
        return;
    }
    const bool syncEnabled = clockSyncEnabled_.load(std::memory_order_acquire);
    if (!syncEnabled || attachedCount_.load(std::memory_order_acquire) <= 0) {
        if (prevTransportPlaying_) {
            jiant_midi(0xFCu, 0u, 0u);
            prevTransportPlaying_ = false;
            clockPhaseSamples_ = 0.0;
        }
        prevClockSyncEnabled_ = false;
        return;
    }

    if (!prevClockSyncEnabled_) {
        prevClockSyncEnabled_ = true;
        if (!playing) {
            jiant_midi(0xFCu, 0u, 0u);
            if (jiant_playing() != 0) {
                jiant_play(0);
            }
            prevTransportPlaying_ = false;
            clockPhaseSamples_ = 0.0;
            return;
        }
    }

    if (playing && !prevTransportPlaying_) {
        jiant_midi(0xFAu, 0u, 0u);  // MIDI Clock Start
        jiant_midi(0xF8u, 0u, 0u);  // Downbeat clock pulse
        clockPhaseSamples_ = 0.0;
        prevTransportPlaying_ = true;
    }

    if (playing && numFrames > 0) {
        const double safeRate =
            (std::isfinite(sampleRate) && sampleRate > 0.0) ? sampleRate : 48000.0;
        const double safeBpm =
            (std::isfinite(bpm) && bpm > 0.0f) ? std::clamp(static_cast<double>(bpm), 20.0, 300.0) : 120.0;
        const double samplesPerPulse = (safeRate * 60.0) / (safeBpm * 24.0);
        clockPhaseSamples_ += static_cast<double>(numFrames);
        int pulses = 0;
        while (clockPhaseSamples_ >= samplesPerPulse && pulses < 16) {
            clockPhaseSamples_ -= samplesPerPulse;
            jiant_midi(0xF8u, 0u, 0u);
            ++pulses;
        }
    } else if (!playing && prevTransportPlaying_) {
        jiant_midi(0xFCu, 0u, 0u);  // MIDI Clock Stop
        prevTransportPlaying_ = false;
        clockPhaseSamples_ = 0.0;
    }
}

bool JiantModuleHost::needsProcessing() const noexcept {
    return booted_.load(std::memory_order_acquire) &&
           attachedCount_.load(std::memory_order_acquire) > 0;
}

bool JiantModuleHost::handlesTrack(int trackIndex) const noexcept {
    if (trackIndex < 0 || trackIndex >= kMaxTracks) {
        return false;
    }
    return trackChannel_[trackIndex].load(std::memory_order_acquire) >= 0;
}

void JiantModuleHost::onMidiFromAudioThread(
    int trackIndex, uint8_t status, uint8_t d1, uint8_t d2) noexcept {
    if (!booted_.load(std::memory_order_acquire)) {
        return;
    }
    if (trackIndex < 0 || trackIndex >= kMaxTracks) {
        return;
    }
    const int ch = trackChannel_[trackIndex].load(std::memory_order_acquire);
    if (ch < 0 || ch >= kMaxChannels) {
        return;
    }
    const uint8_t msgType = static_cast<uint8_t>(status & 0xF0u);
    if (msgType < 0x80u || msgType > 0xE0u) {
        return;
    }
    const uint8_t routedStatus = static_cast<uint8_t>(msgType | static_cast<uint8_t>(ch & 0x0Fu));
    jiant_juji_dispatch_midi_now(
        routedStatus,
        static_cast<uint8_t>(d1 & 0x7Fu),
        static_cast<uint8_t>(d2 & 0x7Fu));
}

void JiantModuleHost::processToTracks(float* outputs, int trackCount) noexcept {
    if (!outputs || trackCount <= 0 || !booted_.load(std::memory_order_acquire)) {
        return;
    }
    const int limit = std::min(trackCount, kMaxTracks);
    int primaryTrack = -1;
    for (int t = 0; t < limit; ++t) {
        if (trackChannel_[t].load(std::memory_order_acquire) >= 0) {
            primaryTrack = t;
            break;
        }
    }
    if (primaryTrack < 0) {
        return;
    }

    const float sample = rateAdapter_.nextSample([this](float* dst, int frames) {
        jiant_render(renderL_.data(), renderR_.data(), static_cast<uint32_t>(frames));
        for (int i = 0; i < frames; ++i) {
            const float mono = kOutputGain * (renderL_[i] + renderR_[i]);
            dst[i] = std::isfinite(mono) ? mono : 0.0f;
        }
        publishTelemetryAndScreenLockedOnAudio();
    });
    outputs[primaryTrack] += sample;

    if (resampleActive_.load(std::memory_order_seq_cst)) {
        audioInResample_.store(true, std::memory_order_seq_cst);
        if (resampleActive_.load(std::memory_order_seq_cst)) {
            const int w = resampleWrittenFrames_.load(std::memory_order_relaxed);
            const int cap = resampleTargetFrames_.load(std::memory_order_relaxed);
            if (w < cap && w < static_cast<int>(resampleBuf_.size())) {
                resampleBuf_[static_cast<size_t>(w)] = sample;
                const int next = w + 1;
                resampleWrittenFrames_.store(next, std::memory_order_release);
                if (next >= cap) {
                    resampleActive_.store(false, std::memory_order_seq_cst);
                }
            } else {
                resampleActive_.store(false, std::memory_order_seq_cst);
            }
        }
        audioInResample_.store(false, std::memory_order_seq_cst);
    }
}

void JiantModuleHost::requestPanic() noexcept {
    panicPending_.store(true, std::memory_order_release);
}

bool JiantModuleHost::attachTrack(int trackIndex, int channel) {
    if (trackIndex < 0 || trackIndex >= kMaxTracks || channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    std::lock_guard<std::mutex> lock(producerMutex_);
    for (int t = 0; t < kMaxTracks; ++t) {
        if (t != trackIndex && trackChannel_[t].load(std::memory_order_relaxed) == channel) {
            return false;
        }
    }
    const int prevCh = trackChannel_[trackIndex].load(std::memory_order_relaxed);
    if (prevCh == channel) {
        return true;
    }
    if (prevCh >= 0 && prevCh < kMaxChannels) {
        midiRing_.push(jujidaw::modules::MidiPacket::cc(prevCh, 123, 0, trackIndex));
    }
    trackChannel_[trackIndex].store(channel, std::memory_order_release);

    int active = 0;
    for (int t = 0; t < kMaxTracks; ++t) {
        if (trackChannel_[t].load(std::memory_order_relaxed) >= 0) {
            ++active;
        }
    }
    attachedCount_.store(active, std::memory_order_release);
    return true;
}

void JiantModuleHost::detachTrack(int trackIndex) {
    if (trackIndex < 0 || trackIndex >= kMaxTracks) {
        return;
    }
    bool lastDetached = false;
    {
        std::lock_guard<std::mutex> lock(producerMutex_);
        const int prevCh = trackChannel_[trackIndex].load(std::memory_order_relaxed);
        if (prevCh < 0) {
            return;
        }
        if (prevCh < kMaxChannels) {
            midiRing_.push(jujidaw::modules::MidiPacket::cc(prevCh, 123, 0, trackIndex));
        }
        trackChannel_[trackIndex].store(-1, std::memory_order_release);

        int active = 0;
        for (int t = 0; t < kMaxTracks; ++t) {
            if (trackChannel_[t].load(std::memory_order_relaxed) >= 0) {
                ++active;
            }
        }
        attachedCount_.store(active, std::memory_order_release);
        lastDetached = (active == 0);
    }
    if (lastDetached) {
        enqueuePlay(false);
    }
}

int JiantModuleHost::channelForTrack(int trackIndex) const noexcept {
    if (trackIndex < 0 || trackIndex >= kMaxTracks) {
        return -1;
    }
    return trackChannel_[trackIndex].load(std::memory_order_acquire);
}

bool JiantModuleHost::isChannelOccupied(int channel, int excludingTrackIndex) const noexcept {
    if (channel < 0 || channel >= kMaxChannels) {
        return true;
    }
    for (int t = 0; t < kMaxTracks; ++t) {
        if (t != excludingTrackIndex && trackChannel_[t].load(std::memory_order_acquire) == channel) {
            return true;
        }
    }
    return false;
}

bool JiantModuleHost::enqueueMidi(uint8_t status, uint8_t d1, uint8_t d2) {
    const uint8_t msgType = static_cast<uint8_t>(status & 0xF0u);
    const int ch = static_cast<int>(status & 0x0Fu);
    if (msgType < 0x80u || msgType > 0xE0u || ch < 0 || ch >= kMaxChannels) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket{
        status,
        static_cast<uint8_t>(d1 & 0x7Fu),
        static_cast<uint8_t>(d2 & 0x7Fu),
        -1,
    });
}

bool JiantModuleHost::enqueueNoteOn(int channel, int note, int velocity) {
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket::noteOn(channel, note, velocity));
}

bool JiantModuleHost::enqueueNoteOff(int channel, int note) {
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket::noteOff(channel, note));
}

bool JiantModuleHost::enqueueControlChange(int channel, int ccNumber, int value7Bit) {
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket::cc(channel, ccNumber, value7Bit));
}

bool JiantModuleHost::enqueuePitchBend(int channel, float valueMinus1To1) {
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    const float clamped = std::clamp(valueMinus1To1, -1.0f, 1.0f);
    const float scale = (clamped >= 0.0f) ? 8191.0f : 8192.0f;
    const int bend14 = std::clamp(8192 + static_cast<int>(std::lround(clamped * scale)), 0, 16383);
    return midiRing_.push(jujidaw::modules::MidiPacket::pitchBend(channel, bend14));
}

bool JiantModuleHost::enqueueProgramChange(int channel, int program) {
    if (channel < 0 || channel >= kMaxChannels || program < 0 || program > 127) {
        return false;
    }
    const bool pushed = midiRing_.push(jujidaw::modules::MidiPacket::programChange(channel, program));
    if (pushed) {
        const uint32_t seq =
            nextProgramSeq_[static_cast<size_t>(channel)].fetch_add(1u, std::memory_order_acq_rel) + 1u;
        const uint32_t nonZeroSeq = (seq == 0u) ? 1u : seq;
        const uint64_t pack =
            (static_cast<uint64_t>(nonZeroSeq) << 32) | static_cast<uint32_t>(program & 0x7F);
        pendingProgramPack_[static_cast<size_t>(channel)].store(pack, std::memory_order_release);
    }
    return pushed;
}

bool JiantModuleHost::enqueueChannelAllNotesOff(int channel) {
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    const bool s0 = midiRing_.push(jujidaw::modules::MidiPacket::allSoundOff(channel));
    const bool s1 = midiRing_.push(jujidaw::modules::MidiPacket::cc(channel, 123, 0));
    return s0 && s1;
}

bool JiantModuleHost::enqueueButtons(uint32_t heldMask) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetButtons;
    cmd.u0 = heldMask;
    return panelRing_.push(cmd);
}

bool JiantModuleHost::enqueueKeys(uint32_t heldMask) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetKeys;
    cmd.u0 = heldMask & ((1u << JIANT_KEYS) - 1u);
    return panelRing_.push(cmd);
}

bool JiantModuleHost::enqueueEncoder(int role, int steps) {
    if (role < 0 || role >= static_cast<int>(JIANT_NENCODERS)) {
        return false;
    }
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::TurnEncoder;
    cmd.i0 = role;
    cmd.i1 = std::clamp(steps, -16, 16);
    return panelRing_.push(cmd);
}

bool JiantModuleHost::enqueueMaster(int level) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetMaster;
    cmd.i0 = std::clamp(level, 0, 1023);
    return panelRing_.push(cmd);
}

bool JiantModuleHost::enqueuePlay(bool on) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetPlay;
    cmd.i0 = on ? 1 : 0;
    return panelRing_.push(cmd);
}

bool JiantModuleHost::enqueueClockExternal(bool on) {
    clockSyncEnabled_.store(on, std::memory_order_release);
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetClockExternal;
    cmd.i0 = on ? 1 : 0;
    return panelRing_.push(cmd);
}

bool JiantModuleHost::enqueueGenerate(int genre, int seed, int energy, int form) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::Generate;
    cmd.i0 = std::max(0, genre);
    cmd.i1 = std::clamp(seed, 0, 9999);
    cmd.i2 = std::clamp(energy, 0, 100);
    cmd.i3 = std::clamp(form, 0, 2);
    return panelRing_.push(cmd);
}

bool JiantModuleHost::enqueueSelectSong(int songIndex) {
    if (songIndex < 0) {
        return false;
    }
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SelectSong;
    cmd.i0 = songIndex;
    return panelRing_.push(cmd);
}

bool JiantModuleHost::enqueueSelectTrack(int channel) {
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SelectTrack;
    cmd.i0 = channel;
    const bool pushed = panelRing_.push(cmd);
    if (pushed) {
        const uint32_t seq =
            nextSelectTrackSeq_.fetch_add(1u, std::memory_order_acq_rel) + 1u;
        const uint32_t nonZeroSeq = (seq == 0u) ? 1u : seq;
        const uint64_t pack =
            (static_cast<uint64_t>(nonZeroSeq) << 32) | static_cast<uint32_t>(channel & 0xFF);
        pendingSelectTrackPack_.store(pack, std::memory_order_release);
    }
    return pushed;
}

bool JiantModuleHost::enqueueResetChannelDefault(int channel) {
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::ResetChannelDefault;
    cmd.i0 = channel;
    const bool pushed = panelRing_.push(cmd);
    if (pushed) {
        pendingProgramPack_[static_cast<size_t>(channel)].store(0u, std::memory_order_release);
    }
    return pushed;
}

int JiantModuleHost::channelProgram(int channel) const noexcept {
    if (channel < 0 || channel >= kMaxChannels) {
        return -1;
    }
    const uint64_t pending =
        pendingProgramPack_[static_cast<size_t>(channel)].load(std::memory_order_acquire);
    if (pending != 0u) {
        return static_cast<int>(pending & 0x7Fu);
    }
    return channelPrograms_[static_cast<size_t>(channel)].load(std::memory_order_acquire);
}

int JiantModuleHost::selectedTrack() const noexcept {
    const uint64_t pending = pendingSelectTrackPack_.load(std::memory_order_acquire);
    if (pending != 0u) {
        return static_cast<int>(pending & 0xFFu);
    }
    return selectedTrack_.load(std::memory_order_acquire);
}

void JiantModuleHost::setScreenActive(bool active) noexcept {
    screenActive_.store(active, std::memory_order_release);
}

uint32_t JiantModuleHost::copyScreenArgb(
    uint32_t* outArgb, int maxPixels, uint32_t lastGeneration) const noexcept {
    if (!outArgb || maxPixels < kScreenPixels || !booted_.load(std::memory_order_acquire)) {
        return 0u;
    }
    for (int attempt = 0; attempt < 4; ++attempt) {
        const uint32_t gen1 = screenGeneration_.load(std::memory_order_acquire);
        if (gen1 == 0u || gen1 == lastGeneration) {
            return 0u;
        }
        const int slot = screenReadSlot_.load(std::memory_order_acquire);
        if (slot < 0 || slot >= 3) {
            return 0u;
        }
        const auto& frame = screenBuffers_[static_cast<size_t>(slot)];
        for (int i = 0; i < kScreenPixels; ++i) {
            // web_fb holds big-endian RGB565 (`(c >> 8) | (c << 8)` in felucca_web.c).
            const uint16_t raw = frame[static_cast<size_t>(i)];
            const uint16_t rgb565 = static_cast<uint16_t>((raw >> 8) | (raw << 8));
            const uint32_t r5 = (rgb565 >> 11) & 0x1Fu;
            const uint32_t g6 = (rgb565 >> 5) & 0x3Fu;
            const uint32_t b5 = rgb565 & 0x1Fu;
            const uint32_t r = (r5 << 3) | (r5 >> 2);
            const uint32_t g = (g6 << 2) | (g6 >> 4);
            const uint32_t b = (b5 << 3) | (b5 >> 2);
            outArgb[i] = 0xFF000000u | (r << 16) | (g << 8) | b;
        }
        const uint32_t gen2 = screenGeneration_.load(std::memory_order_acquire);
        if (gen2 == gen1) {
            return gen1;
        }
    }
    return 0u;
}

bool JiantModuleHost::saveBinaryState(std::vector<uint8_t>& out, bool allowDirectFallback) {
    std::lock_guard<std::mutex> lock(stateOpMutex_);
    if (!booted_.load(std::memory_order_acquire) || stateBuf_.empty()) {
        return false;
    }

    if (allowDirectFallback) {
        const size_t n = jiant_state_save(stateBuf_.data(), stateBuf_.size());
        if (n == 0u || n > stateBuf_.size()) {
            return false;
        }
        out.assign(stateBuf_.begin(), stateBuf_.begin() + static_cast<std::ptrdiff_t>(n));
        return true;
    }

    stateLen_.store(0, std::memory_order_release);
    stateResult_.store(-1, std::memory_order_release);
    stateReq_.store(static_cast<int>(StateReq::SavePending), std::memory_order_release);

    for (int i = 0; i < 125; ++i) {
        if (stateReq_.load(std::memory_order_acquire) == static_cast<int>(StateReq::Done)) {
            break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }

    int expected = static_cast<int>(StateReq::SavePending);
    if (stateReq_.compare_exchange_strong(
            expected, static_cast<int>(StateReq::Idle), std::memory_order_acq_rel)) {
        // Timed out before audio thread claimed the request.
        return false;
    }
    while (stateReq_.load(std::memory_order_acquire) != static_cast<int>(StateReq::Done)) {
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
    }

    const int rc = stateResult_.load(std::memory_order_acquire);
    const size_t len = stateLen_.load(std::memory_order_acquire);
    bool ok = (rc == 0 && len > 0u && len <= stateBuf_.size());
    if (ok) {
        out.assign(stateBuf_.begin(), stateBuf_.begin() + static_cast<std::ptrdiff_t>(len));
    }
    stateReq_.store(static_cast<int>(StateReq::Idle), std::memory_order_release);
    return ok;
}

bool JiantModuleHost::loadBinaryState(
    const uint8_t* data, size_t len, bool allowDirectFallback) {
    std::lock_guard<std::mutex> lock(stateOpMutex_);
    if (!booted_.load(std::memory_order_acquire) || data == nullptr || len == 0u ||
        len > stateBuf_.size()) {
        return false;
    }

    std::memcpy(stateBuf_.data(), data, len);

    if (allowDirectFallback) {
        // Match audio-thread ordering: discard any stale queued panel/MIDI commands before load.
        PanelCommand stalePanel{};
        while (panelRing_.pop(stalePanel)) {}
        jujidaw::modules::MidiPacket staleMidi{};
        while (midiRing_.pop(staleMidi)) {}

        const int rc = jiant_state_load(stateBuf_.data(), len);
        if (rc == 0) {
            for (auto& pack : pendingProgramPack_) {
                pack.store(0u, std::memory_order_release);
            }
            pendingSelectTrackPack_.store(0u, std::memory_order_release);
            jiant_juji_configure_multitimbral();
            jiant_clock_external(clockSyncEnabled_.load(std::memory_order_acquire) ? 1 : 0);
            publishTelemetryAndScreenLockedOnAudio();
        }
        return rc == 0;
    }

    stateLen_.store(len, std::memory_order_release);
    stateResult_.store(-1, std::memory_order_release);
    stateReq_.store(static_cast<int>(StateReq::LoadPending), std::memory_order_release);

    for (int i = 0; i < 125; ++i) {
        if (stateReq_.load(std::memory_order_acquire) == static_cast<int>(StateReq::Done)) {
            break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }

    int expected = static_cast<int>(StateReq::LoadPending);
    if (stateReq_.compare_exchange_strong(
            expected, static_cast<int>(StateReq::Idle), std::memory_order_acq_rel)) {
        return false;
    }
    while (stateReq_.load(std::memory_order_acquire) != static_cast<int>(StateReq::Done)) {
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
    }

    const int rc = stateResult_.load(std::memory_order_acquire);
    stateReq_.store(static_cast<int>(StateReq::Idle), std::memory_order_release);
    return rc == 0;
}

bool JiantModuleHost::waitResampleQuiescent() const noexcept {
    for (int i = 0; i < 2000; ++i) {
        if (!audioInResample_.load(std::memory_order_seq_cst)) {
            return true;
        }
        std::this_thread::sleep_for(std::chrono::microseconds(100));
    }
    return !audioInResample_.load(std::memory_order_seq_cst);
}

bool JiantModuleHost::startResample(int targetFrames) {
    std::lock_guard<std::mutex> lock(resampleMutex_);
    if (!booted_.load(std::memory_order_acquire) || targetFrames <= 0) {
        return false;
    }
    resampleActive_.store(false, std::memory_order_seq_cst);
    if (!waitResampleQuiescent()) {
        return false;
    }

    const int rate = std::max(8000, static_cast<int>(std::lround(hostSampleRate_.load(std::memory_order_acquire))));
    const int maxFrames = rate * kMaxResampleSeconds;
    const int clampedFrames = std::clamp(targetFrames, 1, maxFrames);
    resampleBuf_.assign(static_cast<size_t>(clampedFrames), 0.0f);
    resampleWrittenFrames_.store(0, std::memory_order_release);
    resampleTargetFrames_.store(clampedFrames, std::memory_order_release);
    resampleActive_.store(true, std::memory_order_seq_cst);
    return true;
}

void JiantModuleHost::stopResample() {
    resampleActive_.store(false, std::memory_order_seq_cst);
}

bool JiantModuleHost::finishResampleToWav(const std::string& wavPath) {
    std::lock_guard<std::mutex> lock(resampleMutex_);
    resampleActive_.store(false, std::memory_order_seq_cst);
    if (!waitResampleQuiescent()) {
        return false;
    }

    const int written =
        std::min(resampleWrittenFrames_.load(std::memory_order_acquire), static_cast<int>(resampleBuf_.size()));
    if (written <= 0 || wavPath.empty()) {
        return false;
    }
    const int rate = std::max(8000, static_cast<int>(std::lround(hostSampleRate_.load(std::memory_order_acquire))));
    std::vector<float> pcm(
        resampleBuf_.begin(),
        resampleBuf_.begin() + static_cast<std::ptrdiff_t>(written));
    SampleBuffer buffer(std::move(pcm), rate, 1);
    return WavWriter::write(buffer, wavPath.c_str());
}

const char* JiantModuleHost::firmwareVersion() const noexcept {
    return jiant_version();
}

int JiantModuleHost::presetCount() const {
    std::lock_guard<std::mutex> lock(producerMutex_);
    return static_cast<int>(cachedPresets_.size());
}

std::string JiantModuleHost::presetName(int index) const {
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (index < 0 || index >= static_cast<int>(cachedPresets_.size())) {
        return {};
    }
    return cachedPresets_[static_cast<size_t>(index)].name;
}

std::string JiantModuleHost::presetEngineName(int index) const {
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (index < 0 || index >= static_cast<int>(cachedPresets_.size())) {
        return {};
    }
    return cachedPresets_[static_cast<size_t>(index)].engine;
}

int JiantModuleHost::genreCount() const {
    std::lock_guard<std::mutex> lock(producerMutex_);
    return static_cast<int>(cachedGenres_.size());
}

std::string JiantModuleHost::genreName(int index) const {
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (index < 0 || index >= static_cast<int>(cachedGenres_.size())) {
        return {};
    }
    return cachedGenres_[static_cast<size_t>(index)];
}

}  // namespace jujidaw::jiant
