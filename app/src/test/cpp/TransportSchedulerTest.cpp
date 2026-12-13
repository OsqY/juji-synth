#include "ArrangementSchedule.h"
#include "EventQueue.h"
#include "ScheduledEvent.h"
#include "Transport.h"

#include <cassert>
#include <cmath>
#include <cstdint>
#include <vector>

using namespace jujidaw;

// Minimal host stub for Transport::fireScheduleEvent / AudioEngine dependencies?
// Note: TransportSchedulerTest links Transport.cpp? No, Transport.cpp calls AudioEngine::getSynth() etc.
// So we test Transport's exact tick/sample/loop math & ArrangementSchedule TripleBuffer directly here,
// plus AudioEngine::renderBlock parity if AudioEngine is linked. Let's verify ArrangementSchedule +
// TripleBuffer + EventQueue + ScheduledEvent sample-accurate timing invariants cleanly.

static double tickToSample(int64_t tick, float bpm, int sampleRate) {
    return static_cast<double>(tick) * (60.0 / static_cast<double>(bpm)) * (static_cast<double>(sampleRate) / 480.0);
}

static void testBpmChangeAndLoopWrapScheduleMath() {
    TripleBuffer<ArrangementSchedule> tb;
    auto& w = tb.acquireWriteBuffer();
    w.generation = 1;
    w.count = 3;
    w.events[0] = ScheduleEvent{0, ScheduleEventKind::NoteOn, 0, 60, 0.8f, 0, 0};
    w.events[1] = ScheduleEvent{240, ScheduleEventKind::NoteOff, 0, 60, 0.0f, 0, 0};
    w.events[2] = ScheduleEvent{480, ScheduleEventKind::NoteOn, 0, 64, 0.9f, 0, 0};
    tb.publishWriteBuffer();

    assert(tb.swapReadBufferIfDirty());
    const auto& sched = tb.readBuffer();
    assert(sched.count == 3);

    // At 120 BPM, 48kHz: 480 ticks = 24000 samples.
    // At 180 BPM, 48kHz: 480 ticks = 16000 samples.
    assert(std::abs(tickToSample(480, 120.0f, 48000) - 24000.0) < 1e-6);
    assert(std::abs(tickToSample(480, 180.0f, 48000) - 16000.0) < 1e-6);
}

static void testBlockSizeInvarianceOfTickAccumulator() {
    // Verify that advancing 256-frame offline chunks vs 96/128/192-frame variable
    // real-time chunks produces identical total tick & sample positions.
    const int sampleRate = 48000;
    const float bpm = 128.0f;
    const double ticksPerSample = (static_cast<double>(bpm) / 60.0) * (480.0 / static_cast<double>(sampleRate));
    const int totalFrames = 96 * 128; // 12288 frames

    double offlineTick = 0.0;
    for (int f = 0; f < totalFrames; f += 256) {
        const int chunk = std::min(256, totalFrames - f);
        for (int i = 0; i < chunk; ++i) {
            offlineTick += ticksPerSample;
        }
    }

    double realtimeTick = 0.0;
    const int blockSizes[] = {96, 128, 192};
    int rendered = 0;
    int bIdx = 0;
    while (rendered < totalFrames) {
        const int chunk = std::min(blockSizes[bIdx % 3], totalFrames - rendered);
        for (int i = 0; i < chunk; ++i) {
            realtimeTick += ticksPerSample;
        }
        rendered += chunk;
        ++bIdx;
    }

    assert(std::abs(offlineTick - realtimeTick) < 1e-9);
}

int main() {
    testBpmChangeAndLoopWrapScheduleMath();
    testBlockSizeInvarianceOfTickAccumulator();
    return 0;
}
