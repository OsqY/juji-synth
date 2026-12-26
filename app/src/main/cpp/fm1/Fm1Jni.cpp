#include "../SynthEngine.h"
#include "Fm1ModuleHost.h"
#include "Fm1WavStream.h"

#include <jni.h>
#include <cstdint>
#include <string>
#include <vector>

namespace {

using jujidaw::fm1::Fm1ModuleHost;

std::string jstringToStdString(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* utf = env->GetStringUTFChars(value, nullptr);
    if (utf == nullptr) return {};
    std::string out(utf);
    env->ReleaseStringUTFChars(value, utf);
    return out;
}

Fm1ModuleHost* findHost(JNIEnv* env, jstring moduleId) {
    const std::string id = jstringToStdString(env, moduleId);
    if (id.empty()) return nullptr;
    return SynthEngine::getInstance().getAudioEngine().findFm1Module(id.c_str());
}

jstring toJString(JNIEnv* env, const char* text) {
    return text != nullptr ? env->NewStringUTF(text) : nullptr;
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeEnsureBooted(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>((h != nullptr && h->ensureBooted()) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeIsBooted(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>((h != nullptr && h->isBooted()) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeVersion(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return h != nullptr ? toJString(env, h->firmwareVersion()) : nullptr;
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativePresetCount(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jint>(h != nullptr ? h->presetCount() : 0);
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativePresetName(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint index) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr) return nullptr;
    const std::string name = h->presetName(static_cast<int>(index));
    return name.empty() ? nullptr : env->NewStringUTF(name.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativePresetEngineName(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint index) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr) return nullptr;
    const std::string engine = h->presetEngineName(static_cast<int>(index));
    return engine.empty() ? nullptr : env->NewStringUTF(engine.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeAttachTrack(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint trackIndex, jint channel) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr) return JNI_FALSE;
    const int t = static_cast<int>(trackIndex);
    const int ch = static_cast<int>(channel);
    const bool attached = h->attachTrack(t, ch);
    if (attached) {
        SynthEngine::getInstance().getAudioEngine().ensureTrackActive(t);
    }
    return static_cast<jboolean>(attached ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeDetachTrack(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint trackIndex) {
    if (auto* h = findHost(env, moduleId)) {
        h->detachTrack(static_cast<int>(trackIndex));
    }
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeNoteOn(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel, jint note, jint velocity) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueNoteOn(static_cast<int>(channel), static_cast<int>(note), static_cast<int>(velocity)))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeNoteOff(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel, jint note) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueNoteOff(static_cast<int>(channel), static_cast<int>(note)))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeControlChange(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel, jint ccNumber, jint value7Bit) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueControlChange(static_cast<int>(channel), static_cast<int>(ccNumber), static_cast<int>(value7Bit)))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativePitchBend(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel, jfloat value) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueuePitchBend(static_cast<int>(channel), static_cast<float>(value)))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeProgramChange(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel, jint program) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueProgramChange(static_cast<int>(channel), static_cast<int>(program)))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeAllNotesOff(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueChannelAllNotesOff(static_cast<int>(channel))) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativePanicAll(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    if (auto* h = findHost(env, moduleId)) {
        h->requestPanic();
    }
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSetButtons(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint heldMask) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueButtons(static_cast<uint32_t>(heldMask))) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSetKeys(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint heldMask) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueKeys(static_cast<uint32_t>(heldMask))) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeTurnEncoder(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint role, jint steps) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueEncoder(static_cast<int>(role), static_cast<int>(steps)))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSetMaster(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint level) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueMaster(static_cast<int>(level))) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSetPlay(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jboolean on) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueuePlay(on == JNI_TRUE)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSetClockSync(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jboolean on) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueClockExternal(on == JNI_TRUE)) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeIsClockSyncEnabled(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>((h != nullptr && h->isClockSyncEnabled()) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeGenerate(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint genre, jint seed, jint energy, jint form) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueGenerate(
            static_cast<int>(genre),
            static_cast<int>(seed),
            static_cast<int>(energy),
            static_cast<int>(form)))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSelectSong(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint song) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueSelectSong(static_cast<int>(song))) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSelectTrack(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueSelectTrack(static_cast<int>(channel))) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeResetChannelDefault(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->enqueueResetChannelDefault(static_cast<int>(channel)))
            ? JNI_TRUE
            : JNI_FALSE);
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeChannelProgram(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel) {
    auto* h = findHost(env, moduleId);
    return static_cast<jint>(h != nullptr ? h->channelProgram(static_cast<int>(channel)) : -1);
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSelectedTrack(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jint>(h != nullptr ? h->selectedTrack() : -1);
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeGenreCount(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jint>(h != nullptr ? h->genreCount() : 0);
}

JNIEXPORT jstring JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeGenreName(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint index) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr) return nullptr;
    const std::string name = h->genreName(static_cast<int>(index));
    return name.empty() ? nullptr : env->NewStringUTF(name.c_str());
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSetScreenActive(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jboolean active) {
    if (auto* h = findHost(env, moduleId)) {
        h->setScreenActive(active == JNI_TRUE);
    }
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSetUiFocused(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jboolean focused) {
    const std::string id = jstringToStdString(env, moduleId);
    if (id.empty()) return;
    auto& engine = SynthEngine::getInstance().getAudioEngine();
    if (focused == JNI_TRUE) {
        engine.setFocusedFm1Module(id.c_str());
    } else if (auto* h = engine.findFm1Module(id.c_str())) {
        h->setUiFocused(false);
    }
}

JNIEXPORT jlong JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeCopyScreenArgb(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jintArray outPixels, jlong lastGeneration) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr || outPixels == nullptr) return 0L;
    const jsize len = env->GetArrayLength(outPixels);
    if (len < Fm1ModuleHost::kScreenPixels) return 0L;

    static thread_local uint32_t scratch[Fm1ModuleHost::kScreenPixels];
    const uint32_t nextGen =
        h->copyScreenArgb(scratch, Fm1ModuleHost::kScreenPixels, static_cast<uint32_t>(lastGeneration));
    if (nextGen == 0u) return 0L;

    env->SetIntArrayRegion(
        outPixels,
        0,
        Fm1ModuleHost::kScreenPixels,
        reinterpret_cast<const jint*>(scratch));
    return static_cast<jlong>(nextGen);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeGetTelemetry(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jintArray outInts) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr || outInts == nullptr) {
        return JNI_FALSE;
    }
    const jsize len = env->GetArrayLength(outInts);
    if (len < 5) {
        return JNI_FALSE;
    }
    const jint vals[6] = {
        static_cast<jint>(h->ledButtons()),
        static_cast<jint>(h->ledKeys()),
        static_cast<jint>(h->isPlaying() ? 1 : 0),
        static_cast<jint>(h->bpm()),
        static_cast<jint>(h->voicesSounding()),
        static_cast<jint>(h->selectedTrack()),
    };
    env->SetIntArrayRegion(outInts, 0, len >= 6 ? 6 : 5, vals);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativePollUiSnapshot(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint channel, jintArray outInts) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr || outInts == nullptr) {
        return JNI_FALSE;
    }
    const jsize len = env->GetArrayLength(outInts);
    if (len < 11) {
        return JNI_FALSE;
    }
    const jint vals[11] = {
        static_cast<jint>(h->ledButtons()),
        static_cast<jint>(h->ledKeys()),
        static_cast<jint>(h->isPlaying() ? 1 : 0),
        static_cast<jint>(h->bpm()),
        static_cast<jint>(h->voicesSounding()),
        static_cast<jint>(h->selectedTrack()),
        static_cast<jint>(h->channelProgram(static_cast<int>(channel))),
        static_cast<jint>(h->isClockSyncEnabled() ? 1 : 0),
        static_cast<jint>(h->isResampling() ? 1 : 0),
        static_cast<jint>(h->resampleProgressFrames()),
        static_cast<jint>(h->resampleTargetFrames()),
    };
    env->SetIntArrayRegion(outInts, 0, 11, vals);
    return JNI_TRUE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeSaveBinaryState(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr) return nullptr;
    std::vector<uint8_t> bytes;
    if (!h->saveBinaryState(bytes) || bytes.empty()) {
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
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeLoadBinaryState(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jbyteArray data) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr || data == nullptr) return JNI_FALSE;
    const jsize len = env->GetArrayLength(data);
    if (len <= 0) return JNI_FALSE;
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(data, 0, len, reinterpret_cast<jbyte*>(buf.data()));
    return static_cast<jboolean>(h->loadBinaryState(buf.data(), buf.size()) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeStartResample(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jint targetFrames) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>(
        (h != nullptr && h->startResample(static_cast<int>(targetFrames))) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT void JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeStopResample(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    if (auto* h = findHost(env, moduleId)) {
        h->stopResample();
    }
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeIsResampling(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jboolean>((h != nullptr && h->isResampling()) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeResampleProgressFrames(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jint>(h != nullptr ? h->resampleProgressFrames() : 0);
}

JNIEXPORT jint JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeResampleTargetFrames(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId) {
    auto* h = findHost(env, moduleId);
    return static_cast<jint>(h != nullptr ? h->resampleTargetFrames() : 0);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeFinishResampleToWav(
    JNIEnv* env, jclass /*clazz*/, jstring moduleId, jstring path) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr || path == nullptr) return JNI_FALSE;
    const std::string wavPath = jstringToStdString(env, path);
    return static_cast<jboolean>(h->finishResampleToWav(wavPath) ? JNI_TRUE : JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_jujidaw_audio_fm1_Fm1NativeBridge_nativeLoadUserWav(
    JNIEnv* env,
    jclass /*clazz*/,
    jstring moduleId,
    jint slot,
    jstring filePath,
    jstring displayName) {
    auto* h = findHost(env, moduleId);
    if (h == nullptr || filePath == nullptr) return JNI_FALSE;
    const std::string path = jstringToStdString(env, filePath);
    const std::string name = jstringToStdString(env, displayName);
    if (path.empty()) return JNI_FALSE;

    std::vector<int16_t> mono;
    if (!jujidaw::fm1::streamWavToMono22050(path, mono, Fm1ModuleHost::kMaxUserSampleFrames) ||
        mono.empty()) {
        return JNI_FALSE;
    }

    constexpr int kTargetSr = 22050;
    return static_cast<jboolean>(
        h->loadUserSample(
            static_cast<int>(slot),
            mono.data(),
            mono.size(),
            kTargetSr,
            name.empty() ? "USER WAV" : name.c_str())
            ? JNI_TRUE
            : JNI_FALSE);
}

}  // extern "C"
