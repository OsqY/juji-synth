#include "AudioEngine.h"
#include "ArrangementSchedule.h"
#include "AutomationParamIds.h"

#include <array>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <memory>
#include <string>
#include <unistd.h>

using namespace jujidaw;

namespace {

void testAutomationPanAndWriteTouchSuppression() {
    auto engine = std::make_unique<AudioEngine>();
    engine->init(48000.0);

    // Track 0 pan automation: 0.0 -> -1.0 (full left), 1.0 -> +1.0 (full right).
    ArrangementSchedule sched{};
    sched.generation = 1;
    sched.count = 2;
    sched.events[0] = ScheduleEvent{0, ScheduleEventKind::Automation, 0, AUTOMATION_PAN, 0.0f, 0, 0};
    sched.events[1] = ScheduleEvent{100, ScheduleEventKind::Automation, 0, AUTOMATION_PAN, 1.0f, 0, 0};
    engine->getTransport().loadArrangementSchedule(sched);
    engine->getEventQueue().push(ScheduledEvent::makeTransport(true, false, 120.0f));

    std::array<float, 128 * 2> out{};
    engine->renderBlock(out.data(), 128, /*isOffline=*/false);
    engine->renderBlock(out.data(), 128, /*isOffline=*/false);
    assert(std::abs(engine->getChannel(0).getPan() - (-1.0f)) < 1e-4f);

    // Suppress track 0 pan write touch -> tick 100 (+1.0) must not overwrite user's hand.
    engine->getTransport().setAutomationWriteTouch(0, AUTOMATION_PAN, true);
    assert(engine->getTransport().isAutomationWriteTouched(0, AUTOMATION_PAN));
    engine->renderBlock(out.data(), 128, /*isOffline=*/false);
    assert(std::abs(engine->getChannel(0).getPan() - (-1.0f)) < 1e-4f);

    engine->getTransport().setAutomationWriteTouch(0, AUTOMATION_PAN, false);
    assert(!engine->getTransport().isAutomationWriteTouched(0, AUTOMATION_PAN));
}

void testFeluccaAndFm1AutomationAndOfflineReset() {
    auto engine = std::make_unique<AudioEngine>();
    engine->init(48000.0);

    const uint64_t feluccaPart = engine->getFelucca().acquirePart(0);
    assert(feluccaPart != 0);
    assert(engine->getFelucca().selectEngine(feluccaPart, 0));
    assert(engine->getJiant().ensureBooted());
    assert(engine->getJiant().attachTrack(1, 0));
    engine->ensureTrackActive(1);

    ArrangementSchedule sched{};
    sched.generation = 1;
    sched.count = 4;
    sched.events[0] = ScheduleEvent{0, ScheduleEventKind::NoteOn, 0, 60, 0.8f, 0, 0};
    sched.events[1] = ScheduleEvent{0, ScheduleEventKind::Automation, 0, AUTOMATION_FELUCCA_PARAM_BASE + 2, 0.75f, 0, 0};
    sched.events[2] = ScheduleEvent{0, ScheduleEventKind::Automation, 1, AUTOMATION_MODULE_CC_BASE + 74, 0.6f, 0, 0};
    sched.events[3] = ScheduleEvent{0, ScheduleEventKind::Automation, 1, AUTOMATION_FM1_ENCODER_BASE + 0, 0.65f, 0, 0};
    engine->getTransport().loadArrangementSchedule(sched);

    const std::string wavPath = "/tmp/juji_auto_test_" + std::to_string(getpid()) + ".wav";
    assert(engine->renderOfflineToWav(wavPath, -1, 512));
    std::remove(wavPath.c_str());
}

} // namespace

int main() {
    testAutomationPanAndWriteTouchSuppression();
    testFeluccaAndFm1AutomationAndOfflineReset();
    return 0;
}
