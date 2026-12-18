#include "DxsloopModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "dxsloop_bridge.h"
#endif

namespace jujidaw::dxsloop {

namespace {

jujidaw::fm1::Fm1CoreOps makeDxsloopMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = DxsloopModuleHost::kModuleId;
    ops.libraryName = "libfm1_dxsloop.so";
    ops.maxChannels = DxsloopModuleHost::kMaxChannels;
    ops.nativeSampleRate = DxsloopModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
void dxsloopTurnEncoderAdapter(int role, int32_t steps) {
    if (role < 0) return;
    dxsloop_juji_turn_encoder(static_cast<uint32_t>(role), steps);
}

jujidaw::fm1::Fm1CoreOps makeDxsloopCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeDxsloopMetadataOps();

    ops.booted = dxsloop_juji_booted;
    ops.boot = dxsloop_juji_boot;
    ops.configureHost = dxsloop_juji_configure_host;
    ops.version = dxsloop_juji_version;

    ops.render = dxsloop_juji_render;
    ops.dispatchMidiNow = dxsloop_juji_dispatch_midi_now;
    ops.enqueueClockMidi = dxsloop_juji_enqueue_clock_midi;
    ops.allNotesOff = dxsloop_juji_all_notes_off;

    ops.setButtons = dxsloop_juji_set_buttons;
    ops.setKeys = dxsloop_juji_set_keys;
    ops.turnEncoder = dxsloopTurnEncoderAdapter;
    ops.setMaster = dxsloop_juji_set_master;
    ops.setPlay = dxsloop_juji_set_play;
    ops.setClockExternal = dxsloop_juji_set_clock_external;

    ops.selectTrack = dxsloop_juji_select_track;
    ops.resetChannelDefault = dxsloop_juji_reset_channel_default;
    ops.selectedTrack = dxsloop_juji_selected_track;
    ops.channelEngPreset = dxsloop_juji_channel_eng_preset;
    ops.channelProgram = dxsloop_juji_channel_program;

    ops.screen = dxsloop_juji_screen;
    ops.screenDraws = dxsloop_juji_screen_draws;
    ops.ledButtons = dxsloop_juji_led_buttons;
    ops.ledKeys = dxsloop_juji_led_keys;
    ops.isPlaying = dxsloop_juji_is_playing;
    ops.bpm = dxsloop_juji_bpm;
    ops.voicesSounding = dxsloop_juji_voices_sounding;

    ops.stateMax = dxsloop_juji_state_max;
    ops.stateSave = dxsloop_juji_state_save;
    ops.stateLoad = dxsloop_juji_state_load;

    ops.presetCount = dxsloop_juji_preset_count;
    ops.presetInfo = dxsloop_juji_preset_info;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
DxsloopModuleHost::DxsloopModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : jujidaw::fm1::Fm1ModuleHost(makeDxsloopMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : jujidaw::fm1::Fm1ModuleHost(makeDxsloopCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::dxsloop

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::dxsloop::makeDxsloopCoreOps();
    return true;
}
#endif
