#ifndef JUJIDAW_X0X_BRIDGE_H
#define JUJIDAW_X0X_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int x0x_juji_booted(void);
int x0x_juji_boot(uint32_t seed, int skipSplash);
void x0x_juji_configure_host(void);
const char* x0x_juji_version(void);

void x0x_juji_render(float* left, float* right, uint32_t frames);
void x0x_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);
int x0x_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2);
void x0x_juji_all_notes_off(void);

void x0x_juji_set_buttons(uint32_t heldMask);
void x0x_juji_set_keys(uint32_t heldMask);
void x0x_juji_turn_encoder(int role, int32_t steps);
void x0x_juji_set_master(uint32_t level);
void x0x_juji_set_play(int on);
void x0x_juji_set_clock_external(int on);

void x0x_juji_select_track(uint32_t channel);
void x0x_juji_reset_channel_default(uint32_t channel);
int x0x_juji_selected_track(void);
int x0x_juji_channel_program(uint32_t channel);

const uint16_t* x0x_juji_screen(void);
uint32_t x0x_juji_screen_draws(void);
uint32_t x0x_juji_led_buttons(void);
uint32_t x0x_juji_led_keys(void);
int x0x_juji_is_playing(void);
uint32_t x0x_juji_bpm(void);
uint32_t x0x_juji_voices_sounding(void);

size_t x0x_juji_state_max(void);
size_t x0x_juji_state_save(uint8_t* dst, size_t cap);
int x0x_juji_state_load(const uint8_t* src, size_t len);

uint32_t x0x_juji_preset_count(void);
int x0x_juji_preset_info(
    uint32_t index,
    char* nameBuf,
    size_t nameCap,
    char* engineBuf,
    size_t engineCap);

#ifdef __cplusplus
}
#endif

#endif /* JUJIDAW_X0X_BRIDGE_H */
