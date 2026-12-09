#ifndef JUJIDAW_AMB_BRIDGE_H
#define JUJIDAW_AMB_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int amb_juji_booted(void);
int amb_juji_boot(uint32_t seed, int skipSplash);
void amb_juji_configure_host(void);
const char* amb_juji_version(void);

void amb_juji_render(float* left, float* right, uint32_t frames);
void amb_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);
int amb_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2);
void amb_juji_all_notes_off(void);

void amb_juji_set_buttons(uint32_t heldMask);
void amb_juji_set_keys(uint32_t heldMask);
void amb_juji_turn_encoder(int role, int32_t steps);
void amb_juji_set_master(uint32_t level);
void amb_juji_set_play(int on);
void amb_juji_set_clock_external(int on);

int amb_juji_channel_program(uint32_t channel);

const uint16_t* amb_juji_screen(void);
uint32_t amb_juji_screen_draws(void);
uint32_t amb_juji_led_buttons(void);
uint32_t amb_juji_led_keys(void);
int amb_juji_is_playing(void);
uint32_t amb_juji_bpm(void);
uint32_t amb_juji_voices_sounding(void);

size_t amb_juji_state_max(void);
size_t amb_juji_state_save(uint8_t* dst, size_t cap);
int amb_juji_state_load(const uint8_t* src, size_t len);

uint32_t amb_juji_preset_count(void);
int amb_juji_preset_info(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap);

#ifdef __cplusplus
}
#endif

#endif /* JUJIDAW_AMB_BRIDGE_H */
