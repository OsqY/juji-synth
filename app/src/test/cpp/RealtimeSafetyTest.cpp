#include "RealtimeAllocGuard.h"
#include "AudioEngine.h"
#include "ArrangementSchedule.h"
#include "MixerCommand.h"
#include "SampleBuffer.h"
#include "ScheduledEvent.h"
#include "WavWriter.h"

#include <array>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <memory>
#include <string>
#include <unistd.h>
#include <vector>

using namespace jujidaw;
using namespace jujidaw::test;

namespace {

std::string makeTempPadWav(const char* name) {
    const std::string path = std::string("/tmp/") + name + "_" + std::to_string(getpid()) + ".wav";
    const int rate = 48000;
    const int frames = 2400;
    std::vector<float> samples(static_cast<size_t>(frames), 0.0f);
    for (int i = 0; i < frames; ++i) {
        const float env = std::exp(-static_cast<float>(i) / 400.0f);
        samples[static_cast<size_t>(i)] = 0.7f * env * std::sin(2.0f * 3.14159265f * 180.0f * i / rate);
    }
    SampleBuffer buf(std::move(samples), rate, 1);
    assert(WavWriter::write(buf, path.c_str()));
    return path;
}

void testGuardSelfTest() {
    RealtimeAllocGuard guard;
    void* volatile p = std::malloc(32);
    assert(p != nullptr);
    std::free(p);

    int* volatile x = new int(7);
    assert(x != nullptr);
    delete x;

    assert(guard.allocCount() >= 2);
}

void testRenderBlockZeroAllocations() {
    const std::string padWav = makeTempPadWav("juji_rt_pad");
    auto engine = std::make_unique<AudioEngine>();
    engine->init(48000.0);

    // Warm up Sampler pad 0 (Track 1), Felucca Track 2, and Jiant FM-1 Track 3 off-guard
    auto padBuf = std::make_shared<SampleBuffer>();
    assert(padBuf->loadFromWav(padWav.c_str()));
    engine->getSampler().getPad(0).buffer = padBuf;
    const uint64_t feluccaPart = engine->getFelucca().acquirePart(2);
    assert(feluccaPart != 0);
    assert(engine->getFelucca().selectEngine(feluccaPart, 0));
    assert(engine->getFelucca().loadPreset(feluccaPart, 0));
    assert(engine->getJiant().ensureBooted());
    assert(engine->getJiant().attachTrack(3, 0));
    engine->ensureTrackActive(4);
    assert(engine->getJiant().attachTrack(4, 1));

    ArrangementSchedule sched{};
    sched.generation = 1;
    sched.count = 12;
    sched.events[0] = ScheduleEvent{0, ScheduleEventKind::NoteOn, 0, 60, 0.8f, 0, 0};
    sched.events[1] = ScheduleEvent{0, ScheduleEventKind::PadTrigger, 1, 0, 0.9f, 101, 0};
    sched.events[2] = ScheduleEvent{0, ScheduleEventKind::NoteOn, 2, 36, 0.85f, 0, 0};
    sched.events[3] = ScheduleEvent{0, ScheduleEventKind::NoteOn, 3, 48, 0.8f, 0, 0};
    sched.events[4] = ScheduleEvent{0, ScheduleEventKind::NoteOn, 4, 52, 0.75f, 0, 0};
    sched.events[5] = ScheduleEvent{240, ScheduleEventKind::Automation, 0, 7, 0.45f, 0, 0};
    sched.events[6] = ScheduleEvent{240, ScheduleEventKind::Automation, 0, 40, 0.75f, 0, 0};
    sched.events[7] = ScheduleEvent{240, ScheduleEventKind::Automation, 2, 100, 0.65f, 0, 0};
    sched.events[8] = ScheduleEvent{240, ScheduleEventKind::Automation, 3, 274, 0.55f, 0, 0};
    sched.events[9] = ScheduleEvent{480, ScheduleEventKind::NoteOff, 0, 60, 0.0f, 0, 0};
    sched.events[10] = ScheduleEvent{480, ScheduleEventKind::NoteOff, 2, 36, 0.0f, 0, 0};
    sched.events[11] = ScheduleEvent{480, ScheduleEventKind::NoteOff, 3, 48, 0.0f, 0, 0};
    engine->getTransport().loadArrangementSchedule(sched);
    engine->getTransport().setLoopTicks(true, 0, 960);
    engine->getEventQueue().push(ScheduledEvent::makeTransport(true, false, 120.0f));

    std::array<float, 128 * 2> stereoOut{};
    // Warm up 2 blocks off-guard
    engine->renderBlock(stereoOut.data(), 128, /*isOffline=*/false);
    engine->renderBlock(stereoOut.data(), 128, /*isOffline=*/false);

    // Arm RealtimeAllocGuard across 420 blocks (53,760 frames > 48,000-sample loop wrap)
    RealtimeAllocGuard guard;
    for (int block = 0; block < 420; ++block) {
        if (block == 10) {
            engine->getEventQueue().push(ScheduledEvent::makeNoteOn(0, 64, 0.7f));
            engine->pushMidiEvent(ScheduledEvent::makeMidiCc(3, 74, 90));
        } else if (block == 30) {
            engine->getEventQueue().push(ScheduledEvent::makeNoteOff(0, 64));
            engine->pushMidiEvent(ScheduledEvent::makePitchBend(0, 9000));
        } else if (block == 50) {
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetFader;
            cmd.track = 0;
            cmd.value = -3.0f;
            engine->pushMixerCommand(cmd);
        } else if (block == 70) {
            MixerCommand cmd{};
            cmd.type = MixerCommandType::SetPan;
            cmd.track = 2;
            cmd.value = 0.25f;
            engine->pushMidiMixerCommand(cmd);
        }

        const int frames = engine->renderBlock(stereoOut.data(), 128, /*isOffline=*/false);
        assert(frames == 128);
        for (float s : stereoOut) {
            assert(std::isfinite(s));
        }
    }

    if (guard.allocCount() != 0) {
        std::fprintf(
            stderr,
            "RealtimeAllocGuard FAILED: %llu heap allocations (%llu bytes) during renderBlock()\n",
            static_cast<unsigned long long>(guard.allocCount()),
            static_cast<unsigned long long>(guard.allocBytes()));
        std::remove(padWav.c_str());
        std::abort();
    }

    std::remove(padWav.c_str());
}

} // namespace

int main() {
    testGuardSelfTest();
    testRenderBlockZeroAllocations();
    return 0;
}
