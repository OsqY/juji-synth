#include "Fm1ModuleHost.h"
#include "../SampleBuffer.h"
#include "../WavWriter.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <dlfcn.h>
#include <thread>
#include <utility>
#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace jujidaw::fm1 {

namespace {

inline void writeLe32(uint8_t* dst, uint32_t v) noexcept {
    dst[0] = static_cast<uint8_t>(v & 0xFFu);
    dst[1] = static_cast<uint8_t>((v >> 8) & 0xFFu);
    dst[2] = static_cast<uint8_t>((v >> 16) & 0xFFu);
    dst[3] = static_cast<uint8_t>((v >> 24) & 0xFFu);
}

inline uint32_t readLe32(const uint8_t* src) noexcept {
    return static_cast<uint32_t>(src[0]) |
           (static_cast<uint32_t>(src[1]) << 8) |
           (static_cast<uint32_t>(src[2]) << 16) |
           (static_cast<uint32_t>(src[3]) << 24);
}

}  // namespace

uint32_t Fm1ModuleHost::computeCrc32(const uint8_t* data, size_t len) noexcept {
    uint32_t crc = 0xFFFFFFFFu;
    for (size_t i = 0; i < len; ++i) {
        crc ^= static_cast<uint32_t>(data[i]);
        for (int b = 0; b < 8; ++b) {
            const uint32_t mask = static_cast<uint32_t>(-(static_cast<int32_t>(crc & 1u)));
            crc = (crc >> 1) ^ (0xEDB88320u & mask);
        }
    }
    return ~crc;
}

uint32_t Fm1ModuleHost::computeModuleTag(const char* moduleId) noexcept {
    const char* s = (moduleId != nullptr) ? moduleId : "";
    uint32_t hash = 2166136261u;
    for (; *s != '\0'; ++s) {
        hash ^= static_cast<uint8_t>(*s);
        hash *= 16777619u;
    }
    return hash;
}

bool Fm1ModuleHost::encodeEnvelope(
    const uint8_t* raw, size_t rawLen, std::vector<uint8_t>& out) const {
    if (raw == nullptr || rawLen == 0u || rawLen > 0xFFFFFFFFu) {
        return false;
    }
    out.resize(kStateEnvelopeSize + rawLen);
    out[0] = 'F';
    out[1] = 'M';
    out[2] = '1';
    out[3] = 'S';
    writeLe32(out.data() + 4, 1u);
    writeLe32(out.data() + 8, computeModuleTag(ops_.moduleId));
    writeLe32(out.data() + 12, static_cast<uint32_t>(rawLen));
    writeLe32(out.data() + 16, computeCrc32(raw, rawLen));
    std::memcpy(out.data() + kStateEnvelopeSize, raw, rawLen);
    return true;
}

bool Fm1ModuleHost::decodeAndVerifyEnvelope(
    const uint8_t* data, size_t len, const uint8_t*& outPayload, size_t& outPayloadLen) const noexcept {
    if (data == nullptr || len <= kStateEnvelopeSize) {
        return false;
    }
    if (data[0] != 'F' || data[1] != 'M' || data[2] != '1' || data[3] != 'S') {
        return false;
    }
    const uint32_t version = readLe32(data + 4);
    const uint32_t moduleTag = readLe32(data + 8);
    const uint32_t payloadSize = readLe32(data + 12);
    const uint32_t expectedCrc = readLe32(data + 16);
    if (version != 1u || moduleTag != computeModuleTag(ops_.moduleId)) {
        return false;
    }
    if (payloadSize == 0u ||
        static_cast<size_t>(payloadSize) != (len - kStateEnvelopeSize) ||
        static_cast<size_t>(payloadSize) > stateBuf_.size()) {
        return false;
    }
    const uint8_t* payload = data + kStateEnvelopeSize;
    if (computeCrc32(payload, payloadSize) != expectedCrc) {
        return false;
    }
    outPayload = payload;
    outPayloadLen = static_cast<size_t>(payloadSize);
    return true;
}

Fm1ModuleHost::Fm1ModuleHost(Fm1CoreOps ops, bool eagerBootOnInit) noexcept
    : ops_(std::move(ops)), eagerBootOnInit_(eagerBootOnInit) {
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
    cachedTrackChannel_.fill(-1);
    for (int b = 0; b < Fm1CoreOps::kMaxSubBuses; ++b) {
        busPtrL_[b] = busRenderL_[b].data();
        busPtrR_[b] = busRenderR_[b].data();
    }
}

Fm1ModuleHost::~Fm1ModuleHost() {
    if (dlHandle_ != nullptr) {
        dlclose(dlHandle_);
        dlHandle_ = nullptr;
    }
}

bool Fm1ModuleHost::loadDynamicCoreLocked() {
    if (ops_.render != nullptr) {
        return true;
    }
    if (ops_.libraryName == nullptr || ops_.libraryName[0] == '\0') {
        return false;
    }
    dlerror();
    void* handle = dlopen(ops_.libraryName, RTLD_NOW | RTLD_LOCAL);
    if (handle == nullptr) {
#ifdef __ANDROID__
        const char* err = dlerror();
        __android_log_print(
            ANDROID_LOG_ERROR,
            "Fm1ModuleHost",
            "dlopen(%s) failed: %s",
            ops_.libraryName,
            err != nullptr ? err : "unknown");
#endif
        return false;
    }
    auto fn = reinterpret_cast<Fm1CoreGetOpsFn>(
        dlsym(handle, Fm1CoreOps::kPluginEntrySymbol));
    Fm1CoreOps loaded{};
    if (fn == nullptr || !fn(&loaded) || loaded.render == nullptr) {
#ifdef __ANDROID__
        __android_log_print(
            ANDROID_LOG_ERROR,
            "Fm1ModuleHost",
            "dlsym(%s, %s) failed",
            ops_.libraryName,
            Fm1CoreOps::kPluginEntrySymbol);
#endif
        dlclose(handle);
        return false;
    }
    loaded.libraryName = ops_.libraryName;
    dlHandle_ = handle;
    ops_ = loaded;
    return true;
}

void Fm1ModuleHost::bootCoreLocked(double hostSampleRate) {
    if (ops_.render == nullptr && ops_.libraryName != nullptr) {
        if (!loadDynamicCoreLocked()) {
            return;
        }
    }
    if (!screenBuffers_) {
        const size_t totalPixels = static_cast<size_t>(kScreenPixels) * 3u;
        screenBuffers_ = std::make_unique<uint16_t[]>(totalPixels);
        std::memset(screenBuffers_.get(), 0, totalPixels * sizeof(uint16_t));
    }

    if (ops_.booted != nullptr && ops_.booted() == 0 && ops_.boot != nullptr) {
        ops_.boot(1u, 1);
    }
    if (ops_.configureHost != nullptr) {
        ops_.configureHost();
    }
    const double nativeRate =
        (std::isfinite(ops_.nativeSampleRate) && ops_.nativeSampleRate > 0.0)
            ? ops_.nativeSampleRate
            : 44100.0;
    const double safeRate =
        (std::isfinite(hostSampleRate) && hostSampleRate > 0.0) ? hostSampleRate : 48000.0;
    hostSampleRate_.store(safeRate, std::memory_order_release);
    rateAdapter_.init(nativeRate, safeRate);
    multiBusRateAdapter_.init(nativeRate, safeRate);
    prevMultiBusActive_ = false;

    if (cachedPresets_.empty() && ops_.presetCount != nullptr && ops_.presetInfo != nullptr) {
        const uint32_t count = ops_.presetCount();
        cachedPresets_.reserve(count);
        for (uint32_t i = 0; i < count; ++i) {
            char nameBuf[64]{};
            char engBuf[32]{};
            if (ops_.presetInfo(i, nameBuf, sizeof(nameBuf), engBuf, sizeof(engBuf)) != 0) {
                cachedPresets_.push_back(PresetEntry{nameBuf, engBuf});
            }
        }
    }

    if (cachedGenres_.empty() && ops_.genreCount != nullptr && ops_.genreName != nullptr) {
        const uint32_t genres = ops_.genreCount();
        cachedGenres_.reserve(genres);
        for (uint32_t i = 0; i < genres; ++i) {
            const char* name = ops_.genreName(i);
            cachedGenres_.emplace_back(name != nullptr ? name : "");
        }
    }

    if (stateBuf_.empty() && ops_.stateMax != nullptr) {
        const size_t maxBytes = ops_.stateMax();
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
    stateHandoff_.store(static_cast<int>(StateHandoff::IDLE), std::memory_order_release);
    stateAudioInFlight_.store(false, std::memory_order_release);
    loadFadePhase_ = LoadFadePhase::None;
    loadFadeGain_ = 1.0f;
    prevTransportPlaying_ = false;
    prevClockSyncEnabled_ = clockSyncEnabled_.load(std::memory_order_acquire);
    if (ops_.setClockExternal != nullptr) {
        ops_.setClockExternal(prevClockSyncEnabled_ ? 1 : 0);
    }
    clockPhaseSamples_ = 0.0;
    for (auto& pack : pendingProgramPack_) {
        pack.store(0u, std::memory_order_release);
    }
    pendingSelectTrackPack_.store(0u, std::memory_order_release);
    selectedTrack_.store(0, std::memory_order_release);
    lastChannelEng_.fill(-1);
    lastChannelPreset_.fill(-1);
    cachedTrackChannel_.fill(-1);
    lastScreenDraws_ = 0;
    screenCooldownFrames_ = 0;
    screenGeneration_.store(0, std::memory_order_release);
    // Snapshot initial OLED/telemetry state BEFORE publishing booted_=true so an already-running
    // audio thread never races concurrently on screenBuffers_ / telemetry state during lazy boot.
    publishTelemetryAndScreenLockedOnAudio();
    lifecycleState_.store(static_cast<int>(LifecycleState::SLEEPING), std::memory_order_release);
    booted_.store(true, std::memory_order_release);
}

void Fm1ModuleHost::init(double hostSampleRate) {
    std::lock_guard<std::mutex> lock(producerMutex_);
    std::lock_guard<std::mutex> stateLock(stateOpMutex_);
    const double nativeRate =
        (std::isfinite(ops_.nativeSampleRate) && ops_.nativeSampleRate > 0.0)
            ? ops_.nativeSampleRate
            : 44100.0;
    const double safeRate =
        (std::isfinite(hostSampleRate) && hostSampleRate > 0.0) ? hostSampleRate : 48000.0;
    hostSampleRate_.store(safeRate, std::memory_order_release);
    rateAdapter_.init(nativeRate, safeRate);
    multiBusRateAdapter_.init(nativeRate, safeRate);
    prevMultiBusActive_ = false;

    if (eagerBootOnInit_ || booted_.load(std::memory_order_acquire)) {
        bootCoreLocked(safeRate);
    }
}

void Fm1ModuleHost::updateHostSampleRate(double hostSampleRate) {
    std::lock_guard<std::mutex> lock(producerMutex_);
    std::lock_guard<std::mutex> stateLock(stateOpMutex_);
    const double nativeRate =
        (std::isfinite(ops_.nativeSampleRate) && ops_.nativeSampleRate > 0.0)
            ? ops_.nativeSampleRate
            : 44100.0;
    const double safeRate =
        (std::isfinite(hostSampleRate) && hostSampleRate > 0.0) ? hostSampleRate : 48000.0;
    hostSampleRate_.store(safeRate, std::memory_order_release);
    rateAdapter_.init(nativeRate, safeRate);
    multiBusRateAdapter_.init(nativeRate, safeRate);
    prevMultiBusActive_ = false;
}

bool Fm1ModuleHost::ensureBooted() {
    if (booted_.load(std::memory_order_acquire)) {
        return true;
    }
    std::lock_guard<std::mutex> lock(producerMutex_);
    std::lock_guard<std::mutex> stateLock(stateOpMutex_);
    if (!booted_.load(std::memory_order_acquire)) {
        bootCoreLocked(hostSampleRate_.load(std::memory_order_acquire));
    }
    return booted_.load(std::memory_order_acquire);
}

bool Fm1ModuleHost::servicePendingStateRequestOnAudio() noexcept {
    stateAudioInFlight_.store(true, std::memory_order_seq_cst);
    const int handoff = stateHandoff_.load(std::memory_order_seq_cst);
    if (handoff == static_cast<int>(StateHandoff::SAVE_REQUESTED)) {
        const size_t n =
            (ops_.stateSave != nullptr && !stateBuf_.empty())
                ? ops_.stateSave(stateBuf_.data(), stateBuf_.size())
                : 0u;
        stateLen_.store(n, std::memory_order_release);
        stateResult_.store((n > 0u && n <= stateBuf_.size()) ? 0 : -1, std::memory_order_release);
        stateHandoff_.store(static_cast<int>(StateHandoff::SAVE_READY), std::memory_order_seq_cst);
        stateAudioInFlight_.store(false, std::memory_order_seq_cst);
        return false;
    }
    if (handoff == static_cast<int>(StateHandoff::LOAD_READY)) {
        const bool hasAttached = attachedCount_.load(std::memory_order_acquire) > 0;
        if (hasAttached && loadFadePhase_ == LoadFadePhase::None) {
            loadFadePhase_ = LoadFadePhase::FadeOut;
            stateAudioInFlight_.store(false, std::memory_order_seq_cst);
            return false;
        }
        if (hasAttached && loadFadePhase_ == LoadFadePhase::FadeOut) {
            stateAudioInFlight_.store(false, std::memory_order_seq_cst);
            return false;
        }
        const size_t len = stateLen_.load(std::memory_order_acquire);
        const int rc =
            (ops_.stateLoad != nullptr && len > 0u && len <= stateBuf_.size())
                ? ops_.stateLoad(stateBuf_.data(), len)
                : -1;
        if (rc == 0) {
            if (ops_.configureHost != nullptr) {
                ops_.configureHost();
            }
            if (ops_.setClockExternal != nullptr) {
                ops_.setClockExternal(clockSyncEnabled_.load(std::memory_order_acquire) ? 1 : 0);
            }
        }
        stateResult_.store(rc, std::memory_order_release);
        stateHandoff_.store(static_cast<int>(StateHandoff::IDLE), std::memory_order_seq_cst);
        loadFadeGain_ = 0.0f;
        loadFadePhase_ = LoadFadePhase::FadeIn;
        stateAudioInFlight_.store(false, std::memory_order_seq_cst);
        return rc == 0;
    }
    if (handoff == static_cast<int>(StateHandoff::SAMPLE_LOAD_READY)) {
        const bool hasAttached = attachedCount_.load(std::memory_order_acquire) > 0;
        if (hasAttached && loadFadePhase_ == LoadFadePhase::None) {
            loadFadePhase_ = LoadFadePhase::FadeOut;
            stateAudioInFlight_.store(false, std::memory_order_seq_cst);
            return false;
        }
        if (hasAttached && loadFadePhase_ == LoadFadePhase::FadeOut) {
            stateAudioInFlight_.store(false, std::memory_order_seq_cst);
            return false;
        }
        int rc = -1;
        if (ops_.commitUserSample != nullptr) {
            rc = ops_.commitUserSample();
        } else if (ops_.loadUserSample != nullptr && !pendingSamplePcm_.empty()) {
            rc = ops_.loadUserSample(
                static_cast<uint32_t>(std::max(0, pendingSampleSlot_)),
                pendingSamplePcm_.data(),
                static_cast<uint32_t>(pendingSamplePcm_.size()),
                static_cast<uint32_t>(std::max(8000, pendingSampleRate_)),
                pendingSampleName_.data());
        }
        stateResult_.store(rc, std::memory_order_release);
        stateHandoff_.store(static_cast<int>(StateHandoff::IDLE), std::memory_order_seq_cst);
        loadFadeGain_ = 0.0f;
        loadFadePhase_ = LoadFadePhase::FadeIn;
        stateAudioInFlight_.store(false, std::memory_order_seq_cst);
        return rc == 0;
    }
    if (loadFadePhase_ == LoadFadePhase::FadeOut ||
        loadFadePhase_ == LoadFadePhase::MutedApplyPending) {
        loadFadePhase_ = LoadFadePhase::FadeIn;
    }
    stateAudioInFlight_.store(false, std::memory_order_seq_cst);
    return false;
}

void Fm1ModuleHost::refreshRoutingCacheOnAudio(int limit) noexcept {
    const uint32_t rev = routingRevision_.load(std::memory_order_acquire);
    if (rev == cachedRoutingRevision_ && limit == cachedRoutingTrackLimit_) {
        return;
    }
    cachedRoutingRevision_ = rev;
    cachedRoutingTrackLimit_ = limit;
    const int effectiveBusCount = std::clamp(ops_.busCount, 1, Fm1CoreOps::kMaxSubBuses);
    int primaryTrack = -1;
    int attachedOnHost = 0;
    uint32_t activeBusMask = 0u;
    bool hasOutOfBoundsChannel = false;
    for (int t = 0; t < limit; ++t) {
        const int ch = trackChannel_[t].load(std::memory_order_acquire);
        cachedTrackChannel_[t] = ch;
        if (ch >= 0) {
            if (primaryTrack < 0) {
                primaryTrack = t;
            }
            ++attachedOnHost;
            if (ch < effectiveBusCount) {
                activeBusMask |= (1u << ch);
            } else {
                hasOutOfBoundsChannel = true;
            }
        }
    }
    cachedPrimaryTrack_ = primaryTrack;
    cachedAttachedOnHost_ = attachedOnHost;
    cachedActiveBusMask_ = activeBusMask;
    cachedHasOutOfBoundsChannel_ = hasOutOfBoundsChannel;
}

void Fm1ModuleHost::publishTelemetryAndScreenLockedOnAudio(bool allowScreenCopy) noexcept {
    if (ops_.ledButtons != nullptr) {
        ledButtons_.store(ops_.ledButtons(), std::memory_order_release);
    }
    if (ops_.ledKeys != nullptr) {
        ledKeys_.store(ops_.ledKeys(), std::memory_order_release);
    }
    if (ops_.isPlaying != nullptr) {
        playing_.store(ops_.isPlaying() != 0, std::memory_order_release);
    }
    if (ops_.bpm != nullptr) {
        bpm_.store(ops_.bpm(), std::memory_order_release);
    }
    if (ops_.voicesSounding != nullptr) {
        voicesSounding_.store(ops_.voicesSounding(), std::memory_order_release);
    }
    if (ops_.selectedTrack != nullptr) {
        selectedTrack_.store(ops_.selectedTrack(), std::memory_order_release);
    }
    const int chCount = channelCount();
    if (ops_.channelEngPreset != nullptr && ops_.channelProgram != nullptr) {
        for (int ch = 0; ch < chCount; ++ch) {
            int eng = -1;
            int pr = -1;
            if (ops_.channelEngPreset(static_cast<uint32_t>(ch), &eng, &pr) != 0 &&
                (eng != lastChannelEng_[static_cast<size_t>(ch)] ||
                 pr != lastChannelPreset_[static_cast<size_t>(ch)])) {
                lastChannelEng_[static_cast<size_t>(ch)] = eng;
                lastChannelPreset_[static_cast<size_t>(ch)] = pr;
                channelPrograms_[static_cast<size_t>(ch)].store(
                    ops_.channelProgram(static_cast<uint32_t>(ch)),
                    std::memory_order_release);
            }
        }
    } else if (ops_.channelProgram != nullptr) {
        for (int ch = 0; ch < chCount; ++ch) {
            channelPrograms_[static_cast<size_t>(ch)].store(
                ops_.channelProgram(static_cast<uint32_t>(ch)),
                std::memory_order_release);
        }
    }

    if (allowScreenCopy &&
        screenActive_.load(std::memory_order_acquire) &&
        screenBuffers_ != nullptr &&
        ops_.screenDraws != nullptr && ops_.screen != nullptr) {
        const uint32_t draws = ops_.screenDraws();
        const uint32_t curGen = screenGeneration_.load(std::memory_order_relaxed);
        if (curGen == 0u || (draws != lastScreenDraws_ && screenCooldownFrames_ <= 0)) {
            const uint16_t* src = ops_.screen();
            if (src != nullptr) {
                const int readSlot = screenReadSlot_.load(std::memory_order_relaxed);
                const int writeSlot = (readSlot + 1) % 3;
                std::memcpy(
                    screenBuffers_.get() + static_cast<size_t>(writeSlot) * kScreenPixels,
                    src,
                    static_cast<size_t>(kScreenPixels) * sizeof(uint16_t));
                lastScreenDraws_ = draws;
                screenCooldownFrames_ = kScreenPublishIntervalFrames;
                screenReadSlot_.store(writeSlot, std::memory_order_release);
                screenGeneration_.fetch_add(1u, std::memory_order_release);
            }
        }
    }
}

bool Fm1ModuleHost::isDemandActive() const noexcept {
    return attachedCount_.load(std::memory_order_acquire) > 0 ||
           uiFocused_.load(std::memory_order_acquire) ||
           screenActive_.load(std::memory_order_acquire) ||
           resampleActive_.load(std::memory_order_acquire) ||
           stateHandoff_.load(std::memory_order_acquire) != static_cast<int>(StateHandoff::IDLE);
}

void Fm1ModuleHost::setUiFocused(bool focused) noexcept {
    uiFocused_.store(focused, std::memory_order_release);
}

void Fm1ModuleHost::prepareForBlock() noexcept {
    if (!booted_.load(std::memory_order_acquire)) {
        return;
    }
    if (!isDemandActive()) {
        lifecycleState_.store(static_cast<int>(LifecycleState::SLEEPING), std::memory_order_release);
        return;
    }
    const int prevState = lifecycleState_.load(std::memory_order_relaxed);
    if (prevState != static_cast<int>(LifecycleState::ACTIVE)) {
        screenCooldownFrames_ = 0;
    }
    lifecycleState_.store(static_cast<int>(LifecycleState::ACTIVE), std::memory_order_release);
    refreshRoutingCacheOnAudio(kMaxTracks);

    const int chCount = channelCount();
    std::array<uint64_t, kMaxChannelsCap> snapPacks{};
    for (int ch = 0; ch < chCount; ++ch) {
        snapPacks[static_cast<size_t>(ch)] =
            pendingProgramPack_[static_cast<size_t>(ch)].load(std::memory_order_acquire);
    }
    const uint64_t snapSelPack = pendingSelectTrackPack_.load(std::memory_order_acquire);

    PanelCommand cmd{};
    while (panelRing_.pop(cmd)) {
        switch (cmd.type) {
            case PanelCommand::Type::SetButtons:
                if (ops_.setButtons != nullptr) {
                    ops_.setButtons(cmd.u0);
                }
                break;
            case PanelCommand::Type::SetKeys:
                if (ops_.setKeys != nullptr) {
                    ops_.setKeys(cmd.u0);
                }
                break;
            case PanelCommand::Type::TurnEncoder:
                if (ops_.turnEncoder != nullptr && cmd.i0 >= 0 && cmd.i0 < ops_.encoderCount) {
                    ops_.turnEncoder(cmd.i0, cmd.i1);
                }
                break;
            case PanelCommand::Type::SetMaster:
                if (ops_.setMaster != nullptr) {
                    ops_.setMaster(static_cast<uint32_t>(std::clamp(cmd.i0, 0, 1023)));
                }
                break;
            case PanelCommand::Type::SetPlay:
                if (ops_.setPlay != nullptr) {
                    ops_.setPlay(cmd.i0 != 0 ? 1 : 0);
                }
                break;
            case PanelCommand::Type::SetClockExternal:
                if (ops_.setClockExternal != nullptr) {
                    ops_.setClockExternal(cmd.i0 != 0 ? 1 : 0);
                }
                break;
            case PanelCommand::Type::Generate:
                if (ops_.generate != nullptr) {
                    ops_.generate(
                        static_cast<uint32_t>(std::max(0, cmd.i0)),
                        static_cast<uint32_t>(std::clamp(cmd.i1, 0, 9999)),
                        static_cast<uint32_t>(std::clamp(cmd.i2, 0, 100)),
                        static_cast<uint32_t>(std::clamp(cmd.i3, 0, 2)));
                }
                break;
            case PanelCommand::Type::SelectSong:
                if (ops_.selectSong != nullptr) {
                    ops_.selectSong(static_cast<uint32_t>(std::max(0, cmd.i0)));
                }
                break;
            case PanelCommand::Type::SelectTrack:
                if (ops_.selectTrack != nullptr) {
                    ops_.selectTrack(static_cast<uint32_t>(std::max(0, cmd.i0)));
                }
                break;
            case PanelCommand::Type::ResetChannelDefault:
                if (ops_.resetChannelDefault != nullptr) {
                    ops_.resetChannelDefault(static_cast<uint32_t>(std::max(0, cmd.i0)));
                }
                break;
        }
    }

    jujidaw::modules::MidiPacket pkt{};
    while (midiRing_.pop(pkt)) {
        if (ops_.dispatchMidiNow != nullptr) {
            ops_.dispatchMidiNow(pkt.status, pkt.d1, pkt.d2);
        }
    }
    if (panicPending_.exchange(false, std::memory_order_acq_rel)) {
        if (ops_.allNotesOff != nullptr) {
            ops_.allNotesOff();
        }
    }

    // Service SavePending / LoadPending AFTER draining panelRing_ and midiRing_ so
    // pre-load commands cannot overwrite a restored binary snapshot, and pre-save
    // commands are captured cleanly.
    const bool loadedBinary = servicePendingStateRequestOnAudio();

    publishTelemetryAndScreenLockedOnAudio();

    for (int ch = 0; ch < chCount; ++ch) {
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

void Fm1ModuleHost::onTransportClock(
    bool playing, float bpm, int numFrames, double sampleRate) noexcept {
    if (lifecycleState_.load(std::memory_order_acquire) != static_cast<int>(LifecycleState::ACTIVE) ||
        ops_.enqueueClockMidi == nullptr) {
        if (prevTransportPlaying_) {
            prevTransportPlaying_ = false;
            clockPhaseSamples_ = 0.0;
        }
        return;
    }
    const bool syncEnabled = clockSyncEnabled_.load(std::memory_order_acquire);
    if (!syncEnabled || attachedCount_.load(std::memory_order_acquire) <= 0) {
        if (prevTransportPlaying_) {
            ops_.enqueueClockMidi(0xFCu, 0u, 0u);
            prevTransportPlaying_ = false;
            clockPhaseSamples_ = 0.0;
        }
        prevClockSyncEnabled_ = false;
        return;
    }

    if (!prevClockSyncEnabled_) {
        prevClockSyncEnabled_ = true;
        if (!playing) {
            ops_.enqueueClockMidi(0xFCu, 0u, 0u);
            if (ops_.isPlaying != nullptr && ops_.isPlaying() != 0 && ops_.setPlay != nullptr) {
                ops_.setPlay(0);
            }
            prevTransportPlaying_ = false;
            clockPhaseSamples_ = 0.0;
            return;
        }
    }

    if (playing && !prevTransportPlaying_) {
        ops_.enqueueClockMidi(0xFAu, 0u, 0u);  // MIDI Clock Start
        ops_.enqueueClockMidi(0xF8u, 0u, 0u);  // Downbeat clock pulse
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
            ops_.enqueueClockMidi(0xF8u, 0u, 0u);
            ++pulses;
        }
    } else if (!playing && prevTransportPlaying_) {
        ops_.enqueueClockMidi(0xFCu, 0u, 0u);  // MIDI Clock Stop
        prevTransportPlaying_ = false;
        clockPhaseSamples_ = 0.0;
    }
}

bool Fm1ModuleHost::needsProcessing() const noexcept {
    if (lifecycleState_.load(std::memory_order_acquire) != static_cast<int>(LifecycleState::ACTIVE)) {
        return false;
    }
    return attachedCount_.load(std::memory_order_acquire) > 0 ||
           uiFocused_.load(std::memory_order_acquire) ||
           screenActive_.load(std::memory_order_acquire) ||
           resampleActive_.load(std::memory_order_acquire);
}

bool Fm1ModuleHost::handlesTrack(int trackIndex) const noexcept {
    if (trackIndex < 0 || trackIndex >= kMaxTracks) {
        return false;
    }
    return trackChannel_[trackIndex].load(std::memory_order_acquire) >= 0;
}

void Fm1ModuleHost::turnEncoderFromAudioThread(int role, int steps) noexcept {
    if (lifecycleState_.load(std::memory_order_acquire) != static_cast<int>(LifecycleState::ACTIVE) ||
        ops_.turnEncoder == nullptr || steps == 0) {
        return;
    }
    ops_.turnEncoder(role, steps);
}

void Fm1ModuleHost::onMidiFromAudioThread(
    int trackIndex, uint8_t status, uint8_t d1, uint8_t d2) noexcept {
    if (lifecycleState_.load(std::memory_order_acquire) != static_cast<int>(LifecycleState::ACTIVE) ||
        ops_.dispatchMidiNow == nullptr) {
        return;
    }
    if (trackIndex < 0 || trackIndex >= kMaxTracks) {
        return;
    }
    const int ch = trackChannel_[trackIndex].load(std::memory_order_acquire);
    if (ch < 0 || ch >= channelCount()) {
        return;
    }
    const uint8_t msgType = static_cast<uint8_t>(status & 0xF0u);
    if (msgType < 0x80u || msgType > 0xE0u) {
        return;
    }
    const uint8_t routedStatus = static_cast<uint8_t>(msgType | static_cast<uint8_t>(ch & 0x0Fu));
    ops_.dispatchMidiNow(
        routedStatus,
        static_cast<uint8_t>(d1 & 0x7Fu),
        static_cast<uint8_t>(d2 & 0x7Fu));
}

void Fm1ModuleHost::processToTracksStereo(
    float* leftOutputs, float* rightOutputs, int trackCount) noexcept {
    if (!leftOutputs || !rightOutputs || trackCount <= 0 ||
        lifecycleState_.load(std::memory_order_acquire) != static_cast<int>(LifecycleState::ACTIVE) ||
        ops_.render == nullptr) {
        return;
    }
    const int limit = std::min(trackCount, kMaxTracks);
    const int effectiveBusCount = std::clamp(ops_.busCount, 1, Fm1CoreOps::kMaxSubBuses);
    refreshRoutingCacheOnAudio(limit);
    const int primaryTrack = cachedPrimaryTrack_;
    const int attachedOnHost = cachedAttachedOnHost_;
    const uint32_t activeBusMask = cachedActiveBusMask_;
    const bool hasOutOfBoundsChannel = cachedHasOutOfBoundsChannel_;
    const bool resampleActive = resampleActive_.load(std::memory_order_acquire);
    if (primaryTrack < 0 &&
        !uiFocused_.load(std::memory_order_acquire) &&
        !screenActive_.load(std::memory_order_acquire) &&
        !resampleActive) {
        return;
    }

    const bool useMultiBus =
        (attachedOnHost >= 2) &&
        (ops_.renderMultiBus != nullptr) &&
        (effectiveBusCount > 1);
    if (useMultiBus != prevMultiBusActive_) {
        multiBusRateAdapter_.reset();
        rateAdapter_.reset();
        prevMultiBusActive_ = useMultiBus;
    }

    float sampleL = 0.0f;
    float sampleR = 0.0f;
    std::array<float, Fm1CoreOps::kMaxSubBuses> busOutL{};
    std::array<float, Fm1CoreOps::kMaxSubBuses> busOutR{};

    if (!useMultiBus) {
        rateAdapter_.nextStereoSample(
            [this](float* dstL, float* dstR, int frames) {
                ops_.render(renderL_.data(), renderR_.data(), static_cast<uint32_t>(frames));
                for (int i = 0; i < frames; ++i) {
                    const float l = kStereoOutputGain * renderL_[i];
                    const float r = kStereoOutputGain * renderR_[i];
                    dstL[i] = std::isfinite(l) ? l : 0.0f;
                    dstR[i] = std::isfinite(r) ? r : 0.0f;
                }
                screenCooldownFrames_ = std::max(0, screenCooldownFrames_ - frames);
                if (screenCooldownFrames_ == 0 ||
                    screenGeneration_.load(std::memory_order_relaxed) == 0u) {
                    publishTelemetryAndScreenLockedOnAudio(true);
                }
            },
            sampleL,
            sampleR);
    } else {
        const bool needMaster = resampleActive || hasOutOfBoundsChannel;
        multiBusRateAdapter_.nextMultiBusFrame(
            [this, activeBusMask](
                float* dstMasterL,
                float* dstMasterR,
                float* const* dstBusL,
                float* const* dstBusR,
                int busCount,
                int frames) {
                ops_.renderMultiBus(
                    renderL_.data(),
                    renderR_.data(),
                    busPtrL_.data(),
                    busPtrR_.data(),
                    static_cast<uint32_t>(busCount),
                    static_cast<uint32_t>(frames));
                for (int i = 0; i < frames; ++i) {
                    const float l = kStereoOutputGain * renderL_[i];
                    const float r = kStereoOutputGain * renderR_[i];
                    dstMasterL[i] = std::isfinite(l) ? l : 0.0f;
                    dstMasterR[i] = std::isfinite(r) ? r : 0.0f;
                }
                for (int b = 0; b < busCount; ++b) {
                    if ((activeBusMask & (1u << b)) == 0u) {
                        continue;
                    }
                    const float* srcL = busPtrL_[b];
                    const float* srcR = busPtrR_[b];
                    float* outL = dstBusL[b];
                    float* outR = dstBusR[b];
                    for (int i = 0; i < frames; ++i) {
                        const float l = kStereoOutputGain * srcL[i];
                        const float r = kStereoOutputGain * srcR[i];
                        outL[i] = std::isfinite(l) ? l : 0.0f;
                        outR[i] = std::isfinite(r) ? r : 0.0f;
                    }
                }
                screenCooldownFrames_ = std::max(0, screenCooldownFrames_ - frames);
                if (screenCooldownFrames_ == 0 ||
                    screenGeneration_.load(std::memory_order_relaxed) == 0u) {
                    publishTelemetryAndScreenLockedOnAudio(true);
                }
            },
            effectiveBusCount,
            activeBusMask,
            needMaster,
            sampleL,
            sampleR,
            busOutL.data(),
            busOutR.data());
    }

    if (loadFadePhase_ != LoadFadePhase::None) {
        constexpr float kStep = 1.0f / static_cast<float>(kStateFadeSamples);
        switch (loadFadePhase_) {
            case LoadFadePhase::FadeOut:
                loadFadeGain_ = std::max(0.0f, loadFadeGain_ - kStep);
                if (loadFadeGain_ <= 0.0f) {
                    loadFadeGain_ = 0.0f;
                    loadFadePhase_ = LoadFadePhase::MutedApplyPending;
                }
                break;
            case LoadFadePhase::MutedApplyPending:
                loadFadeGain_ = 0.0f;
                break;
            case LoadFadePhase::FadeIn:
                loadFadeGain_ = std::min(1.0f, loadFadeGain_ + kStep);
                if (loadFadeGain_ >= 1.0f) {
                    loadFadeGain_ = 1.0f;
                    loadFadePhase_ = LoadFadePhase::None;
                }
                break;
            case LoadFadePhase::None:
                break;
        }
        sampleL *= loadFadeGain_;
        sampleR *= loadFadeGain_;
        if (useMultiBus) {
            for (int b = 0; b < effectiveBusCount; ++b) {
                if ((activeBusMask & (1u << b)) != 0u) {
                    busOutL[b] *= loadFadeGain_;
                    busOutR[b] *= loadFadeGain_;
                }
            }
        }
    }

    if (!useMultiBus) {
        if (primaryTrack >= 0) {
            leftOutputs[primaryTrack] += sampleL;
            rightOutputs[primaryTrack] += sampleR;
        }
    } else {
        for (int t = 0; t < limit; ++t) {
            const int ch = cachedTrackChannel_[t];
            if (ch < 0) {
                continue;
            }
            if (ch < effectiveBusCount) {
                leftOutputs[t] += busOutL[ch];
                rightOutputs[t] += busOutR[ch];
            } else {
                leftOutputs[t] += sampleL;
                rightOutputs[t] += sampleR;
            }
        }
    }

    if (resampleActive_.load(std::memory_order_seq_cst)) {
        audioInResample_.store(true, std::memory_order_seq_cst);
        if (resampleActive_.load(std::memory_order_seq_cst)) {
            const int w = resampleWrittenFrames_.load(std::memory_order_relaxed);
            const int cap = resampleTargetFrames_.load(std::memory_order_relaxed);
            const size_t idxL = static_cast<size_t>(w) * 2u;
            const size_t idxR = idxL + 1u;
            if (w < cap && idxR < resampleBuf_.size()) {
                resampleBuf_[idxL] = sampleL;
                resampleBuf_[idxR] = sampleR;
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

void Fm1ModuleHost::processToTracks(float* outputs, int trackCount) noexcept {
    if (!outputs || trackCount <= 0) {
        return;
    }
    const int limit = std::min(trackCount, kMaxTracks);
    float tmpL[kMaxTracks]{};
    float tmpR[kMaxTracks]{};
    processToTracksStereo(tmpL, tmpR, limit);
    for (int t = 0; t < limit; ++t) {
        outputs[t] += 0.5f * (tmpL[t] + tmpR[t]);
    }
}

void Fm1ModuleHost::requestPanic() noexcept {
    panicPending_.store(true, std::memory_order_release);
}

bool Fm1ModuleHost::attachTrack(int trackIndex, int channel) {
    if (trackIndex < 0 || trackIndex >= kMaxTracks || channel < 0 || channel >= channelCount()) {
        return false;
    }
    if (!ensureBooted()) {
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
    if (prevCh >= 0 && prevCh < channelCount()) {
        midiRing_.push(jujidaw::modules::MidiPacket::cc(prevCh, 123, 0, trackIndex));
    }
    trackChannel_[trackIndex].store(channel, std::memory_order_release);
    routingRevision_.fetch_add(1u, std::memory_order_release);

    int active = 0;
    for (int t = 0; t < kMaxTracks; ++t) {
        if (trackChannel_[t].load(std::memory_order_relaxed) >= 0) {
            ++active;
        }
    }
    attachedCount_.store(active, std::memory_order_release);
    return true;
}

void Fm1ModuleHost::detachTrack(int trackIndex) {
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
        if (prevCh < channelCount()) {
            midiRing_.push(jujidaw::modules::MidiPacket::cc(prevCh, 123, 0, trackIndex));
        }
        trackChannel_[trackIndex].store(-1, std::memory_order_release);
        routingRevision_.fetch_add(1u, std::memory_order_release);

        int active = 0;
        for (int t = 0; t < kMaxTracks; ++t) {
            if (trackChannel_[t].load(std::memory_order_relaxed) >= 0) {
                ++active;
            }
        }
        attachedCount_.store(active, std::memory_order_release);
        lastDetached = (active == 0);
    }
    if (lastDetached && booted_.load(std::memory_order_acquire)) {
        enqueuePlay(false);
    }
}

int Fm1ModuleHost::channelForTrack(int trackIndex) const noexcept {
    if (trackIndex < 0 || trackIndex >= kMaxTracks) {
        return -1;
    }
    return trackChannel_[trackIndex].load(std::memory_order_acquire);
}

bool Fm1ModuleHost::isChannelOccupied(int channel, int excludingTrackIndex) const noexcept {
    if (channel < 0 || channel >= channelCount()) {
        return true;
    }
    for (int t = 0; t < kMaxTracks; ++t) {
        if (t != excludingTrackIndex && trackChannel_[t].load(std::memory_order_acquire) == channel) {
            return true;
        }
    }
    return false;
}

bool Fm1ModuleHost::enqueueMidi(uint8_t status, uint8_t d1, uint8_t d2) {
    const uint8_t msgType = static_cast<uint8_t>(status & 0xF0u);
    const int ch = static_cast<int>(status & 0x0Fu);
    if (msgType < 0x80u || msgType > 0xE0u || ch < 0 || ch >= kMaxChannelsCap) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket{
        status,
        static_cast<uint8_t>(d1 & 0x7Fu),
        static_cast<uint8_t>(d2 & 0x7Fu),
        -1,
    });
}

bool Fm1ModuleHost::enqueueNoteOn(int channel, int note, int velocity) {
    if (channel < 0 || channel >= channelCount()) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket::noteOn(channel, note, velocity));
}

bool Fm1ModuleHost::enqueueNoteOff(int channel, int note) {
    if (channel < 0 || channel >= channelCount()) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket::noteOff(channel, note));
}

bool Fm1ModuleHost::enqueueControlChange(int channel, int ccNumber, int value7Bit) {
    if (channel < 0 || channel >= channelCount()) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket::cc(channel, ccNumber, value7Bit));
}

bool Fm1ModuleHost::enqueuePitchBend(int channel, float valueMinus1To1) {
    if (channel < 0 || channel >= channelCount()) {
        return false;
    }
    const float clamped = std::clamp(valueMinus1To1, -1.0f, 1.0f);
    const float scale = (clamped >= 0.0f) ? 8191.0f : 8192.0f;
    const int bend14 = std::clamp(8192 + static_cast<int>(std::lround(clamped * scale)), 0, 16383);
    return midiRing_.push(jujidaw::modules::MidiPacket::pitchBend(channel, bend14));
}

bool Fm1ModuleHost::enqueueProgramChange(int channel, int program) {
    if (channel < 0 || channel >= channelCount() || program < 0 || program > 127) {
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

bool Fm1ModuleHost::enqueueChannelAllNotesOff(int channel) {
    if (channel < 0 || channel >= channelCount()) {
        return false;
    }
    const bool s0 = midiRing_.push(jujidaw::modules::MidiPacket::allSoundOff(channel));
    const bool s1 = midiRing_.push(jujidaw::modules::MidiPacket::cc(channel, 123, 0));
    return s0 && s1;
}

bool Fm1ModuleHost::enqueueButtons(uint32_t heldMask) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetButtons;
    cmd.u0 = heldMask;
    return panelRing_.push(cmd);
}

bool Fm1ModuleHost::enqueueKeys(uint32_t heldMask) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetKeys;
    const int keys = std::clamp(ops_.keyCount, 1, 31);
    cmd.u0 = heldMask & ((1u << keys) - 1u);
    return panelRing_.push(cmd);
}

bool Fm1ModuleHost::enqueueEncoder(int role, int steps) {
    if (role < 0 || role >= ops_.encoderCount) {
        return false;
    }
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::TurnEncoder;
    cmd.i0 = role;
    cmd.i1 = std::clamp(steps, -16, 16);
    return panelRing_.push(cmd);
}

bool Fm1ModuleHost::enqueueMaster(int level) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetMaster;
    cmd.i0 = std::clamp(level, 0, 1023);
    return panelRing_.push(cmd);
}

bool Fm1ModuleHost::enqueuePlay(bool on) {
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetPlay;
    cmd.i0 = on ? 1 : 0;
    return panelRing_.push(cmd);
}

bool Fm1ModuleHost::enqueueClockExternal(bool on) {
    clockSyncEnabled_.store(on, std::memory_order_release);
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SetClockExternal;
    cmd.i0 = on ? 1 : 0;
    return panelRing_.push(cmd);
}

bool Fm1ModuleHost::enqueueGenerate(int genre, int seed, int energy, int form) {
    if (ops_.generate == nullptr) {
        return false;
    }
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::Generate;
    cmd.i0 = std::max(0, genre);
    cmd.i1 = std::clamp(seed, 0, 9999);
    cmd.i2 = std::clamp(energy, 0, 100);
    cmd.i3 = std::clamp(form, 0, 2);
    return panelRing_.push(cmd);
}

bool Fm1ModuleHost::enqueueSelectSong(int songIndex) {
    if (songIndex < 0 || ops_.selectSong == nullptr) {
        return false;
    }
    std::lock_guard<std::mutex> lock(panelMutex_);
    PanelCommand cmd{};
    cmd.type = PanelCommand::Type::SelectSong;
    cmd.i0 = songIndex;
    return panelRing_.push(cmd);
}

bool Fm1ModuleHost::enqueueSelectTrack(int channel) {
    if (channel < 0 || channel >= channelCount()) {
        return false;
    }
    if (ops_.selectTrack == nullptr) {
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

bool Fm1ModuleHost::enqueueResetChannelDefault(int channel) {
    if (channel < 0 || channel >= channelCount() || ops_.resetChannelDefault == nullptr) {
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

int Fm1ModuleHost::channelProgram(int channel) const noexcept {
    if (channel < 0 || channel >= channelCount()) {
        return -1;
    }
    const uint64_t pending =
        pendingProgramPack_[static_cast<size_t>(channel)].load(std::memory_order_acquire);
    if (pending != 0u) {
        return static_cast<int>(pending & 0x7Fu);
    }
    return channelPrograms_[static_cast<size_t>(channel)].load(std::memory_order_acquire);
}

int Fm1ModuleHost::selectedTrack() const noexcept {
    const uint64_t pending = pendingSelectTrackPack_.load(std::memory_order_acquire);
    if (pending != 0u) {
        return static_cast<int>(pending & 0xFFu);
    }
    return selectedTrack_.load(std::memory_order_acquire);
}

void Fm1ModuleHost::setScreenActive(bool active) noexcept {
    screenActive_.store(active, std::memory_order_release);
}

uint32_t Fm1ModuleHost::copyScreenArgb(
    uint32_t* outArgb, int maxPixels, uint32_t lastGeneration) const noexcept {
    if (!outArgb || maxPixels < kScreenPixels ||
        !booted_.load(std::memory_order_acquire) ||
        screenBuffers_ == nullptr) {
        return 0u;
    }
    const bool bigEndian = ops_.rgb565BigEndian;
    for (int attempt = 0; attempt < 4; ++attempt) {
        const uint32_t gen1 = screenGeneration_.load(std::memory_order_acquire);
        if (gen1 == 0u || gen1 == lastGeneration) {
            return 0u;
        }
        const int slot = screenReadSlot_.load(std::memory_order_acquire);
        if (slot < 0 || slot >= 3) {
            return 0u;
        }
        const uint16_t* frame = screenBuffers_.get() + static_cast<size_t>(slot) * kScreenPixels;
        for (int i = 0; i < kScreenPixels; ++i) {
            const uint16_t raw = frame[static_cast<size_t>(i)];
            const uint16_t rgb565 =
                bigEndian ? static_cast<uint16_t>((raw >> 8) | (raw << 8)) : raw;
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

bool Fm1ModuleHost::waitStateAudioQuiescent() const noexcept {
    for (int i = 0; i < 2000; ++i) {
        if (!stateAudioInFlight_.load(std::memory_order_seq_cst)) {
            return true;
        }
        std::this_thread::sleep_for(std::chrono::microseconds(100));
    }
    return !stateAudioInFlight_.load(std::memory_order_seq_cst);
}

bool Fm1ModuleHost::saveBinaryState(std::vector<uint8_t>& out, bool allowDirectFallback) {
    if (!ensureBooted()) {
        return false;
    }
    std::lock_guard<std::mutex> lock(stateOpMutex_);
    if (stateBuf_.empty() || ops_.stateSave == nullptr) {
        return false;
    }

    if (allowDirectFallback) {
        const size_t n = ops_.stateSave(stateBuf_.data(), stateBuf_.size());
        if (n == 0u || n > stateBuf_.size()) {
            return false;
        }
        return encodeEnvelope(stateBuf_.data(), n, out);
    }

    stateLen_.store(0, std::memory_order_release);
    stateResult_.store(-1, std::memory_order_release);
    stateHandoff_.store(static_cast<int>(StateHandoff::SAVE_REQUESTED), std::memory_order_seq_cst);

    for (int i = 0; i < 125; ++i) {
        if (stateHandoff_.load(std::memory_order_acquire) == static_cast<int>(StateHandoff::SAVE_READY)) {
            break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }

    if (stateHandoff_.load(std::memory_order_acquire) != static_cast<int>(StateHandoff::SAVE_READY)) {
        int expected = static_cast<int>(StateHandoff::SAVE_REQUESTED);
        stateHandoff_.compare_exchange_strong(
            expected, static_cast<int>(StateHandoff::IDLE), std::memory_order_seq_cst);
        waitStateAudioQuiescent();
        if (stateHandoff_.load(std::memory_order_acquire) != static_cast<int>(StateHandoff::SAVE_READY)) {
            stateHandoff_.store(static_cast<int>(StateHandoff::IDLE), std::memory_order_seq_cst);
            return false;
        }
    }

    const int rc = stateResult_.load(std::memory_order_acquire);
    const size_t len = stateLen_.load(std::memory_order_acquire);
    bool ok = (rc == 0 && len > 0u && len <= stateBuf_.size());
    if (ok) {
        ok = encodeEnvelope(stateBuf_.data(), len, out);
    }
    stateHandoff_.store(static_cast<int>(StateHandoff::IDLE), std::memory_order_seq_cst);
    return ok;
}

bool Fm1ModuleHost::loadBinaryState(
    const uint8_t* data, size_t len, bool allowDirectFallback) {
    if (data == nullptr || len == 0u || !ensureBooted()) {
        return false;
    }
    std::lock_guard<std::mutex> lock(stateOpMutex_);
    if (stateBuf_.empty() || ops_.stateLoad == nullptr) {
        return false;
    }

    // Strictly validate envelope, module tag, bounds, and CRC-32 off-thread
    // before touching stateBuf_ or interrupting the audio thread.
    const uint8_t* payload = nullptr;
    size_t payloadLen = 0u;
    if (!decodeAndVerifyEnvelope(data, len, payload, payloadLen)) {
        return false;
    }

    std::memcpy(stateBuf_.data(), payload, payloadLen);

    if (allowDirectFallback) {
        {
            std::lock_guard<std::mutex> panelLock(panelMutex_);
            PanelCommand stalePanel{};
            while (panelRing_.pop(stalePanel)) {}
        }
        jujidaw::modules::MidiPacket staleMidi{};
        while (midiRing_.pop(staleMidi)) {}

        const int rc = ops_.stateLoad(stateBuf_.data(), payloadLen);
        if (rc == 0) {
            for (auto& pack : pendingProgramPack_) {
                pack.store(0u, std::memory_order_release);
            }
            pendingSelectTrackPack_.store(0u, std::memory_order_release);
            if (ops_.configureHost != nullptr) {
                ops_.configureHost();
            }
            if (ops_.setClockExternal != nullptr) {
                ops_.setClockExternal(clockSyncEnabled_.load(std::memory_order_acquire) ? 1 : 0);
            }
            publishTelemetryAndScreenLockedOnAudio();
        }
        return rc == 0;
    }

    stateLen_.store(payloadLen, std::memory_order_release);
    stateResult_.store(-1, std::memory_order_release);
    stateHandoff_.store(static_cast<int>(StateHandoff::LOAD_READY), std::memory_order_seq_cst);

    for (int i = 0; i < 150; ++i) {
        if (stateHandoff_.load(std::memory_order_acquire) == static_cast<int>(StateHandoff::IDLE)) {
            break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }

    if (stateHandoff_.load(std::memory_order_acquire) != static_cast<int>(StateHandoff::IDLE)) {
        int expected = static_cast<int>(StateHandoff::LOAD_READY);
        const bool cancelled = stateHandoff_.compare_exchange_strong(
            expected, static_cast<int>(StateHandoff::IDLE), std::memory_order_seq_cst);
        waitStateAudioQuiescent();
        if (cancelled) {
            return false;
        }
    }

    return stateResult_.load(std::memory_order_acquire) == 0;
}

bool Fm1ModuleHost::loadUserSample(
    int slot,
    const int16_t* pcm,
    size_t frames,
    int sampleRate,
    const char* name,
    bool allowDirectFallback) {
    if (pcm == nullptr || frames == 0u || frames > kMaxUserSampleFrames ||
        slot < 0 || slot >= kMaxUserSampleSlots || sampleRate <= 0 || !ensureBooted()) {
        return false;
    }
    std::lock_guard<std::mutex> lock(stateOpMutex_);
    const bool useTwoPhase = (ops_.prepareUserSample != nullptr && ops_.commitUserSample != nullptr);
    if (!useTwoPhase && ops_.loadUserSample == nullptr) {
        return false;
    }

    pendingSampleSlot_ = slot;
    pendingSampleName_.fill('\0');
    if (name != nullptr) {
        size_t i = 0u;
        while (i + 1u < pendingSampleName_.size() && name[i] != '\0') {
            pendingSampleName_[i] = name[i];
            ++i;
        }
    }

    const int safeSr = std::clamp(sampleRate, 8000, 192000);
    if (useTwoPhase && safeSr != 22050) {
        constexpr int kTargetSr = 22050;
        const double ratio = static_cast<double>(safeSr) / static_cast<double>(kTargetSr);
        const size_t outFrames = std::min(
            kMaxUserSampleFrames,
            std::max<size_t>(1u, static_cast<size_t>(static_cast<double>(frames) / ratio)));
        pendingSamplePcm_.resize(outFrames);
        for (size_t i = 0u; i < outFrames; ++i) {
            const double srcPos = static_cast<double>(i) * ratio;
            const size_t i0 = std::min(static_cast<size_t>(srcPos), frames - 1u);
            const size_t i1 = std::min(i0 + 1u, frames - 1u);
            const float frac = static_cast<float>(srcPos - static_cast<double>(i0));
            const float s0 = static_cast<float>(pcm[i0]);
            const float s1 = static_cast<float>(pcm[i1]);
            pendingSamplePcm_[i] = static_cast<int16_t>(
                std::clamp(s0 + (s1 - s0) * frac, -32768.0f, 32767.0f));
        }
        pendingSampleRate_ = kTargetSr;
    } else {
        pendingSamplePcm_.assign(pcm, pcm + frames);
        pendingSampleRate_ = safeSr;
    }

    if (useTwoPhase) {
        const int prepRc = ops_.prepareUserSample(
            static_cast<uint32_t>(pendingSampleSlot_),
            pendingSamplePcm_.data(),
            static_cast<uint32_t>(pendingSamplePcm_.size()),
            static_cast<uint32_t>(pendingSampleRate_),
            pendingSampleName_.data());
        if (prepRc != 0) {
            std::vector<int16_t>().swap(pendingSamplePcm_);
            return false;
        }
    }

    if (allowDirectFallback) {
        const int rc = useTwoPhase
            ? ops_.commitUserSample()
            : ops_.loadUserSample(
                static_cast<uint32_t>(pendingSampleSlot_),
                pendingSamplePcm_.data(),
                static_cast<uint32_t>(pendingSamplePcm_.size()),
                static_cast<uint32_t>(pendingSampleRate_),
                pendingSampleName_.data());
        if (rc == 0) {
            if (useTwoPhase) {
                activeUserSamplePcm_[slot].swap(pendingSamplePcm_);
            }
            publishTelemetryAndScreenLockedOnAudio();
        }
        std::vector<int16_t>().swap(pendingSamplePcm_);
        return rc == 0;
    }

    stateResult_.store(-1, std::memory_order_release);
    stateHandoff_.store(static_cast<int>(StateHandoff::SAMPLE_LOAD_READY), std::memory_order_seq_cst);

    for (int i = 0; i < 250; ++i) {
        if (stateHandoff_.load(std::memory_order_acquire) == static_cast<int>(StateHandoff::IDLE)) {
            break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }

    if (stateHandoff_.load(std::memory_order_acquire) != static_cast<int>(StateHandoff::IDLE)) {
        int expected = static_cast<int>(StateHandoff::SAMPLE_LOAD_READY);
        const bool cancelled = stateHandoff_.compare_exchange_strong(
            expected, static_cast<int>(StateHandoff::IDLE), std::memory_order_seq_cst);
        waitStateAudioQuiescent();
        if (cancelled) {
            std::vector<int16_t>().swap(pendingSamplePcm_);
            return false;
        }
    }

    waitStateAudioQuiescent();
    const bool ok = (stateResult_.load(std::memory_order_acquire) == 0);
    if (ok && useTwoPhase) {
        activeUserSamplePcm_[slot].swap(pendingSamplePcm_);
    }
    std::vector<int16_t>().swap(pendingSamplePcm_);
    return ok;
}

bool Fm1ModuleHost::waitResampleQuiescent() const noexcept {
    for (int i = 0; i < 2000; ++i) {
        if (!audioInResample_.load(std::memory_order_seq_cst)) {
            return true;
        }
        std::this_thread::sleep_for(std::chrono::microseconds(100));
    }
    return !audioInResample_.load(std::memory_order_seq_cst);
}

bool Fm1ModuleHost::startResample(int targetFrames) {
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
    resampleBuf_.assign(static_cast<size_t>(clampedFrames) * 2u, 0.0f);
    resampleWrittenFrames_.store(0, std::memory_order_release);
    resampleTargetFrames_.store(clampedFrames, std::memory_order_release);
    resampleActive_.store(true, std::memory_order_seq_cst);
    return true;
}

void Fm1ModuleHost::stopResample() {
    resampleActive_.store(false, std::memory_order_seq_cst);
}

bool Fm1ModuleHost::finishResampleToWav(const std::string& wavPath) {
    std::lock_guard<std::mutex> lock(resampleMutex_);
    resampleActive_.store(false, std::memory_order_seq_cst);
    if (!waitResampleQuiescent()) {
        return false;
    }

    const int maxAvailableFrames = static_cast<int>(resampleBuf_.size() / 2u);
    const int written =
        std::min(resampleWrittenFrames_.load(std::memory_order_acquire), maxAvailableFrames);
    if (written <= 0 || wavPath.empty()) {
        return false;
    }
    const int rate = std::max(8000, static_cast<int>(std::lround(hostSampleRate_.load(std::memory_order_acquire))));
    std::vector<float> pcm(
        resampleBuf_.begin(),
        resampleBuf_.begin() + static_cast<std::ptrdiff_t>(written) * 2);
    SampleBuffer buffer(std::move(pcm), rate, 2);
    return WavWriter::write(buffer, wavPath.c_str());
}

const char* Fm1ModuleHost::firmwareVersion() const noexcept {
    return ops_.version != nullptr ? ops_.version() : ops_.moduleId;
}

int Fm1ModuleHost::presetCount() {
    if (!ensureBooted()) return 0;
    std::lock_guard<std::mutex> lock(producerMutex_);
    return static_cast<int>(cachedPresets_.size());
}

std::string Fm1ModuleHost::presetName(int index) {
    if (!ensureBooted()) return {};
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (index < 0 || index >= static_cast<int>(cachedPresets_.size())) {
        return {};
    }
    return cachedPresets_[static_cast<size_t>(index)].name;
}

std::string Fm1ModuleHost::presetEngineName(int index) {
    if (!ensureBooted()) return {};
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (index < 0 || index >= static_cast<int>(cachedPresets_.size())) {
        return {};
    }
    return cachedPresets_[static_cast<size_t>(index)].engine;
}

int Fm1ModuleHost::genreCount() {
    if (!ensureBooted()) return 0;
    std::lock_guard<std::mutex> lock(producerMutex_);
    return static_cast<int>(cachedGenres_.size());
}

std::string Fm1ModuleHost::genreName(int index) {
    if (!ensureBooted()) return {};
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (index < 0 || index >= static_cast<int>(cachedGenres_.size())) {
        return {};
    }
    return cachedGenres_[static_cast<size_t>(index)];
}

}  // namespace jujidaw::fm1
