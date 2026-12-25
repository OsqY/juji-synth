#include "LoomModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "loom_bridge.h"
#endif

namespace jujidaw::loom {

namespace {

jujidaw::fm1::Fm1CoreOps makeLoomMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = LoomModuleHost::kModuleId;
    ops.libraryName = "libfm1_loom.so";
    ops.maxChannels = LoomModuleHost::kMaxChannels;
    ops.busCount = 8;
    ops.nativeSampleRate = LoomModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
jujidaw::fm1::Fm1CoreOps makeLoomCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeLoomMetadataOps();

    ops.booted = loom_juji_booted;
    ops.boot = loom_juji_boot;
    ops.configureHost = loom_juji_configure_host;
    ops.version = loom_juji_version;

    ops.render = loom_juji_render;
    ops.renderMultiBus = loom_juji_render_multi_bus;
    ops.dispatchMidiNow = loom_juji_dispatch_midi_now;
    ops.enqueueClockMidi = loom_juji_enqueue_clock_midi;
    ops.allNotesOff = loom_juji_all_notes_off;

    ops.setButtons = loom_juji_set_buttons;
    ops.setKeys = loom_juji_set_keys;
    ops.turnEncoder = loom_juji_turn_encoder;
    ops.setMaster = loom_juji_set_master;
    ops.setPlay = loom_juji_set_play;
    ops.setClockExternal = loom_juji_set_clock_external;

    ops.selectTrack = loom_juji_select_track;
    ops.selectedTrack = loom_juji_selected_track;
    ops.channelProgram = loom_juji_channel_program;

    ops.screen = loom_juji_screen;
    ops.screenDraws = loom_juji_screen_draws;
    ops.ledButtons = loom_juji_led_buttons;
    ops.ledKeys = loom_juji_led_keys;
    ops.isPlaying = loom_juji_is_playing;
    ops.bpm = loom_juji_bpm;
    ops.voicesSounding = loom_juji_voices_sounding;

    ops.stateMax = loom_juji_state_max;
    ops.stateSave = loom_juji_state_save;
    ops.stateLoad = loom_juji_state_load;

    ops.presetCount = loom_juji_preset_count;
    ops.presetInfo = loom_juji_preset_info;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
LoomModuleHost::LoomModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : jujidaw::fm1::Fm1ModuleHost(makeLoomMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : jujidaw::fm1::Fm1ModuleHost(makeLoomCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::loom

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::loom::makeLoomCoreOps();
    return true;
}
#endif
