#include "SynthEngine.h"
#include "felucca/FeluccaSynthHost.h"

#include <jni.h>
#include <cstdint>

namespace {

using jujidaw::felucca::FeluccaSynthHost;

FeluccaSynthHost& host() {
    return SynthEngine::getInstance().getAudioEngine().getFelucca();
}

jstring toJString(JNIEnv* env, const char* text) {
    return text != nullptr ? env->NewStringUTF(text) : nullptr;
}

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeEngineCount(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jint>(FeluccaSynthHost::engineCount());
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeEngineName(
    JNIEnv* env, jclass /*clazz*/, jint engine) {
    return toJString(env, FeluccaSynthHost::engineName(static_cast<int32_t>(engine)));
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeEnginePageTitle(
    JNIEnv* env, jclass /*clazz*/, jint engine, jint page) {
    return toJString(
        env, FeluccaSynthHost::enginePageTitle(static_cast<int32_t>(engine), static_cast<int32_t>(page)));
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeEngineHomeKnob(
    JNIEnv* /*env*/, jclass /*clazz*/, jint engine, jint slot) {
    return static_cast<jint>(
        FeluccaSynthHost::engineHomeKnob(static_cast<int32_t>(engine), static_cast<int32_t>(slot)));
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeEnginePresetCount(
    JNIEnv* /*env*/, jclass /*clazz*/, jint engine) {
    return static_cast<jint>(FeluccaSynthHost::enginePresetCount(static_cast<int32_t>(engine)));
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeEnginePresetName(
    JNIEnv* env, jclass /*clazz*/, jint engine, jint preset) {
    return toJString(
        env, FeluccaSynthHost::enginePresetName(static_cast<int32_t>(engine), static_cast<int32_t>(preset)));
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeEnginePresetFx(
    JNIEnv* /*env*/, jclass /*clazz*/, jint engine, jint preset, jint slot) {
    return static_cast<jint>(FeluccaSynthHost::enginePresetFx(
        static_cast<int32_t>(engine), static_cast<int32_t>(preset), static_cast<int32_t>(slot)));
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeParamLabel(
    JNIEnv* env, jclass /*clazz*/, jint engine, jint paramId) {
    return toJString(
        env, FeluccaSynthHost::paramLabel(static_cast<int32_t>(engine), static_cast<int32_t>(paramId)));
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeParamFmt(
    JNIEnv* /*env*/, jclass /*clazz*/, jint engine, jint paramId) {
    return static_cast<jint>(
        FeluccaSynthHost::paramFmt(static_cast<int32_t>(engine), static_cast<int32_t>(paramId)));
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeParamEnumName(
    JNIEnv* env, jclass /*clazz*/, jint engine, jint paramId, jint index) {
    return toJString(env, FeluccaSynthHost::paramEnumName(
                              static_cast<int32_t>(engine),
                              static_cast<int32_t>(paramId),
                              static_cast<int32_t>(index)));
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeParamUnit(
    JNIEnv* env, jclass /*clazz*/, jint engine, jint paramId) {
    return toJString(
        env, FeluccaSynthHost::paramUnit(static_cast<int32_t>(engine), static_cast<int32_t>(paramId)));
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeParamMin(
    JNIEnv* /*env*/, jclass /*clazz*/, jint engine, jint paramId) {
    return static_cast<jint>(
        FeluccaSynthHost::paramMin(static_cast<int32_t>(engine), static_cast<int32_t>(paramId)));
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeParamMax(
    JNIEnv* /*env*/, jclass /*clazz*/, jint engine, jint paramId) {
    return static_cast<jint>(
        FeluccaSynthHost::paramMax(static_cast<int32_t>(engine), static_cast<int32_t>(paramId)));
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeParamDef(
    JNIEnv* /*env*/, jclass /*clazz*/, jint engine, jint paramId) {
    return static_cast<jint>(
        FeluccaSynthHost::paramDef(static_cast<int32_t>(engine), static_cast<int32_t>(paramId)));
}

JNIEXPORT jlong JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeAcquirePart(
    JNIEnv* /*env*/, jclass /*clazz*/, jint trackIndex) {
    const uint64_t handle = host().acquirePart(static_cast<int>(trackIndex));
    if (handle != 0u) {
        SynthEngine::getInstance().getAudioEngine().ensureTrackActive(static_cast<int>(trackIndex));
    }
    return static_cast<jlong>(handle);
}

JNIEXPORT jlong JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeAcquireDetachedPart(
    JNIEnv* /*env*/, jclass /*clazz*/, jint trackIndex) {
    const uint64_t handle = host().acquireDetachedPart(static_cast<int>(trackIndex));
    if (handle != 0u) {
        SynthEngine::getInstance().getAudioEngine().ensureTrackActive(static_cast<int>(trackIndex));
    }
    return static_cast<jlong>(handle);
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativePartIndexForHandle(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    return static_cast<jint>(host().partIndexForHandle(static_cast<uint64_t>(handle)));
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeReleasePart(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    host().releasePart(static_cast<uint64_t>(handle));
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeBindTrack(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint trackIndex) {
    // Activate the destination track before pushing BindTrack so an already-sounding
    // part moved to a higher track index never misses its first audio buffer.
    SynthEngine::getInstance().getAudioEngine().ensureTrackActive(static_cast<int>(trackIndex));
    const bool ok = host().bindTrack(static_cast<uint64_t>(handle), static_cast<int>(trackIndex));
    return static_cast<jboolean>(ok ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeSelectEngine(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint engineId) {
    return static_cast<jboolean>(
        host().selectEngine(static_cast<uint64_t>(handle), static_cast<int>(engineId)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeLoadPreset(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint presetIndex) {
    return static_cast<jboolean>(
        host().loadPreset(static_cast<uint64_t>(handle), static_cast<int>(presetIndex)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeSetParam(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint paramId, jfloat normalized) {
    return static_cast<jboolean>(
        host().setParam(static_cast<uint64_t>(handle), static_cast<int>(paramId), static_cast<float>(normalized))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeSetPartOutputGain(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jfloat gain) {
    return static_cast<jboolean>(
        host().setPartOutputGain(static_cast<uint64_t>(handle), static_cast<float>(gain))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeNoteOn(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint note, jint velocity) {
    return static_cast<jboolean>(
        host().noteOn(static_cast<uint64_t>(handle), static_cast<int>(note), static_cast<int>(velocity))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeNoteOff(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint note) {
    return static_cast<jboolean>(
        host().noteOff(static_cast<uint64_t>(handle), static_cast<int>(note)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeAllNotesOff(
    JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jboolean hard) {
    return static_cast<jboolean>(
        host().allNotesOff(static_cast<uint64_t>(handle), hard == JNI_TRUE) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jdouble JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeGetSampleRate(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jdouble>(host().getSampleRate());
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeGetBankSampleRate(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jint>(host().getBankSampleRate());
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeIsResampling(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jboolean>(host().isResampling() ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jlong JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeGetDroppedEventCount(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jlong>(host().getDroppedEventCount());
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_felucca_FeluccaNativeBridge_nativeGetActivePartCount(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jint>(host().getActivePartCount());
}

}  // extern "C"
