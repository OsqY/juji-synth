#include "SynthEngine.h"
#include "SampleBuffer.h"
#include "SamplerInstrument.h"
#include "TimeStretchWorker.h"
#include "WavWriter.h"
#include <android/log.h>
#include <jni.h>
#include <mutex>

#define LOG_TAG "JujiDaw"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
JavaVM* g_jvm = nullptr;
jobject g_timeStretchListener = nullptr; // global ref
jclass g_timeStretchListenerClass = nullptr; // global ref
jmethodID g_onTimeStretchCompleteMid = nullptr;
std::mutex g_timeStretchMutex; // guards all above globals except g_jvm (set once)
}

SynthEngine& SynthEngine::getInstance() {
    static SynthEngine instance;
    return instance;
}

SynthEngine::SynthEngine() = default;

StartResult SynthEngine::tryOpenStream(bool lowLatency, bool exclusive) {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output);
    builder.setUsage(oboe::Usage::Media);
    builder.setContentType(oboe::ContentType::Music);
    builder.setPerformanceMode(lowLatency ? oboe::PerformanceMode::LowLatency : oboe::PerformanceMode::None);
    builder.setSharingMode(exclusive ? oboe::SharingMode::Exclusive : oboe::SharingMode::Shared);
    builder.setFormat(oboe::AudioFormat::Float);
    builder.setChannelCount(oboe::ChannelCount::Stereo);
    builder.setCallback(this);

    if (!exclusive) {
        // Shared mode: allow Oboe to convert sample rate/format if needed.
        builder.setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Best);
    }

    std::shared_ptr<oboe::AudioStream> stream;
    oboe::Result result = builder.openStream(stream);
    if (result != oboe::Result::OK) {
        std::string mode = (lowLatency ? "low-latency" : "shared") + std::string(" / ") + (exclusive ? "exclusive" : "shared");
        LOGE("Failed to open %s audio stream: %s", mode.c_str(), oboe::convertToText(result));
        return {false, std::string("Failed to open ") + mode + " stream: " + oboe::convertToText(result), 0, 0};
    }

    const bool isBluetooth = bluetoothOutput_.load(std::memory_order_acquire);
    const int32_t burst = std::max<int32_t>(stream->getFramesPerBurst(), 64);
    const int32_t capacity = stream->getBufferCapacityInFrames();
    if (capacity > 0) {
        const int32_t desiredBuffer =
            (isBluetooth || !lowLatency)
                ? std::max<int32_t>(burst * 4, 1024)
                : burst * 2;
        const int32_t minBuf = std::min<int32_t>(burst, capacity);
        stream->setBufferSizeInFrames(std::clamp(desiredBuffer, minBuf, capacity));
    }

    double actualSampleRate = stream->getSampleRate();
    engine_.setBluetoothOutput(isBluetooth);
    if (!engineInitialized_) {
        engine_.init(actualSampleRate);
        engineInitialized_ = true;
    } else {
        engine_.onSampleRateChanged(actualSampleRate);
    }
    LOGI("Audio engine initialized at %f Hz (%s/%s, bt=%d, burst=%d, buf=%d/%d)",
         actualSampleRate,
         lowLatency ? "low-latency" : "none",
         exclusive ? "exclusive" : "shared",
         isBluetooth ? 1 : 0,
         burst,
         stream->getBufferSizeInFrames(),
         capacity);

    result = stream->requestStart();
    if (result != oboe::Result::OK) {
        LOGE("Failed to start audio stream: %s", oboe::convertToText(result));
        stream->close();
        return {false, std::string("Failed to start stream: ") + oboe::convertToText(result), 0, 0};
    }

    stream_ = stream;
    isRunning_.store(true, std::memory_order_release);
    sampleRate_ = static_cast<int>(actualSampleRate);
    framesPerBurst_ = burst;
    lastError_.clear();
    LOGI("Audio engine started successfully (mode=%s/%s, burst=%d, buf=%d)",
         lowLatency ? "low-latency" : "none",
         exclusive ? "exclusive" : "shared",
         framesPerBurst_,
         stream->getBufferSizeInFrames());
    return {true, "", sampleRate_, framesPerBurst_};
}

StartResult SynthEngine::start() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (isRunning() && stream_) {
        LOGI("Engine already running");
        return {true, "", sampleRate_, framesPerBurst_};
    }

    // Clear any stale disconnected stream before reopening cleanly.
    if (stream_) {
        stream_->close();
        stream_.reset();
    }
    isRunning_.store(false, std::memory_order_release);

    const bool isBluetooth = bluetoothOutput_.load(std::memory_order_acquire);
    if (isBluetooth) {
        // Bluetooth A2DP/BLE routes encode audio asynchronously; give them PerformanceMode::None
        // with ample buffer headroom first to avoid burst-starved stutters.
        StartResult btResult = tryOpenStream(false, false);
        if (btResult.ok) return btResult;
    }

    // Primary: low-latency exclusive
    StartResult result = tryOpenStream(true, true);
    if (result.ok) return result;

    std::string primaryError = result.message;
    LOGI("Primary stream config failed, trying fallback: %s", primaryError.c_str());

    // Fallback 1: low-latency shared
    result = tryOpenStream(true, false);
    if (result.ok) return result;

    // Fallback 2: shared/none with conversion
    result = tryOpenStream(false, false);
    if (result.ok) return result;

    lastError_ = primaryError + "; fallback also failed";
    LOGE("All audio stream configurations failed");
    return {false, lastError_, 0, 0};
}

bool SynthEngine::stop() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    auto localStream = std::move(stream_);
    isRunning_.store(false, std::memory_order_release);
    if (!localStream) return true;

    oboe::Result result = localStream->requestStop();
    if (result != oboe::Result::OK && result != oboe::Result::ErrorClosed) {
        LOGE("Failed to stop audio stream: %s", oboe::convertToText(result));
    }

    result = localStream->close();
    if (result != oboe::Result::OK && result != oboe::Result::ErrorClosed) {
        LOGE("Failed to close audio stream: %s", oboe::convertToText(result));
    }

    LOGI("Audio engine stopped");
    return true;
}

oboe::DataCallbackResult SynthEngine::onAudioReady(
    oboe::AudioStream* stream,
    void* audioData,
    int32_t numFrames)
{
    auto* outputBuffer = static_cast<float*>(audioData);
    engine_.processAudio(outputBuffer, numFrames);
    return oboe::DataCallbackResult::Continue;
}

void SynthEngine::onErrorAfterClose(
    oboe::AudioStream* stream,
    oboe::Result error)
{
    LOGE("Audio stream error after close: %s", oboe::convertToText(error));
    isRunning_.store(false, std::memory_order_release);
}

// ========== JNI Bridge ==========

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStart(JNIEnv* env, jclass /*clazz*/) {
    return static_cast<jboolean>(SynthEngine::getInstance().start().ok);
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetLastError(JNIEnv* env, jclass /*clazz*/) {
    const std::string& err = SynthEngine::getInstance().getLastError();
    if (err.empty()) return nullptr;
    return env->NewStringUTF(err.c_str());
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetSampleRate(JNIEnv* env, jclass /*clazz*/) {
    return static_cast<jint>(SynthEngine::getInstance().getSampleRate());
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetFramesPerBurst(JNIEnv* env, jclass /*clazz*/) {
    return static_cast<jint>(SynthEngine::getInstance().getFramesPerBurst());
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStop(JNIEnv* env, jclass /*clazz*/) {
    return static_cast<jboolean>(SynthEngine::getInstance().stop());
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeIsRunning(JNIEnv* env, jclass /*clazz*/) {
    return static_cast<jboolean>(SynthEngine::getInstance().isRunning());
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetBluetoothOutput(JNIEnv* /*env*/, jclass /*clazz*/,
                                                            jboolean enabled) {
    SynthEngine::getInstance().setBluetoothOutput(enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeNoteOn(JNIEnv* env, jclass /*clazz*/,
                                                  jint note, jint velocity) {
    SynthEngine::getInstance().getAudioEngine().noteOn(note, velocity);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeNoteOff(JNIEnv* env, jclass /*clazz*/,
                                                   jint note) {
    SynthEngine::getInstance().getAudioEngine().noteOff(note);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativePanic(JNIEnv* env, jclass /*clazz*/) {
    auto& engine = SynthEngine::getInstance().getAudioEngine();
    engine.getEventQueue().push(jujidaw::ScheduledEvent::makeTransportReset(
        engine.getTransport().getCurrentSample(), false, false));
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetWaveform(JNIEnv* env, jclass /*clazz*/,
                                                       jfloatArray buffer) {
    if (buffer == nullptr) return;
    jsize size = env->GetArrayLength(buffer);
    if (size <= 0) return;
    jfloat* elements = env->GetFloatArrayElements(buffer, nullptr);
    if (elements == nullptr) return;
    SynthEngine::getInstance().getAudioEngine().getWaveform(elements, size);
    env->ReleaseFloatArrayElements(buffer, elements, 0);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeResetEffects(JNIEnv* env, jclass /*clazz*/) {
    SynthEngine::getInstance().getAudioEngine().setPendingEffectsReset();
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetParam(JNIEnv* env, jclass /*clazz*/,
                                                    jint paramId, jfloat value) {
    auto& engine = SynthEngine::getInstance().getAudioEngine();
    switch (paramId) {
        // Oscillators (0-9)
        case 0:  engine.setOsc1Level(value); break;
        case 1:  engine.setOsc2Level(value); break;
        case 2:  engine.setOsc1Waveform(static_cast<int>(value)); break;
        case 3:  engine.setOsc2Waveform(static_cast<int>(value)); break;
        case 4:  engine.setOscDetune(value); break;
        case 5:  engine.setSubOscLevel(value); break;
        case 6:  engine.setNoiseLevel(value); break;
        case 7:  engine.setOscMix(value); break;
        case 8:  engine.setOscSync(value > 0.5f); break;

        // Filter (10-19)
        case 10: engine.setFilterCutoff(value); break;
        case 11: engine.setFilterResonance(value); break;
        case 12: engine.setFilterMode(static_cast<int>(value)); break;
        case 13: engine.setFilterEnvAmount(value); break;

        // Amp Envelope (20-24)
        case 20: engine.setAmpAttack(value); break;
        case 21: engine.setAmpDecay(value); break;
        case 22: engine.setAmpSustain(value); break;
        case 23: engine.setAmpRelease(value); break;

        // Filter Envelope (25-29)
        case 25: engine.setFilterAttack(value); break;
        case 26: engine.setFilterDecay(value); break;
        case 27: engine.setFilterSustain(value); break;
        case 28: engine.setFilterRelease(value); break;

        // LFO1 (30-34)
        case 30: engine.setLfo1Rate(value); break;
        case 31: engine.setLfo1Depth(value); break;
        case 32: engine.setLfo1Waveform(static_cast<int>(value)); break;

        // LFO2 (35-39)
        case 35: engine.setLfo2Rate(value); break;
        case 36: engine.setLfo2Depth(value); break;
        case 37: engine.setLfo2Waveform(static_cast<int>(value)); break;

        // Effects (40-49)
        case 40: engine.setReverbMix(value); break;
        case 41: engine.setReverbDecay(value); break;
        case 42: engine.setDelayMix(value); break;
        case 43: engine.setDelayTime(value); break;
        case 44: engine.setDelayFeedback(value); break;
        case 45: engine.setDistortionDrive(value); break;
        case 46: engine.setDistortionMix(value); break;
        case 47: engine.setEffectsBypass(value > 0.5f); break;

        // Chorus (55-57)
        case 55: engine.setChorusRate(value); break;
        case 56: engine.setChorusDepth(value); break;
        case 57: engine.setChorusMix(value); break;

        // Master (50-52)
        case 50: engine.setMasterVolume(value); break;
        case 51: engine.setPitchBend(value); break;
        case 52: engine.setModWheel(value); break;

        // Sequencer (60-62)
        case 60: engine.setSequencerTempo(value); break;
        case 61: engine.setSequencerPlaying(value > 0.5f); break;
        case 62: engine.setSequencerLooping(value > 0.5f); break;
    }
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetSequencerStep(JNIEnv* env, jclass /*clazz*/) {
    return static_cast<jint>(SynthEngine::getInstance().getAudioEngine().getSequencerStep());
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetSequencerLooping(JNIEnv* env, jclass /*clazz*/) {
    return static_cast<jboolean>(SynthEngine::getInstance().getAudioEngine().getSequencerLooping());
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeApplySynthState(JNIEnv* env, jclass /*clazz*/,
                                                           jfloatArray values) {
    if (values == nullptr) return;
    jsize count = env->GetArrayLength(values);
    if (count != AudioEngine::SYNTH_PARAM_COUNT) {
        LOGE("nativeApplySynthState: expected %d params, got %d", AudioEngine::SYNTH_PARAM_COUNT, static_cast<int>(count));
        return;
    }
    jfloat* elements = env->GetFloatArrayElements(values, nullptr);
    if (elements == nullptr) return;
    SynthEngine::getInstance().getAudioEngine().setAllParamsFromArray(elements, count);
    env->ReleaseFloatArrayElements(values, elements, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetModulationRoute(JNIEnv* env, jclass /*clazz*/,
                                                              jint index, jint source,
                                                              jint destination, jfloat amount,
                                                              jboolean active) {
    ModulationRoute route;
    route.source = source;
    route.destination = destination;
    route.amount = amount;
    route.active = static_cast<bool>(active);
    SynthEngine::getInstance().getAudioEngine().setModulationRoute(index, route);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetSequencerSteps(JNIEnv* env, jclass /*clazz*/,
                                                              jintArray notes, jintArray velocities,
                                                              jfloatArray gates, jfloatArray automation) {
    if (notes == nullptr || velocities == nullptr || gates == nullptr || automation == nullptr) return;
    jsize count = env->GetArrayLength(notes);
    if (count != SEQUENCER_STEPS) return;
    if (env->GetArrayLength(velocities) != SEQUENCER_STEPS) return;
    if (env->GetArrayLength(gates) != SEQUENCER_STEPS) return;
    if (env->GetArrayLength(automation) != SEQUENCER_STEPS) return;

    jint* notesArr = env->GetIntArrayElements(notes, nullptr);
    jint* velArr = env->GetIntArrayElements(velocities, nullptr);
    jfloat* gateArr = env->GetFloatArrayElements(gates, nullptr);
    jfloat* autoArr = env->GetFloatArrayElements(automation, nullptr);

    if (notesArr == nullptr || velArr == nullptr || gateArr == nullptr || autoArr == nullptr) {
        if (notesArr != nullptr) env->ReleaseIntArrayElements(notes, notesArr, JNI_ABORT);
        if (velArr != nullptr) env->ReleaseIntArrayElements(velocities, velArr, JNI_ABORT);
        if (gateArr != nullptr) env->ReleaseFloatArrayElements(gates, gateArr, JNI_ABORT);
        if (autoArr != nullptr) env->ReleaseFloatArrayElements(automation, autoArr, JNI_ABORT);
        return;
    }

    std::array<SequencerStep, SEQUENCER_STEPS> steps;
    for (int i = 0; i < SEQUENCER_STEPS; i++) {
        steps[i].note = static_cast<int>(notesArr[i]);
        steps[i].velocity = static_cast<int>(velArr[i]);
        steps[i].gate = gateArr[i];
        steps[i].automation = autoArr[i];
    }

    env->ReleaseIntArrayElements(notes, notesArr, JNI_ABORT);
    env->ReleaseIntArrayElements(velocities, velArr, JNI_ABORT);
    env->ReleaseFloatArrayElements(gates, gateArr, JNI_ABORT);
    env->ReleaseFloatArrayElements(automation, autoArr, JNI_ABORT);

    SynthEngine::getInstance().getAudioEngine().setSequencerSteps(steps);
}

JNIEXPORT jfloat JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetParam(JNIEnv* env, jclass /*clazz*/,
                                                    jint paramId) {
    auto params = SynthEngine::getInstance().getAudioEngine().getCurrentParams();
    switch (paramId) {
        case 0:  return params.oscillators.osc1.level;
        case 1:  return params.oscillators.osc2.level;
        case 2:  return static_cast<jfloat>(params.oscillators.osc1.waveform);
        case 3:  return static_cast<jfloat>(params.oscillators.osc2.waveform);
        case 4:  return params.oscillators.osc1.detune;
        case 5:  return params.oscillators.subOscLevel;
        case 6:  return params.oscillators.noiseLevel;
        case 7:  return params.oscillators.oscMix;
        case 10: return params.filter.cutoff;
        case 11: return params.filter.resonance;
        case 12: return static_cast<jfloat>(params.filter.mode);
        case 13: return params.filter.envelopeAmount;
        case 20: return params.envelopes.attack;
        case 21: return params.envelopes.decay;
        case 22: return params.envelopes.sustain;
        case 23: return params.envelopes.release;
        case 25: return params.envelopes.filterAttack;
        case 26: return params.envelopes.filterDecay;
        case 27: return params.envelopes.filterSustain;
        case 28: return params.envelopes.filterRelease;
        case 30: return params.lfos.lfo1.rate;
        case 31: return params.lfos.lfo1.depth;
        case 32: return static_cast<jfloat>(params.lfos.lfo1.waveform);
        case 35: return params.lfos.lfo2.rate;
        case 36: return params.lfos.lfo2.depth;
        case 37: return static_cast<jfloat>(params.lfos.lfo2.waveform);
        case 40: return params.effects.reverb.mix;
        case 41: return params.effects.reverb.decay;
        case 42: return params.effects.delay.mix;
        case 43: return params.effects.delay.time;
        case 44: return params.effects.delay.feedback;
        case 45: return params.effects.distortion.drive;
        case 46: return params.effects.distortion.mix;
        case 55: return params.effects.chorus.rate;
        case 56: return params.effects.chorus.depth;
        case 57: return params.effects.chorus.mix;
        case 50: return params.master.volume;
        default: return 0.0f;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeLoadSampleToPad(JNIEnv* env, jclass /*clazz*/,
                                                          jstring path, jint padIndex) {
    if (path == nullptr) return JNI_FALSE;
    const char* cpath = env->GetStringUTFChars(path, nullptr);
    auto buffer = std::make_shared<SampleBuffer>();
    bool ok = buffer->loadFromWav(cpath);
    env->ReleaseStringUTFChars(path, cpath);
    if (ok) {
        SynthEngine::getInstance().getAudioEngine().getSampler().setPadBuffer(padIndex, std::move(buffer));
    }
    return static_cast<jboolean>(ok);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeReleasePad(JNIEnv* env, jclass /*clazz*/, jint padIndex) {
    SynthEngine::getInstance().getAudioEngine().getSampler().releasePad(padIndex);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeClearPad(JNIEnv* /*env*/, jclass /*clazz*/, jint padIndex) {
    SynthEngine::getInstance().getAudioEngine().getSampler().clearPad(padIndex);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetPadParam(JNIEnv* env, jclass /*clazz*/,
                                                      jint padIndex, jint paramId, jfloat value) {
    auto& sampler = SynthEngine::getInstance().getAudioEngine().getSampler();
    if (padIndex < 0 || padIndex >= NUM_PADS) return;
    auto& pad = sampler.getPad(padIndex);
    switch (paramId) {
        case 0: pad.pitch = value; break;
        case 1: pad.pan = value; break;
        case 2: pad.volume.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_release); break;
        case 3: pad.attack = value; break;
        case 4: pad.release = value; break;
        case 5: pad.filterCutoff = value; break;
        case 6: pad.filterResonance = value; break;
        case 7: pad.reverse = value > 0.5f; break;
        case 8: pad.loop = value > 0.5f; break;
        case 9: pad.oneShot = value > 0.5f; break;
        case 10: pad.useFilter = value > 0.5f; break;
        case 11: pad.synthMode.store(value > 0.5f, std::memory_order_release); break;
        case 12: pad.synthRootNote = static_cast<int>(value); break;
    }
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetSamplerBank(JNIEnv* env, jclass /*clazz*/, jint bank) {
    SynthEngine::getInstance().getAudioEngine().getSampler().setActiveBank(bank);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeTriggerPad(JNIEnv* env, jclass /*clazz*/,
                                                     jint padIndex, jint velocity) {
    auto& sampler = SynthEngine::getInstance().getAudioEngine().getSampler();
    // Kotlin callers use persistent global pad IDs (0..31). Applying the
    // active bank again made a Pad B selection point at the wrong slot.
    if (padIndex < 0 || padIndex >= NUM_PADS) return;
    sampler.triggerPad(padIndex, velocity);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeChopSample(JNIEnv* env, jclass /*clazz*/,
                                                     jint sourcePad, jint startPad, jint numSlices) {
    SynthEngine::getInstance().getAudioEngine().getSampler().chopSample(sourcePad, startPad, numSlices);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeTimeStretchPad(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint padIndex, jdouble tempoChangePercent,
                                                        jdouble pitchSemiTones, jdouble rateChangePercent) {
    // Backward-compatible: enqueue the job and return success. The result is
    // delivered to the listener installed via nativeSetTimeStretchListener.
    TimeStretchWorker::Job job;
    job.padIndex = padIndex;
    job.tempoChangePercent = tempoChangePercent;
    job.pitchSemiTones = pitchSemiTones;
    job.rateChangePercent = rateChangePercent;
    SynthEngine::getInstance().getAudioEngine().getTimeStretchWorker().enqueue(job);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStartRecording(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint sampleRate) {
    return SynthEngine::getInstance().getAudioEngine().getRecorder().start(sampleRate) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStopRecording(JNIEnv* /*env*/, jclass /*clazz*/) {
    SynthEngine::getInstance().getAudioEngine().getRecorder().stop();
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeIsRecording(JNIEnv* /*env*/, jclass /*clazz*/) {
    return SynthEngine::getInstance().getAudioEngine().getRecorder().isRecording() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeAssignRecordingToPad(JNIEnv* /*env*/, jclass /*clazz*/,
                                                               jint padIndex) {
    auto buffer = SynthEngine::getInstance().getAudioEngine().getRecorder().takeBuffer();
    if (!buffer || !buffer->isLoaded()) return JNI_FALSE;
    SynthEngine::getInstance().getAudioEngine().getSampler().setPadBuffer(padIndex, std::move(buffer));
    return JNI_TRUE;
}

namespace {

// Trampoline invoked from the worker thread. Attaches to JVM and calls the
// stored listener's onTimeStretchComplete method.
void TimeStretchCompletionTrampoline(void* /*env*/, void* /*userData*/,
                                      int padIndex, int success) {
    if (!g_jvm) return;

    JNIEnv* env = nullptr;
    jint status = g_jvm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    bool needsDetach = false;
    if (status == JNI_EDETACHED) {
        if (g_jvm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
            LOGE("Failed to attach worker thread to JVM");
            return;
        }
        needsDetach = true;
    }

    // Lock the mutex to safely read the listener globals while holding the
    // JNI env. g_jvm is safe to read without a lock because it is set once
    // in JNI_OnLoad and never changes.
    {
        std::lock_guard<std::mutex> lock(g_timeStretchMutex);
        if (env && g_timeStretchListener && g_onTimeStretchCompleteMid) {
            env->CallVoidMethod(g_timeStretchListener, g_onTimeStretchCompleteMid,
                                static_cast<jint>(padIndex), success ? JNI_TRUE : JNI_FALSE);
        }
    }

    if (needsDetach) {
        g_jvm->DetachCurrentThread();
    }
}

} // namespace

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeTimeStretchPadAsync(JNIEnv* /*env*/, jclass /*clazz*/,
                                                              jint padIndex, jdouble tempoChangePercent,
                                                              jdouble pitchSemiTones, jdouble rateChangePercent) {
    TimeStretchWorker::Job job;
    job.padIndex = padIndex;
    job.tempoChangePercent = tempoChangePercent;
    job.pitchSemiTones = pitchSemiTones;
    job.rateChangePercent = rateChangePercent;
    SynthEngine::getInstance().getAudioEngine().getTimeStretchWorker().enqueue(job);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeIsTimeStretching(JNIEnv* /*env*/, jclass /*clazz*/) {
    return SynthEngine::getInstance().getAudioEngine().getTimeStretchWorker().isBusy() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetTimeStretchListener(JNIEnv* env, jclass /*clazz*/,
                                                                  jobject listener) {
    // Lock to safely modify globals that are read by the worker thread in
    // TimeStretchCompletionTrampoline.
    std::lock_guard<std::mutex> lock(g_timeStretchMutex);

    // Clear any previous listener
    if (g_timeStretchListener) {
        env->DeleteGlobalRef(g_timeStretchListener);
        g_timeStretchListener = nullptr;
    }
    if (g_timeStretchListenerClass) {
        env->DeleteGlobalRef(g_timeStretchListenerClass);
        g_timeStretchListenerClass = nullptr;
    }
    g_onTimeStretchCompleteMid = nullptr;

    if (listener == nullptr) {
        SynthEngine::getInstance().getAudioEngine().getTimeStretchWorker()
            .setCompletionCallback(nullptr, nullptr);
        return;
    }

    g_timeStretchListener = env->NewGlobalRef(listener);
    g_timeStretchListenerClass = static_cast<jclass>(env->NewGlobalRef(
        env->GetObjectClass(listener)));
    g_onTimeStretchCompleteMid = env->GetMethodID(
        g_timeStretchListenerClass, "onTimeStretchComplete", "(IZ)V");
    if (!g_onTimeStretchCompleteMid) {
        LOGE("onTimeStretchComplete not found on listener");
        env->DeleteGlobalRef(g_timeStretchListener);
        env->DeleteGlobalRef(g_timeStretchListenerClass);
        g_timeStretchListener = nullptr;
        g_timeStretchListenerClass = nullptr;
        return;
    }

    SynthEngine::getInstance().getAudioEngine().getTimeStretchWorker()
        .setCompletionCallback(TimeStretchCompletionTrampoline, nullptr);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeWritePadToWav(JNIEnv* env, jclass /*clazz*/,
                                                        jint padIndex, jstring path) {
    if (path == nullptr) return JNI_FALSE;
    const char* cpath = env->GetStringUTFChars(path, nullptr);
    bool ok = false;
    auto& sampler = SynthEngine::getInstance().getAudioEngine().getSampler();
    if (padIndex >= 0 && padIndex < NUM_PADS) {
        const auto buf = sampler.getPadBuffer(padIndex);
        if (buf && buf->isLoaded()) {
            ok = WavWriter::write(*buf, cpath);
        }
    }
    env->ReleaseStringUTFChars(path, cpath);
    return ok ? JNI_TRUE : JNI_FALSE;
}

// ---- Transport and scheduled events ----

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeScheduleNoteOn(JNIEnv* /*env*/, jclass /*clazz*/,
                                                          jint trackIndex, jint note, jfloat velocity,
                                                          jlong targetSample) {
    if (trackIndex < 0 || trackIndex >= AudioEngine::MAX_TRACKS) return JNI_FALSE;
    auto event = jujidaw::ScheduledEvent::makeNoteOn(trackIndex, note, velocity,
                                                      static_cast<int64_t>(targetSample));
    return SynthEngine::getInstance().getAudioEngine().getEventQueue().push(event) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeScheduleNoteOff(JNIEnv* /*env*/, jclass /*clazz*/,
                                                           jint trackIndex, jint note,
                                                           jlong targetSample) {
    if (trackIndex < 0 || trackIndex >= AudioEngine::MAX_TRACKS) return JNI_FALSE;
    auto event = jujidaw::ScheduledEvent::makeNoteOff(trackIndex, note,
                                                       static_cast<int64_t>(targetSample));
    return SynthEngine::getInstance().getAudioEngine().getEventQueue().push(event) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSchedulePadTrigger(JNIEnv* /*env*/, jclass /*clazz*/,
                                                              jint trackIndex, jint padIndex,
                                                              jfloat velocity, jlong targetSample, jlong triggerId) {
    if (trackIndex < 0 || trackIndex >= AudioEngine::MAX_TRACKS) return JNI_FALSE;
    if (padIndex < 0 || padIndex >= NUM_PADS) return JNI_FALSE;
    auto event = jujidaw::ScheduledEvent::makePadTrigger(trackIndex, padIndex, velocity,
                                                          static_cast<int64_t>(targetSample),
                                                          static_cast<uint64_t>(triggerId));
    return SynthEngine::getInstance().getAudioEngine().getEventQueue().push(event) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeScheduleAutomation(JNIEnv* /*env*/, jclass /*clazz*/,
                                                              jint trackIndex, jint paramIndex,
                                                              jfloat value, jlong targetSample) {
    if (trackIndex < 0 || trackIndex >= AudioEngine::MAX_TRACKS) return JNI_FALSE;
    auto event = jujidaw::ScheduledEvent::makeAutomation(trackIndex, paramIndex, value,
                                                          static_cast<int64_t>(targetSample));
    return SynthEngine::getInstance().getAudioEngine().getEventQueue().push(event) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetAutomationWriteTouch(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                 jint trackIndex, jint paramIndex,
                                                                 jboolean active) {
    SynthEngine::getInstance().getAudioEngine().getTransport().setAutomationWriteTouch(
        trackIndex, paramIndex, active != JNI_FALSE);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeClearAutomationWriteTouches(JNIEnv* /*env*/, jclass /*clazz*/) {
    SynthEngine::getInstance().getAudioEngine().getTransport().clearAutomationWriteTouches();
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeClearScheduledEvents(JNIEnv* /*env*/, jclass /*clazz*/) {
    auto& engine = SynthEngine::getInstance().getAudioEngine();
    engine.getEventQueue().push(jujidaw::ScheduledEvent::makeTransportReset(
        engine.getTransport().getCurrentSample(),
        engine.getTransport().isPlaying(), engine.getTransport().isRecording()));
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeResetTransport(JNIEnv* /*env*/, jclass /*clazz*/,
                                                         jlong sample, jboolean playing,
                                                         jboolean recording) {
    auto& engine = SynthEngine::getInstance().getAudioEngine();
    engine.getEventQueue().push(jujidaw::ScheduledEvent::makeTransportReset(
        static_cast<int64_t>(sample), playing != JNI_FALSE, recording != JNI_FALSE));
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetTransport(JNIEnv* /*env*/, jclass /*clazz*/,
                                                       jboolean playing, jboolean recording,
                                                       jfloat tempoBpm) {
    auto event = jujidaw::ScheduledEvent::makeTransport(playing != JNI_FALSE,
                                                        recording != JNI_FALSE,
                                                        tempoBpm);
    SynthEngine::getInstance().getAudioEngine().getEventQueue().push(event);
}

JNIEXPORT jlong JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetPlayheadSample(JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jlong>(SynthEngine::getInstance().getAudioEngine().getTransport().getCurrentSample());
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetPlayheadSample(JNIEnv* /*env*/, jclass /*clazz*/,
                                                            jlong sample) {
    auto& engine = SynthEngine::getInstance().getAudioEngine();
    engine.getEventQueue().push(jujidaw::ScheduledEvent::makeTransportReset(
        static_cast<int64_t>(sample), false, false));
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSchedulePadRelease(JNIEnv* /*env*/, jclass /*clazz*/,
                                                              jint trackIndex, jint padIndex,
                                                              jlong targetSample, jlong triggerId) {
    if (trackIndex < 0 || trackIndex >= AudioEngine::MAX_TRACKS) return JNI_FALSE;
    if (padIndex < 0 || padIndex >= NUM_PADS) return JNI_FALSE;
    auto event = jujidaw::ScheduledEvent::makePadRelease(
        trackIndex, padIndex, static_cast<int64_t>(targetSample),
        static_cast<uint64_t>(triggerId));
    return SynthEngine::getInstance().getAudioEngine().getEventQueue().push(event)
        ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetLoop(JNIEnv* /*env*/, jclass /*clazz*/,
                                                  jboolean enabled, jlong startSample, jlong endSample) {
    SynthEngine::getInstance().getAudioEngine().getTransport().setLoop(
        enabled != JNI_FALSE,
        static_cast<int64_t>(startSample),
        static_cast<int64_t>(endSample));
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetSequencerEnabled(JNIEnv* /*env*/, jclass /*clazz*/,
                                                              jboolean enabled) {
    SynthEngine::getInstance().getAudioEngine().setSequencerEnabled(enabled != JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeLoadAudioClip(JNIEnv* env, jclass /*clazz*/,
                                                        jstring clipId, jstring path) {
    if (clipId == nullptr || path == nullptr) return JNI_FALSE;
    const char* cid = env->GetStringUTFChars(clipId, nullptr);
    const char* cpath = env->GetStringUTFChars(path, nullptr);
    if (cid == nullptr || cpath == nullptr) {
        if (cid != nullptr) env->ReleaseStringUTFChars(clipId, cid);
        if (cpath != nullptr) env->ReleaseStringUTFChars(path, cpath);
        return JNI_FALSE;
    }
    bool ok = SynthEngine::getInstance().getAudioEngine().loadAudioClip(cid, cpath);
    env->ReleaseStringUTFChars(clipId, cid);
    env->ReleaseStringUTFChars(path, cpath);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeUnloadAudioClip(JNIEnv* env, jclass /*clazz*/,
                                                          jstring clipId) {
    if (clipId == nullptr) return;
    const char* cid = env->GetStringUTFChars(clipId, nullptr);
    if (cid == nullptr) return;
    SynthEngine::getInstance().getAudioEngine().unloadAudioClip(cid);
    env->ReleaseStringUTFChars(clipId, cid);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStartAudioClip(JNIEnv* env, jclass /*clazz*/,
                                                         jstring clipId, jint trackIndex,
                                                         jint startOffsetInBuffer) {
    if (clipId == nullptr || trackIndex < 0) return JNI_FALSE;
    const char* cid = env->GetStringUTFChars(clipId, nullptr);
    if (cid == nullptr) return JNI_FALSE;
    bool ok = SynthEngine::getInstance().getAudioEngine().startAudioClip(
        cid, trackIndex, startOffsetInBuffer);
    env->ReleaseStringUTFChars(clipId, cid);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStopAudioClip(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint trackIndex) {
    SynthEngine::getInstance().getAudioEngine().stopAudioClip(trackIndex);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetPunchRange(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jboolean enabled, jlong inSample,
                                                        jlong outSample) {
    auto& recorder = SynthEngine::getInstance().getAudioEngine().getRecorder();
    recorder.setPunchEnabled(enabled != JNI_FALSE);
    recorder.setPunchRange(static_cast<int64_t>(inSample), static_cast<int64_t>(outSample));
}

// ========== Mixer control ==========

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetChannelFader(JNIEnv* /*env*/, jclass /*clazz*/,
                                                          jint trackIndex, jfloat db) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetFader;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.value = db;
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetChannelPan(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint trackIndex, jfloat pan) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetPan;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.value = pan;
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetChannelMute(JNIEnv* /*env*/, jclass /*clazz*/,
                                                         jint trackIndex, jboolean mute) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetMute;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.booleanValue = static_cast<bool>(mute);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetChannelSolo(JNIEnv* /*env*/, jclass /*clazz*/,
                                                         jint trackIndex, jboolean solo) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetSolo;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.booleanValue = static_cast<bool>(solo);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetChannelArm(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint trackIndex, jboolean arm) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetArm;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.booleanValue = static_cast<bool>(arm);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetSendLevel(JNIEnv* /*env*/, jclass /*clazz*/,
                                                       jint trackIndex, jint bus, jfloat level) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetSendLevel;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.slot = static_cast<uint8_t>(bus);
    cmd.value = level;
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetBusFader(JNIEnv* /*env*/, jclass /*clazz*/,
                                                      jint bus, jfloat db) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetBusFader;
    cmd.track = static_cast<uint8_t>(bus);
    cmd.value = db;
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetMasterFader(JNIEnv* /*env*/, jclass /*clazz*/,
                                                         jfloat db) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetMasterFader;
    cmd.value = db;
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeAddInsertEffect(JNIEnv* /*env*/, jclass /*clazz*/,
                                                          jint trackIndex, jint slot, jint type) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::AddInsertEffect;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.slot = static_cast<uint8_t>(slot);
    cmd.effectType = static_cast<EffectType>(type);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeRemoveInsertEffect(JNIEnv* /*env*/, jclass /*clazz*/,
                                                             jint trackIndex, jint slot) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::RemoveInsertEffect;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.slot = static_cast<uint8_t>(slot);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetInsertBypass(JNIEnv* /*env*/, jclass /*clazz*/,
                                                          jint trackIndex, jint slot, jboolean bypass) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetInsertBypass;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.slot = static_cast<uint8_t>(slot);
    cmd.booleanValue = static_cast<bool>(bypass);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetInsertParam(JNIEnv* /*env*/, jclass /*clazz*/,
                                                         jint trackIndex, jint slot, jint paramId, jfloat value) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetInsertParam;
    cmd.track = static_cast<uint8_t>(trackIndex);
    cmd.slot = static_cast<uint8_t>(slot);
    cmd.paramId = static_cast<uint8_t>(paramId);
    cmd.value = value;
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeAddBusInsertEffect(JNIEnv* /*env*/, jclass /*clazz*/,
                                                             jint busIndex, jint slot, jint type) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::AddBusInsertEffect;
    cmd.track = static_cast<uint8_t>(busIndex);
    cmd.slot = static_cast<uint8_t>(slot);
    cmd.effectType = static_cast<EffectType>(type);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeRemoveBusInsertEffect(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                jint busIndex, jint slot) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::RemoveBusInsertEffect;
    cmd.track = static_cast<uint8_t>(busIndex);
    cmd.slot = static_cast<uint8_t>(slot);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetBusInsertBypass(JNIEnv* /*env*/, jclass /*clazz*/,
                                                             jint busIndex, jint slot, jboolean bypass) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetBusInsertBypass;
    cmd.track = static_cast<uint8_t>(busIndex);
    cmd.slot = static_cast<uint8_t>(slot);
    cmd.booleanValue = static_cast<bool>(bypass);
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeSetBusInsertParam(JNIEnv* /*env*/, jclass /*clazz*/,
                                                            jint busIndex, jint slot, jint paramId,
                                                            jfloat value) {
    MixerCommand cmd;
    cmd.type = MixerCommandType::SetBusInsertParam;
    cmd.track = static_cast<uint8_t>(busIndex);
    cmd.slot = static_cast<uint8_t>(slot);
    cmd.paramId = static_cast<uint8_t>(paramId);
    cmd.value = value;
    SynthEngine::getInstance().getAudioEngine().pushMixerCommand(cmd);
}

JNIEXPORT jfloat JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetChannelLevel(JNIEnv* /*env*/, jclass /*clazz*/,
                                                          jint trackIndex) {
    auto& engine = SynthEngine::getInstance().getAudioEngine();
    if (trackIndex < 0 || trackIndex >= AudioEngine::MAX_TRACKS) return 0.0f;
    return engine.getChannel(trackIndex).getLevel();
}

// ========== Mixer state getters ==========

JNIEXPORT jfloat JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetChannelFaderDb(JNIEnv* /*env*/, jclass /*clazz*/,
                                                            jint trackIndex) {
    return SynthEngine::getInstance().getAudioEngine().getChannelFaderDb(trackIndex);
}

JNIEXPORT jfloat JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetChannelPan(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint trackIndex) {
    return SynthEngine::getInstance().getAudioEngine().getChannelPan(trackIndex);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeIsChannelMute(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint trackIndex) {
    return SynthEngine::getInstance().getAudioEngine().isChannelMute(trackIndex) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeIsChannelSolo(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint trackIndex) {
    return SynthEngine::getInstance().getAudioEngine().isChannelSolo(trackIndex) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeIsChannelArm(JNIEnv* /*env*/, jclass /*clazz*/,
                                                       jint trackIndex) {
    return SynthEngine::getInstance().getAudioEngine().isChannelArm(trackIndex) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jfloat JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetSendLevel(JNIEnv* /*env*/, jclass /*clazz*/,
                                                       jint trackIndex, jint bus) {
    return SynthEngine::getInstance().getAudioEngine().getSendLevel(trackIndex, bus);
}

JNIEXPORT jfloat JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetBusFaderDb(JNIEnv* /*env*/, jclass /*clazz*/,
                                                        jint bus) {
    return SynthEngine::getInstance().getAudioEngine().getBusFaderDb(bus);
}

JNIEXPORT jfloat JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetMasterFaderDb(JNIEnv* /*env*/, jclass /*clazz*/) {
    return SynthEngine::getInstance().getAudioEngine().getMasterFaderDb();
}

JNIEXPORT jfloat JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetMasterLevel(JNIEnv* /*env*/, jclass /*clazz*/) {
    return SynthEngine::getInstance().getAudioEngine().getMasterPeak();
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeGetStereoPeaks(JNIEnv* env, jclass /*clazz*/,
                                                        jfloatArray outArray) {
    if (outArray == nullptr || env->GetArrayLength(outArray) < 34) return;
    float peaks[34] = {};
    SynthEngine::getInstance().getAudioEngine().readAndResetStereoPeaks(peaks);
    env->SetFloatArrayRegion(outArray, 0, 34, peaks);
}

// ========== Offline render ==========

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStartOfflineRender(JNIEnv* env, jclass /*clazz*/,
                                                             jstring path, jlong durationSamples) {
    if (path == nullptr) return JNI_FALSE;
    const char* cpath = env->GetStringUTFChars(path, nullptr);
    std::string cppPath(cpath);
    env->ReleaseStringUTFChars(path, cpath);
    bool ok = SynthEngine::getInstance().getAudioEngine().startOfflineRender(cppPath, durationSamples);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStartOfflineRenderForTrack(JNIEnv* env, jclass /*clazz*/,
                                                                     jstring path, jint trackIndex,
                                                                     jlong durationSamples) {
    if (path == nullptr) return JNI_FALSE;
    const char* cpath = env->GetStringUTFChars(path, nullptr);
    std::string cppPath(cpath);
    env->ReleaseStringUTFChars(path, cpath);
    bool ok = SynthEngine::getInstance().getAudioEngine().startOfflineRenderForTrack(
        cppPath, trackIndex, durationSamples);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeStopOfflineRender(JNIEnv* /*env*/, jclass /*clazz*/) {
    SynthEngine::getInstance().getAudioEngine().stopOfflineRender();
}

// ========== Recording to WAV ==========

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeWriteRecordingToWav(JNIEnv* env, jclass /*clazz*/,
                                                              jstring path) {
    if (path == nullptr) return JNI_FALSE;
    const char* cpath = env->GetStringUTFChars(path, nullptr);
    std::string cppPath(cpath);
    env->ReleaseStringUTFChars(path, cpath);
    bool ok = SynthEngine::getInstance().getAudioEngine().getRecorder().writeToWav(cppPath);
    return ok ? JNI_TRUE : JNI_FALSE;
}

// ========== Perform FX ==========

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeTriggerPerformFx(JNIEnv* /*env*/, jclass /*clazz*/,
                                                           jint type) {
    SynthEngine::getInstance().getAudioEngine().triggerPerformFx(static_cast<int>(type));
}

// ========== Insert reorder ==========

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_SynthEngine_nativeReorderChannelInserts(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                jint trackIndex, jint fromSlot,
                                                                jint toSlot) {
    SynthEngine::getInstance().getAudioEngine().reorderChannelInserts(trackIndex, fromSlot, toSlot);
}

    // ========== Per-pad synth (multi-timbral) ==========
    
    JNIEXPORT jboolean JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeSynthNoteOn(JNIEnv* /*env*/, jclass /*clazz*/,
                                                           jint padIndex, jint note, jfloat velocity) {
        auto* synth = SynthEngine::getInstance().getAudioEngine().getPadSynth(padIndex);
        if (!synth) return JNI_FALSE;
        synth->noteOn(static_cast<int>(note), static_cast<int>(velocity * 127.0f + 0.5f));
        return JNI_TRUE;
    }

    JNIEXPORT jboolean JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeSynthNoteOff(JNIEnv* /*env*/, jclass /*clazz*/,
                                                           jint padIndex, jint note) {
        auto* synth = SynthEngine::getInstance().getAudioEngine().getPadSynth(padIndex);
        if (!synth) return JNI_FALSE;
        synth->noteOff(static_cast<int>(note));
        return JNI_TRUE;
    }
    
    JNIEXPORT jboolean JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeSetPadSynthParam(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                jint padIndex, jint paramIndex,
                                                                jfloat value) {
        auto* synth = SynthEngine::getInstance().getAudioEngine().getPadSynth(padIndex);
        if (!synth) return JNI_FALSE;
        switch (paramIndex) {
            case 0:  synth->setOsc1Level(value); break;
            case 1:  synth->setOsc2Level(value); break;
            case 2:  synth->setOsc1Waveform(static_cast<int>(value)); break;
            case 3:  synth->setOsc2Waveform(static_cast<int>(value)); break;
            case 4:  synth->setOscDetune(value); break;
            case 5:  synth->setSubOscLevel(value); break;
            case 6:  synth->setNoiseLevel(value); break;
            case 7:  synth->setOscMix(value); break;
            case 8:  synth->setOscSync(value > 0.5f); break;
            case 10: synth->setFilterCutoff(value); break;
            case 11: synth->setFilterResonance(value); break;
            case 12: synth->setFilterMode(static_cast<int>(value)); break;
            case 13: synth->setFilterEnvAmount(value); break;
            case 20: synth->setAmpAttack(value); break;
            case 21: synth->setAmpDecay(value); break;
            case 22: synth->setAmpSustain(value); break;
            case 23: synth->setAmpRelease(value); break;
            case 25: synth->setFilterAttack(value); break;
            case 26: synth->setFilterDecay(value); break;
            case 27: synth->setFilterSustain(value); break;
            case 28: synth->setFilterRelease(value); break;
            case 30: synth->setLfo1Rate(value); break;
            case 31: synth->setLfo1Depth(value); break;
            case 32: synth->setLfo1Waveform(static_cast<int>(value)); break;
            case 35: synth->setLfo2Rate(value); break;
            case 36: synth->setLfo2Depth(value); break;
            case 37: synth->setLfo2Waveform(static_cast<int>(value)); break;
            case 40: synth->setReverbMix(value); break;
            case 41: synth->setReverbDecay(value); break;
            case 42: synth->setDelayMix(value); break;
            case 43: synth->setDelayTime(value); break;
            case 44: synth->setDelayFeedback(value); break;
            case 45: synth->setDistortionDrive(value); break;
            case 46: synth->setDistortionMix(value); break;
            case 47: synth->setEffectsBypass(value > 0.5f); break;
            case 50: synth->setMasterVolume(value); break;
            case 51: synth->setPitchBend(value); break;
            case 52: synth->setModWheel(value); break;
            case 55: synth->setChorusRate(value); break;
            case 56: synth->setChorusDepth(value); break;
            case 57: synth->setChorusMix(value); break;
        }
        return JNI_TRUE;
    }
    
    JNIEXPORT jfloat JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeGetPadSynthParam(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                jint padIndex, jint paramIndex) {
        auto* synth = SynthEngine::getInstance().getAudioEngine().getPadSynth(padIndex);
        if (!synth) return 0.0f;
        return synth->getParamByIndex(static_cast<int>(paramIndex));
    }
    
    JNIEXPORT void JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeApplyPadSynthState(JNIEnv* env, jclass /*clazz*/,
                                                                  jint padIndex, jfloatArray values) {
        if (values == nullptr) return;
        int count = env->GetArrayLength(values);
        if (count != SynthInstrument::SYNTH_PARAM_COUNT) return;
        jfloat* elems = env->GetFloatArrayElements(values, nullptr);
        auto* synth = SynthEngine::getInstance().getAudioEngine().getPadSynth(padIndex);
        if (synth) {
            synth->setAllParamsFromArray(elems, count);
        }
        env->ReleaseFloatArrayElements(values, elems, JNI_ABORT);
    }
    
    JNIEXPORT void JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeSetPadSynthEnabled(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                  jint padIndex, jboolean enabled) {
        // Eagerly create the synth instance so it's ready when triggered.
        if (enabled) {
            SynthEngine::getInstance().getAudioEngine().getPadSynth(padIndex);
        } else if (auto* synth = SynthEngine::getInstance().getAudioEngine().getExistingPadSynth(padIndex)) {
            // A pad changes between mutually-exclusive sample and synth modes.
            // Stop voices on the audio thread without discarding stored state,
            // so re-enabling the pad restores its own previous sound.
            synth->requestPanic();
        }
    }

    JNIEXPORT void JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeSetPadFeluccaPart(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                 jint padIndex, jint partIndex) {
        SynthEngine::getInstance().getAudioEngine().getSampler().setPadFeluccaPart(padIndex, partIndex);
    }

    // ========== Native AMidi & Authoritative Transport ==========

    JNIEXPORT jboolean JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeAttachMidiDevice(JNIEnv* env, jclass /*clazz*/,
                                                              jint deviceId, jobject midiDevice,
                                                              jintArray portNumbers) {
#if defined(__ANDROID__) && __ANDROID_API__ >= 29
        if (midiDevice == nullptr || portNumbers == nullptr) return JNI_FALSE;
        jsize count = env->GetArrayLength(portNumbers);
        if (count <= 0) return JNI_FALSE;
        std::vector<int32_t> ports(static_cast<size_t>(count));
        env->GetIntArrayRegion(portNumbers, 0, count, reinterpret_cast<jint*>(ports.data()));
        bool ok = SynthEngine::getInstance().getAudioEngine().getNativeMidiInput().attachDevice(
            env, deviceId, midiDevice, ports.data(), count);
        return ok ? JNI_TRUE : JNI_FALSE;
#else
        return JNI_FALSE;
#endif
    }

    JNIEXPORT void JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeDetachMidiDevice(JNIEnv* /*env*/, jclass /*clazz*/,
                                                              jint deviceId) {
        SynthEngine::getInstance().getAudioEngine().getNativeMidiInput().detachDevice(deviceId);
    }

    JNIEXPORT void JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeSyncMidiRouting(JNIEnv* env, jclass /*clazz*/,
                                                             jint noteTargetKind, jint activeTrack,
                                                             jint activePad, jstring activeModuleId,
                                                             jboolean learnActive, jintArray mappingInts,
                                                             jfloatArray mappingFloats) {
        auto& engine = SynthEngine::getInstance().getAudioEngine();
        jujidaw::midi::NativeMidiRoutingSnapshot snap{};
        snap.noteTargetKind = static_cast<uint8_t>(noteTargetKind);
        snap.activeTrack = static_cast<int8_t>(activeTrack);
        snap.activePadIndex = static_cast<int8_t>(activePad);
        snap.learnModeActive = learnActive ? 1u : 0u;
        if (activeModuleId != nullptr) {
            const char* modStr = env->GetStringUTFChars(activeModuleId, nullptr);
            if (modStr != nullptr) {
                snap.activeModuleIndex = static_cast<int8_t>(engine.findFm1ModuleIndex(modStr));
                env->ReleaseStringUTFChars(activeModuleId, modStr);
            }
        }
        if (mappingInts != nullptr && mappingFloats != nullptr) {
            const jsize intLen = env->GetArrayLength(mappingInts);
            const jsize floatLen = env->GetArrayLength(mappingFloats);
            const int count = std::min<int>(
                std::min<int>(intLen / 7, floatLen / 2),
                static_cast<int>(jujidaw::midi::NativeMidiRoutingSnapshot::kMaxMappings));
            if (count > 0) {
                std::vector<jint> ints(static_cast<size_t>(count) * 7u);
                std::vector<jfloat> floats(static_cast<size_t>(count) * 2u);
                env->GetIntArrayRegion(mappingInts, 0, count * 7, ints.data());
                env->GetFloatArrayRegion(mappingFloats, 0, count * 2, floats.data());
                snap.mappingCount = static_cast<uint16_t>(count);
                for (int i = 0; i < count; ++i) {
                    auto& e = snap.mappings[i];
                    const int base = i * 7;
                    e.inputKind = static_cast<uint8_t>(ints[base + 0]);
                    e.channel = static_cast<int8_t>(ints[base + 1]);
                    e.ccOrNote = static_cast<uint8_t>(ints[base + 2]);
                    e.targetKind = static_cast<uint8_t>(ints[base + 3]);
                    e.targetTrackOrModule = static_cast<int16_t>(ints[base + 4]);
                    e.targetParamOrBit = static_cast<int16_t>(ints[base + 5]);
                    e.flags = static_cast<uint8_t>(ints[base + 6]);
                    e.minVal = floats[i * 2];
                    e.maxVal = floats[i * 2 + 1];
                }
            }
        }
        engine.getMidiRouter().updateRoutingSnapshot(snap);
    }

    JNIEXPORT jint JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativePollMidiTelemetry(JNIEnv* env, jclass /*clazz*/,
                                                               jintArray outInts, jbyteArray outSysExBytes,
                                                               jint maxEvents) {
        if (outInts == nullptr || maxEvents <= 0) return 0;
        auto& ring = SynthEngine::getInstance().getAudioEngine().getMidiTelemetry();
        const int cap = std::min<int>(maxEvents, env->GetArrayLength(outInts) / 8);
        if (cap <= 0) return 0;

        std::vector<jint> ints(static_cast<size_t>(cap) * 8u, 0);
        int count = 0;
        jujidaw::midi::MidiTelemetryEvent ev;
        while (count < cap && ring.pop(ev)) {
            const int base = count * 8;
            ints[base + 0] = static_cast<jint>(ev.kind);
            ints[base + 1] = static_cast<jint>(ev.channel);
            ints[base + 2] = static_cast<jint>(ev.data1);
            ints[base + 3] = static_cast<jint>(ev.data2);
            ints[base + 4] = static_cast<jint>(ev.pitchBend14);
            ints[base + 5] = static_cast<jint>(ev.handledNatively);
            ints[base + 6] = static_cast<jint>(ev.sysExLen);
            ints[base + 7] = static_cast<jint>(ev.status);
            if (outSysExBytes != nullptr && ev.sysExLen > 0) {
                const jsize byteCap = env->GetArrayLength(outSysExBytes);
                const jsize dstOff = count * 32;
                if (dstOff + 32 <= byteCap) {
                    env->SetByteArrayRegion(
                        outSysExBytes, dstOff, ev.sysExLen, reinterpret_cast<const jbyte*>(ev.sysEx));
                }
            }
            ++count;
        }
        if (count > 0) {
            env->SetIntArrayRegion(outInts, 0, count * 8, ints.data());
        }
        return count;
    }

    JNIEXPORT void JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeLoadArrangementSchedule(
        JNIEnv* env, jclass /*clazz*/,
        jlongArray ticks, jintArray kinds, jintArray tracks, jintArray data1s,
        jfloatArray values, jlongArray triggerIds, jintArray audioOffsets,
        jlong patternLoopLengthTicks, jint generation) {
        auto& transport = SynthEngine::getInstance().getAudioEngine().getTransport();
        jujidaw::ArrangementSchedule sched{};
        sched.generation = static_cast<uint32_t>(generation);
        sched.patternLoopLengthTicks = patternLoopLengthTicks;

        if (ticks != nullptr && kinds != nullptr && tracks != nullptr && data1s != nullptr &&
            values != nullptr && triggerIds != nullptr && audioOffsets != nullptr) {
            const jsize n = std::min<jsize>(
                env->GetArrayLength(ticks),
                static_cast<jsize>(jujidaw::ArrangementSchedule::kMaxEvents));
            if (n > 0) {
                std::vector<jlong> t(n), trig(n);
                std::vector<jint> k(n), tr(n), d1(n), ao(n);
                std::vector<jfloat> v(n);
                env->GetLongArrayRegion(ticks, 0, n, t.data());
                env->GetIntArrayRegion(kinds, 0, n, k.data());
                env->GetIntArrayRegion(tracks, 0, n, tr.data());
                env->GetIntArrayRegion(data1s, 0, n, d1.data());
                env->GetFloatArrayRegion(values, 0, n, v.data());
                env->GetLongArrayRegion(triggerIds, 0, n, trig.data());
                env->GetIntArrayRegion(audioOffsets, 0, n, ao.data());
                sched.count = static_cast<size_t>(n);
                for (jsize i = 0; i < n; ++i) {
                    auto& ev = sched.events[i];
                    ev.tick = t[i];
                    ev.kind = static_cast<jujidaw::ScheduleEventKind>(k[i]);
                    ev.trackIndex = static_cast<uint8_t>(tr[i]);
                    ev.data1 = static_cast<int16_t>(d1[i]);
                    ev.value = v[i];
                    ev.triggerId = static_cast<uint64_t>(trig[i]);
                    ev.audioOffsetSamples = ao[i];
                }
            }
        }
        transport.loadArrangementSchedule(sched);
    }

    JNIEXPORT jint JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeGetAudioClipSlot(JNIEnv* env, jclass /*clazz*/, jstring clipId) {
        if (clipId == nullptr) return -1;
        const char* id = env->GetStringUTFChars(clipId, nullptr);
        if (id == nullptr) return -1;
        int slot = SynthEngine::getInstance().getAudioEngine().getAudioClipSlot(id);
        env->ReleaseStringUTFChars(clipId, id);
        return slot;
    }

    JNIEXPORT void JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeSetLoopTicks(JNIEnv* /*env*/, jclass /*clazz*/,
                                                          jboolean enabled, jlong startTick, jlong endTick) {
        SynthEngine::getInstance().getAudioEngine().getTransport().setLoopTicks(
            enabled != JNI_FALSE, startTick, endTick);
    }

    JNIEXPORT void JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeGetTransportSnapshot(JNIEnv* env, jclass /*clazz*/,
                                                                  jlongArray outLongs, jfloatArray outFloats) {
        auto snap = SynthEngine::getInstance().getAudioEngine().getTransport().getSnapshot();
        if (outLongs != nullptr && env->GetArrayLength(outLongs) >= 5) {
            jlong longs[5] = {
                snap.currentSample,
                snap.currentTick,
                snap.playing ? 1L : 0L,
                snap.recording ? 1L : 0L,
                snap.loopEnabled ? 1L : 0L,
            };
            env->SetLongArrayRegion(outLongs, 0, 5, longs);
        }
        if (outFloats != nullptr && env->GetArrayLength(outFloats) >= 1) {
            jfloat floats[1] = { snap.tempoBpm };
            env->SetFloatArrayRegion(outFloats, 0, 1, floats);
        }
    }

    JNIEXPORT jboolean JNICALL
    Java_com_jujidaw_audio_SynthEngine_nativeRenderOfflineToWav(JNIEnv* env, jclass /*clazz*/,
                                                                jstring outputPath, jint trackIndex,
                                                                jlong totalSamples) {
        if (outputPath == nullptr || totalSamples <= 0) return JNI_FALSE;
        const char* path = env->GetStringUTFChars(outputPath, nullptr);
        if (path == nullptr) return JNI_FALSE;
        bool ok = SynthEngine::getInstance().getAudioEngine().renderOfflineToWav(path, trackIndex, totalSamples);
        env->ReleaseStringUTFChars(outputPath, path);
        return ok ? JNI_TRUE : JNI_FALSE;
    }
    
    } // extern "C"

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
    g_jvm = vm;
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }
    return JNI_VERSION_1_6;
}
