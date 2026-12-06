#include "JiantModuleHost.h"
#include "jiant_bridge.h"

#include <algorithm>
#include <cmath>

namespace jujidaw::jiant {

JiantModuleHost::JiantModuleHost() noexcept {
    for (auto& ch : trackChannel_) {
        ch.store(-1, std::memory_order_relaxed);
    }
}

void JiantModuleHost::init(double hostSampleRate) {
    std::lock_guard<std::mutex> lock(producerMutex_);
    if (!jiant_booted()) {
        jiant_boot(1u, 1);
    }
    jiant_juji_configure_multitimbral();
    rateAdapter_.init(kNativeSampleRate, hostSampleRate);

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

    midiRing_.drainDiscard();
    panicPending_.store(false, std::memory_order_release);
    booted_.store(true, std::memory_order_release);
}

void JiantModuleHost::prepareForBlock() noexcept {
    if (!booted_.load(std::memory_order_acquire)) {
        return;
    }
    jujidaw::modules::MidiPacket pkt{};
    while (midiRing_.pop(pkt)) {
        jiant_juji_dispatch_midi_now(pkt.status, pkt.d1, pkt.d2);
    }
    if (panicPending_.exchange(false, std::memory_order_acq_rel)) {
        jiant_juji_all_notes_off();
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
    });
    outputs[primaryTrack] += sample;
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
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    return midiRing_.push(jujidaw::modules::MidiPacket::programChange(channel, program));
}

bool JiantModuleHost::enqueueChannelAllNotesOff(int channel) {
    if (channel < 0 || channel >= kMaxChannels) {
        return false;
    }
    const bool s0 = midiRing_.push(jujidaw::modules::MidiPacket::allSoundOff(channel));
    const bool s1 = midiRing_.push(jujidaw::modules::MidiPacket::cc(channel, 123, 0));
    return s0 && s1;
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

}  // namespace jujidaw::jiant
