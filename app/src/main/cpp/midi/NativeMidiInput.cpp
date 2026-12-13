#include "NativeMidiInput.h"
#include "../AudioEngine.h"
#include <chrono>

namespace jujidaw::midi {

NativeMidiInput::~NativeMidiInput() {
    shutdown();
}

void NativeMidiInput::bind(AudioEngine* engine, NativeMidiRouter* router, MidiTelemetryRing* telemetry) {
    std::lock_guard<std::mutex> lock(deviceMutex_);
    engine_ = engine;
    router_ = router;
    telemetry_ = telemetry;
}

void NativeMidiInput::shutdown() {
#if defined(__ANDROID__) && __ANDROID_API__ >= 29
    running_.store(false, std::memory_order_release);
    if (pollThread_.joinable()) {
        pollThread_.join();
    }
    std::lock_guard<std::mutex> lock(deviceMutex_);
    for (auto& dev : devices_) {
        for (auto& p : dev.ports) {
            if (p.port != nullptr) {
                AMidiOutputPort_close(p.port);
            }
        }
        if (dev.device != nullptr) {
            AMidiDevice_release(dev.device);
        }
    }
    devices_.clear();
#endif
}

#if defined(__ANDROID__) && __ANDROID_API__ >= 29
bool NativeMidiInput::attachDevice(
    JNIEnv* env,
    int32_t deviceId,
    jobject midiDevice,
    const int32_t* portNumbers,
    int32_t portCount) {
    if (env == nullptr || midiDevice == nullptr || portNumbers == nullptr || portCount <= 0) {
        return false;
    }

    AMidiDevice* nativeDevice = nullptr;
    if (AMidiDevice_fromJava(env, midiDevice, &nativeDevice) != 0 || nativeDevice == nullptr) {
        return false;
    }

    DeviceEntry entry;
    entry.deviceId = deviceId;
    entry.device = nativeDevice;
    for (int32_t i = 0; i < portCount; ++i) {
        AMidiOutputPort* port = nullptr;
        if (AMidiOutputPort_open(nativeDevice, portNumbers[i], &port) == 0 && port != nullptr) {
            PortEntry pe;
            pe.port = port;
            entry.ports.push_back(pe);
        }
    }

    if (entry.ports.empty()) {
        AMidiDevice_release(nativeDevice);
        return false;
    }

    std::lock_guard<std::mutex> lock(deviceMutex_);
    for (auto it = devices_.begin(); it != devices_.end(); ++it) {
        if (it->deviceId == deviceId) {
            for (auto& p : it->ports) {
                if (p.port != nullptr) AMidiOutputPort_close(p.port);
            }
            if (it->device != nullptr) AMidiDevice_release(it->device);
            devices_.erase(it);
            break;
        }
    }
    devices_.push_back(std::move(entry));
    ensurePollThreadStartedLocked();
    return true;
}

void NativeMidiInput::ensurePollThreadStartedLocked() {
    if (running_.load(std::memory_order_acquire)) {
        return;
    }
    running_.store(true, std::memory_order_release);
    pollThread_ = std::thread(&NativeMidiInput::pollLoop, this);
}

void NativeMidiInput::pollLoop() {
    uint8_t buf[256]{};
    while (running_.load(std::memory_order_acquire)) {
        bool hadData = false;
        {
            std::lock_guard<std::mutex> lock(deviceMutex_);
            if (engine_ != nullptr && router_ != nullptr && telemetry_ != nullptr) {
                for (auto& dev : devices_) {
                    for (auto& p : dev.ports) {
                        if (p.port == nullptr) continue;
                        int32_t opcode = 0;
                        size_t numBytes = 0;
                        int64_t timestamp = 0;
                        ssize_t count = AMidiOutputPort_receive(
                            p.port, &opcode, buf, sizeof(buf), &numBytes, &timestamp);
                        while (count > 0) {
                            if (opcode == AMIDI_OPCODE_DATA && numBytes > 0) {
                                hadData = true;
                                p.parser.feed(buf, numBytes, [&](const MidiMessage& msg) {
                                    router_->handleMessage(msg, *engine_, *telemetry_);
                                });
                            }
                            count = AMidiOutputPort_receive(
                                p.port, &opcode, buf, sizeof(buf), &numBytes, &timestamp);
                        }
                    }
                }
            }
        }
        if (!hadData) {
            std::this_thread::sleep_for(std::chrono::microseconds(500));
        }
    }
}
#endif

void NativeMidiInput::detachDevice(int32_t deviceId) {
#if defined(__ANDROID__) && __ANDROID_API__ >= 29
    {
        std::lock_guard<std::mutex> lock(deviceMutex_);
        for (auto it = devices_.begin(); it != devices_.end(); ++it) {
            if (it->deviceId == deviceId) {
                for (auto& p : it->ports) {
                    if (p.port != nullptr) AMidiOutputPort_close(p.port);
                }
                if (it->device != nullptr) AMidiDevice_release(it->device);
                devices_.erase(it);
                break;
            }
        }
    }
#endif
    if (engine_ != nullptr && router_ != nullptr) {
        router_->releaseSustainedNotes(*engine_);
    }
}

void NativeMidiInput::feedRawBytesForTest(const uint8_t* bytes, size_t count) {
    if (engine_ == nullptr || router_ == nullptr || telemetry_ == nullptr) return;
    testParser_.feed(bytes, count, [&](const MidiMessage& msg) {
        router_->handleMessage(msg, *engine_, *telemetry_);
    });
}

} // namespace jujidaw::midi
