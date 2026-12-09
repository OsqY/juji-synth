#include "CoralflowerModuleHost.h"
#include "coralflower_bridge.h"

namespace jujidaw::coralflower {

namespace {

jujidaw::fm1::Fm1CoreOps makeCoralflowerCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = CoralflowerModuleHost::kModuleId;
    ops.maxChannels = CoralflowerModuleHost::kMaxChannels;
    ops.nativeSampleRate = CoralflowerModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;

    ops.booted = coralflower_juji_booted;
    ops.boot = coralflower_juji_boot;
    ops.configureHost = coralflower_juji_configure_host;
    ops.version = coralflower_juji_version;

    ops.render = coralflower_juji_render;
    ops.dispatchMidiNow = coralflower_juji_dispatch_midi_now;
    ops.enqueueClockMidi = coralflower_juji_enqueue_clock_midi;
    ops.allNotesOff = coralflower_juji_all_notes_off;

    ops.setButtons = coralflower_juji_set_buttons;
    ops.setKeys = coralflower_juji_set_keys;
    ops.turnEncoder = coralflower_juji_turn_encoder;
    ops.setMaster = coralflower_juji_set_master;
    ops.setPlay = coralflower_juji_set_play;
    ops.setClockExternal = coralflower_juji_set_clock_external;

    ops.channelProgram = coralflower_juji_channel_program;

    ops.screen = coralflower_juji_screen;
    ops.screenDraws = coralflower_juji_screen_draws;
    ops.ledButtons = coralflower_juji_led_buttons;
    ops.ledKeys = coralflower_juji_led_keys;
    ops.isPlaying = coralflower_juji_is_playing;
    ops.bpm = coralflower_juji_bpm;
    ops.voicesSounding = coralflower_juji_voices_sounding;

    ops.stateMax = coralflower_juji_state_max;
    ops.stateSave = coralflower_juji_state_save;
    ops.stateLoad = coralflower_juji_state_load;

    ops.presetCount = coralflower_juji_preset_count;
    ops.presetInfo = coralflower_juji_preset_info;
    return ops;
}

}  // namespace

CoralflowerModuleHost::CoralflowerModuleHost() noexcept
    : jujidaw::fm1::Fm1ModuleHost(makeCoralflowerCoreOps(), /*eagerBootOnInit=*/false) {}

}  // namespace jujidaw::coralflower
