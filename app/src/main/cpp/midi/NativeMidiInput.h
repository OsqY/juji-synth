#ifndef JUJIDAW_NATIVE_MIDI_INPUT_H
#define JUJIDAW_NATIVE_MIDI_INPUT_H

#include "MidiStreamParser.h"
#include "MidiTelemetryRing.h"
#include "NativeMidiRouter.h"
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <thread>
#include <vector>

#if defined(__ANDROID__)
#include <jni.h>
#if __ANDROID_API__ >= 29
#include <amidi/AMidi.h>
#endif
#endif

class AudioEngine;

namespace jujidaw::midi {

/**
 * Dedicated native AMidi USB input reader.
 * Kotlin's MidiManager discovers/opens MidiDevice objects and hands them here via
 * AMidiDevice_fromJava; a dedicated non-audio C++ thread polls AMidiOutputPort_receive
 * non-blockingly and routes framed messages into AudioEngine's lock-free MIDI queues.
 */
class NativeMidiInput {
public:
    NativeMidiInput() = default;
    ~NativeMidiInput();

    void bind(AudioEngine* engine, NativeMidiRouter* router, MidiTelemetryRing* telemetry);
    void shutdown();

#if defined(__ANDROID__) && __ANDROID_API__ >= 29
    bool attachDevice(JNIEnv* env, int32_t deviceId, jobject midiDevice, const int32_t* portNumbers, int32_t portCount);
#endif
    void detachDevice(int32_t deviceId);

    /** Host-test helper: feed raw USB MIDI bytes through the exact parser -> router -> telemetry path. */
    void feedRawBytesForTest(const uint8_t* bytes, size_t count);

private:
#if defined(__ANDROID__) && __ANDROID_API__ >= 29
    struct PortEntry {
        AMidiOutputPort* port = nullptr;
        MidiStreamParser parser;
    };
    struct DeviceEntry {
        int32_t deviceId = -1;
        AMidiDevice* device = nullptr;
        std::vector<PortEntry> ports;
    };

    void ensurePollThreadStartedLocked();
    void pollLoop();

    std::vector<DeviceEntry> devices_;
    std::thread pollThread_;
    std::atomic<bool> running_{false};
#endif

    std::mutex deviceMutex_;
    MidiStreamParser testParser_;
    AudioEngine* engine_ = nullptr;
    NativeMidiRouter* router_ = nullptr;
    MidiTelemetryRing* telemetry_ = nullptr;
};

} // namespace jujidaw::midi

#endif // JUJIDAW_NATIVE_MIDI_INPUT_H
