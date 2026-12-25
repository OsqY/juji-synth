#include "../SynthEngine.h"
#include "Fm1ModuleHost.h"

#include <jni.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <fstream>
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

namespace {

inline uint16_t readWavLe16(const uint8_t* p) noexcept {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

inline uint32_t readWavLe32(const uint8_t* p) noexcept {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

float decodeWavSample(const uint8_t* p, uint16_t audioFormat, uint16_t bitsPerSample) noexcept {
    if (audioFormat == 3u && bitsPerSample == 32u) {
        float f = 0.0f;
        std::memcpy(&f, p, sizeof(f));
        return std::isfinite(f) ? std::clamp(f, -1.0f, 1.0f) : 0.0f;
    }
    if (audioFormat == 1u) {
        if (bitsPerSample == 16u) {
            const int16_t s = static_cast<int16_t>(readWavLe16(p));
            return static_cast<float>(s) / 32768.0f;
        }
        if (bitsPerSample == 8u) {
            return (static_cast<float>(p[0]) - 128.0f) / 128.0f;
        }
        if (bitsPerSample == 24u) {
            int32_t s = static_cast<int32_t>(p[0]) |
                        (static_cast<int32_t>(p[1]) << 8) |
                        (static_cast<int32_t>(p[2]) << 16);
            if ((s & 0x800000) != 0) s |= ~0xFFFFFF;
            return static_cast<float>(s) / 8388608.0f;
        }
        if (bitsPerSample == 32u) {
            const int32_t s = static_cast<int32_t>(readWavLe32(p));
            return static_cast<float>(static_cast<double>(s) / 2147483648.0);
        }
    }
    return 0.0f;
}

bool streamWavToMono22050(const std::string& path, std::vector<int16_t>& outMono) {
    std::ifstream in(path, std::ios::binary);
    if (!in.is_open()) return false;

    uint8_t riff[12]{};
    if (!in.read(reinterpret_cast<char*>(riff), sizeof(riff))) return false;
    if (std::memcmp(riff, "RIFF", 4) != 0 || std::memcmp(riff + 8, "WAVE", 4) != 0) {
        return false;
    }

    uint16_t audioFormat = 0u;
    uint16_t channels = 0u;
    uint32_t sampleRate = 0u;
    uint16_t bitsPerSample = 0u;
    uint16_t blockAlign = 0u;
    bool haveFmt = false;
    bool haveData = false;
    uint64_t dataBytes = 0u;
    std::streampos dataPos = 0;

    while (in.good() && !haveData) {
        uint8_t hdr[8]{};
        if (!in.read(reinterpret_cast<char*>(hdr), sizeof(hdr))) break;
        const uint32_t chunkSize = readWavLe32(hdr + 4);
        if (std::memcmp(hdr, "fmt ", 4) == 0 && chunkSize >= 16u) {
            uint8_t fmt[16]{};
            if (!in.read(reinterpret_cast<char*>(fmt), sizeof(fmt))) return false;
            audioFormat = readWavLe16(fmt);
            channels = readWavLe16(fmt + 2);
            sampleRate = readWavLe32(fmt + 4);
            blockAlign = readWavLe16(fmt + 12);
            bitsPerSample = readWavLe16(fmt + 14);
            if (chunkSize > 16u) {
                in.seekg(static_cast<std::streamoff>(chunkSize - 16u + (chunkSize & 1u)), std::ios::cur);
            }
            haveFmt = true;
        } else if (std::memcmp(hdr, "data", 4) == 0) {
            dataPos = in.tellg();
            dataBytes = chunkSize;
            haveData = true;
        } else {
            in.seekg(static_cast<std::streamoff>(chunkSize + (chunkSize & 1u)), std::ios::cur);
        }
    }

    if (!haveFmt || !haveData || channels == 0u || sampleRate == 0u) return false;
    if (!((audioFormat == 1u && (bitsPerSample == 8u || bitsPerSample == 16u ||
                                 bitsPerSample == 24u || bitsPerSample == 32u)) ||
          (audioFormat == 3u && bitsPerSample == 32u))) {
        return false;
    }
    const uint32_t bytesPerSample = bitsPerSample / 8u;
    const uint32_t frameStride = (blockAlign >= channels * bytesPerSample)
        ? blockAlign
        : (channels * bytesPerSample);
    if (frameStride == 0u) return false;

    const uint64_t totalFrames = dataBytes / frameStride;
    if (totalFrames == 0u) return false;

    constexpr uint32_t kTargetSr = 22050u;
    constexpr size_t kMaxOutFrames = Fm1ModuleHost::kMaxUserSampleFrames;
    const uint32_t safeSr = std::clamp(sampleRate, 8000u, 192000u);
    const double ratio = static_cast<double>(safeSr) / static_cast<double>(kTargetSr);
    const size_t estOutFrames = std::min(
        kMaxOutFrames,
        std::max<size_t>(1u, static_cast<size_t>(static_cast<double>(totalFrames) / ratio)));

    outMono.clear();
    outMono.reserve(estOutFrames);

    in.seekg(dataPos);
    constexpr size_t kChunkFrames = 4096u;
    std::vector<uint8_t> rawBuf(kChunkFrames * frameStride);
    std::vector<float> chunkMono;
    chunkMono.reserve(kChunkFrames);

    uint64_t srcBase = 0u;
    double srcPos = 0.0;
    float prevTail = 0.0f;
    bool hasPrevTail = false;

    while (srcBase < totalFrames && outMono.size() < kMaxOutFrames) {
        const size_t toRead = static_cast<size_t>(
            std::min<uint64_t>(kChunkFrames, totalFrames - srcBase));
        const std::streamsize wantBytes = static_cast<std::streamsize>(toRead * frameStride);
        in.read(reinterpret_cast<char*>(rawBuf.data()), wantBytes);
        const size_t gotFrames = static_cast<size_t>(in.gcount()) / frameStride;
        if (gotFrames == 0u) break;

        chunkMono.resize(gotFrames);
        const float invCh = 1.0f / static_cast<float>(channels);
        for (size_t f = 0u; f < gotFrames; ++f) {
            const uint8_t* framePtr = rawBuf.data() + f * frameStride;
            float acc = 0.0f;
            for (uint16_t c = 0u; c < channels; ++c) {
                acc += decodeWavSample(framePtr + c * bytesPerSample, audioFormat, bitsPerSample);
            }
            chunkMono[f] = std::clamp(acc * invCh, -1.0f, 1.0f);
        }

        const double chunkEnd = static_cast<double>(srcBase + gotFrames);
        while (srcPos < chunkEnd && outMono.size() < kMaxOutFrames) {
            const double local = srcPos - static_cast<double>(srcBase);
            float s = 0.0f;
            if (local < 0.0 && hasPrevTail) {
                const float frac = static_cast<float>(local + 1.0);
                s = prevTail + (chunkMono[0] - prevTail) * frac;
            } else {
                const size_t i0 = std::min(
                    static_cast<size_t>(std::max(0.0, local)), gotFrames - 1u);
                const size_t i1 = std::min(i0 + 1u, gotFrames - 1u);
                const float frac = static_cast<float>(std::max(0.0, local) - static_cast<double>(i0));
                s = chunkMono[i0] + (chunkMono[i1] - chunkMono[i0]) * frac;
            }
            outMono.push_back(static_cast<int16_t>(std::clamp(s, -1.0f, 1.0f) * 32767.0f));
            srcPos += ratio;
        }

        prevTail = chunkMono[gotFrames - 1u];
        hasPrevTail = true;
        srcBase += gotFrames;
    }

    return !outMono.empty();
}

}  // namespace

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
    if (!streamWavToMono22050(path, mono) || mono.empty()) {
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
