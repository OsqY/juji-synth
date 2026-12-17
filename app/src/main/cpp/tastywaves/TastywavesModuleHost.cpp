#include "tastywaves/TastywavesModuleHost.h"
#include "tastywaves/tastywaves_bridge.h"

namespace jujidaw::tastywaves {

namespace {

jujidaw::fm1::Fm1CoreOps makeTastywavesCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = TastywavesModuleHost::kModuleId;
    ops.maxChannels = TastywavesModuleHost::kMaxChannels;
    ops.nativeSampleRate = TastywavesModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = false;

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

}  // namespace

TastywavesModuleHost::TastywavesModuleHost() noexcept
    : Fm1ModuleHost(makeTastywavesCoreOps(), /*eagerBootOnInit=*/false) {}

}  // namespace jujidaw::tastywaves
