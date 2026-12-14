#ifndef JUJIDAW_HORTATOR_BRIDGE_H
#define JUJIDAW_HORTATOR_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

enum {
    HORTATOR_MAX_TRACKS = 8,
    HORTATOR_KEY_COUNT = 27,
    HORTATOR_ENCODER_COUNT = 7,
    HORTATOR_SCREEN_WIDTH = 240,
    HORTATOR_SCREEN_HEIGHT = 240,
    HORTATOR_SAMPLE_RATE = 44100
};

int hortator_juji_booted(void);
int hortator_juji_boot(uint32_t seed, int skipSplash);
void hortator_juji_configure_host(void);
const char* hortator_juji_version(void);

void hortator_juji_render(float* left, float* right, uint32_t frames);
void hortator_juji_render_multi_bus(
    float* masterL, float* masterR,
    float* const* busL, float* const* busR,
    uint32_t busCount, uint32_t frames);
void hortator_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);
int hortator_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2);
void hortator_juji_all_notes_off(void);

void hortator_juji_set_buttons(uint32_t buttonMask);
void hortator_juji_set_keys(uint32_t keyMask);
void hortator_juji_turn_encoder(uint32_t encoderIndex, int32_t steps);
void hortator_juji_set_master(uint32_t raw0To1023);
void hortator_juji_set_play(int playing);
void hortator_juji_set_clock_external(int external);

void hortator_juji_select_track(uint32_t channel);
void hortator_juji_reset_channel_default(uint32_t channel);
int hortator_juji_selected_track(void);
int hortator_juji_channel_eng_preset(uint32_t channel, int* outEngine, int* outPreset);
int hortator_juji_channel_program(uint32_t channel);

const uint16_t* hortator_juji_screen(void);
uint32_t hortator_juji_screen_draws(void);
uint32_t hortator_juji_led_buttons(void);
uint32_t hortator_juji_led_keys(void);
int hortator_juji_is_playing(void);
uint32_t hortator_juji_bpm(void);
uint32_t hortator_juji_voices_sounding(void);

size_t hortator_juji_state_max(void);
size_t hortator_juji_state_save(uint8_t* dst, size_t cap);
int hortator_juji_state_load(const uint8_t* src, size_t len);

uint32_t hortator_juji_preset_count(void);
int hortator_juji_preset_info(uint32_t index, char* outName, size_t nameCap,
                              char* outCategory, size_t catCap);

#ifdef __cplusplus
}
#endif

#endif  // JUJIDAW_HORTATOR_BRIDGE_H
