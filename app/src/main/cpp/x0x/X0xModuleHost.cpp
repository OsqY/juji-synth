#include "X0xModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "x0x_bridge.h"
#endif

namespace jujidaw::x0x {

namespace {

jujidaw::fm1::Fm1CoreOps makeX0xMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = X0xModuleHost::kModuleId;
    ops.libraryName = "libfm1_x0x.so";
    ops.maxChannels = X0xModuleHost::kMaxChannels;
    ops.nativeSampleRate = X0xModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
void x0xTurnEncoderAdapter(int role, int32_t steps) {
    x0x_juji_turn_encoder(role, steps);
}

jujidaw::fm1::Fm1CoreOps makeX0xCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeX0xMetadataOps();

    ops.booted = x0x_juji_booted;
    ops.boot = x0x_juji_boot;
    ops.configureHost = x0x_juji_configure_host;
    ops.version = x0x_juji_version;

    ops.render = x0x_juji_render;
    ops.dispatchMidiNow = x0x_juji_dispatch_midi_now;
    ops.enqueueClockMidi = x0x_juji_enqueue_clock_midi;
    ops.allNotesOff = x0x_juji_all_notes_off;

    ops.setButtons = x0x_juji_set_buttons;
    ops.setKeys = x0x_juji_set_keys;
    ops.turnEncoder = x0xTurnEncoderAdapter;
    ops.setMaster = x0x_juji_set_master;
    ops.setPlay = x0x_juji_set_play;
    ops.setClockExternal = x0x_juji_set_clock_external;

    ops.selectTrack = x0x_juji_select_track;
    ops.resetChannelDefault = x0x_juji_reset_channel_default;
    ops.selectedTrack = x0x_juji_selected_track;
    ops.channelProgram = x0x_juji_channel_program;

    ops.screen = x0x_juji_screen;
    ops.screenDraws = x0x_juji_screen_draws;
    ops.ledButtons = x0x_juji_led_buttons;
    ops.ledKeys = x0x_juji_led_keys;
    ops.isPlaying = x0x_juji_is_playing;
    ops.bpm = x0x_juji_bpm;
    ops.voicesSounding = x0x_juji_voices_sounding;

    ops.stateMax = x0x_juji_state_max;
    ops.stateSave = x0x_juji_state_save;
    ops.stateLoad = x0x_juji_state_load;

    ops.presetCount = x0x_juji_preset_count;
    ops.presetInfo = x0x_juji_preset_info;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
X0xModuleHost::X0xModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : jujidaw::fm1::Fm1ModuleHost(makeX0xMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : jujidaw::fm1::Fm1ModuleHost(makeX0xCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::x0x

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::x0x::makeX0xCoreOps();
    return true;
}
#endif
