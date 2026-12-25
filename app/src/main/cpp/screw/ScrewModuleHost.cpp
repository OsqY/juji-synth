#include "screw/ScrewModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "screw/screw_bridge.h"
#endif

namespace jujidaw::screw {

namespace {

jujidaw::fm1::Fm1CoreOps makeScrewMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = ScrewModuleHost::kModuleId;
    ops.libraryName = "libfm1_screw.so";
    ops.maxChannels = ScrewModuleHost::kMaxChannels;
    ops.nativeSampleRate = ScrewModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = false;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
jujidaw::fm1::Fm1CoreOps makeScrewCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeScrewMetadataOps();

    ops.booted = screw_juji_booted;
    ops.boot = screw_juji_boot;
    ops.configureHost = screw_juji_configure_host;
    ops.version = screw_juji_version;

    ops.render = screw_juji_render;
    ops.dispatchMidiNow = screw_juji_dispatch_midi_now;
    ops.enqueueClockMidi = screw_juji_enqueue_clock_midi;
    ops.allNotesOff = screw_juji_all_notes_off;

    ops.setButtons = screw_juji_set_buttons;
    ops.setKeys = screw_juji_set_keys;
    ops.turnEncoder = screw_juji_turn_encoder;
    ops.setMaster = screw_juji_set_master;
    ops.setPlay = screw_juji_set_play;
    ops.setClockExternal = screw_juji_set_clock_external;

    ops.channelProgram = screw_juji_channel_program;
    ops.presetCount = screw_juji_preset_count;
    ops.presetInfo = screw_juji_preset_info;

    ops.screen = screw_juji_screen;
    ops.screenDraws = screw_juji_screen_draws;
    ops.ledButtons = screw_juji_led_buttons;
    ops.ledKeys = screw_juji_led_keys;
    ops.isPlaying = screw_juji_is_playing;
    ops.bpm = screw_juji_bpm;
    ops.voicesSounding = screw_juji_voices_sounding;

    ops.stateMax = screw_juji_state_max;
    ops.stateSave = screw_juji_state_save;
    ops.stateLoad = screw_juji_state_load;

    ops.loadUserSample = screw_juji_load_user_sample;
    ops.prepareUserSample = screw_juji_prepare_user_sample;
    ops.commitUserSample = screw_juji_commit_user_sample;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
ScrewModuleHost::ScrewModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : Fm1ModuleHost(makeScrewMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : Fm1ModuleHost(makeScrewCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::screw

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::screw::makeScrewCoreOps();
    return true;
}
#endif
