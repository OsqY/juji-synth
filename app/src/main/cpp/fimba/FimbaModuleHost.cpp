#include "FimbaModuleHost.h"
#include "fimba_bridge.h"

namespace jujidaw::fimba {

namespace {

void fimbaTurnEncoderAdapter(int role, int32_t steps) {
    fimba_juji_turn_encoder(role, steps);
}

jujidaw::fm1::Fm1CoreOps makeFimbaCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = FimbaModuleHost::kModuleId;
    ops.maxChannels = FimbaModuleHost::kMaxChannels;
    ops.nativeSampleRate = FimbaModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;

    ops.booted = fimba_juji_booted;
    ops.boot = fimba_juji_boot;
    ops.configureHost = fimba_juji_configure_host;
    ops.version = fimba_juji_version;

    ops.render = fimba_juji_render;
    ops.dispatchMidiNow = fimba_juji_dispatch_midi_now;
    ops.enqueueClockMidi = fimba_juji_enqueue_clock_midi;
    ops.allNotesOff = fimba_juji_all_notes_off;

    ops.setButtons = fimba_juji_set_buttons;
    ops.setKeys = fimba_juji_set_keys;
    ops.turnEncoder = fimbaTurnEncoderAdapter;
    ops.setMaster = fimba_juji_set_master;
    ops.setPlay = fimba_juji_set_play;
    ops.setClockExternal = fimba_juji_set_clock_external;

    ops.resetChannelDefault = fimba_juji_reset_channel_default;
    ops.channelProgram = fimba_juji_channel_program;

    ops.screen = fimba_juji_screen;
    ops.screenDraws = fimba_juji_screen_draws;
    ops.ledButtons = fimba_juji_led_buttons;
    ops.ledKeys = fimba_juji_led_keys;
    ops.isPlaying = fimba_juji_is_playing;
    ops.bpm = fimba_juji_bpm;
    ops.voicesSounding = fimba_juji_voices_sounding;

    ops.stateMax = fimba_juji_state_max;
    ops.stateSave = fimba_juji_state_save;
    ops.stateLoad = fimba_juji_state_load;

    ops.presetCount = fimba_juji_preset_count;
    ops.presetInfo = fimba_juji_preset_info;
    return ops;
}

}  // namespace

FimbaModuleHost::FimbaModuleHost() noexcept
    : jujidaw::fm1::Fm1ModuleHost(makeFimbaCoreOps(), /*eagerBootOnInit=*/false) {}

}  // namespace jujidaw::fimba
