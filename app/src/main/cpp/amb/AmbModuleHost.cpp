#include "AmbModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "amb_bridge.h"
#endif

namespace jujidaw::amb {

namespace {

jujidaw::fm1::Fm1CoreOps makeAmbMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = AmbModuleHost::kModuleId;
    ops.libraryName = "libfm1_amb.so";
    ops.maxChannels = AmbModuleHost::kMaxChannels;
    ops.nativeSampleRate = AmbModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
jujidaw::fm1::Fm1CoreOps makeAmbCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeAmbMetadataOps();

    ops.booted = amb_juji_booted;
    ops.boot = amb_juji_boot;
    ops.configureHost = amb_juji_configure_host;
    ops.version = amb_juji_version;

    ops.render = amb_juji_render;
    ops.dispatchMidiNow = amb_juji_dispatch_midi_now;
    ops.enqueueClockMidi = amb_juji_enqueue_clock_midi;
    ops.allNotesOff = amb_juji_all_notes_off;

    ops.setButtons = amb_juji_set_buttons;
    ops.setKeys = amb_juji_set_keys;
    ops.turnEncoder = amb_juji_turn_encoder;
    ops.setMaster = amb_juji_set_master;
    ops.setPlay = amb_juji_set_play;
    ops.setClockExternal = amb_juji_set_clock_external;

    ops.channelProgram = amb_juji_channel_program;

    ops.screen = amb_juji_screen;
    ops.screenDraws = amb_juji_screen_draws;
    ops.ledButtons = amb_juji_led_buttons;
    ops.ledKeys = amb_juji_led_keys;
    ops.isPlaying = amb_juji_is_playing;
    ops.bpm = amb_juji_bpm;
    ops.voicesSounding = amb_juji_voices_sounding;

    ops.stateMax = amb_juji_state_max;
    ops.stateSave = amb_juji_state_save;
    ops.stateLoad = amb_juji_state_load;

    ops.presetCount = amb_juji_preset_count;
    ops.presetInfo = amb_juji_preset_info;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
AmbModuleHost::AmbModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : jujidaw::fm1::Fm1ModuleHost(makeAmbMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : jujidaw::fm1::Fm1ModuleHost(makeAmbCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::amb

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::amb::makeAmbCoreOps();
    return true;
}
#endif
