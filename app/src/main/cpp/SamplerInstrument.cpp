#include "SamplerInstrument.h"
#include "AudioEngine.h"
#include "SynthInstrument.h"
#include <algorithm>
#include <cmath>

SamplerInstrument::SamplerInstrument() {
    for (int i = 0; i < NUM_PADS; i++) {
        pads_[i].buffer = nullptr;
        pads_[i].activeBuffer.store(nullptr, std::memory_order_relaxed);
    }
}

void SamplerInstrument::init(double sampleRate) {
    sampleRate_ = sampleRate;
    for (auto& voice : voices_) {
        voice.init(sampleRate);
    }
}

float SamplerInstrument::process() {
    std::array<float, AudioEngine::MAX_TRACKS> outputs{};
    processToTracks(outputs.data(), static_cast<int>(outputs.size()));
    float sum = 0.0f;
    for (float output : outputs) sum += output;
    return sum;
}

void SamplerInstrument::processToTracks(float* outputs, int trackCount) {
    if (outputs == nullptr || trackCount <= 0) return;

    const uint32_t stopMask = pendingPadStopMask_.exchange(0u, std::memory_order_acq_rel);
    if (stopMask != 0u) {
        for (auto& voice : voices_) {
            if (voice.isActive() && voice.padIndex >= 0 && voice.padIndex < NUM_PADS &&
                (stopMask & (1u << voice.padIndex)) != 0u) {
                voice.reset();
            }
        }
    }

    int active = 0;
    uint32_t activePads = 0u;
    for (auto& voice : voices_) {
        if (voice.isActive()) {
            float sample = voice.process() * masterVolume_;
            if (voice.trackIndex >= 0 && voice.trackIndex < trackCount) {
                outputs[voice.trackIndex] += sample;
            }
            if (voice.isActive()) {
                active++;
                if (voice.padIndex >= 0 && voice.padIndex < NUM_PADS) {
                    activePads |= (1u << voice.padIndex);
                }
            }
        }
    }
    activePadMask_.store(activePads, std::memory_order_release);
    processEpoch_.fetch_add(1, std::memory_order_release);
    // Mix in per-pad synth output (synth-mode pads).
    if (audioEngine_) {
        for (int p = 0; p < AudioEngine::PAD_SYNTH_COUNT; p++) {
            // process() runs on the real-time audio thread: never cause a
            // lazy allocation here. Only pads explicitly put into synth mode
            // create an instrument.
            auto* padSynth = audioEngine_->getExistingPadSynth(p);
            // A pad synth receives note events from the UI thread. It must be
            // processed once to consume its queue before it can report an
            // active voice; checking only isActive() left new synth-pad notes
            // permanently silent.
            if (padSynth && padSynth->needsProcessing()) {
                const float padVol = pads_[p].volume.load(std::memory_order_acquire);
                std::array<float, AudioEngine::MAX_TRACKS> padOutputs{};
                padSynth->processToTracks(padOutputs.data(), trackCount);
                for (int track = 0; track < trackCount; ++track) {
                    outputs[track] += padOutputs[track] * padVol * masterVolume_;
                }
                active++;
            }
        }
    }
    activeVoiceCount_.store(active, std::memory_order_relaxed);
}

void SamplerInstrument::noteOn(int midiNote, int velocity) {
    int padIndex = padIndexFromNote(midiNote);
    if (padIndex < 0 || padIndex >= NUM_PADS) return;

    const auto& pad = pads_[padIndex];

    // Synth-pad mode: forward to the pad's leased Felucca part or Juji per-pad synth.
    if (pad.synthMode.load(std::memory_order_acquire)) {
        if (audioEngine_) {
            const int targetNote = pad.synthRootNote + (midiNote - padIndex);
            const int fPart = pad.feluccaPart.load(std::memory_order_acquire);
            if (fPart >= 0) {
                audioEngine_->getFelucca().noteOnPart(fPart, targetNote, velocity, 1);
            } else if (auto* padSynth = audioEngine_->getPadSynth(padIndex)) {
                padSynth->noteOnForTrack(targetNote, velocity, 1);
            }
        }
        return;
    }

    const SampleBuffer* buf = pad.activeBuffer.load(std::memory_order_acquire);
    if (!buf || !buf->isLoaded()) return;

    int voiceIdx = allocateVoice();
    if (voiceIdx < 0) return;

    auto& voice = voices_[voiceIdx];
    voice.pitch = pad.pitch;
    voice.pan = pad.pan;
    voice.volume = pad.volume.load(std::memory_order_acquire);
    voice.attack = pad.attack;
    voice.release = pad.release;
    voice.reverse = pad.reverse;
    voice.loop = pad.loop;
    voice.oneShot = pad.oneShot;
    voice.useFilter = pad.useFilter;
    voice.filter.setCutoff(static_cast<double>(pad.filterCutoff));
    voice.filter.setResonance(static_cast<double>(pad.filterResonance));
    voice.start(buf, midiNote, velocity, padIndex);
    voice.trackIndex = 1;
}

void SamplerInstrument::noteOff(int midiNote) {
    int padIndex = padIndexFromNote(midiNote);
    if (padIndex >= 0 && padIndex < NUM_PADS && audioEngine_ &&
        pads_[padIndex].synthMode.load(std::memory_order_acquire)) {
        const int targetNote = pads_[padIndex].synthRootNote + (midiNote - padIndex);
        const int fPart = pads_[padIndex].feluccaPart.load(std::memory_order_acquire);
        if (fPart >= 0) {
            audioEngine_->getFelucca().noteOffPart(fPart, targetNote);
        } else if (auto* padSynth = audioEngine_->getExistingPadSynth(padIndex)) {
            padSynth->noteOffForTrack(targetNote, 1);
        }
        return;
    }
    for (auto& voice : voices_) {
        if (voice.isActive() && voice.note == midiNote) {
            voice.stop();
        }
    }
}

void SamplerInstrument::releasePad(int padIndex) {
    releasePadInternal(padIndex, 1, false);
}

void SamplerInstrument::releasePadFromAudioThread(int padIndex, int trackIndex, uint64_t triggerId) {
    releasePadInternal(padIndex, trackIndex, true, triggerId);
}

void SamplerInstrument::releasePadInternal(int padIndex, int trackIndex, bool fromAudioThread,
                                           uint64_t triggerId) {
    // Scheduler and project state use global pad indices. Keep the release
    // operation independent of whichever bank the UI currently displays.
    int globalPadIndex = padIndex;
    if (globalPadIndex < 0 || globalPadIndex >= NUM_PADS) return;
    int note = globalPadIndex;
    if (audioEngine_ && pads_[globalPadIndex].synthMode.load(std::memory_order_acquire)) {
        const int fPart = pads_[globalPadIndex].feluccaPart.load(std::memory_order_acquire);
        if (fPart >= 0) {
            if (fromAudioThread) {
                audioEngine_->getFelucca().noteOffFromAudioThread(fPart, pads_[globalPadIndex].synthRootNote);
            } else {
                audioEngine_->getFelucca().noteOffPart(fPart, pads_[globalPadIndex].synthRootNote);
            }
        } else if (auto* padSynth = audioEngine_->getExistingPadSynth(globalPadIndex)) {
            if (fromAudioThread) {
                padSynth->noteOffFromAudioThread(pads_[globalPadIndex].synthRootNote, trackIndex, triggerId);
            } else {
                padSynth->noteOffForTrack(pads_[globalPadIndex].synthRootNote, trackIndex);
            }
        }
    }
    for (auto& voice : voices_) {
        if (voice.isActive() && voice.note == note && voice.trackIndex == trackIndex &&
            (triggerId == 0 || voice.triggerId == triggerId)) {
            voice.stop(triggerId != 0);
        }
    }
}

void SamplerInstrument::panic() {
    for (auto& voice : voices_) {
        voice.reset();
    }
    activeVoiceCount_.store(0, std::memory_order_relaxed);
}

bool SamplerInstrument::isActive() const {
    return activeVoiceCount_.load(std::memory_order_relaxed) > 0;
}

PadConfig& SamplerInstrument::getPad(int index) {
    return pads_[index];
}

const PadConfig& SamplerInstrument::getPad(int index) const {
    return pads_[index];
}

std::shared_ptr<SampleBuffer> SamplerInstrument::getPadBuffer(int index) const {
    if (index < 0 || index >= NUM_PADS) return nullptr;
    std::lock_guard<std::mutex> lock(bufferMutex_);
    return pads_[index].buffer;
}

void SamplerInstrument::pruneRetiredBuffersLocked() {
    const uint64_t epoch = processEpoch_.load(std::memory_order_acquire);
    const uint32_t activeMask = activePadMask_.load(std::memory_order_acquire);
    std::erase_if(retiredBuffers_, [epoch, activeMask](const RetiredBuffer& entry) {
        const bool audioInFlightReleased = epoch >= entry.retiredEpoch + 2;
        const bool padInactive =
            entry.padIndex < 0 || entry.padIndex >= NUM_PADS ||
            (activeMask & (1u << entry.padIndex)) == 0u;
        return audioInFlightReleased && padInactive;
    });
}

void SamplerInstrument::replacePadBufferLocked(int index, std::shared_ptr<SampleBuffer> newBuffer,
                                             bool stopVoices) {
    auto old = std::move(pads_[index].buffer);
    pads_[index].buffer = std::move(newBuffer);
    pads_[index].activeBuffer.store(pads_[index].buffer.get(), std::memory_order_release);
    if (stopVoices) {
        pendingPadStopMask_.fetch_or(1u << index, std::memory_order_release);
    }
    if (old) {
        retiredBuffers_.push_back(RetiredBuffer{
            index,
            processEpoch_.load(std::memory_order_acquire),
            std::move(old),
        });
    }
    pruneRetiredBuffersLocked();
}

void SamplerInstrument::setPadBuffer(int index, std::shared_ptr<SampleBuffer> buffer) {
    if (index >= 0 && index < NUM_PADS) {
        std::lock_guard<std::mutex> lock(bufferMutex_);
        replacePadBufferLocked(index, std::move(buffer), true);
    }
}

void SamplerInstrument::clearPad(int index) {
    if (index >= 0 && index < NUM_PADS) {
        std::lock_guard<std::mutex> lock(bufferMutex_);
        pads_[index].synthMode.store(false, std::memory_order_release);
        pads_[index].feluccaPart.store(-1, std::memory_order_release);
        replacePadBufferLocked(index, nullptr, true);
    }
}

void SamplerInstrument::setPadFeluccaPart(int padIndex, int partIndex) {
    if (padIndex < 0 || padIndex >= NUM_PADS) return;
    pads_[padIndex].feluccaPart.store(partIndex >= 0 ? partIndex : -1, std::memory_order_release);
}

int SamplerInstrument::getPadFeluccaPart(int padIndex) const {
    if (padIndex < 0 || padIndex >= NUM_PADS) return -1;
    return pads_[padIndex].feluccaPart.load(std::memory_order_acquire);
}

bool SamplerInstrument::timeStretchPad(int padIndex, double tempoChangePercent,
                                       double pitchSemiTones, double rateChangePercent) {
    if (padIndex < 0 || padIndex >= NUM_PADS) return false;
    std::shared_ptr<SampleBuffer> src;
    {
        std::lock_guard<std::mutex> lock(bufferMutex_);
        src = pads_[padIndex].buffer;
    }
    if (!src || !src->isLoaded()) return false;

    auto stretched = src->createTimeStretched(tempoChangePercent, pitchSemiTones, rateChangePercent);
    if (!stretched) return false;

    std::lock_guard<std::mutex> lock(bufferMutex_);
    replacePadBufferLocked(padIndex, std::move(stretched), true);
    return true;
}

void SamplerInstrument::chopSample(int sourcePad, int startPad, int numSlices) {
    if (sourcePad < 0 || sourcePad >= NUM_PADS) return;
    if (startPad < 0 || startPad >= NUM_PADS) return;
    if (numSlices <= 0) return;

    // Hold shared_ptr by value under bufferMutex_ so slicing cannot free or race with UI writes.
    std::shared_ptr<SampleBuffer> source;
    {
        std::lock_guard<std::mutex> lock(bufferMutex_);
        source = pads_[sourcePad].buffer;
    }
    if (!source || !source->isLoaded()) return;

    int totalFrames = source->getNumFrames();
    int channels = source->getChannels();
    int sliceFrames = totalFrames / numSlices;
    if (sliceFrames <= 0) return;

    const auto& srcSamples = source->getSamples();
    std::vector<std::shared_ptr<SampleBuffer>> slicedBuffers;
    slicedBuffers.reserve(numSlices);

    for (int i = 0; i < numSlices && (startPad + i) < NUM_PADS; i++) {
        int startFrame = i * sliceFrames;
        int endFrame = (i == numSlices - 1) ? totalFrames : (startFrame + sliceFrames);
        int frames = endFrame - startFrame;

        std::vector<float> slice;
        slice.resize(frames * channels);
        std::copy(
            srcSamples.begin() + startFrame * channels,
            srcSamples.begin() + endFrame * channels,
            slice.begin()
        );

        slicedBuffers.push_back(
            std::make_shared<SampleBuffer>(std::move(slice), source->getSampleRate(), channels));
    }

    std::lock_guard<std::mutex> lock(bufferMutex_);
    for (int i = 0; i < static_cast<int>(slicedBuffers.size()); i++) {
        const int destPad = startPad + i;
        pads_[destPad].synthMode.store(false, std::memory_order_release);
        pads_[destPad].feluccaPart.store(-1, std::memory_order_release);
        replacePadBufferLocked(destPad, std::move(slicedBuffers[i]), true);
    }
}

void SamplerInstrument::setMasterVolume(float volume) {
    masterVolume_ = volume;
}

void SamplerInstrument::setActiveBank(int bank) {
    activeBank_ = bank == 1 ? 1 : 0;
}

void SamplerInstrument::triggerPad(int padIndex, int velocity) {
    triggerPadInternal(padIndex, velocity, false, 1);
}

void SamplerInstrument::triggerPadFromAudioThread(int padIndex, int velocity) {
    triggerPadInternal(padIndex, velocity, true, 1);
}

void SamplerInstrument::triggerPadFromAudioThread(int padIndex, int velocity, int trackIndex,
                                                   uint64_t triggerId) {
    triggerPadInternal(padIndex, velocity, true, trackIndex, triggerId);
}

void SamplerInstrument::triggerPadInternal(int padIndex, int velocity, bool fromAudioThread,
                                           int trackIndex, uint64_t triggerId) {
    if (padIndex < 0 || padIndex >= NUM_PADS) return;
    trackIndex = std::clamp(trackIndex, 0, AudioEngine::MAX_TRACKS - 1);

    const auto& pad = pads_[padIndex];
    if (pad.synthMode.load(std::memory_order_acquire)) {
        if (audioEngine_) {
            const int fPart = pad.feluccaPart.load(std::memory_order_acquire);
            if (fPart >= 0) {
                if (fromAudioThread) {
                    audioEngine_->getFelucca().noteOnFromAudioThread(
                        fPart, pad.synthRootNote, velocity, trackIndex);
                } else {
                    audioEngine_->getFelucca().noteOnPart(
                        fPart, pad.synthRootNote, velocity, trackIndex);
                }
            } else if (auto* padSynth = audioEngine_->getExistingPadSynth(padIndex)) {
                if (fromAudioThread) {
                    padSynth->noteOnFromAudioThread(pad.synthRootNote, velocity, trackIndex, triggerId);
                } else {
                    padSynth->noteOnForTrack(pad.synthRootNote, velocity, trackIndex);
                }
            }
        }
        return;
    }

    const SampleBuffer* buf = pad.activeBuffer.load(std::memory_order_acquire);
    if (!buf || !buf->isLoaded()) return;

    // Self-choke active voices on the same pad & track so rapid step re-triggers do not stack amplitude.
    for (auto& existing : voices_) {
        if (existing.isActive() && existing.padIndex == padIndex && existing.trackIndex == trackIndex) {
            existing.stop(true);
        }
    }

    int voiceIdx = allocateVoice();
    if (voiceIdx < 0) return;

    auto& voice = voices_[voiceIdx];
    voice.pitch = pad.pitch;
    voice.pan = pad.pan;
    voice.volume = pad.volume.load(std::memory_order_acquire);
    voice.attack = pad.attack;
    voice.release = pad.release;
    voice.reverse = pad.reverse;
    voice.loop = pad.loop;
    voice.oneShot = pad.oneShot;
    voice.useFilter = pad.useFilter;
    voice.filter.setCutoff(static_cast<double>(pad.filterCutoff));
    voice.filter.setResonance(static_cast<double>(pad.filterResonance));
    // Keep the global pad index as the voice note so release/voice tracking
    // remains deterministic regardless of the currently selected UI bank.
    voice.start(buf, padIndex, velocity, padIndex);
    voice.trackIndex = trackIndex;
    voice.triggerId = triggerId;
}

int SamplerInstrument::allocateVoice() {
    for (int i = 0; i < SAMPLER_POLYPHONY; i++) {
        if (!voices_[i].isActive()) {
            voices_[i].age = voiceAgeCounter_++;
            return i;
        }
    }
    // Steal oldest voice (smallest age value — least recently used)
    int oldest = 0;
    uint64_t minAge = voices_[0].age;
    for (int i = 1; i < SAMPLER_POLYPHONY; i++) {
        if (voices_[i].age < minAge) {
            minAge = voices_[i].age;
            oldest = i;
        }
    }
    voices_[oldest].reset();
    voices_[oldest].age = voiceAgeCounter_++;
    return oldest;
}

int SamplerInstrument::padIndexFromNote(int midiNote) const {
    // Map notes to pads within the active bank.
    // Bank 0: pads 0-15, Bank 1: pads 16-31
    int base = activeBank_ * 16;
    int offset = midiNote % 16;
    return base + offset;
}
