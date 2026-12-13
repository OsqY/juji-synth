#ifndef JUJIDAW_HOST_STUB_OBOE_H
#define JUJIDAW_HOST_STUB_OBOE_H

#include <cstdint>
#include <memory>

namespace oboe {

enum class Result {
    OK = 0,
    ErrorUnavailable = -1,
};

enum class DataCallbackResult {
    Continue = 0,
    Stop = 1,
};

enum class Direction {
    Output = 0,
    Input = 1,
};

enum class PerformanceMode {
    None = 0,
    LowLatency = 1,
};

enum class SharingMode {
    Exclusive = 0,
    Shared = 1,
};

enum class AudioFormat {
    Float = 0,
};

inline const char* convertToText(Result r) {
    return r == Result::OK ? "OK" : "Error";
}

class AudioStream {
public:
    virtual ~AudioStream() = default;
    int32_t getChannelCount() const { return 2; }
    int32_t getSampleRate() const { return 48000; }
    Result requestStart() { return Result::ErrorUnavailable; }
    Result requestStop() { return Result::OK; }
    Result close() { return Result::OK; }
};

class AudioStreamCallback {
public:
    virtual ~AudioStreamCallback() = default;
    virtual DataCallbackResult onAudioReady(AudioStream* stream, void* audioData, int32_t numFrames) = 0;
    virtual void onErrorAfterClose(AudioStream* /*stream*/, Result /*error*/) {}
};

class AudioStreamBuilder {
public:
    AudioStreamBuilder& setDirection(Direction) { return *this; }
    AudioStreamBuilder& setPerformanceMode(PerformanceMode) { return *this; }
    AudioStreamBuilder& setSharingMode(SharingMode) { return *this; }
    AudioStreamBuilder& setFormat(AudioFormat) { return *this; }
    AudioStreamBuilder& setChannelCount(int32_t) { return *this; }
    AudioStreamBuilder& setSampleRate(int32_t) { return *this; }
    AudioStreamBuilder& setFramesPerDataCallback(int32_t) { return *this; }
    AudioStreamBuilder& setCallback(AudioStreamCallback*) { return *this; }
    Result openStream(std::shared_ptr<AudioStream>& stream) {
        stream.reset();
        return Result::ErrorUnavailable;
    }
};

} // namespace oboe

#endif // JUJIDAW_HOST_STUB_OBOE_H
