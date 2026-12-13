#include "midi/MidiStreamParser.h"
#include "midi/MidiTelemetryRing.h"
#include "midi/NativeMidiRouter.h"
#include "TripleBuffer.h"

#include <atomic>
#include <cassert>
#include <cstdint>
#include <thread>
#include <vector>

using namespace jujidaw;
using namespace jujidaw::midi;

static void testRunningStatusSplitPacketsAndRealtime() {
    MidiStreamParser parser;
    std::vector<MidiMessage> out;
    auto cb = [&](const MidiMessage& m) { out.push_back(m); };

    // Packet 1: NoteOn ch2 (0x92), note 60, vel 100, followed by partial running-status note 64
    const uint8_t p1[] = {0x92, 60, 100, 64};
    parser.feed(p1, sizeof(p1), cb);
    assert(out.size() == 1);
    assert(out[0].kind == MidiMessageKind::NoteOn);
    assert(out[0].channel == 2 && out[0].data1 == 60 && out[0].data2 == 100);

    // Packet 2: interleaved Clock (0xF8) + Start (0xFA) mid-message, then vel 90 for note 64,
    // then NoteOn vel 0 (NoteOff) for note 60 via running status
    const uint8_t p2[] = {0xF8, 0xFA, 90, 60, 0};
    parser.feed(p2, sizeof(p2), cb);
    assert(out.size() == 5);
    assert(out[1].kind == MidiMessageKind::Clock);
    assert(out[2].kind == MidiMessageKind::Start);
    assert(out[3].kind == MidiMessageKind::NoteOn && out[3].data1 == 64 && out[3].data2 == 90);
    assert(out[4].kind == MidiMessageKind::NoteOff && out[4].data1 == 60 && out[4].data2 == 0);
}

static void testPitchBendAftertouchMmcAndSysEx() {
    MidiStreamParser parser;
    std::vector<MidiMessage> out;
    auto cb = [&](const MidiMessage& m) { out.push_back(m); };

    // Pitch bend center (0xE0, 0x00, 0x40 -> 8192), Channel Pressure (0xD1, 77),
    // MMC Play (F0 7F 7F 06 02 F7), compact SysEx (F0 01 02 03 F7)
    const uint8_t stream[] = {
        0xE0, 0x00, 0x40,
        0xD1, 77,
        0xF0, 0x7F, 0x7F, 0x06, 0x02, 0xF7,
        0xF0, 0x01, 0x02, 0x03, 0xF7,
    };
    // Feed 1 byte at a time to stress split-packet framing
    for (uint8_t b : stream) {
        parser.feed(&b, 1, cb);
    }
    assert(out.size() == 4);
    assert(out[0].kind == MidiMessageKind::PitchBend && out[0].pitchBend14 == 8192);
    assert(out[1].kind == MidiMessageKind::ChannelPressure && out[1].channel == 1 && out[1].data1 == 77);
    assert(out[2].kind == MidiMessageKind::Mmc && out[2].data1 == 0x02);
    assert(out[3].kind == MidiMessageKind::SysEx && out[3].sysExLen == 3);
    assert(out[3].sysEx[0] == 0x01 && out[3].sysEx[1] == 0x02 && out[3].sysEx[2] == 0x03);
}

static void testTelemetryRingAndTripleBufferConcurrency() {
    MidiTelemetryRing ring;
    for (int i = 0; i < MidiTelemetryRing::kCapacity - 1; ++i) {
        MidiTelemetryEvent ev{};
        ev.data1 = static_cast<uint8_t>(i & 0x7F);
        assert(ring.push(ev));
    }
    // Full ring drops cleanly without blocking
    MidiTelemetryEvent extra{};
    assert(!ring.push(extra));

    MidiTelemetryEvent popped{};
    int count = 0;
    while (ring.pop(popped)) {
        assert(popped.data1 == static_cast<uint8_t>(count & 0x7F));
        ++count;
    }
    assert(count == MidiTelemetryRing::kCapacity - 1);

    // TripleBuffer concurrent writer & reader stress under ASan/UBSan
    TripleBuffer<NativeMidiRoutingSnapshot> tb;
    std::atomic<bool> done{false};
    std::thread writer([&]() {
        for (int i = 1; i <= 5000; ++i) {
            auto& w = tb.acquireWriteBuffer();
            w.activeTrack = static_cast<int8_t>(i % 16);
            w.mappingCount = static_cast<uint16_t>(i % 100);
            tb.publishWriteBuffer();
        }
        done.store(true, std::memory_order_release);
    });
    std::thread reader([&]() {
        while (!done.load(std::memory_order_acquire)) {
            tb.swapReadBufferIfDirty();
            const auto& r = tb.readBuffer();
            assert(r.activeTrack >= 0 && r.activeTrack < 16);
        }
        tb.swapReadBufferIfDirty();
    });
    writer.join();
    reader.join();
}

int main() {
    testRunningStatusSplitPacketsAndRealtime();
    testPitchBendAftertouchMmcAndSysEx();
    testTelemetryRingAndTripleBufferConcurrency();
    return 0;
}
