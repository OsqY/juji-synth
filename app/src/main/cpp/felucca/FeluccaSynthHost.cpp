#include "FeluccaSynthHost.h"

#include <algorithm>
#include <cmath>

namespace jujidaw::felucca {

namespace {

uint64_t encodeHandle(uint32_t generation, int partIndex) noexcept {
    return (static_cast<uint64_t>(generation) << 32) | static_cast<uint32_t>(partIndex);
}

bool isValidTrack(int trackIndex) noexcept {
    return trackIndex >= 0 && trackIndex < FeluccaSynthHost::kMaxTracks;
}

}  // namespace

FeluccaSynthHost::BankVTable FeluccaSynthHost::makeBankVTable(int32_t rate) noexcept {
#define BIND_VARIANT(P)                                      \
    BankVTable{                                              \
        P##bank_reset,                                       \
        P##sample_rate,                                      \
        P##param_min,                                        \
        P##param_max,                                        \
        P##param_def,                                        \
        P##part_set_engine,                                  \
        P##part_get_engine,                                  \
        P##part_set_param,                                   \
        P##part_load_preset,                                 \
        P##part_note_on,                                     \
        P##part_note_off,                                    \
        P##part_all_off,                                     \
        P##part_render,                                      \
        P##part_active_voices,                               \
    }
    if (rate == 44100) return BIND_VARIANT(fe44100_);
    if (rate == 96000) return BIND_VARIANT(fe96000_);
    return BIND_VARIANT(fe48000_);
#undef BIND_VARIANT
}

FeluccaSynthHost::FeluccaSynthHost() noexcept : bank_(makeBankVTable(48000)) {
    trackToPart_.fill(-1);
    for (int p = 0; p < kMaxParts; ++p) {
        paramDirtyMask_[p].store(0u, std::memory_order_relaxed);
        partOutputGains_[p].store(1.0f, std::memory_order_relaxed);
        for (int k = 0; k < FE_P_COUNT; ++k) {
            normalizedParams_[p][k].store(0.0f, std::memory_order_relaxed);
        }
        resetNormalizedDefaultsLocked(p, FE_ENGINE_ANALOG);
    }
    bank_.bank_reset();
}

void FeluccaSynthHost::init(double sampleRate) {
    std::lock_guard<std::mutex> lock(producerMutex_);

    const double clampedRate =
        (std::isfinite(sampleRate) && sampleRate >= 8000.0 && sampleRate <= 192000.0)
            ? sampleRate
            : 48000.0;

    int32_t bankRate = 48000;
    bool useResampler = true;
    if (std::abs(clampedRate - 44100.0) < 1.0) {
        bankRate = 44100;
        useResampler = false;
    } else if (std::abs(clampedRate - 48000.0) < 1.0) {
        bankRate = 48000;
        useResampler = false;
    } else if (std::abs(clampedRate - 96000.0) < 1.0) {
        bankRate = 96000;
        useResampler = false;
    }

    bank_ = makeBankVTable(bankRate);
    sampleRate_.store(clampedRate, std::memory_order_release);
    bankSampleRate_.store(bankRate, std::memory_order_release);
    resampling_.store(useResampler, std::memory_order_release);
    resampleStep_ = useResampler ? (static_cast<double>(bankRate) / clampedRate) : 1.0;

    bank_.bank_reset();

    // Drain any queued events from before stream restart so they don't replay out of order.
    Event discarded{};
    while (eventRing_.pop(discarded)) {
    }
    pendingPanic_.store(false, std::memory_order_release);
    anySounding_.store(false, std::memory_order_release);

    trackToPart_.fill(-1);
    for (int part = 0; part < kMaxParts; ++part) {
        paramDirtyMask_[part].store(0u, std::memory_order_release);
        auto& audio = audioParts_[part];
        audio = AudioPartState{};

        const auto& prod = producerParts_[part];
        if (prod.leased) {
            audio.trackIndex = prod.trackIndex;
            audio.trackBound = prod.trackBound;
            if (prod.trackBound && isValidTrack(prod.trackIndex)) {
                trackToPart_[prod.trackIndex] = static_cast<int8_t>(part);
            }
            bank_.part_set_engine(part, prod.engineId);
            if (prod.lastPreset >= 0) {
                bank_.part_load_preset(part, prod.lastPreset);
            }
            for (int p = 0; p < FE_P_COUNT; ++p) {
                if ((prod.overriddenMask & (1u << p)) != 0u) {
                    applySingleParam(part, p, normalizedParams_[part][p].load(std::memory_order_acquire));
                }
            }
        }
    }
}

int FeluccaSynthHost::decodeHandleLocked(uint64_t handle) const noexcept {
    if (handle == 0u) return -1;
    const int part = static_cast<int>(handle & 0xFFFFFFFFu);
    const uint32_t gen = static_cast<uint32_t>(handle >> 32);
    if (part < 0 || part >= kMaxParts) return -1;
    const auto& prod = producerParts_[part];
    if (!prod.leased || prod.generation != gen) return -1;
    return part;
}

void FeluccaSynthHost::resetNormalizedDefaultsLocked(int part, int engineId) noexcept {
    for (int p = 0; p < FE_P_COUNT; ++p) {
        const int32_t lo = bank_.param_min(engineId, p);
        const int32_t hi = bank_.param_max(engineId, p);
        const int32_t def = bank_.param_def(engineId, p);
        const float norm = (hi > lo)
            ? std::clamp(static_cast<float>(def - lo) / static_cast<float>(hi - lo), 0.0f, 1.0f)
            : 0.0f;
        normalizedParams_[part][p].store(norm, std::memory_order_relaxed);
    }
}

uint64_t FeluccaSynthHost::acquirePartInternal(int trackIndex, bool trackBound) {
    if (!isValidTrack(trackIndex)) return 0u;
    std::lock_guard<std::mutex> lock(producerMutex_);
    for (int part = 0; part < kMaxParts; ++part) {
        auto& prod = producerParts_[part];
        if (!prod.leased) {
            prod.leased = true;
            prod.trackBound = trackBound;
            prod.trackIndex = trackIndex;
            prod.engineId = FE_ENGINE_ANALOG;
            prod.lastPreset = -1;
            prod.overriddenMask = 0u;
            resetNormalizedDefaultsLocked(part, FE_ENGINE_ANALOG);
            paramDirtyMask_[part].store(0u, std::memory_order_release);
            partOutputGains_[part].store(1.0f, std::memory_order_release);

            eventRing_.push(Event{EventType::BindTrack, static_cast<uint8_t>(part),
                                  static_cast<int16_t>(trackIndex),
                                  static_cast<int16_t>(trackBound ? 1 : 0)});
            eventRing_.push(Event{EventType::SelectEngine, static_cast<uint8_t>(part),
                                  static_cast<int16_t>(FE_ENGINE_ANALOG), 0});
            leasedCount_.fetch_add(1, std::memory_order_release);
            return encodeHandle(prod.generation, part);
        }
    }
    return 0u;
}

uint64_t FeluccaSynthHost::acquirePart(int trackIndex) {
    return acquirePartInternal(trackIndex, true);
}

uint64_t FeluccaSynthHost::acquireDetachedPart(int outputTrack) {
    return acquirePartInternal(outputTrack, false);
}

int FeluccaSynthHost::partIndexForHandle(uint64_t handle) const {
    std::lock_guard<std::mutex> lock(producerMutex_);
    return decodeHandleLocked(handle);
}

void FeluccaSynthHost::releasePart(uint64_t handle) {
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return;

    auto& prod = producerParts_[part];
    const int16_t boundFlag = prod.trackBound ? 1 : 0;
    prod.leased = false;
    prod.trackBound = true;
    prod.trackIndex = -1;
    prod.lastPreset = -1;
    prod.overriddenMask = 0u;
    if (++prod.generation == 0u) {
        prod.generation = 1u;
    }
    paramDirtyMask_[part].store(0u, std::memory_order_release);
    partOutputGains_[part].store(1.0f, std::memory_order_release);

    eventRing_.push(Event{EventType::AllOff, static_cast<uint8_t>(part), 1, 0});
    eventRing_.push(Event{EventType::BindTrack, static_cast<uint8_t>(part), -1, boundFlag});
    leasedCount_.fetch_sub(1, std::memory_order_release);
}

bool FeluccaSynthHost::bindTrack(uint64_t handle, int trackIndex) {
    if (!isValidTrack(trackIndex)) return false;
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return false;
    const int16_t boundFlag = producerParts_[part].trackBound ? 1 : 0;
    if (!eventRing_.push(Event{EventType::BindTrack, static_cast<uint8_t>(part),
                                static_cast<int16_t>(trackIndex), boundFlag})) {
        return false;
    }
    producerParts_[part].trackIndex = trackIndex;
    return true;
}

bool FeluccaSynthHost::selectEngine(uint64_t handle, int engineId) {
    if (engineId < 0 || engineId >= FE_ENGINE_COUNT) return false;
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return false;

    auto& prod = producerParts_[part];
    prod.engineId = engineId;
    prod.lastPreset = -1;
    prod.overriddenMask = 0u;
    resetNormalizedDefaultsLocked(part, engineId);
    // Clear dirty bits before pushing so earlier tweaks cannot leak into the new engine.
    paramDirtyMask_[part].store(0u, std::memory_order_release);
    return eventRing_.push(Event{EventType::SelectEngine, static_cast<uint8_t>(part),
                                   static_cast<int16_t>(engineId), 0});
}

bool FeluccaSynthHost::loadPreset(uint64_t handle, int presetIndex) {
    if (presetIndex < 0) return false;
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return false;

    auto& prod = producerParts_[part];
    if (presetIndex >= enginePresetCount(prod.engineId)) return false;

    prod.lastPreset = presetIndex;
    prod.overriddenMask = 0u;
    // Clear prior dirty parameter bits before queuing LoadPreset so stale tweaks
    // do not overwrite the loaded preset when the audio thread drains both.
    paramDirtyMask_[part].store(0u, std::memory_order_release);
    return eventRing_.push(Event{EventType::LoadPreset, static_cast<uint8_t>(part),
                                   static_cast<int16_t>(presetIndex), 0});
}

bool FeluccaSynthHost::setParam(uint64_t handle, int paramId, float normalizedValue) {
    if (paramId < 0 || paramId >= FE_P_COUNT || !std::isfinite(normalizedValue)) {
        return false;
    }
    const float clamped = std::clamp(normalizedValue, 0.0f, 1.0f);
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return false;

    producerParts_[part].overriddenMask |= (1u << paramId);
    normalizedParams_[part][paramId].store(clamped, std::memory_order_release);
    paramDirtyMask_[part].fetch_or(1u << paramId, std::memory_order_release);
    return true;
}

bool FeluccaSynthHost::setPartOutputGain(uint64_t handle, float gain) {
    if (!std::isfinite(gain)) return false;
    const float clamped = std::clamp(gain, 0.0f, 1.0f);
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return false;
    partOutputGains_[part].store(clamped, std::memory_order_release);
    return true;
}

bool FeluccaSynthHost::noteOnPart(int part, int note, int velocity, int trackIndex) {
    if (part < 0 || part >= kMaxParts || note < 0 || note > 127) return false;
    const int clampedVel = std::clamp(velocity, 1, 127);
    std::lock_guard<std::mutex> lock(producerMutex_);
    auto& prod = producerParts_[part];
    if (!prod.leased) return false;
    // Only track-bound parts may dynamically rebind tracks; detached pad parts
    // keep their fixed mixer bus (outputTrack) across Pad, Sequencer, Timeline, and MIDI triggers.
    if (prod.trackBound && isValidTrack(trackIndex) && prod.trackIndex != trackIndex) {
        if (eventRing_.push(Event{EventType::BindTrack, static_cast<uint8_t>(part),
                                  static_cast<int16_t>(trackIndex), 1})) {
            prod.trackIndex = trackIndex;
        }
    }
    return eventRing_.push(Event{EventType::NoteOn, static_cast<uint8_t>(part),
                                   static_cast<int16_t>(note), static_cast<int16_t>(clampedVel)});
}

bool FeluccaSynthHost::noteOffPart(int part, int note) {
    if (part < 0 || part >= kMaxParts || note < 0 || note > 127) return false;
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (!producerParts_[part].leased) return false;
    return eventRing_.push(Event{EventType::NoteOff, static_cast<uint8_t>(part),
                                   static_cast<int16_t>(note), 0});
}

bool FeluccaSynthHost::noteOn(uint64_t handle, int note, int velocity) {
    if (note < 0 || note > 127) return false;
    const int clampedVel = std::clamp(velocity, 1, 127);
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return false;

    return eventRing_.push(Event{EventType::NoteOn, static_cast<uint8_t>(part),
                                   static_cast<int16_t>(note), static_cast<int16_t>(clampedVel)});
}

bool FeluccaSynthHost::noteOff(uint64_t handle, int note) {
    if (note < 0 || note > 127) return false;
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return false;

    return eventRing_.push(Event{EventType::NoteOff, static_cast<uint8_t>(part),
                                   static_cast<int16_t>(note), 0});
}

bool FeluccaSynthHost::allNotesOff(uint64_t handle, bool hard) {
    std::lock_guard<std::mutex> lock(producerMutex_);
    const int part = decodeHandleLocked(handle);
    if (part < 0) return false;

    return eventRing_.push(Event{EventType::AllOff, static_cast<uint8_t>(part),
                                   static_cast<int16_t>(hard ? 1 : 0), 0});
}

void FeluccaSynthHost::noteOn(int note, int velocity) {
    if (note < 0 || note > 127) return;
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (!producerParts_[0].leased) return;
    const int clampedVel = std::clamp(velocity, 1, 127);
    eventRing_.push(Event{EventType::NoteOn, 0u, static_cast<int16_t>(note),
                          static_cast<int16_t>(clampedVel)});
}

void FeluccaSynthHost::noteOff(int note) {
    if (note < 0 || note > 127) return;
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (!producerParts_[0].leased) return;
    eventRing_.push(Event{EventType::NoteOff, 0u, static_cast<int16_t>(note), 0});
}

void FeluccaSynthHost::panic() {
    requestPanic();
}

void FeluccaSynthHost::requestPanic() noexcept {
    pendingPanic_.store(true, std::memory_order_release);
}

bool FeluccaSynthHost::isActive() const {
    return anySounding_.load(std::memory_order_acquire);
}

bool FeluccaSynthHost::needsProcessing() const noexcept {
    return leasedCount_.load(std::memory_order_acquire) > 0 ||
           anySounding_.load(std::memory_order_acquire) ||
           pendingPanic_.load(std::memory_order_acquire) ||
           !eventRing_.empty();
}

void FeluccaSynthHost::noteOnFromAudioThread(int part, int note, int velocity, int trackIndex) noexcept {
    if (part < 0 || part >= kMaxParts || note < 0 || note > 127) return;
    auto& st = audioParts_[part];
    // Never resurrect a released/unbound part.
    if (st.trackIndex < 0) return;
    // Detached pad parts keep their fixed output mixer track regardless of clip trackIndex.
    if (st.trackBound && isValidTrack(trackIndex)) {
        st.trackIndex = trackIndex;
    }
    applyDirtyParams(part);
    bank_.part_note_on(part, note, std::clamp(velocity, 1, 127));
    st.bankSounding = true;
    anySounding_.store(true, std::memory_order_release);
}

void FeluccaSynthHost::noteOffFromAudioThread(int part, int note) noexcept {
    if (part < 0 || part >= kMaxParts || note < 0 || note > 127) return;
    bank_.part_note_off(part, note);
}

void FeluccaSynthHost::onMidiFromAudioThread(int trackIndex, uint8_t status, uint8_t d1,
                                             uint8_t d2) noexcept {
    const int part = audioPartForTrack(trackIndex);
    if (part < 0) return;

    const uint8_t cmd = status & 0xF0u;
    switch (cmd) {
        case 0x90u: {
            const int note = static_cast<int>(d1 & 0x7Fu);
            const int vel = static_cast<int>(d2 & 0x7Fu);
            if (vel > 0) {
                noteOnFromAudioThread(part, note, vel, trackIndex);
            } else {
                noteOffFromAudioThread(part, note);
            }
            break;
        }
        case 0x80u:
            noteOffFromAudioThread(part, static_cast<int>(d1 & 0x7Fu));
            break;
        case 0xB0u: {
            const int cc = static_cast<int>(d1 & 0x7Fu);
            if (cc == 120 || cc == 123) {
                bank_.part_all_off(part, cc == 120 ? 1 : 0);
                if (cc == 120) {
                    auto& st = audioParts_[part];
                    st.bankSounding = false;
                    st.cachePos = FE_CTL;
                    st.prevSample = 0.0f;
                    st.currSample = 0.0f;
                    st.resamplePhase = 1.0;
                    st.resamplerPrimed = false;
                    st.lastOutput = 0.0f;
                    st.fadeStart = 0.0f;
                    st.fadeRemaining = 0;
                }
            }
            break;
        }
        default:
            break;
    }
}

void FeluccaSynthHost::executePanic() noexcept {
    Event discarded{};
    while (eventRing_.pop(discarded)) {
        if (discarded.part >= kMaxParts) continue;
        // Keep BindTrack, SelectEngine, and LoadPreset updates so lease config isn't lost across panic.
        if (discarded.type == EventType::BindTrack) {
            audioParts_[discarded.part].trackIndex = discarded.arg1;
            audioParts_[discarded.part].trackBound = (discarded.arg2 != 0);
        } else if (discarded.type == EventType::SelectEngine) {
            bank_.part_set_engine(discarded.part, discarded.arg1);
        } else if (discarded.type == EventType::LoadPreset) {
            bank_.part_load_preset(discarded.part, discarded.arg1);
        }
    }
    trackToPart_.fill(-1);
    for (int part = 0; part < kMaxParts; ++part) {
        bank_.part_all_off(part, 1);
        auto& st = audioParts_[part];
        st.cachePos = FE_CTL;
        st.bankSounding = false;
        st.prevSample = 0.0f;
        st.currSample = 0.0f;
        st.resamplePhase = 1.0;
        st.resamplerPrimed = false;
        st.lastOutput = 0.0f;
        st.fadeStart = 0.0f;
        st.fadeRemaining = 0;
        if (st.trackBound && isValidTrack(st.trackIndex)) {
            trackToPart_[st.trackIndex] = static_cast<int8_t>(part);
        }
    }
    anySounding_.store(false, std::memory_order_release);
}

void FeluccaSynthHost::setParamFromAudioThread(
    int trackIndex, int paramId, float normalizedValue) noexcept {
    if (trackIndex < 0 || trackIndex >= kMaxTracks || paramId < 0 || paramId >= FE_P_COUNT) {
        return;
    }
    const int part = trackToPart_[trackIndex];
    if (part < 0 || part >= kMaxParts) {
        return;
    }
    applySingleParam(part, paramId, normalizedValue);
}

void FeluccaSynthHost::applySingleParam(int part, int paramId, float normalized) noexcept {
    if (!std::isfinite(normalized)) return;
    const float clamped = std::clamp(normalized, 0.0f, 1.0f);
    const int32_t engineId = bank_.part_get_engine(part);
    const int32_t lo = bank_.param_min(engineId, paramId);
    const int32_t hi = bank_.param_max(engineId, paramId);
    const int32_t val =
        lo + static_cast<int32_t>(std::lround(clamped * static_cast<float>(hi - lo)));
    bank_.part_set_param(part, paramId, std::clamp(val, lo, hi));
}

void FeluccaSynthHost::applyDirtyParams(int part) noexcept {
    const uint32_t dirty = paramDirtyMask_[part].exchange(0u, std::memory_order_acq_rel);
    if (dirty == 0u) return;
    for (int p = 0; p < FE_P_COUNT; ++p) {
        if ((dirty & (1u << p)) != 0u) {
            applySingleParam(part, p, normalizedParams_[part][p].load(std::memory_order_acquire));
        }
    }
}

void FeluccaSynthHost::drainEvents() noexcept {
    Event ev{};
    while (eventRing_.pop(ev)) {
        const int part = static_cast<int>(ev.part);
        if (part < 0 || part >= kMaxParts) continue;
        auto& st = audioParts_[part];

        switch (ev.type) {
            case EventType::BindTrack:
                if (isValidTrack(st.trackIndex) && trackToPart_[st.trackIndex] == part) {
                    trackToPart_[st.trackIndex] = -1;
                }
                st.trackIndex = ev.arg1;
                st.trackBound = (ev.arg2 != 0);
                if (st.trackBound && isValidTrack(st.trackIndex)) {
                    trackToPart_[st.trackIndex] = static_cast<int8_t>(part);
                }
                break;

            case EventType::SelectEngine:
                if (std::fabs(st.lastOutput) > 1e-6f || bank_.part_active_voices(part) > 0) {
                    st.fadeStart = st.lastOutput;
                    st.fadeRemaining = kSwitchFadeSamples;
                }
                bank_.part_set_engine(part, ev.arg1);
                st.cachePos = FE_CTL;
                st.bankSounding = false;
                st.prevSample = 0.0f;
                st.currSample = 0.0f;
                st.resamplePhase = 1.0;
                st.resamplerPrimed = false;
                break;

            case EventType::LoadPreset:
                bank_.part_load_preset(part, ev.arg1);
                break;

            case EventType::NoteOn:
                // Apply any pending dirty params before note_on so engines that inspect
                // parameters inside note_on see the latest UI state.
                applyDirtyParams(part);
                bank_.part_note_on(part, ev.arg1, ev.arg2);
                st.bankSounding = true;
                break;

            case EventType::NoteOff:
                bank_.part_note_off(part, ev.arg1);
                break;

            case EventType::AllOff:
                bank_.part_all_off(part, ev.arg1);
                if (ev.arg1 != 0) {
                    st.cachePos = FE_CTL;
                    st.bankSounding = false;
                    st.prevSample = 0.0f;
                    st.currSample = 0.0f;
                    st.resamplePhase = 1.0;
                    st.resamplerPrimed = false;
                    st.lastOutput = 0.0f;
                    st.fadeStart = 0.0f;
                    st.fadeRemaining = 0;
                }
                break;
        }
    }
}

float FeluccaSynthHost::pullBankSample(int part) noexcept {
    auto& st = audioParts_[part];
    if (st.cachePos >= FE_CTL) {
        if (!st.bankSounding && bank_.part_active_voices(part) == 0) {
            return 0.0f;
        }
        const uint32_t stillSounding = bank_.part_render(part, scratchBlock_.data());
        for (int i = 0; i < FE_CTL; ++i) {
            st.blockCache[i] = static_cast<float>(scratchBlock_[i]) * kOutputScale;
        }
        st.cachePos = 0;
        st.bankSounding = (stillSounding != 0u);
    }
    return st.blockCache[st.cachePos++];
}

float FeluccaSynthHost::renderPartSample(int part) noexcept {
    auto& st = audioParts_[part];
    float sample = 0.0f;

    const bool hasBankWork =
        st.bankSounding || st.cachePos < FE_CTL || bank_.part_active_voices(part) > 0;

    if (!resampling_.load(std::memory_order_relaxed)) {
        if (hasBankWork) {
            sample = pullBankSample(part);
        }
    } else if (hasBankWork || st.resamplerPrimed) {
        if (!st.resamplerPrimed) {
            st.prevSample = 0.0f;
            st.currSample = pullBankSample(part);
            st.resamplePhase = 0.0;
            st.resamplerPrimed = true;
        }
        while (st.resamplePhase >= 1.0) {
            st.resamplePhase -= 1.0;
            st.prevSample = st.currSample;
            st.currSample = pullBankSample(part);
        }
        const float frac = static_cast<float>(st.resamplePhase);
        sample = st.prevSample + (st.currSample - st.prevSample) * frac;
        st.resamplePhase += resampleStep_;

        if (!st.bankSounding && st.cachePos >= FE_CTL &&
            std::fabs(st.prevSample) < 1e-7f && std::fabs(st.currSample) < 1e-7f) {
            st.resamplerPrimed = false;
        }
    }

    sample *= partOutputGains_[part].load(std::memory_order_acquire);

    if (st.fadeRemaining > 0) {
        --st.fadeRemaining;
        const float fadeGain =
            static_cast<float>(st.fadeRemaining) / static_cast<float>(kSwitchFadeSamples);
        sample += st.fadeStart * fadeGain;
    }

    st.lastOutput = sample;
    return sample;
}

void FeluccaSynthHost::prepareForBlock() noexcept {
    if (pendingPanic_.exchange(false, std::memory_order_acq_rel)) {
        executePanic();
    }
    drainEvents();
}

int FeluccaSynthHost::audioPartForTrack(int trackIndex) const noexcept {
    if (!isValidTrack(trackIndex)) return -1;
    return static_cast<int>(trackToPart_[trackIndex]);
}

float FeluccaSynthHost::process() {
    float out = 0.0f;
    processToTracks(&out, 1);
    return out;
}

void FeluccaSynthHost::processToTracks(float* outputs, int trackCount) noexcept {
    if (outputs == nullptr || trackCount <= 0) return;

    prepareForBlock();

    bool sounding = false;
    for (int part = 0; part < kMaxParts; ++part) {
        applyDirtyParams(part);

        auto& st = audioParts_[part];
        const bool partNeedsRender =
            st.bankSounding || st.cachePos < FE_CTL || st.fadeRemaining > 0 ||
            st.resamplerPrimed || bank_.part_active_voices(part) > 0;
        if (!partNeedsRender) {
            st.lastOutput = 0.0f;
            continue;
        }

        const float sample = renderPartSample(part);
        if (st.trackIndex >= 0 && st.trackIndex < trackCount) {
            outputs[st.trackIndex] += sample;
        }
        if (st.bankSounding || st.cachePos < FE_CTL || st.fadeRemaining > 0 || st.resamplerPrimed) {
            sounding = true;
        }
    }

    anySounding_.store(sounding, std::memory_order_release);
}

}  // namespace jujidaw::felucca
