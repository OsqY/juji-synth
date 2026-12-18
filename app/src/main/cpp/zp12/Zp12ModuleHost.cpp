#include "Zp12ModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "zp12_bridge.h"
#endif

namespace jujidaw::zp12 {

namespace {

jujidaw::fm1::Fm1CoreOps makeZp12MetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = Zp12ModuleHost::kModuleId;
    ops.libraryName = "libfm1_zp12.so";
    ops.maxChannels = Zp12ModuleHost::kMaxChannels;
    ops.busCount = 8;
    ops.nativeSampleRate = Zp12ModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    // zp12's simulated LCD stores the final RGB565 value (no byte swap).
    ops.rgb565BigEndian = false;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
jujidaw::fm1::Fm1CoreOps makeZp12CoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeZp12MetadataOps();

    ops.booted = zp12_juji_booted;
    ops.boot = zp12_juji_boot;
    ops.configureHost = zp12_juji_configure_host;
    ops.version = zp12_juji_version;

    ops.render = zp12_juji_render;
    ops.renderMultiBus = zp12_juji_render_multi_bus;
    ops.dispatchMidiNow = zp12_juji_dispatch_midi_now;
    ops.enqueueClockMidi = zp12_juji_enqueue_clock_midi;
    ops.allNotesOff = zp12_juji_all_notes_off;

    ops.setButtons = zp12_juji_set_buttons;
    ops.setKeys = zp12_juji_set_keys;
    ops.turnEncoder = zp12_juji_turn_encoder;
    ops.setMaster = zp12_juji_set_master;
    ops.setPlay = zp12_juji_set_play;
    ops.setClockExternal = zp12_juji_set_clock_external;

    ops.channelProgram = zp12_juji_channel_program;

    ops.screen = zp12_juji_screen;
    ops.screenDraws = zp12_juji_screen_draws;
    ops.ledButtons = zp12_juji_led_buttons;
    ops.ledKeys = zp12_juji_led_keys;
    ops.isPlaying = zp12_juji_is_playing;
    ops.bpm = zp12_juji_bpm;
    ops.voicesSounding = zp12_juji_voices_sounding;

    ops.stateMax = zp12_juji_state_max;
    ops.stateSave = zp12_juji_state_save;
    ops.stateLoad = zp12_juji_state_load;

    ops.presetCount = zp12_juji_preset_count;
    ops.presetInfo = zp12_juji_preset_info;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
Zp12ModuleHost::Zp12ModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : jujidaw::fm1::Fm1ModuleHost(makeZp12MetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : jujidaw::fm1::Fm1ModuleHost(makeZp12CoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::zp12

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::zp12::makeZp12CoreOps();
    return true;
}
#endif
