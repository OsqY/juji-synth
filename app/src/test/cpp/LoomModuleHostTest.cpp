#include "loom/LoomModuleHost.h"

#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <vector>

int main() {
    jujidaw::loom::LoomModuleHost host;
    host.updateHostSampleRate(48000.0);
    assert(host.ensureBooted());
    host.setScreenActive(true);
    assert(host.attachTrack(0, 0));
    assert(host.attachTrack(1, 1));
    host.prepareForBlock();

    // Presets loaded from LOOM-8 factory table
    assert(host.presetCount() > 0);

    // Trigger kick (MIDI 36) on CH0 (LOOM-8 T1 is a drum kit, C2..A#2)
    assert(host.enqueueNoteOn(0, 36, 110));
    host.prepareForBlock();

    double sumSq0 = 0.0;
    double sumSq1 = 0.0;
    for (int f = 0; f < 2048; ++f) {
        std::array<float, 2> l{};
        std::array<float, 2> r{};
        host.processToTracksStereo(l.data(), r.data(), 2);
        assert(std::isfinite(l[0]) && std::isfinite(r[0]));
        assert(std::isfinite(l[1]) && std::isfinite(r[1]));
        sumSq0 += static_cast<double>(l[0]) * l[0] + static_cast<double>(r[0]) * r[0];
        sumSq1 += static_cast<double>(l[1]) * l[1] + static_cast<double>(r[1]) * r[1];
    }
    assert(sumSq0 > 1e-6);
    assert(sumSq1 < sumSq0 * 0.25);

    // Screen has non-zero pixels
    std::array<uint32_t, 240 * 240> screen{};
    assert(host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u) > 0u);
    bool anyNonZero = false;
    for (uint32_t px : screen) {
        if ((px & 0x00FFFFFFu) != 0u) { anyNonZero = true; break; }
    }
    assert(anyNonZero);

    // Binary state save/load round-trip
    std::vector<uint8_t> saved;
    assert(host.saveBinaryState(saved, true));
    assert(!saved.empty());
    assert(host.loadBinaryState(saved.data(), saved.size(), true));
    return 0;
}
