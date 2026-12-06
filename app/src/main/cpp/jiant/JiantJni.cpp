#include "../SynthEngine.h"
#include "JiantModuleHost.h"

#include <jni.h>
#include <cstdint>
#include <string>

namespace {

using jujidaw::jiant::JiantModuleHost;

JiantModuleHost& host() {
    return SynthEngine::getInstance().getAudioEngine().getJiant();
}

jstring toJString(JNIEnv* env, const char* text) {
    return text != nullptr ? env->NewStringUTF(text) : nullptr;
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeIsBooted(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jboolean>(host().isBooted() ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeVersion(
    JNIEnv* env, jclass /*clazz*/) {
    return toJString(env, host().firmwareVersion());
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativePresetCount(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jint>(host().presetCount());
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativePresetName(
    JNIEnv* env, jclass /*clazz*/, jint index) {
    const std::string name = host().presetName(static_cast<int>(index));
    return name.empty() ? nullptr : env->NewStringUTF(name.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativePresetEngineName(
    JNIEnv* env, jclass /*clazz*/, jint index) {
    const std::string engine = host().presetEngineName(static_cast<int>(index));
    return engine.empty() ? nullptr : env->NewStringUTF(engine.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeAttachTrack(
    JNIEnv* /*env*/, jclass /*clazz*/, jint trackIndex, jint channel) {
    const int t = static_cast<int>(trackIndex);
    const int ch = static_cast<int>(channel);
    const bool attached = host().attachTrack(t, ch);
    if (attached) {
        SynthEngine::getInstance().getAudioEngine().ensureTrackActive(t);
    }
    return static_cast<jboolean>(attached ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeDetachTrack(
    JNIEnv* /*env*/, jclass /*clazz*/, jint trackIndex) {
    host().detachTrack(static_cast<int>(trackIndex));
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeNoteOn(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel, jint note, jint velocity) {
    return static_cast<jboolean>(
        host().enqueueNoteOn(static_cast<int>(channel), static_cast<int>(note), static_cast<int>(velocity))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeNoteOff(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel, jint note) {
    return static_cast<jboolean>(
        host().enqueueNoteOff(static_cast<int>(channel), static_cast<int>(note)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeControlChange(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel, jint ccNumber, jint value7Bit) {
    return static_cast<jboolean>(
        host().enqueueControlChange(
            static_cast<int>(channel), static_cast<int>(ccNumber), static_cast<int>(value7Bit))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativePitchBend(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel, jfloat value) {
    return static_cast<jboolean>(
        host().enqueuePitchBend(static_cast<int>(channel), static_cast<float>(value)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeProgramChange(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel, jint program) {
    return static_cast<jboolean>(
        host().enqueueProgramChange(static_cast<int>(channel), static_cast<int>(program)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeAllNotesOff(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel) {
    return static_cast<jboolean>(
        host().enqueueChannelAllNotesOff(static_cast<int>(channel)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativePanicAll(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    host().requestPanic();
}

}  // extern "C"
