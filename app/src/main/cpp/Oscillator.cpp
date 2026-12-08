#include "Oscillator.h"
#include <algorithm>
#include <cmath>

Oscillator::Oscillator() {
    wavetable_.resize(TABLE_SIZE);
}

void Oscillator::init(double sampleRate) {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 44100.0;
    phase_ = 0.0;
    tableIndex_ = 0.0;
    phaseIncrement_ = std::clamp(frequency_ / sampleRate_, 0.0, 0.45);
    tableIncrement_ = phaseIncrement_ * TABLE_SIZE;
    rebuildWavetable();
}

void Oscillator::setFrequency(double freqHz) {
    frequency_ = std::clamp(freqHz, 0.1, std::min(20000.0, sampleRate_ * 0.45));
    phaseIncrement_ = frequency_ / sampleRate_;
    tableIncrement_ = phaseIncrement_ * TABLE_SIZE;
}

void Oscillator::setWaveform(int type) {
    waveformType_ = std::clamp(type, 0, 3);
    rebuildWavetable();
}

void Oscillator::setAmplitude(double amp) {
    amplitude_ = std::clamp(amp, 0.0, 1.0);
}

void Oscillator::reset() {
    phase_ = 0.0;
    tableIndex_ = 0.0;
    phaseWrapped_ = false;
}

void Oscillator::setPhaseOffset(double offset) {
    phaseOffset_ = std::clamp(offset, 0.0, 1.0);
}

void Oscillator::sync() {
    phase_ = 0.0;
    tableIndex_ = 0.0;
}

double Oscillator::polyBlep(double t, double dt) noexcept {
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
}

void Oscillator::rebuildWavetable() {
    for (int i = 0; i < TABLE_SIZE; i++) {
        double phase = (double)i / TABLE_SIZE;
        double value = 0.0;

        switch (waveformType_) {
            case 0: // Saw
                value = 2.0 * phase - 1.0;
                break;
            case 1: // Square
                value = (phase < 0.5) ? 1.0 : -1.0;
                break;
            case 2: // Triangle
                value = (phase < 0.5)
                    ? 4.0 * phase - 1.0
                    : 3.0 - 4.0 * phase;
                break;
            case 3: // Sine
                value = std::sin(2.0 * M_PI * phase);
                break;
        }

        wavetable_[i] = static_cast<float>(value);
    }
}

float Oscillator::process() {
    if (amplitude_ == 0.0) return 0.0f;

    const double dt = phaseIncrement_;
    double sample = 0.0;
    switch (waveformType_) {
        case 0: { // PolyBLEP band-limited Saw
            sample = 2.0 * phase_ - 1.0;
            sample -= polyBlep(phase_, dt);
            sample *= 0.95;
            break;
        }
        case 1: { // PolyBLEP band-limited Square
            sample = (phase_ < 0.5) ? 1.0 : -1.0;
            sample += polyBlep(phase_, dt);
            double shifted = phase_ + 0.5;
            if (shifted >= 1.0) shifted -= 1.0;
            sample -= polyBlep(shifted, dt);
            sample *= 0.95;
            break;
        }
        case 2: // Analytic Triangle
            sample = (phase_ < 0.5) ? (4.0 * phase_ - 1.0) : (3.0 - 4.0 * phase_);
            break;
        case 3: // Sine (clean lookup)
        default:
            sample = interpolate();
            break;
    }

    phaseWrapped_ = false;
    phase_ += dt;
    if (phase_ >= 1.0) {
        phase_ -= 1.0;
        phaseWrapped_ = true;
    }
    tableIndex_ = phase_ * TABLE_SIZE;

    return static_cast<float>(sample * amplitude_);
}

float Oscillator::interpolate() {
    int index = static_cast<int>(tableIndex_);
    double frac = tableIndex_ - index;

    int next = (index + 1) % TABLE_SIZE;

    // Linear interpolation
    return wavetable_[index] * (1.0f - static_cast<float>(frac))
         + wavetable_[next] * static_cast<float>(frac);
}
