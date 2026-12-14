#include "JiantModuleHost.h"
#include "jiant_bridge.h"

namespace jujidaw::jiant {

namespace {

void jiantTurnEncoderAdapter(int role, int32_t steps) {
    jiant_encoder(static_cast<enum jiant_encoder>(role), steps);
}

int jiantEnqueueClockMidiAdapter(uint8_t status, uint8_t d1, uint8_t d2) {
    return jiant_midi(status, d1, d2);
}

jujidaw::fm1::Fm1CoreOps makeJiantCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = "jiant";
    ops.maxChannels = JiantModuleHost::kMaxChannels;
    ops.busCount = 6;
    ops.nativeSampleRate = JiantModuleHost::kNativeSampleRate;
    ops.encoderCount = static_cast<int>(JIANT_NENCODERS);
    ops.keyCount = static_cast<int>(JIANT_KEYS);
    ops.rgb565BigEndian = true;

    ops.booted = jiant_booted;
    ops.boot = jiant_boot;
    ops.configureHost = jiant_juji_configure_multitimbral;
    ops.version = jiant_version;

    ops.render = jiant_render;
    ops.renderMultiBus = jiant_juji_render_multi_bus;
    ops.dispatchMidiNow = jiant_juji_dispatch_midi_now;
    ops.enqueueClockMidi = jiantEnqueueClockMidiAdapter;
    ops.allNotesOff = jiant_juji_all_notes_off;

    ops.setButtons = jiant_buttons;
    ops.setKeys = jiant_keys;
    ops.turnEncoder = jiantTurnEncoderAdapter;
    ops.setMaster = jiant_master;
    ops.setPlay = jiant_play;
    ops.setClockExternal = jiant_clock_external;

    ops.generate = jiant_generate;
    ops.selectSong = jiant_song_select;
    ops.selectTrack = jiant_juji_select_track;
    ops.resetChannelDefault = jiant_juji_reset_channel_default;
    ops.selectedTrack = jiant_juji_selected_track;
    ops.channelEngPreset = jiant_juji_channel_eng_preset;
    ops.channelProgram = jiant_juji_channel_program;

    ops.screen = jiant_screen;
    ops.screenDraws = jiant_screen_draws;
    ops.ledButtons = jiant_led_buttons;
    ops.ledKeys = jiant_led_keys;
    ops.isPlaying = jiant_playing;
    ops.bpm = jiant_bpm;
    ops.voicesSounding = jiant_voices_sounding;

    ops.stateMax = jiant_state_max;
    ops.stateSave = jiant_state_save;
    ops.stateLoad = jiant_state_load;

    ops.presetCount = jiant_juji_preset_count;
    ops.presetInfo = jiant_juji_preset_info;
    ops.genreCount = jiant_genre_count;
    ops.genreName = jiant_genre_name;
    return ops;
}

}  // namespace

JiantModuleHost::JiantModuleHost() noexcept
    : jujidaw::fm1::Fm1ModuleHost(makeJiantCoreOps(), /*eagerBootOnInit=*/false) {}

}  // namespace jujidaw::jiant
