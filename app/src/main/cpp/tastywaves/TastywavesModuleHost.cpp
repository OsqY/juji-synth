#include "tastywaves/TastywavesModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "tastywaves/tastywaves_bridge.h"
#endif

namespace jujidaw::tastywaves {

namespace {

jujidaw::fm1::Fm1CoreOps makeTastywavesMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = TastywavesModuleHost::kModuleId;
    ops.libraryName = "libfm1_tastywaves.so";
    ops.maxChannels = TastywavesModuleHost::kMaxChannels;
    ops.nativeSampleRate = TastywavesModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = false;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
jujidaw::fm1::Fm1CoreOps makeTastywavesCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeTastywavesMetadataOps();

    ops.booted = tastywaves_juji_booted;
    ops.boot = tastywaves_juji_boot;
    ops.configureHost = tastywaves_juji_configure_host;
    ops.version = tastywaves_juji_version;

    ops.render = tastywaves_juji_render;
    ops.dispatchMidiNow = tastywaves_juji_dispatch_midi_now;
    ops.enqueueClockMidi = tastywaves_juji_enqueue_clock_midi;
    ops.allNotesOff = tastywaves_juji_all_notes_off;

    ops.setButtons = tastywaves_juji_set_buttons;
    ops.setKeys = tastywaves_juji_set_keys;
    ops.turnEncoder = tastywaves_juji_turn_encoder;
    ops.setMaster = tastywaves_juji_set_master;
    ops.setPlay = tastywaves_juji_set_play;
    ops.setClockExternal = tastywaves_juji_set_clock_external;

    ops.channelProgram = tastywaves_juji_channel_program;
    ops.presetCount = tastywaves_juji_preset_count;
    ops.presetInfo = tastywaves_juji_preset_info;

    ops.screen = tastywaves_juji_screen;
    ops.screenDraws = tastywaves_juji_screen_draws;
    ops.ledButtons = tastywaves_juji_led_buttons;
    ops.ledKeys = tastywaves_juji_led_keys;
    ops.isPlaying = tastywaves_juji_is_playing;
    ops.bpm = tastywaves_juji_bpm;
    ops.voicesSounding = tastywaves_juji_voices_sounding;

    ops.stateMax = tastywaves_juji_state_max;
    ops.stateSave = tastywaves_juji_state_save;
    ops.stateLoad = tastywaves_juji_state_load;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
TastywavesModuleHost::TastywavesModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : Fm1ModuleHost(makeTastywavesMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : Fm1ModuleHost(makeTastywavesCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::tastywaves

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::tastywaves::makeTastywavesCoreOps();
    return true;
}
#endif
