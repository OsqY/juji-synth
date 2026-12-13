#include "MixerChannel.h"
#include "AudioClipPlayer.h"
#include <algorithm>
#include <cmath>

MixerChannel::MixerChannel() {
    resetInserts();
}

void MixerChannel::init(double sampleRate) {
    sampleRate_ = sampleRate;
    peakDecayFactor_ = std::exp(-1.0f / static_cast<float>(sampleRate * 0.01));
    peakLevel_.store(0.0f, std::memory_order_relaxed);
    peakLeft_.store(0.0f, std::memory_order_relaxed);
    peakRight_.store(0.0f, std::memory_order_relaxed);
    for (auto& slot : inserts_) {
        slot.filter.init(sampleRate);
        slot.reverb.init(sampleRate);
        slot.delay.init(sampleRate);
        slot.chorus.init(sampleRate);
        slot.filterR.init(sampleRate);
        slot.reverbR.init(sampleRate);
        slot.delayR.init(sampleRate);
        slot.chorusR.init(sampleRate);
    }
}

void MixerChannel::setInstrument(Instrument* instrument) {
    instrument_ = instrument;
}

void MixerChannel::setFader(float db) { faderDb_ = std::clamp(db, -60.0f, 12.0f); }
void MixerChannel::setPan(float pan) { pan_ = std::clamp(pan, -1.0f, 1.0f); }
void MixerChannel::setMute(bool mute) { mute_ = mute; }
void MixerChannel::setSolo(bool solo) { solo_ = solo; }
void MixerChannel::setArm(bool arm) { arm_ = arm; }
void MixerChannel::setSendA(float level) { sendALevel_ = std::clamp(level, 0.0f, 1.0f); }
void MixerChannel::setSendB(float level) { sendBLevel_ = std::clamp(level, 0.0f, 1.0f); }

void MixerChannel::setInsertBypass(int slot, bool bypass) {
    if (slot >= 0 && slot < MAX_INSERTS) {
        inserts_[slot].bypass = bypass;
    }
}

void MixerChannel::addInsertEffect(int slot, EffectType type) {
    if (slot >= 0 && slot < MAX_INSERTS) {
        inserts_[slot].type = type;
        inserts_[slot].active = (type != EffectType::None);
        inserts_[slot].bypass = false;
    }
}

void MixerChannel::removeInsertEffect(int slot) {
    if (slot >= 0 && slot < MAX_INSERTS) {
        inserts_[slot].type = EffectType::None;
        inserts_[slot].active = false;
        inserts_[slot].bypass = false;
    }
}

void MixerChannel::setInsertParam(int slot, int paramId, float value) {
    if (slot < 0 || slot >= MAX_INSERTS) return;
    auto& s = inserts_[slot];
    if (!s.active || s.bypass) return;
    switch (s.type) {
        case EffectType::Filter:
            if (paramId == 0) {
                s.filter.setCutoff(static_cast<double>(value));
                s.filterR.setCutoff(static_cast<double>(value));
            } else if (paramId == 1) {
                s.filter.setResonance(static_cast<double>(value));
                s.filterR.setResonance(static_cast<double>(value));
            }
            break;
        case EffectType::Reverb:
            if (paramId == 0) { s.reverb.setMix(value); s.reverbR.setMix(value); }
            else if (paramId == 1) { s.reverb.setDecay(value); s.reverbR.setDecay(value); }
            break;
        case EffectType::Delay:
            if (paramId == 0) { s.delay.setMix(value); s.delayR.setMix(value); }
            else if (paramId == 1) { s.delay.setTime(value); s.delayR.setTime(value); }
            else if (paramId == 2) { s.delay.setFeedback(value); s.delayR.setFeedback(value); }
            break;
        case EffectType::Distortion:
            if (paramId == 0) { s.distortion.setDrive(value); s.distortionR.setDrive(value); }
            else if (paramId == 1) { s.distortion.setMix(value); s.distortionR.setMix(value); }
            break;
        case EffectType::Chorus:
            if (paramId == 0) { s.chorus.setRate(value); s.chorusR.setRate(value); }
            else if (paramId == 1) { s.chorus.setDepth(value); s.chorusR.setDepth(value); }
            else if (paramId == 2) { s.chorus.setMix(value); s.chorusR.setMix(value); }
            break;
        default:
            break;
    }
}

void MixerChannel::applyCommand(const MixerCommand& cmd) {
    switch (cmd.type) {
        case MixerCommandType::SetFader: setFader(cmd.value); break;
        case MixerCommandType::SetPan: setPan(cmd.value); break;
        case MixerCommandType::SetMute: setMute(cmd.booleanValue); break;
        case MixerCommandType::SetSolo: setSolo(cmd.booleanValue); break;
        case MixerCommandType::SetArm: setArm(cmd.booleanValue); break;
        case MixerCommandType::SetSendA: setSendA(cmd.value); break;
        case MixerCommandType::SetSendB: setSendB(cmd.value); break;
        case MixerCommandType::SetInsertBypass: setInsertBypass(cmd.slot, cmd.booleanValue); break;
        case MixerCommandType::AddInsertEffect: addInsertEffect(cmd.slot, cmd.effectType); break;
        case MixerCommandType::RemoveInsertEffect: removeInsertEffect(cmd.slot); break;
        case MixerCommandType::SetInsertParam: setInsertParam(cmd.slot, cmd.paramId, cmd.value); break;
        case MixerCommandType::SetSendLevel: {
            if (cmd.slot == 0) setSendA(cmd.value);
            else setSendB(cmd.value);
        } break;
        default: break;
    }
}

float MixerChannel::process(float& sendA, float& sendB) {
    float sample = 0.0f;
    if (instrument_ != nullptr) {
        sample = instrument_->process();
    }
    return processInput(sample, sendA, sendB);
}

float MixerChannel::processInput(float input, float& sendA, float& sendB) {
    sendA = 0.0f;
    sendB = 0.0f;

    if (mute_) return 0.0f;

    float sample = input;
    if (clipPlayer_ != nullptr) {
        sample += clipPlayer_->process();
    }

    // Continue processing insert state with a silent source so delay/reverb
    // tails survive after a routed instrument voice ends.
    sample = applyInserts(sample);

    float linear = dbToLinear(faderDb_);
    float left = 1.0f, right = 1.0f;
    panLaw(pan_, left, right);

    // Mono-normalized pan sum so center (pan == 0) delivers true unity gain (1.0f)
    float postFader = sample * linear;
    float mainOut = postFader * 0.70710678f * (left + right);

    // Post-fader sends: lowering fader to -inf dB silences wet sends as well
    sendA = postFader * sendALevel_;
    sendB = postFader * sendBLevel_;

    // Peak level: attack=immediate, decay=~10ms exponential decayFactor
    float absSample = std::abs(mainOut);
    float decay = peakLevel_.load(std::memory_order_relaxed) * peakDecayFactor_;
    peakLevel_.store(std::max(absSample, decay), std::memory_order_relaxed);

    return mainOut;
}

void MixerChannel::processInputStereo(
    float inL, float inR,
    float& outL, float& outR,
    float& sendAL, float& sendAR,
    float& sendBL, float& sendBR) {
    outL = 0.0f;
    outR = 0.0f;
    sendAL = 0.0f;
    sendAR = 0.0f;
    sendBL = 0.0f;
    sendBR = 0.0f;

    if (mute_) return;

    float sampleL = inL;
    float sampleR = inR;
    if (clipPlayer_ != nullptr) {
        float clipL = 0.0f;
        float clipR = 0.0f;
        clipPlayer_->processStereo(clipL, clipR);
        sampleL += clipL;
        sampleR += clipR;
    }

    applyInsertsStereo(sampleL, sampleR);

    const float linear = dbToLinear(faderDb_);
    float panL = 1.0f;
    float panR = 1.0f;
    panLaw(pan_, panL, panR);

    // Center (pan == 0) has panL = panR = 1/sqrt(2); multiply by sqrt(2) for unity stereo gain.
    constexpr float kCenterNorm = 1.41421356f;
    const float postL = sampleL * linear;
    const float postR = sampleR * linear;
    outL = postL * panL * kCenterNorm;
    outR = postR * panR * kCenterNorm;

    sendAL = postL * sendALevel_;
    sendAR = postR * sendALevel_;
    sendBL = postL * sendBLevel_;
    sendBR = postR * sendBLevel_;

    const float absSample = std::max(std::abs(outL), std::abs(outR));
    const float decay = peakLevel_.load(std::memory_order_relaxed) * peakDecayFactor_;
    peakLevel_.store(std::max(absSample, decay), std::memory_order_relaxed);
}

void MixerChannel::publishStereoBlockPeaks(float blockPeakL, float blockPeakR) {
    auto atomicMax = [](std::atomic<float>& dst, float value) {
        float cur = dst.load(std::memory_order_relaxed);
        while (value > cur && !dst.compare_exchange_weak(cur, value, std::memory_order_relaxed, std::memory_order_relaxed)) {
        }
    };
    if (blockPeakL > 0.0f) atomicMax(peakLeft_, blockPeakL);
    if (blockPeakR > 0.0f) atomicMax(peakRight_, blockPeakR);
}

void MixerChannel::readAndResetStereoPeaks(float& outL, float& outR) {
    outL = peakLeft_.exchange(0.0f, std::memory_order_acq_rel);
    outR = peakRight_.exchange(0.0f, std::memory_order_acq_rel);
}

void MixerChannel::reorderInserts(int fromSlot, int toSlot) {
    if (fromSlot < 0 || fromSlot >= MAX_INSERTS) return;
    if (toSlot < 0 || toSlot >= MAX_INSERTS) return;
    if (fromSlot == toSlot) return;
    std::swap(inserts_[fromSlot], inserts_[toSlot]);
}

void MixerChannel::resetInserts() {
    for (auto& slot : inserts_) {
        slot.type = EffectType::None;
        slot.active = false;
        slot.bypass = false;
    }
}

float MixerChannel::applyInserts(float sample) {
    for (auto& slot : inserts_) {
        if (!slot.active || slot.bypass) continue;
        switch (slot.type) {
            case EffectType::Filter: sample = slot.filter.process(sample); break;
            case EffectType::Reverb: sample = slot.reverb.process(sample); break;
            case EffectType::Delay: sample = slot.delay.process(sample); break;
            case EffectType::Distortion: sample = slot.distortion.process(sample); break;
            case EffectType::Chorus: sample = slot.chorus.process(sample); break;
            default: break;
        }
    }
    return sample;
}

void MixerChannel::applyInsertsStereo(float& sampleL, float& sampleR) {
    for (auto& slot : inserts_) {
        if (!slot.active || slot.bypass) continue;
        switch (slot.type) {
            case EffectType::Filter:
                sampleL = slot.filter.process(sampleL);
                sampleR = slot.filterR.process(sampleR);
                break;
            case EffectType::Reverb:
                sampleL = slot.reverb.process(sampleL);
                sampleR = slot.reverbR.process(sampleR);
                break;
            case EffectType::Delay:
                sampleL = slot.delay.process(sampleL);
                sampleR = slot.delayR.process(sampleR);
                break;
            case EffectType::Distortion:
                sampleL = slot.distortion.process(sampleL);
                sampleR = slot.distortionR.process(sampleR);
                break;
            case EffectType::Chorus:
                sampleL = slot.chorus.process(sampleL);
                sampleR = slot.chorusR.process(sampleR);
                break;
            default:
                break;
        }
    }
}

float MixerChannel::dbToLinear(float db) {
    if (db <= -60.0f) return 0.0f;
    return std::pow(10.0f, db / 20.0f);
}

void MixerChannel::panLaw(float pan, float& left, float& right) {
    // Sin/cos pan with ±30° spread for a natural stereo image.
    // Full π/2 spread (hard left/right) is fatiguing on headphones;
    // ±30° maps pan 0 to center (45° / equal cos/sin) and extremes
    // to 15° / 75° respectively.
    float angle = 0.785398163f + pan * 0.523598776f; // π/4 + pan * π/6
    left = std::cos(angle);
    right = std::sin(angle);
}
