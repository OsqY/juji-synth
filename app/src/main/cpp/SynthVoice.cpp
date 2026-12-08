#include "SynthVoice.h"
#include <algorithm>
#include <cstdint>
#include <cmath>

SynthVoice::SynthVoice() = default;

void SynthVoice::init(double sampleRate) {
    sampleRate_ = sampleRate;
    osc1_.init(sampleRate);
    osc2_.init(sampleRate);
    filter_.init(sampleRate);
    ampEnv_.init(sampleRate);
    filterEnv_.init(sampleRate);
    subPhase_ = 0.0;
}

void SynthVoice::noteOn(int midiNote, int velocity) {
    midiNote_ = midiNote;
    velocity_ = velocity;
    active_ = true;
    age_++;

    double freq = midiNoteToFrequency(midiNote);
    osc1_.setFrequency(freq);
    osc2_.setFrequency(freq * std::pow(2.0, detune_ / 1200.0)); // detune in cents

    // Preserve osc1Level_ / osc2Level_ independently; scale overall voice output by velocity.
    osc1_.setAmplitude(1.0);
    osc2_.setAmplitude(1.0);
    velocityGain_ = std::clamp(velocity / 127.0f, 0.0f, 1.0f);

    osc1_.reset();
    osc2_.reset();
    ampEnv_.noteOn();
    filterEnv_.noteOn();
}

void SynthVoice::noteOff() {
    ampEnv_.noteOff();
    filterEnv_.noteOff();
    // Voice stays active until envelope finishes
}

float SynthVoice::process() {
    if (!active_) return 0.0f;

    // Apply pitch bend and mod wheel
    double pitchBendSemitones = pitchBend_ * 2.0 + modWheel_ * 0.5; // ±2 + mod wheel up to 0.5 semitones
    double bendFactor = std::pow(2.0, pitchBendSemitones / 12.0);
    double freq = midiNoteToFrequency(midiNote_) * bendFactor;

    osc1_.setFrequency(freq);
    double osc2Freq = freq * std::pow(2.0, detune_ / 1200.0);
    osc2_.setFrequency(osc2Freq);

    // Process oscillators with independent preset oscillator levels
    float osc1Out = osc1_.process() * osc1Level_;
    float osc2Out = osc2_.process() * osc2Level_;

    // Oscillator sync: if OSC1 phase wrapped, sync OSC2
    if (oscSyncEnabled_ && osc1_.didPhaseWrap()) {
        osc2_.sync();
    }

    // Mix oscillators using oscMix parameter
    float mixedOut = osc1Out * (1.0f - oscMix_) + osc2Out * oscMix_;

    // Add sub-oscillator (PolyBLEP band-limited square wave one octave below)
    const double subFreq = midiNoteToFrequency(midiNote_) * 0.5 * bendFactor;
    const double subDt = std::clamp(subFreq / std::max(sampleRate_, 1.0), 0.0, 0.45);
    auto subBlep = [](double t, double dt) noexcept {
        if (dt <= 0.0) return 0.0;
        if (t < dt) {
            const double x = t / dt;
            return x + x - x * x - 1.0;
        }
        if (t > 1.0 - dt) {
            const double x = (t - 1.0) / dt;
            return x * x + x + x + 1.0;
        }
        return 0.0;
    };
    double subVal = (subPhase_ < 0.5) ? 1.0 : -1.0;
    subVal += subBlep(subPhase_, subDt);
    double subShifted = subPhase_ + 0.5;
    if (subShifted >= 1.0) subShifted -= 1.0;
    subVal -= subBlep(subShifted, subDt);
    subPhase_ += subDt;
    if (subPhase_ >= 1.0) subPhase_ -= 1.0;
    mixedOut += static_cast<float>(subVal) * subOscLevel_;

    // Inject noise pre-filter and pre-amp-envelope so drum HPF/BPF and decay shape the noise
    if (noiseLevel_ > 0.0001f) {
        mixedOut += nextNoiseSample() * noiseLevel_;
    }

    // Process envelope
    float ampEnv = ampEnv_.process();
    float filterEnv = filterEnv_.process();

    // Apply filter envelope and mild pre-filter headroom (-6 dB) to keep high resonance clean
    filter_.applyEnvelope(filterEnv);
    float filteredOut = filter_.process(mixedOut * 0.5f);

    // Apply amplitude envelope and velocity gain
    float output = filteredOut * ampEnv * velocityGain_;

    // Check if voice is done
    if (ampEnv_.isIdle()) {
        active_ = false;
    }

    return output;
}

void SynthVoice::setAmpEnvelope(float a, float d, float s, float r) {
    ampEnv_.setAttack(a);
    ampEnv_.setDecay(d);
    ampEnv_.setSustain(s);
    ampEnv_.setRelease(r);
}

void SynthVoice::setFilterEnvelope(float a, float d, float s, float r) {
    filterEnv_.setAttack(a);
    filterEnv_.setDecay(d);
    filterEnv_.setSustain(s);
    filterEnv_.setRelease(r);
}

bool SynthVoice::isActive() const {
    return active_;
}

void SynthVoice::stopImmediately() {
    active_ = false;
    ampEnv_.reset();
    filterEnv_.reset();
}

double SynthVoice::midiNoteToFrequency(int midiNote) const {
    return 440.0 * std::pow(2.0, (midiNote - 69) / 12.0);
}

float SynthVoice::nextNoiseSample() {
    uint32_t x = noiseRng_;
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    noiseRng_ = x;
    return (static_cast<float>(x & 0xFFFFFFu) / 8388607.5f) - 1.0f;
}
