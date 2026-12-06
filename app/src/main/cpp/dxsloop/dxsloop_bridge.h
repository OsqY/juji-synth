#ifndef JUJIDAW_DXSLOOP_BRIDGE_H
#define JUJIDAW_DXSLOOP_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

enum {
    DXSLOOP_MAX_TRACKS = 4,
    DXSLOOP_KEY_COUNT = 27,
    DXSLOOP_ENCODER_COUNT = 7,
    DXSLOOP_SCREEN_WIDTH = 240,
    DXSLOOP_SCREEN_HEIGHT = 240,
    DXSLOOP_SAMPLE_RATE = 44100
};

int dxsloop_juji_booted(void);
int dxsloop_juji_boot(uint32_t seed, int skipSplash);
void dxsloop_juji_configure_host(void);
const char* dxsloop_juji_version(void);

void dxsloop_juji_render(float* left, float* right, uint32_t frames);
void dxsloop_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);
int dxsloop_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2);
void dxsloop_juji_all_notes_off(void);

void dxsloop_juji_set_buttons(uint32_t buttonMask);
void dxsloop_juji_set_keys(uint32_t keyMask);
void dxsloop_juji_turn_encoder(uint32_t encoderIndex, int32_t steps);
void dxsloop_juji_set_master(uint32_t raw0To1023);
void dxsloop_juji_set_play(int playing);
void dxsloop_juji_set_clock_external(int external);

void dxsloop_juji_select_track(uint32_t channel);
void dxsloop_juji_reset_channel_default(uint32_t channel);
int dxsloop_juji_selected_track(void);
int dxsloop_juji_channel_eng_preset(uint32_t channel, int* outEngine, int* outPreset);
int dxsloop_juji_channel_program(uint32_t channel);

const uint16_t* dxsloop_juji_screen(void);
uint32_t dxsloop_juji_screen_draws(void);
uint32_t dxsloop_juji_led_buttons(void);
uint32_t dxsloop_juji_led_keys(void);
int dxsloop_juji_is_playing(void);
uint32_t dxsloop_juji_bpm(void);
uint32_t dxsloop_juji_voices_sounding(void);

size_t dxsloop_juji_state_max(void);
size_t dxsloop_juji_state_save(uint8_t* dst, size_t cap);
int dxsloop_juji_state_load(const uint8_t* src, size_t len);

uint32_t dxsloop_juji_preset_count(void);
int dxsloop_juji_preset_info(uint32_t index, char* outName, size_t nameCap,
                             char* outCategory, size_t catCap);

#ifdef __cplusplus
}
#endif

#endif  // JUJIDAW_DXSLOOP_BRIDGE_H
