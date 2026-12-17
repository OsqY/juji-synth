#include "tastywaves/TastywavesModuleHost.h"

#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <vector>

int main() {
    jujidaw::tastywaves::TastywavesModuleHost host;
    host.updateHostSampleRate(48000.0);
    assert(host.ensureBooted());
    host.setScreenActive(true);
    assert(host.attachTrack(0, 0));
    host.prepareForBlock();

    // Presets
    assert(host.presetCount() >= 8);

    // Trigger a note and render audio
    assert(host.enqueueNoteOn(0, 60, 110));
    host.prepareForBlock();

    double sumSq = 0.0;
    for (int f = 0; f < 1024; ++f) {
        std::array<float, 2> l{};
        std::array<float, 2> r{};
        host.processToTracksStereo(l.data(), r.data(), 2);
        assert(std::isfinite(l[0]) && std::isfinite(r[0]));
        sumSq += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
    }
    assert(sumSq > 1e-6);

    // Screen has non-zero pixels
    std::array<uint32_t, 240 * 240> screen{};
    assert(host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u) > 0u);
    bool anyNonZero = false;
    for (uint32_t px : screen) {
        if ((px & 0x00FFFFFFu) != 0u) { anyNonZero = true; break; }
    }
    assert(anyNonZero);

    // State save/load round-trip
    std::vector<uint8_t> saved;
    assert(host.saveBinaryState(saved, true));
    assert(!saved.empty());
    assert(host.loadBinaryState(saved.data(), saved.size(), true));
    return 0;
}
