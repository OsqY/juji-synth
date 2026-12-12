#include "Zp12ModuleHost.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <set>
#include <string>
#include <vector>

namespace {

#define CHECK(cond)                                                                          \
    do {                                                                                     \
        if (!(cond)) {                                                                       \
            std::fprintf(stderr, "CHECK FAILED (%s:%d): %s\n", __FILE__, __LINE__, #cond); \
            std::abort();                                                                    \
        }                                                                                    \
    } while (0)

using jujidaw::zp12::Zp12ModuleHost;

constexpr int kBlock = 64;

float renderBlocks(Zp12ModuleHost& host, int blocks, bool playing = false, float bpm = 120.0f) {
    // processToTracks() produces one sample per call (per-track source row).
    std::vector<float> outputs(16, 0.0f);
    float peak = 0.0f;
    for (int b = 0; b < blocks; ++b) {
        host.prepareForBlock();
        host.onTransportClock(playing, bpm, kBlock, 48000.0);
        for (int i = 0; i < kBlock; ++i) {
            std::fill(outputs.begin(), outputs.end(), 0.0f);
            host.processToTracks(outputs.data(), 16);
            const float s = outputs[0];
            CHECK(std::isfinite(s));
            peak = std::max(peak, std::abs(s));
        }
    }
    return peak;
}

void bootHost(Zp12ModuleHost& host) {
    host.init(48000.0);
    CHECK(host.ensureBooted());
    CHECK(host.isBooted());
    CHECK(host.attachTrack(0, 0));
}

void testBootScreenAndPads() {
    Zp12ModuleHost host;
    CHECK(std::string(host.moduleId()) == "zp12");
    CHECK(host.channelCount() == 1);
    CHECK(!host.isBooted());
    bootHost(host);
    CHECK(std::string(host.firmwareVersion()) == "3.0");
    CHECK(host.presetCount() == 16);
    CHECK(host.presetName(0) == "LOOP 01");
    CHECK(host.handlesTrack(0));
    CHECK(!host.handlesTrack(1));

    host.setScreenActive(true);
    renderBlocks(host, 40);  // ~53 ms at 48 kHz: several UI frames
    std::vector<uint32_t> screen(Zp12ModuleHost::kScreenPixels, 0u);
    CHECK(host.copyScreenArgb(screen.data(), static_cast<int>(screen.size()), 0u) > 0u);
    std::set<uint32_t> colors(screen.begin(), screen.end());
    CHECK(colors.size() > 3);
    // Colour order check: the panel frame is a light grey (206, 208, 201), not a byte-swapped colour.
    {
        bool frame = false;
        for (uint32_t px : screen) {
            const int r = (px >> 16) & 0xFF, g = (px >> 8) & 0xFF, b = px & 0xFF;
            if (std::abs(r - 206) < 12 && std::abs(g - 208) < 12 && std::abs(b - 201) < 14) {
                frame = true;
                break;
            }
        }
        CHECK(frame);
    }

    // Silence before any hit, sound after a kick (note 36) and a snare (note 37).
    CHECK(renderBlocks(host, 4) < 1e-4f);
    CHECK(host.enqueueNoteOn(0, 36, 120));
    const float kick = renderBlocks(host, 80);
    CHECK(kick > 1e-3f);
    CHECK(host.enqueueNoteOn(0, 37, 120));
    CHECK(renderBlocks(host, 80) > 1e-3f);
    CHECK(host.voicesSounding() <= 8u);
}

void testPanelProgramAndTransport() {
    Zp12ModuleHost host;
    bootHost(host);
    host.setScreenActive(true);
    renderBlocks(host, 10);

    // Program Change picks a loop.
    CHECK(host.enqueueProgramChange(0, 3));
    renderBlocks(host, 4);
    CHECK(host.channelProgram(0) == 3);

    // Panel: a key tap (the pad plays), buttons, every encoder role.
    CHECK(host.enqueueKeys(1u));
    CHECK(renderBlocks(host, 2) >= 0.0f);
    CHECK(host.enqueueKeys(0u));
    CHECK(renderBlocks(host, 60) > 1e-3f);
    for (int role = 0; role < 7; ++role) CHECK(host.enqueueEncoder(role, 1));
    for (int b = 0; b < 14; ++b) {
        CHECK(host.enqueueButtons(1u << b));
        renderBlocks(host, 2);
        CHECK(host.enqueueButtons(0u));
        renderBlocks(host, 2);
    }
    CHECK(host.enqueueButtons(1u << 6));  // HOME: back to the faders
    renderBlocks(host, 2);
    CHECK(host.enqueueButtons(0u));
    renderBlocks(host, 2);

    // Transport: PLAY starts the sequencer, stop halts it, tempo follows the encoder.
    CHECK(host.enqueuePlay(false));
    renderBlocks(host, 4);
    CHECK(!host.isPlaying());
    CHECK(host.enqueuePlay(true));
    renderBlocks(host, 4);
    CHECK(host.isPlaying());
    CHECK(host.enqueuePlay(false));
    renderBlocks(host, 4);
    CHECK(!host.isPlaying());
    CHECK(host.bpm() >= 40u && host.bpm() <= 240u);
}

void testExternalClock() {
    Zp12ModuleHost host;
    bootHost(host);
    CHECK(host.enqueueClockExternal(true));
    renderBlocks(host, 4, false, 150.0f);
    // The DAW transport starts: the clock pulses start zp12's sequencer at the DAW tempo.
    renderBlocks(host, 48000 * 2 / kBlock, true, 150.0f);
    CHECK(host.isPlaying());
    CHECK(host.bpm() >= 148u && host.bpm() <= 152u);
    renderBlocks(host, 8, false, 150.0f);
    CHECK(!host.isPlaying());
}

void testStateRoundTripAndRejection() {
    Zp12ModuleHost host;
    bootHost(host);
    CHECK(host.enqueueNoteOn(0, 36, 100));
    renderBlocks(host, 4);

    std::vector<uint8_t> a;
    CHECK(host.saveBinaryState(a, /*allowDirectFallback=*/true));
    CHECK(a.size() > 64);

    CHECK(host.enqueueControlChange(0, 74, 5));
    renderBlocks(host, 4);
    std::vector<uint8_t> b;
    CHECK(host.saveBinaryState(b, true));
    CHECK(a != b);

    CHECK(host.loadBinaryState(a.data(), a.size(), true));
    std::vector<uint8_t> c;
    CHECK(host.saveBinaryState(c, true));
    CHECK(a == c);

    // Corrupted and truncated payloads are rejected.
    std::vector<uint8_t> bad = a;
    bad[bad.size() / 2] ^= 0xFFu;
    CHECK(!host.loadBinaryState(bad.data(), bad.size(), true));
    CHECK(!host.loadBinaryState(a.data(), a.size() - 5, true));
    CHECK(!host.loadBinaryState(a.data(), 8, true));
}

void testResampleCapture() {
    Zp12ModuleHost host;
    bootHost(host);
    CHECK(host.startResample(48000 / 4));
    CHECK(host.enqueueNoteOn(0, 36, 120));
    renderBlocks(host, 200);
    host.stopResample();
    CHECK(host.resampleProgressFrames() > 0);
}

}  // namespace

int main() {
    testBootScreenAndPads();
    testPanelProgramAndTransport();
    testExternalClock();
    testStateRoundTripAndRejection();
    testResampleCapture();
    std::printf("Zp12ModuleHostTest passed\n");
    return 0;
}
