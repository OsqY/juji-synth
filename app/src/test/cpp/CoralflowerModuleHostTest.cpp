#include "CoralflowerModuleHost.h"

#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <vector>

namespace {

#define CHECK(cond)                                                                                \
    do {                                                                                           \
        if (!(cond)) {                                                                             \
            std::fprintf(stderr, "CHECK FAILED (%s:%d): %s\n", __FILE__, __LINE__, #cond);       \
            std::abort();                                                                          \
        }                                                                                          \
    } while (0)

using jujidaw::coralflower::CoralflowerModuleHost;

void testBootRenderMidiStateAndScreen() {
    CoralflowerModuleHost host;
    CHECK(std::string(host.moduleId()) == "coralflower");
    CHECK(host.channelCount() == 4);
    CHECK(!host.isBooted());

    host.init(48000.0);
    CHECK(host.ensureBooted());
    CHECK(host.isBooted());
    CHECK(host.presetCount() >= 4);
    CHECK(!host.presetName(0).empty());

    CHECK(host.attachTrack(0, 0));
    CHECK(host.handlesTrack(0));
    CHECK(!host.handlesTrack(1));

    host.setScreenActive(true);
    CHECK(host.enqueueNoteOn(0, 60, 110));
    CHECK(host.enqueueControlChange(0, 74, 90));
    CHECK(host.enqueueEncoder(3, 2));

    std::vector<float> outputs(8 * 64, 0.0f);
    float peak = 0.0f;
    for (int block = 0; block < 40; ++block) {
        host.prepareForBlock();
        host.onTransportClock(false, 120.0f, 64, 48000.0);
        std::fill(outputs.begin(), outputs.end(), 0.0f);
        host.processToTracks(outputs.data(), 8);
        for (int i = 0; i < 64; ++i) {
            const float s = outputs[i];
            CHECK(std::isfinite(s));
            peak = std::max(peak, std::abs(s));
        }
    }
    CHECK(peak > 1e-5f);

    std::vector<uint32_t> screen(CoralflowerModuleHost::kScreenPixels, 0u);
    const uint32_t gen = host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u);
    CHECK(gen > 0u);
    int nonZero = 0;
    for (uint32_t px : screen) {
        if ((px & 0x00FFFFFFu) != 0u) ++nonZero;
    }
    CHECK(nonZero > 100);

    std::vector<uint8_t> saved;
    CHECK(host.saveBinaryState(saved, /*allowDirectFallback=*/true));
    CHECK(saved.size() >= 12);
    CHECK(host.loadBinaryState(saved.data(), saved.size(), /*allowDirectFallback=*/true));
}

}  // namespace

int main() {
    testBootRenderMidiStateAndScreen();
    std::printf("CoralflowerModuleHostTest passed\n");
    return 0;
}
