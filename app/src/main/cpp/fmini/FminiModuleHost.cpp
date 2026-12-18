#include "FminiModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "fmini_bridge.h"
#endif

namespace jujidaw::fmini {

namespace {

jujidaw::fm1::Fm1CoreOps makeFminiMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = FminiModuleHost::kModuleId;
    ops.libraryName = "libfm1_fmini.so";
    ops.maxChannels = FminiModuleHost::kMaxChannels;
    ops.nativeSampleRate = FminiModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
jujidaw::fm1::Fm1CoreOps makeFminiCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeFminiMetadataOps();

    ops.booted = fmini_juji_booted;
    ops.boot = fmini_juji_boot;
    ops.configureHost = fmini_juji_configure_host;
    ops.version = fmini_juji_version;

    ops.render = fmini_juji_render;
    ops.dispatchMidiNow = fmini_juji_dispatch_midi_now;
    ops.enqueueClockMidi = fmini_juji_enqueue_clock_midi;
    ops.allNotesOff = fmini_juji_all_notes_off;

    ops.setButtons = fmini_juji_set_buttons;
    ops.setKeys = fmini_juji_set_keys;
    ops.turnEncoder = fmini_juji_turn_encoder;
    ops.setMaster = fmini_juji_set_master;
    ops.setPlay = fmini_juji_set_play;
    ops.setClockExternal = fmini_juji_set_clock_external;

    ops.channelProgram = fmini_juji_channel_program;

    ops.screen = fmini_juji_screen;
    ops.screenDraws = fmini_juji_screen_draws;
    ops.ledButtons = fmini_juji_led_buttons;
    ops.ledKeys = fmini_juji_led_keys;
    ops.isPlaying = fmini_juji_is_playing;
    ops.bpm = fmini_juji_bpm;
    ops.voicesSounding = fmini_juji_voices_sounding;

    ops.stateMax = fmini_juji_state_max;
    ops.stateSave = fmini_juji_state_save;
    ops.stateLoad = fmini_juji_state_load;

    ops.presetCount = fmini_juji_preset_count;
    ops.presetInfo = fmini_juji_preset_info;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
FminiModuleHost::FminiModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : jujidaw::fm1::Fm1ModuleHost(makeFminiMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : jujidaw::fm1::Fm1ModuleHost(makeFminiCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::fmini

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::fmini::makeFminiCoreOps();
    return true;
}
#endif
