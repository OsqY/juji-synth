#ifndef JUJIDAW_LOOM_BRIDGE_H
#define JUJIDAW_LOOM_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int loom_juji_booted(void);
int loom_juji_boot(uint32_t seed, int skipSplash);
void loom_juji_configure_host(void);
const char* loom_juji_version(void);

void loom_juji_render(float* left, float* right, uint32_t frames);
void loom_juji_render_multi_bus(
    float* masterL,
    float* masterR,
    float* const* busL,
    float* const* busR,
    uint32_t busCount,
    uint32_t frames);
void loom_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);
int loom_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2);
void loom_juji_all_notes_off(void);

void loom_juji_set_buttons(uint32_t heldMask);
void loom_juji_set_keys(uint32_t heldMask);
void loom_juji_turn_encoder(int role, int32_t steps);
void loom_juji_set_master(uint32_t level);
void loom_juji_set_play(int on);
void loom_juji_set_clock_external(int on);

void loom_juji_select_track(uint32_t channel);
int loom_juji_selected_track(void);
int loom_juji_channel_program(uint32_t channel);

const uint16_t* loom_juji_screen(void);
uint32_t loom_juji_screen_draws(void);
uint32_t loom_juji_led_buttons(void);
uint32_t loom_juji_led_keys(void);
int loom_juji_is_playing(void);
uint32_t loom_juji_bpm(void);
uint32_t loom_juji_voices_sounding(void);

size_t loom_juji_state_max(void);
size_t loom_juji_state_save(uint8_t* dst, size_t cap);
int loom_juji_state_load(const uint8_t* src, size_t len);

uint32_t loom_juji_preset_count(void);
int loom_juji_preset_info(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap);

#ifdef __cplusplus
}
#endif

#endif  /* JUJIDAW_LOOM_BRIDGE_H */
