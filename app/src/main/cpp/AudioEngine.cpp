#include "AudioEngine.h"
#include "SynthEngine.h"
#include "WavWriter.h"
#include "SampleBuffer.h"
#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <vector>

#define LOG_TAG "JujiDaw"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

AudioEngine::AudioEngine() {
    for (int i = 0; i < SCOPE_SIZE; i++) {
        scopeBuffer_[i] = 0.0f;
    }
    registerSoundModule(&feluccaHost_);
    registerFm1Module(&jiantHost_);
    registerFm1Module(&fimbaHost_);
    registerFm1Module(&x0xHost_);
    registerFm1Module(&hortatorHost_);
    registerFm1Module(&dxsloopHost_);
    registerFm1Module(&ambHost_);
    registerFm1Module(&fminiHost_);
    registerFm1Module(&coralflowerHost_);
    registerFm1Module(&zp12Host_);
    registerFm1Module(&tastywavesHost_);
    registerFm1Module(&tesseraHost_);
    registerFm1Module(&loomHost_);
    registerFm1Module(&screwHost_);
}

bool AudioEngine::registerSoundModule(jujidaw::modules::SoundModuleHost* host) {
    if (host == nullptr) return false;
    const int count = soundModuleCount_.load(std::memory_order_acquire);
    for (int i = 0; i < count; ++i) {
        if (soundModules_[i] == host) return true;
    }
    if (count >= MAX_SOUND_MODULES) return false;
    soundModules_[count] = host;
    soundModuleCount_.store(count + 1, std::memory_order_release);
    return true;
}

jujidaw::modules::SoundModuleHost* AudioEngine::findSoundModuleForTrack(int trackIndex) const noexcept {
    const int count = std::min(soundModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    for (int i = 0; i < count; ++i) {
        auto* host = soundModules_[i];
        if (host != nullptr && host->handlesTrack(trackIndex)) {
            return host;
        }
    }
    return nullptr;
}

int AudioEngine::findFm1ModuleIndex(const char* moduleId) const noexcept {
    if (moduleId == nullptr || moduleId[0] == '\0') return -1;
    const int count = std::min(fm1ModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    for (int i = 0; i < count; ++i) {
        auto* host = fm1Modules_[i];
        if (host != nullptr && host->moduleId() != nullptr && std::strcmp(host->moduleId(), moduleId) == 0) {
            return i;
        }
    }
    return -1;
}

jujidaw::fm1::Fm1ModuleHost* AudioEngine::getFm1ModuleByIndex(int index) const noexcept {
    const int count = std::min(fm1ModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    if (index < 0 || index >= count) return nullptr;
    return fm1Modules_[index];
}

bool AudioEngine::registerFm1Module(jujidaw::fm1::Fm1ModuleHost* host) {
    if (host == nullptr) return false;
    if (!registerSoundModule(host)) return false;
    const int count = fm1ModuleCount_.load(std::memory_order_acquire);
    for (int i = 0; i < count; ++i) {
        if (fm1Modules_[i] == host) return true;
    }
    if (count >= MAX_SOUND_MODULES) return false;
    fm1Modules_[count] = host;
    fm1ModuleCount_.store(count + 1, std::memory_order_release);
    return true;
}

jujidaw::fm1::Fm1ModuleHost* AudioEngine::findFm1Module(const char* moduleId) const noexcept {
    if (moduleId == nullptr || moduleId[0] == '\0') return nullptr;
    const int count = std::min(fm1ModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    for (int i = 0; i < count; ++i) {
        auto* host = fm1Modules_[i];
        if (host != nullptr && host->moduleId() != nullptr && std::strcmp(host->moduleId(), moduleId) == 0) {
            return host;
        }
    }
    return nullptr;
}

void AudioEngine::setFocusedFm1Module(const char* moduleId) noexcept {
    const int count = std::min(fm1ModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    for (int i = 0; i < count; ++i) {
        auto* host = fm1Modules_[i];
        if (host == nullptr) continue;
        const bool match =
            moduleId != nullptr && moduleId[0] != '\0' &&
            host->moduleId() != nullptr && std::strcmp(host->moduleId(), moduleId) == 0;
        host->setUiFocused(match);
    }
}

void AudioEngine::init(double sampleRate) {
    sampleRate_ = sampleRate;

    // Initialize mixer graph
    for (auto& ch : channels_) {
        ch.init(sampleRate);
    }
    for (auto& bus : buses_) {
        bus.init(sampleRate);
    }
    masterBus_.init(sampleRate);

    // Instruments render into AudioEngine's fixed source buses. Keeping them
    // detached from individual channels lets a timeline event route to any
    // mixer row without processing the instrument more than once per sample.
    synthInstrument_ = std::make_unique<SynthInstrument>();
    synthInstrument_->init(sampleRate);

    // Channel 1 hosts the sampler; pair it with the AudioEngine so
    // synth-pad mode can route to per-pad synths via the pool.
    sampler_ = std::make_unique<SamplerInstrument>();
    sampler_->init(sampleRate);
    sampler_->setAudioEngine(this);

    const int moduleCount = std::min(soundModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    for (int m = 0; m < moduleCount; ++m) {
        if (soundModules_[m] != nullptr) {
            soundModules_[m]->init(sampleRate);
        }
    }

    // Clear the per-pad synth pool; instances are created only when a pad
    // enters synth mode or receives a pad-synth parameter update.
    for (auto& synth : synthForPad_) {
        synth.reset();
    }
    for (auto& synth : publishedPadSynths_) {
        synth.store(nullptr, std::memory_order_relaxed);
    }

    // Start background time-stretch worker
    timeStretchWorker_.setSampler(sampler_.get());
    timeStretchWorker_.start();

    // Initialize the DAW transport/sample clock.
    transport_.init(static_cast<int>(sampleRate));

    // Precompute master peak decay factor for ~10ms falloff
    masterPeakDecayFactor_ = std::exp(-1.0f / static_cast<float>(sampleRate * 0.01));

    for (int t = 0; t < MAX_TRACKS; ++t) {
        if (!audioClipPlayers_[t]) {
            audioClipPlayers_[t] = std::make_unique<AudioClipPlayer>();
        }
        audioClipPlayers_[t]->init(sampleRate);
    }
    nativeMidiInput_.bind(this, &midiRouter_, &midiTelemetry_);

    LOGI("AudioEngine initialized at %f Hz", sampleRate);
}

void AudioEngine::onSampleRateChanged(double sampleRate) {
    if (!std::isfinite(sampleRate) || sampleRate <= 0.0) return;
    if (std::abs(sampleRate_ - sampleRate) < 1.0) {
        return;
    }
    sampleRate_ = sampleRate;
    masterPeakDecayFactor_ = std::exp(-1.0f / static_cast<float>(sampleRate * 0.01));
    for (auto& ch : channels_) {
        ch.init(sampleRate);
    }
    for (auto& bus : buses_) {
        bus.init(sampleRate);
    }
    masterBus_.init(sampleRate);
    if (synthInstrument_) {
        synthInstrument_->init(sampleRate);
    }
    if (sampler_) {
        sampler_->init(sampleRate);
    }
    for (int p = 0; p < PAD_SYNTH_COUNT; ++p) {
        if (auto* padSynth = getExistingPadSynth(p)) {
            padSynth->init(sampleRate);
        }
    }
    const int moduleCount = std::min(soundModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    for (int m = 0; m < moduleCount; ++m) {
        if (soundModules_[m] != nullptr) {
            soundModules_[m]->updateHostSampleRate(sampleRate);
        }
    }
    for (int t = 0; t < MAX_TRACKS; ++t) {
        if (audioClipPlayers_[t]) {
            audioClipPlayers_[t]->init(sampleRate);
        }
    }
    transport_.updateSampleRate(static_cast<int>(sampleRate));
    LOGI("AudioEngine reconfigured in-place at %f Hz", sampleRate);
}

void AudioEngine::panicAllAudio() {
    if (synthInstrument_) synthInstrument_->panic();
    if (sampler_) sampler_->panic();
    const int moduleCount = std::min(soundModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    for (int m = 0; m < moduleCount; ++m) {
        if (soundModules_[m] != nullptr) {
            soundModules_[m]->requestPanic();
        }
    }
    for (auto& synth : synthForPad_) {
        if (synth) synth->panic();
    }
    for (int track = 0; track < MAX_TRACKS; ++track) {
        if (audioClipPlayers_[track]) audioClipPlayers_[track]->stop();
        channels_[track].setClipPlayer(nullptr);
    }
}

int AudioEngine::processAudio(float* outputBuffer, int numFrames) {
    return renderBlock(outputBuffer, numFrames, /*isOffline=*/false);
}

int AudioEngine::renderBlock(float* outputBuffer, int numFrames, bool isOffline) {
    processMixerQueue();

    // Consume perform FX trigger
    int fxType = performFxTrigger_.exchange(0, std::memory_order_acq_rel);
    if (fxType != 0) {
        switch (fxType) {
            case 1: // Tape stop
                tapeStopActive_ = true;
                tapeStopRamp_ = 1.0f;
                break;
            case 2: // Bitcrush toggle
                bitcrushEnabled_ = !bitcrushEnabled_;
                break;
            case 3: // Filter sweep
                filterSweepActive_ = true;
                filterSweepCutoff_ = 1.0f;
                filterSweepTarget_ = 0.02f;
                filterSweepCounter_ = 0;
                performFilterL_.init(sampleRate_);
                performFilterL_.setResonance(0.7);
                performFilterR_.init(sampleRate_);
                performFilterR_.setResonance(0.7);
                break;
        }
    }

    // Drain JNI & MIDI SPSC queues, handle reset barriers, fire ASAP events, and sync schedule.
    transport_.beginBlock(*this, eventQueue_, midiEventQueue_);
    const int moduleCount = std::min(soundModuleCount_.load(std::memory_order_acquire), MAX_SOUND_MODULES);
    for (int m = 0; m < moduleCount; ++m) {
        if (soundModules_[m] != nullptr) {
            soundModules_[m]->prepareForBlock();
        }
    }
    const bool transportPlaying = transport_.isPlaying();
    const float transportBpm = transport_.getTempo();
    for (int m = 0; m < moduleCount; ++m) {
        if (soundModules_[m] != nullptr) {
            soundModules_[m]->onTransportClock(transportPlaying, transportBpm, numFrames, sampleRate_);
        }
    }

    // Events can activate a previously unused row during this callback.
    int activeTracks = activeTrackCount_.load(std::memory_order_acquire);

    // Apply per-block automation on the synth once per buffer.
    if (synthInstrument_) {
        synthInstrument_->processBlockAutomation();
    }

    // Apply per-block automation on active per-pad synths.
    for (int p = 0; p < PAD_SYNTH_COUNT; p++) {
        if (auto* synth = getExistingPadSynth(p)) {
            synth->processBlockAutomation();
        }
    }

    static_assert(MAX_SOUND_MODULES <= 32, "activeModuleMask width");
    uint32_t activeModuleMask = 0;
    for (int m = 0; m < moduleCount; ++m) {
        if (soundModules_[m] != nullptr && soundModules_[m]->needsProcessing()) {
            activeModuleMask |= (1u << m);
        }
    }
    const bool btCeiling = !isOffline && bluetoothOutput_.load(std::memory_order_acquire);

    float blockPeakL[MAX_TRACKS] = {};
    float blockPeakR[MAX_TRACKS] = {};
    float blockMasterL = 0.0f;
    float blockMasterR = 0.0f;

    bool anySolo = false;
    for (int t = 0; t < activeTracks; t++) {
        if (channels_[t].isSolo()) {
            anySolo = true;
            break;
        }
    }

    for (int i = 0; i < numFrames; i++) {
        transport_.processFrame(*this);
        instrumentSourcesL_.fill(0.0f);
        if (synthInstrument_) {
            synthInstrument_->processToTracks(instrumentSourcesL_.data(), activeTracks);
        }
        if (sampler_) {
            sampler_->processToTracks(instrumentSourcesL_.data(), activeTracks);
        }
        instrumentSourcesR_ = instrumentSourcesL_;
        uint32_t mask = activeModuleMask;
        while (mask != 0u) {
            const int m = __builtin_ctz(mask);
            mask &= (mask - 1u);
            soundModules_[m]->processToTracksStereo(
                instrumentSourcesL_.data(), instrumentSourcesR_.data(), activeTracks);
        }

        // Sum stereo channel outputs and sends
        float mainSumL = 0.0f;
        float mainSumR = 0.0f;
        float busASumL = 0.0f;
        float busASumR = 0.0f;
        float busBSumL = 0.0f;
        float busBSumR = 0.0f;

        for (int t = 0; t < activeTracks; t++) {
            float sendAL = 0.0f, sendAR = 0.0f;
            float sendBL = 0.0f, sendBR = 0.0f;
            float outL = 0.0f, outR = 0.0f;
            channels_[t].processInputStereo(
                instrumentSourcesL_[t], instrumentSourcesR_[t],
                outL, outR, sendAL, sendAR, sendBL, sendBR);

            bool soloed = channels_[t].isSolo();
            bool muted = channels_[t].isMute();

            if (anySolo && !soloed) {
                outL = outR = 0.0f;
                sendAL = sendAR = 0.0f;
                sendBL = sendBR = 0.0f;
            } else if (muted) {
                outL = outR = 0.0f;
            }

            if (!isOffline) {
                const float aL = std::abs(outL);
                const float aR = std::abs(outR);
                if (aL > blockPeakL[t]) blockPeakL[t] = aL;
                if (aR > blockPeakR[t]) blockPeakR[t] = aR;
            }

            mainSumL += outL;
            mainSumR += outR;
            busASumL += sendAL;
            busASumR += sendAR;
            busBSumL += sendBL;
            busBSumR += sendBR;
        }

        float busAOutL = 0.0f, busAOutR = 0.0f;
        float busBOutL = 0.0f, busBOutR = 0.0f;
        buses_[0].processStereo(busASumL, busASumR, busAOutL, busAOutR);
        buses_[1].processStereo(busBSumL, busBSumR, busBOutL, busBOutR);

        float sampleL = 0.0f, sampleR = 0.0f;
        masterBus_.processStereo(
            mainSumL + busAOutL + busBOutL,
            mainSumR + busAOutR + busBOutR,
            sampleL,
            sampleR);

        if (btCeiling) {
            constexpr float kBtKnee = 0.78f;
            constexpr float kBtHeadroom = 0.08f; // Ceiling ~0.86 (-1.3 dBFS) prevents BT SBC/AAC inter-sample clipping
            const float absPeak = std::max(std::abs(sampleL), std::abs(sampleR));
            if (absPeak > kBtKnee) {
                const float shaped = kBtKnee + kBtHeadroom * std::tanh((absPeak - kBtKnee) / kBtHeadroom);
                const float gain = shaped / absPeak;
                sampleL *= gain;
                sampleR *= gain;
            }
        }
        sampleL = std::clamp(sampleL, -1.0f, 1.0f);
        sampleR = std::clamp(sampleR, -1.0f, 1.0f);

        // ---- Stereo Perform FX processing ----
        if (tapeStopActive_) {
            tapeStopRamp_ *= 0.995f; // rapid fade over ~200ms at 48kHz
            sampleL *= tapeStopRamp_;
            sampleR *= tapeStopRamp_;
            if (tapeStopRamp_ < 0.001f) {
                sampleL = 0.0f;
                sampleR = 0.0f;
                tapeStopActive_ = false;
                tapeStopRamp_ = 1.0f;
            }
        }
        if (bitcrushEnabled_) {
            bitcrushSampleHold_++;
            if (bitcrushSampleHold_ >= 8) {
                bitcrushSampleHold_ = 0;
                bitcrushPhaseL_ = static_cast<int>(sampleL * 127.0f);
                bitcrushPhaseR_ = static_cast<int>(sampleR * 127.0f);
            }
            sampleL = static_cast<float>(bitcrushPhaseL_) / 127.0f;
            sampleR = static_cast<float>(bitcrushPhaseR_) / 127.0f;
        }
        if (filterSweepActive_) {
            filterSweepCounter_++;
            filterSweepCutoff_ += (filterSweepTarget_ - filterSweepCutoff_) * 0.01f;
            performFilterL_.setCutoff(filterSweepCutoff_);
            performFilterR_.setCutoff(filterSweepCutoff_);
            sampleL = performFilterL_.process(sampleL);
            sampleR = performFilterR_.process(sampleR);
            if (filterSweepCounter_ > 8000) { // ~166ms at 48kHz
                filterSweepActive_ = false;
                filterSweepCutoff_ = 1.0f;
            }
        }

        outputBuffer[2 * i] = sampleL;
        outputBuffer[2 * i + 1] = sampleR;

        // Capture stereo for offline render (legacy path)
        if (!isOffline && offlineRenderActive_.load(std::memory_order_acquire)) {
            offlineRenderBuffer_.push_back(sampleL);
            offlineRenderBuffer_.push_back(sampleR);
        }

        if (!isOffline) {
            const float mL = std::abs(sampleL);
            const float mR = std::abs(sampleR);
            if (mL > blockMasterL) blockMasterL = mL;
            if (mR > blockMasterR) blockMasterR = mR;
            // Master peak with immediate attack / ~10ms exponential decay
            float absSample = std::max(mL, mR);
            float decay = masterPeak_.load(std::memory_order_relaxed) * masterPeakDecayFactor_;
            masterPeak_.store(std::max(absSample, decay), std::memory_order_relaxed);
        }

        scopeBuffer_[scopeWriteIndex_] = 0.5f * (sampleL + sampleR);
        scopeWriteIndex_ = (scopeWriteIndex_ + 1) % SCOPE_SIZE;
    }

    if (!isOffline) {
        for (int t = 0; t < MAX_TRACKS; t++) {
            if (blockPeakL[t] > 0.0f || blockPeakR[t] > 0.0f) {
                channels_[t].publishStereoBlockPeaks(blockPeakL[t], blockPeakR[t]);
            }
        }
        auto atomicMax = [](std::atomic<float>& dst, float value) {
            float cur = dst.load(std::memory_order_relaxed);
            while (value > cur && !dst.compare_exchange_weak(cur, value, std::memory_order_relaxed, std::memory_order_relaxed)) {
            }
        };
        if (blockMasterL > 0.0f) atomicMax(masterPeakLeft_, blockMasterL);
        if (blockMasterR > 0.0f) atomicMax(masterPeakRight_, blockMasterR);
    }

    // Sync voice bookkeeping on the synth instrument.
    if (synthInstrument_) {
        synthInstrument_->syncVoiceActiveStates();
    }

    // Sync per-pad synth voice states.
    for (int p = 0; p < PAD_SYNTH_COUNT; p++) {
        if (auto* synth = getExistingPadSynth(p)) {
            synth->syncVoiceActiveStates();
        }
    }

    transport_.endBlock();
    return numFrames;
}

void AudioEngine::pushMixerCommand(const MixerCommand& cmd) {
    int tail = mixerQueueTail_.load(std::memory_order_relaxed);
    int nextTail = (tail + 1) % MIXER_QUEUE_SIZE;
    if (nextTail != mixerQueueHead_.load(std::memory_order_acquire)) {
        mixerQueue_[tail] = cmd;
        mixerQueueTail_.store(nextTail, std::memory_order_release);
    }
}

void AudioEngine::ensureTrackActive(int trackIndex) {
    if (trackIndex < 0 || trackIndex >= MAX_TRACKS) return;
    int requiredCount = trackIndex + 1;
    int current = activeTrackCount_.load(std::memory_order_relaxed);
    while (current < requiredCount &&
           !activeTrackCount_.compare_exchange_weak(
               current, requiredCount,
               std::memory_order_release,
               std::memory_order_relaxed)) {
    }
}

bool AudioEngine::pushMidiMixerCommand(const MixerCommand& cmd) {
    int tail = midiMixerQueueTail_.load(std::memory_order_relaxed);
    int next = (tail + 1) % MIXER_QUEUE_SIZE;
    if (next == midiMixerQueueHead_.load(std::memory_order_acquire)) {
        return false;
    }
    midiMixerQueue_[tail] = cmd;
    midiMixerQueueTail_.store(next, std::memory_order_release);
    return true;
}

void AudioEngine::processMixerQueue() {
    auto applyMixerCmd = [this](const MixerCommand& cmd) {
        if (cmd.type == MixerCommandType::SetTrackCount) {
            int v = static_cast<int>(cmd.value);
            if (v < 1) v = 1;
            if (v > MAX_TRACKS) v = MAX_TRACKS;
            activeTrackCount_.store(v, std::memory_order_release);
        } else if (cmd.type == MixerCommandType::SetBusFader) {
            if (cmd.track < NUM_BUSES) {
                buses_[cmd.track].applyCommand(cmd);
            }
        } else if (cmd.type == MixerCommandType::SetBusInsertBypass ||
                   cmd.type == MixerCommandType::AddBusInsertEffect ||
                   cmd.type == MixerCommandType::RemoveBusInsertEffect ||
                   cmd.type == MixerCommandType::SetBusInsertParam) {
            if (cmd.track < NUM_BUSES) {
                buses_[cmd.track].applyCommand(cmd);
            }
        } else if (cmd.type == MixerCommandType::SetMasterFader) {
            masterBus_.applyCommand(cmd);
        } else if (cmd.type == MixerCommandType::SetInsertBypass ||
                   cmd.type == MixerCommandType::AddInsertEffect ||
                   cmd.type == MixerCommandType::RemoveInsertEffect ||
                   cmd.type == MixerCommandType::SetInsertParam) {
            if (cmd.track < MAX_TRACKS) {
                channels_[cmd.track].applyCommand(cmd);
            } else {
                masterBus_.applyCommand(cmd);
            }
        } else {
            if (cmd.track < MAX_TRACKS) {
                channels_[cmd.track].applyCommand(cmd);
            }
        }
    };

    while (true) {
        int head = mixerQueueHead_.load(std::memory_order_acquire);
        int tail = mixerQueueTail_.load(std::memory_order_acquire);
        if (head == tail) break;
        applyMixerCmd(mixerQueue_[head]);
        mixerQueueHead_.store((head + 1) % MIXER_QUEUE_SIZE, std::memory_order_release);
    }

    while (true) {
        int head = midiMixerQueueHead_.load(std::memory_order_acquire);
        int tail = midiMixerQueueTail_.load(std::memory_order_acquire);
        if (head == tail) break;
        applyMixerCmd(midiMixerQueue_[head]);
        midiMixerQueueHead_.store((head + 1) % MIXER_QUEUE_SIZE, std::memory_order_release);
    }
}

void AudioEngine::getWaveform(float* out, int maxSize) const {
    int n = std::min(maxSize, SCOPE_SIZE);
    int start = scopeWriteIndex_;
    for (int i = 0; i < n; i++) {
        out[i] = scopeBuffer_[(start + i) % SCOPE_SIZE];
    }
}

bool AudioEngine::loadAudioClip(const std::string& clipId, const std::string& path) {
    auto buffer = std::make_shared<SampleBuffer>();
    if (!buffer->loadFromWav(path.c_str())) {
        LOGE("Failed to load audio clip %s from %s", clipId.c_str(), path.c_str());
        return false;
    }
    int slot = -1;
    auto existing = audioClipSlotIds_.find(clipId);
    if (existing != audioClipSlotIds_.end()) {
        slot = existing->second;
    } else {
        for (int i = 0; i < MAX_AUDIO_CLIP_SLOTS; ++i) {
            if (!audioClipSlots_[i]) {
                slot = i;
                audioClipSlotIds_[clipId] = slot;
                break;
            }
        }
    }
    if (slot >= 0 && slot < MAX_AUDIO_CLIP_SLOTS) {
        audioClipSlots_[slot] = buffer;
    }
    audioClips_[clipId] = std::move(buffer);
    return true;
}

void AudioEngine::unloadAudioClip(const std::string& clipId) {
    auto it = audioClipSlotIds_.find(clipId);
    if (it != audioClipSlotIds_.end()) {
        if (it->second >= 0 && it->second < MAX_AUDIO_CLIP_SLOTS) {
            audioClipSlots_[it->second].reset();
        }
        audioClipSlotIds_.erase(it);
    }
    audioClips_.erase(clipId);
}

int AudioEngine::getAudioClipSlot(const std::string& clipId) const {
    auto it = audioClipSlotIds_.find(clipId);
    return (it != audioClipSlotIds_.end()) ? it->second : -1;
}

bool AudioEngine::startAudioClipBySlot(int slot, int trackIndex, int startOffsetInBuffer) {
    if (slot < 0 || slot >= MAX_AUDIO_CLIP_SLOTS) return false;
    if (trackIndex < 0 || trackIndex >= MAX_TRACKS) return false;
    const auto& buf = audioClipSlots_[slot];
    if (!buf || !buf->isLoaded()) return false;
    if (!audioClipPlayers_[trackIndex]) return false;

    auto* player = audioClipPlayers_[trackIndex].get();
    player->setBuffer(buf);
    player->start(startOffsetInBuffer);
    channels_[trackIndex].setClipPlayer(player);
    ensureTrackActive(trackIndex);
    return true;
}

bool AudioEngine::startAudioClip(const std::string& clipId, int trackIndex, int startOffsetInBuffer) {
    if (trackIndex < 0 || trackIndex >= MAX_TRACKS) return false;
    auto it = audioClips_.find(clipId);
    if (it == audioClips_.end() || !it->second || !it->second->isLoaded()) return false;

    // Lazily create an AudioClipPlayer for this channel if needed.
    if (!audioClipPlayers_[trackIndex]) {
        audioClipPlayers_[trackIndex] = std::make_unique<AudioClipPlayer>();
        audioClipPlayers_[trackIndex]->init(sampleRate_);
    }

    auto* player = audioClipPlayers_[trackIndex].get();
    player->setBuffer(it->second);
    player->start(startOffsetInBuffer);
    channels_[trackIndex].setClipPlayer(player);

    // Update active track count atomically so the audio thread sees the
    // new value on its next acquire-load. A mixer command could also be
    // used for consistency with other mixer state, but a direct atomic
    // store is simpler and avoids multi-producer concerns on the queue.
    ensureTrackActive(trackIndex);
    return true;
}

void AudioEngine::stopAudioClip(int trackIndex) {
    if (trackIndex < 0 || trackIndex >= MAX_TRACKS) return;
    if (audioClipPlayers_[trackIndex]) {
        audioClipPlayers_[trackIndex]->stop();
    }
    channels_[trackIndex].setClipPlayer(nullptr);
}

// ========== Mixer state getters ==========

float AudioEngine::getChannelFaderDb(int track) const {
    if (track < 0 || track >= MAX_TRACKS) return 0.0f;
    return channels_[track].getFaderDb();
}

float AudioEngine::getChannelPan(int track) const {
    if (track < 0 || track >= MAX_TRACKS) return 0.0f;
    return channels_[track].getPan();
}

bool AudioEngine::isChannelMute(int track) const {
    if (track < 0 || track >= MAX_TRACKS) return false;
    return channels_[track].isMute();
}

bool AudioEngine::isChannelSolo(int track) const {
    if (track < 0 || track >= MAX_TRACKS) return false;
    return channels_[track].isSolo();
}

bool AudioEngine::isChannelArm(int track) const {
    if (track < 0 || track >= MAX_TRACKS) return false;
    return channels_[track].isArm();
}

float AudioEngine::getSendLevel(int track, int bus) const {
    if (track < 0 || track >= MAX_TRACKS) return 0.0f;
    return (bus == 0) ? channels_[track].getSendALevel() : channels_[track].getSendBLevel();
}

float AudioEngine::getChannelLevel(int track) const {
    if (track < 0 || track >= MAX_TRACKS) return 0.0f;
    return channels_[track].getLevel();
}

float AudioEngine::getBusFaderDb(int bus) const {
    if (bus < 0 || bus >= NUM_BUSES) return 0.0f;
    return buses_[bus].getFaderDb();
}

float AudioEngine::getMasterFaderDb() const {
    return masterBus_.getFaderDb();
}

// ========== Insert reorder ==========

void AudioEngine::reorderChannelInserts(int track, int fromSlot, int toSlot) {
    if (track < 0 || track >= MAX_TRACKS) return;
    channels_[track].reorderInserts(fromSlot, toSlot);
}

// ========== Offline render ==========

bool AudioEngine::startOfflineRender(const std::string& outputPath, int64_t totalSamples) {
    if (offlineRenderActive_.load(std::memory_order_relaxed)) {
        LOGE("Offline render already in progress");
        return false;
    }
    offlineRenderBuffer_.clear();
    offlineRenderBuffer_.reserve(static_cast<size_t>(totalSamples) * 2u);
    offlineRenderPath_ = outputPath;
    offlineRenderTrack_ = -1;
    offlineRenderCancel_.store(false, std::memory_order_release);
    offlineRenderActive_.store(true, std::memory_order_release);
    LOGI("Offline render started: %lld samples -> %s",
         static_cast<long long>(totalSamples), outputPath.c_str());
    return true;
}

bool AudioEngine::startOfflineRenderForTrack(const std::string& outputPath, int trackIndex,
                                              int64_t totalSamples) {
    if (trackIndex < 0 || trackIndex >= MAX_TRACKS) return false;
    // Save and set solo states: only the target track plays.
    for (int t = 0; t < MAX_TRACKS; t++) {
        savedSoloStates_[t] = channels_[t].isSolo();
        channels_[t].setSolo(t == trackIndex);
    }
    offlineRenderTrack_ = trackIndex;
    LOGI("Offline render for track %d", trackIndex);
    return startOfflineRender(outputPath, totalSamples);
}

void AudioEngine::stopOfflineRender() {
    if (!offlineRenderActive_.load(std::memory_order_relaxed)) return;

    offlineRenderActive_.store(false, std::memory_order_release);

    // Restore solo states if this was a track render
    if (offlineRenderTrack_ >= 0) {
        for (int t = 0; t < MAX_TRACKS; t++) {
            channels_[t].setSolo(savedSoloStates_[t]);
        }
        offlineRenderTrack_ = -1;
    }

    // Write captured buffer to WAV
    if (!offlineRenderBuffer_.empty() && !offlineRenderPath_.empty()) {
        int rate = static_cast<int>(sampleRate_);
        auto buffer = std::make_shared<SampleBuffer>(
            std::move(offlineRenderBuffer_), rate, 2);
        bool ok = WavWriter::write(*buffer, offlineRenderPath_.c_str());
        LOGI("Offline render %s: %d frames to %s",
             ok ? "succeeded" : "FAILED",
             buffer->getNumFrames(),
             offlineRenderPath_.c_str());
    } else {
        LOGE("Offline render: no data captured or no output path");
    }
    offlineRenderBuffer_.clear();
    offlineRenderPath_.clear();
}

bool AudioEngine::renderOfflineToWav(const std::string& outputPath, int trackIndex, int64_t totalSamples) {
    if (outputPath.empty() || totalSamples <= 0) return false;

    const bool prevLoopEnabled = transport_.isLoopEnabled();
    const int64_t prevLoopStart = transport_.getLoopStartTick();
    const int64_t prevLoopEnd = transport_.getLoopEndTick();

    if (trackIndex >= 0 && trackIndex < MAX_TRACKS) {
        for (int t = 0; t < MAX_TRACKS; ++t) {
            savedSoloStates_[t] = channels_[t].isSolo();
            channels_[t].setSolo(t == trackIndex);
        }
    }

    // Guardrail #3: flush active voices, effects, and queues before offline render
    panicAllAudio();
    eventQueue_.clear();
    midiEventQueue_.clear();
    if (synthInstrument_) {
        synthInstrument_->setPendingEffectsReset();
    }
    transport_.prepareOfflineRender();

    std::vector<float> pcm(static_cast<size_t>(totalSamples) * 2u, 0.0f);
    constexpr int kChunkFrames = 256;
    int64_t rendered = 0;
    while (rendered < totalSamples) {
        const int chunk = static_cast<int>(std::min<int64_t>(kChunkFrames, totalSamples - rendered));
        renderBlock(&pcm[static_cast<size_t>(rendered) * 2u], chunk, /*isOffline=*/true);
        rendered += chunk;
    }

    const int rate = static_cast<int>(sampleRate_ > 0.0 ? sampleRate_ : 48000.0);
    auto buffer = std::make_shared<SampleBuffer>(std::move(pcm), rate, 2);
    const bool ok = WavWriter::write(*buffer, outputPath.c_str());

    // Guardrail #3: leave engine in a clean stopped state before Oboe restarts
    panicAllAudio();
    eventQueue_.clear();
    midiEventQueue_.clear();
    transport_.restoreAfterOfflineRender(prevLoopEnabled, prevLoopStart, prevLoopEnd);
    if (trackIndex >= 0 && trackIndex < MAX_TRACKS) {
        for (int t = 0; t < MAX_TRACKS; ++t) {
            channels_[t].setSolo(savedSoloStates_[t]);
        }
    }
    return ok;
}

// ========== Perform FX ==========

void AudioEngine::triggerPerformFx(int type) {
    performFxTrigger_.store(type, std::memory_order_release);
}

// ========== Per-pad synth pool ==========

SynthInstrument* AudioEngine::getPadSynth(int padIndex) {
    if (padIndex < 0 || padIndex >= PAD_SYNTH_COUNT) return nullptr;
    if (auto* existing = getExistingPadSynth(padIndex)) return existing;

    std::lock_guard<std::mutex> lock(padSynthCreationMutex_);
    if (!synthForPad_[padIndex]) {
        synthForPad_[padIndex] = std::make_unique<SynthInstrument>();
        synthForPad_[padIndex]->init(sampleRate_);
        publishedPadSynths_[padIndex].store(synthForPad_[padIndex].get(), std::memory_order_release);
        LOGI("Created per-pad synth for pad %d", padIndex);
    }
    return synthForPad_[padIndex].get();
}

SynthInstrument* AudioEngine::getExistingPadSynth(int padIndex) const {
    if (padIndex < 0 || padIndex >= PAD_SYNTH_COUNT) return nullptr;
    return publishedPadSynths_[padIndex].load(std::memory_order_acquire);
}

void AudioEngine::applyPadSynthState(int padIndex, const SynthParams& params) {
    auto* synth = getPadSynth(padIndex);
    if (synth) {
        synth->setParams(params);
    }
}

void AudioEngine::readAndResetStereoPeaks(float* out34) {
    if (out34 == nullptr) return;
    for (int t = 0; t < MAX_TRACKS; t++) {
        channels_[t].readAndResetStereoPeaks(out34[2 * t], out34[2 * t + 1]);
    }
    out34[32] = masterPeakLeft_.exchange(0.0f, std::memory_order_acq_rel);
    out34[33] = masterPeakRight_.exchange(0.0f, std::memory_order_acq_rel);
}
