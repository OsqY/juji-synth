#include "AudioEngine.h"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <memory>
#include <vector>

namespace {

#define CHECK(cond)                                                                                \
    do {                                                                                           \
        if (!(cond)) {                                                                             \
            std::fprintf(stderr, "CHECK FAILED at %s:%d: %s\n", __FILE__, __LINE__, #cond);        \
            std::abort();                                                                          \
        }                                                                                          \
    } while (0)

class MockStereoModuleHost final : public jujidaw::modules::SoundModuleHost {
public:
    void setSignal(int targetTrack, float leftAmp, float rightAmp) {
        targetTrack_ = targetTrack;
        leftAmp_ = leftAmp;
        rightAmp_ = rightAmp;
    }

    const char* moduleId() const noexcept override { return "mock-stereo"; }
    void init(double /*sampleRate*/) override {}
    void prepareForBlock() noexcept override {}
    bool needsProcessing() const noexcept override { return true; }
    bool handlesTrack(int trackIndex) const noexcept override { return trackIndex == targetTrack_; }
    void onMidiFromAudioThread(int /*trackIndex*/, uint8_t /*status*/, uint8_t /*d1*/, uint8_t /*d2*/) noexcept override {}
    void processToTracks(float* /*outputs*/, int /*trackCount*/) noexcept override {}
    void requestPanic() noexcept override {}

    void processToTracksStereo(float* leftOutputs, float* rightOutputs, int numTracks) noexcept override {
        if (targetTrack_ >= 0 && targetTrack_ < numTracks) {
            leftOutputs[targetTrack_] += leftAmp_;
            rightOutputs[targetTrack_] += rightAmp_;
        }
    }

private:
    int targetTrack_ = 0;
    float leftAmp_ = 0.0f;
    float rightAmp_ = 0.0f;
};

} // namespace

int main() {
    auto enginePtr = std::make_unique<AudioEngine>();
    AudioEngine& engine = *enginePtr;
    engine.init(48000.0);

    MockStereoModuleHost mock;
    engine.registerSoundModule(&mock);

    constexpr int kFrames = 128;
    std::vector<float> out(kFrames * 2, 0.0f);
    float peaks[34] = {};

    // 1. L-only signal on Track 0
    mock.setSignal(0, 0.5f, 0.0f);
    engine.renderBlock(out.data(), kFrames);
    engine.readAndResetStereoPeaks(peaks);
    CHECK(peaks[0] > 0.1f);
    CHECK(peaks[1] < 1e-5f);
    CHECK(peaks[32] > 0.1f);
    CHECK(peaks[33] < 1e-5f);

    // 2. R-only signal on Track 0
    mock.setSignal(0, 0.0f, 0.6f);
    engine.renderBlock(out.data(), kFrames);
    engine.readAndResetStereoPeaks(peaks);
    CHECK(peaks[0] < 1e-5f);
    CHECK(peaks[1] > 0.1f);
    CHECK(peaks[32] < 1e-5f);
    CHECK(peaks[33] > 0.1f);

    // 3. Silence + second poll resets cleanly to 0.0f
    mock.setSignal(0, 0.0f, 0.0f);
    engine.renderBlock(out.data(), kFrames);
    engine.readAndResetStereoPeaks(peaks);
    engine.renderBlock(out.data(), kFrames);
    engine.readAndResetStereoPeaks(peaks);
    for (int i = 0; i < 34; i++) {
        CHECK(std::abs(peaks[i]) < 1e-6f);
    }

    std::printf("StereoMeteringTest PASSED\n");
    return 0;
}
