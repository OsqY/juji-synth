#include "HortatorModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "hortator_bridge.h"
#endif

namespace jujidaw::hortator {

namespace {

jujidaw::fm1::Fm1CoreOps makeHortatorMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = HortatorModuleHost::kModuleId;
    ops.libraryName = "libfm1_hortator.so";
    ops.maxChannels = HortatorModuleHost::kMaxChannels;
    ops.busCount = 8;
    ops.nativeSampleRate = HortatorModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
void hortatorTurnEncoderAdapter(int role, int32_t steps) {
    if (role < 0) return;
    hortator_juji_turn_encoder(static_cast<uint32_t>(role), steps);
}

jujidaw::fm1::Fm1CoreOps makeHortatorCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeHortatorMetadataOps();

    ops.booted = hortator_juji_booted;
    ops.boot = hortator_juji_boot;
    ops.configureHost = hortator_juji_configure_host;
    ops.version = hortator_juji_version;

    ops.render = hortator_juji_render;
    ops.renderMultiBus = hortator_juji_render_multi_bus;
    ops.dispatchMidiNow = hortator_juji_dispatch_midi_now;
    ops.enqueueClockMidi = hortator_juji_enqueue_clock_midi;
    ops.allNotesOff = hortator_juji_all_notes_off;

    ops.setButtons = hortator_juji_set_buttons;
    ops.setKeys = hortator_juji_set_keys;
    ops.turnEncoder = hortatorTurnEncoderAdapter;
    ops.setMaster = hortator_juji_set_master;
    ops.setPlay = hortator_juji_set_play;
    ops.setClockExternal = hortator_juji_set_clock_external;

    ops.selectTrack = hortator_juji_select_track;
    ops.resetChannelDefault = hortator_juji_reset_channel_default;
    ops.selectedTrack = hortator_juji_selected_track;
    ops.channelEngPreset = hortator_juji_channel_eng_preset;
    ops.channelProgram = hortator_juji_channel_program;

    ops.screen = hortator_juji_screen;
    ops.screenDraws = hortator_juji_screen_draws;
    ops.ledButtons = hortator_juji_led_buttons;
    ops.ledKeys = hortator_juji_led_keys;
    ops.isPlaying = hortator_juji_is_playing;
    ops.bpm = hortator_juji_bpm;
    ops.voicesSounding = hortator_juji_voices_sounding;

    ops.stateMax = hortator_juji_state_max;
    ops.stateSave = hortator_juji_state_save;
    ops.stateLoad = hortator_juji_state_load;

    ops.presetCount = hortator_juji_preset_count;
    ops.presetInfo = hortator_juji_preset_info;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
HortatorModuleHost::HortatorModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : jujidaw::fm1::Fm1ModuleHost(makeHortatorMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : jujidaw::fm1::Fm1ModuleHost(makeHortatorCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::hortator

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::hortator::makeHortatorCoreOps();
    return true;
}
#endif
