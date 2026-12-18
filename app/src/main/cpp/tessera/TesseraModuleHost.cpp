#include "tessera/TesseraModuleHost.h"
#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
#include "tessera/tessera_bridge.h"
#endif

namespace jujidaw::tessera {

namespace {

jujidaw::fm1::Fm1CoreOps makeTesseraMetadataOps() {
    jujidaw::fm1::Fm1CoreOps ops{};
    ops.moduleId = TesseraModuleHost::kModuleId;
    ops.libraryName = "libfm1_tessera.so";
    ops.maxChannels = TesseraModuleHost::kMaxChannels;
    ops.busCount = 4;
    ops.nativeSampleRate = TesseraModuleHost::kNativeSampleRate;
    ops.encoderCount = 7;
    ops.keyCount = 27;
    ops.rgb565BigEndian = true;
    return ops;
}

#if !defined(JUJI_FM1_DYNAMIC_CORES) || defined(JUJI_FM1_BUILD_PLUGIN)
jujidaw::fm1::Fm1CoreOps makeTesseraCoreOps() {
    jujidaw::fm1::Fm1CoreOps ops = makeTesseraMetadataOps();

    ops.booted = tessera_juji_booted;
    ops.boot = tessera_juji_boot;
    ops.configureHost = tessera_juji_configure_host;
    ops.version = tessera_juji_version;

    ops.render = tessera_juji_render;
    ops.renderMultiBus = tessera_juji_render_multi_bus;
    ops.dispatchMidiNow = tessera_juji_dispatch_midi_now;
    ops.enqueueClockMidi = tessera_juji_enqueue_clock_midi;
    ops.allNotesOff = tessera_juji_all_notes_off;

    ops.setButtons = tessera_juji_set_buttons;
    ops.setKeys = tessera_juji_set_keys;
    ops.turnEncoder = tessera_juji_turn_encoder;
    ops.setMaster = tessera_juji_set_master;
    ops.setPlay = tessera_juji_set_play;
    ops.setClockExternal = tessera_juji_set_clock_external;

    ops.generate = tessera_juji_generate;
    ops.selectTrack = tessera_juji_select_track;
    ops.selectedTrack = tessera_juji_selected_track;
    ops.channelProgram = tessera_juji_channel_program;
    ops.genreCount = tessera_juji_genre_count;
    ops.genreName = tessera_juji_genre_name;

    ops.screen = tessera_juji_screen;
    ops.screenDraws = tessera_juji_screen_draws;
    ops.ledButtons = tessera_juji_led_buttons;
    ops.ledKeys = tessera_juji_led_keys;
    ops.isPlaying = tessera_juji_is_playing;
    ops.bpm = tessera_juji_bpm;
    ops.voicesSounding = tessera_juji_voices_sounding;

    ops.stateMax = tessera_juji_state_max;
    ops.stateSave = tessera_juji_state_save;
    ops.stateLoad = tessera_juji_state_load;
    return ops;
}
#endif

}  // namespace

#if !defined(JUJI_FM1_BUILD_PLUGIN)
TesseraModuleHost::TesseraModuleHost() noexcept
#if defined(JUJI_FM1_DYNAMIC_CORES)
    : Fm1ModuleHost(makeTesseraMetadataOps(), /*eagerBootOnInit=*/false) {}
#else
    : Fm1ModuleHost(makeTesseraCoreOps(), /*eagerBootOnInit=*/false) {}
#endif
#endif

}  // namespace jujidaw::tessera

#if defined(JUJI_FM1_BUILD_PLUGIN)
extern "C" __attribute__((visibility("default")))
bool fm1_core_get_ops(jujidaw::fm1::Fm1CoreOps* outOps) {
    if (outOps == nullptr) return false;
    *outOps = jujidaw::tessera::makeTesseraCoreOps();
    return true;
}
#endif
