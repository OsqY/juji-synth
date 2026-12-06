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

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSetButtons(
    JNIEnv* /*env*/, jclass /*clazz*/, jint heldMask) {
    return static_cast<jboolean>(
        host().enqueueButtons(static_cast<uint32_t>(heldMask)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSetKeys(
    JNIEnv* /*env*/, jclass /*clazz*/, jint heldMask) {
    return static_cast<jboolean>(
        host().enqueueKeys(static_cast<uint32_t>(heldMask)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeTurnEncoder(
    JNIEnv* /*env*/, jclass /*clazz*/, jint role, jint steps) {
    return static_cast<jboolean>(
        host().enqueueEncoder(static_cast<int>(role), static_cast<int>(steps))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSetMaster(
    JNIEnv* /*env*/, jclass /*clazz*/, jint level) {
    return static_cast<jboolean>(host().enqueueMaster(static_cast<int>(level)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSetPlay(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean on) {
    return static_cast<jboolean>(host().enqueuePlay(on == JNI_TRUE) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSetClockSync(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean on) {
    return static_cast<jboolean>(host().enqueueClockExternal(on == JNI_TRUE) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeIsClockSyncEnabled(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jboolean>(host().isClockSyncEnabled() ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeGenerate(
    JNIEnv* /*env*/, jclass /*clazz*/, jint genre, jint seed, jint energy, jint form) {
    return static_cast<jboolean>(
        host().enqueueGenerate(
            static_cast<int>(genre),
            static_cast<int>(seed),
            static_cast<int>(energy),
            static_cast<int>(form))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSelectSong(
    JNIEnv* /*env*/, jclass /*clazz*/, jint song) {
    return static_cast<jboolean>(host().enqueueSelectSong(static_cast<int>(song)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSelectTrack(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel) {
    return static_cast<jboolean>(host().enqueueSelectTrack(static_cast<int>(channel)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeResetChannelDefault(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel) {
    return static_cast<jboolean>(host().enqueueResetChannelDefault(static_cast<int>(channel)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeChannelProgram(
    JNIEnv* /*env*/, jclass /*clazz*/, jint channel) {
    return static_cast<jint>(host().channelProgram(static_cast<int>(channel)));
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSelectedTrack(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jint>(host().selectedTrack());
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeGenreCount(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jint>(host().genreCount());
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeGenreName(
    JNIEnv* env, jclass /*clazz*/, jint index) {
    const std::string name = host().genreName(static_cast<int>(index));
    return name.empty() ? nullptr : env->NewStringUTF(name.c_str());
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSetScreenActive(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean active) {
    host().setScreenActive(active == JNI_TRUE);
}

JNIEXPORT jlong JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeCopyScreenArgb(
    JNIEnv* env, jclass /*clazz*/, jintArray outPixels, jlong lastGeneration) {
    if (outPixels == nullptr) return 0L;
    const jsize len = env->GetArrayLength(outPixels);
    if (len < JiantModuleHost::kScreenPixels) return 0L;

    static thread_local uint32_t scratch[JiantModuleHost::kScreenPixels];
    const uint32_t nextGen =
        host().copyScreenArgb(scratch, JiantModuleHost::kScreenPixels, static_cast<uint32_t>(lastGeneration));
    if (nextGen == 0u) return 0L;

    env->SetIntArrayRegion(
        outPixels,
        0,
        JiantModuleHost::kScreenPixels,
        reinterpret_cast<const jint*>(scratch));
    return static_cast<jlong>(nextGen);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeGetTelemetry(
    JNIEnv* env, jclass /*clazz*/, jintArray outInts) {
    if (outInts == nullptr) {
        return JNI_FALSE;
    }
    const jsize len = env->GetArrayLength(outInts);
    if (len < 5) {
        return JNI_FALSE;
    }
    const auto& h = host();
    const jint vals[6] = {
        static_cast<jint>(h.ledButtons()),
        static_cast<jint>(h.ledKeys()),
        static_cast<jint>(h.isPlaying() ? 1 : 0),
        static_cast<jint>(h.bpm()),
        static_cast<jint>(h.voicesSounding()),
        static_cast<jint>(h.selectedTrack()),
    };
    env->SetIntArrayRegion(outInts, 0, len >= 6 ? 6 : 5, vals);
    return JNI_TRUE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeSaveBinaryState(
    JNIEnv* env, jclass /*clazz*/) {
    std::vector<uint8_t> bytes;
    if (!host().saveBinaryState(bytes) || bytes.empty()) {
        return nullptr;
    }
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (arr == nullptr) return nullptr;
    env->SetByteArrayRegion(
        arr,
        0,
        static_cast<jsize>(bytes.size()),
        reinterpret_cast<const jbyte*>(bytes.data()));
    return arr;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeLoadBinaryState(
    JNIEnv* env, jclass /*clazz*/, jbyteArray data) {
    if (data == nullptr) return JNI_FALSE;
    const jsize len = env->GetArrayLength(data);
    if (len <= 0) return JNI_FALSE;
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(data, 0, len, reinterpret_cast<jbyte*>(buf.data()));
    return static_cast<jboolean>(host().loadBinaryState(buf.data(), buf.size()) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeStartResample(
    JNIEnv* /*env*/, jclass /*clazz*/, jint targetFrames) {
    return static_cast<jboolean>(host().startResample(static_cast<int>(targetFrames)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeStopResample(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    host().stopResample();
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeIsResampling(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jboolean>(host().isResampling() ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeResampleProgressFrames(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jint>(host().resampleProgressFrames());
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeResampleTargetFrames(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return static_cast<jint>(host().resampleTargetFrames());
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_jiant_JiantNativeBridge_nativeFinishResampleToWav(
    JNIEnv* env, jclass /*clazz*/, jstring path) {
    if (path == nullptr) return JNI_FALSE;
    const char* utf = env->GetStringUTFChars(path, nullptr);
    if (utf == nullptr) return JNI_FALSE;
    const std::string wavPath(utf);
    env->ReleaseStringUTFChars(path, utf);
    return static_cast<jboolean>(host().finishResampleToWav(wavPath) ? JNI_TRUE : JNI_FALSE);
}

}  // extern "C"
