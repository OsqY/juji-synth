#ifndef JUJIDAW_TASTYWAVES_BRIDGE_H
#define JUJIDAW_TASTYWAVES_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int tastywaves_juji_booted(void);
int tastywaves_juji_boot(uint32_t seed, int skipSplash);
void tastywaves_juji_configure_host(void);
const char* tastywaves_juji_version(void);

void tastywaves_juji_render(float* left, float* right, uint32_t frames);
void tastywaves_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);
int tastywaves_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2);
void tastywaves_juji_all_notes_off(void);

void tastywaves_juji_set_buttons(uint32_t heldMask);
void tastywaves_juji_set_keys(uint32_t heldMask);
void tastywaves_juji_turn_encoder(int role, int32_t steps);
void tastywaves_juji_set_master(uint32_t level);
void tastywaves_juji_set_play(int on);
void tastywaves_juji_set_clock_external(int on);

int tastywaves_juji_channel_program(uint32_t channel);
uint32_t tastywaves_juji_preset_count(void);
int tastywaves_juji_preset_info(
    uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap);

const uint16_t* tastywaves_juji_screen(void);
uint32_t tastywaves_juji_screen_draws(void);
uint32_t tastywaves_juji_led_buttons(void);
uint32_t tastywaves_juji_led_keys(void);
int tastywaves_juji_is_playing(void);
uint32_t tastywaves_juji_bpm(void);
uint32_t tastywaves_juji_voices_sounding(void);

size_t tastywaves_juji_state_max(void);
size_t tastywaves_juji_state_save(uint8_t* dst, size_t cap);
int tastywaves_juji_state_load(const uint8_t* src, size_t len);

#ifdef __cplusplus
}
#endif

#endif  /* JUJIDAW_TASTYWAVES_BRIDGE_H */
