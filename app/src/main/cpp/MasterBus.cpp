#include "MasterBus.h"
#include <algorithm>
#include <cmath>

MasterBus::MasterBus() {
    resetInserts();
}

void MasterBus::init(double sampleRate) {
    sampleRate_ = sampleRate;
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

void MasterBus::setFader(float db) { faderDb_ = std::clamp(db, -60.0f, 12.0f); }
void MasterBus::setLimiterThreshold(float db) { limiterThreshold_ = db; }

void MasterBus::setInsertBypass(int slot, bool bypass) {
    if (slot >= 0 && slot < MAX_INSERTS) inserts_[slot].bypass = bypass;
}

void MasterBus::addInsertEffect(int slot, EffectType type) {
    if (slot >= 0 && slot < MAX_INSERTS) {
        inserts_[slot].type = type;
        inserts_[slot].active = (type != EffectType::None);
        inserts_[slot].bypass = false;
    }
}

void MasterBus::removeInsertEffect(int slot) {
    if (slot >= 0 && slot < MAX_INSERTS) {
        inserts_[slot].type = EffectType::None;
        inserts_[slot].active = false;
        inserts_[slot].bypass = false;
    }
}

void MasterBus::setInsertParam(int slot, int paramId, float value) {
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
        default: break;
    }
}

void MasterBus::applyCommand(const MixerCommand& cmd) {
    switch (cmd.type) {
        case MixerCommandType::SetMasterFader: setFader(cmd.value); break;
        case MixerCommandType::SetInsertBypass: setInsertBypass(cmd.slot, cmd.booleanValue); break;
        case MixerCommandType::AddInsertEffect: addInsertEffect(cmd.slot, cmd.effectType); break;
        case MixerCommandType::RemoveInsertEffect: removeInsertEffect(cmd.slot); break;
        case MixerCommandType::SetInsertParam: setInsertParam(cmd.slot, cmd.paramId, cmd.value); break;
        default: break;
    }
}

float MasterBus::process(float input) {
    float sample = input;
    sample = applyInserts(sample);
    sample *= dbToLinear(faderDb_);
    sample = limit(sample);
    return sample;
}

void MasterBus::processStereo(float inL, float inR, float& outL, float& outR) {
    float sampleL = inL;
    float sampleR = inR;
    applyInsertsStereo(sampleL, sampleR);
    const float gain = dbToLinear(faderDb_);
    sampleL *= gain;
    sampleR *= gain;
    limitStereo(sampleL, sampleR);
    outL = sampleL;
    outR = sampleR;
}

void MasterBus::resetInserts() {
    for (auto& slot : inserts_) {
        slot.type = EffectType::None;
        slot.active = false;
        slot.bypass = false;
    }
}

float MasterBus::applyInserts(float sample) {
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

void MasterBus::applyInsertsStereo(float& sampleL, float& sampleR) {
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

float MasterBus::limit(float sample) {
    // Smooth soft-knee saturation above ~0.90 * threshold (~ -1 dBFS) asymptotically capped at threshold
    float threshold = dbToLinear(limiterThreshold_);
    float knee = threshold * 0.90f;
    float absS = std::abs(sample);
    if (absS <= knee) return sample;
    float excess = absS - knee;
    float headroom = threshold - knee;
    float shaped = knee + headroom * std::tanh(excess / std::max(headroom, 1e-5f));
    return (sample < 0.0f) ? -shaped : shaped;
}

void MasterBus::limitStereo(float& sampleL, float& sampleR) {
    const float threshold = dbToLinear(limiterThreshold_);
    const float knee = threshold * 0.90f;
    const float peak = std::max(std::abs(sampleL), std::abs(sampleR));
    if (peak <= knee) return;
    const float excess = peak - knee;
    const float headroom = threshold - knee;
    const float shaped = knee + headroom * std::tanh(excess / std::max(headroom, 1e-5f));
    const float gain = shaped / peak;
    sampleL *= gain;
    sampleR *= gain;
}

float MasterBus::dbToLinear(float db) {
    if (db <= -60.0f) return 0.0f;
    return std::pow(10.0f, db / 20.0f);
}
