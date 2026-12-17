#ifndef JUJIDAW_TESSERA_BRIDGE_H
#define JUJIDAW_TESSERA_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int tessera_juji_booted(void);
int tessera_juji_boot(uint32_t seed, int skipSplash);
void tessera_juji_configure_host(void);
const char* tessera_juji_version(void);

void tessera_juji_render(float* left, float* right, uint32_t frames);
void tessera_juji_render_multi_bus(
    float* masterL, float* masterR,
    float* const* busL, float* const* busR,
    uint32_t busCount, uint32_t frames);
void tessera_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);
int tessera_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2);
void tessera_juji_all_notes_off(void);

void tessera_juji_set_buttons(uint32_t heldMask);
void tessera_juji_set_keys(uint32_t heldMask);
void tessera_juji_turn_encoder(int role, int32_t steps);
void tessera_juji_set_master(uint32_t level);
void tessera_juji_set_play(int on);
void tessera_juji_set_clock_external(int on);

void tessera_juji_generate(uint32_t genre, uint32_t seed, uint32_t energy, uint32_t form);
void tessera_juji_select_track(uint32_t channel);
int tessera_juji_selected_track(void);
int tessera_juji_channel_program(uint32_t channel);
uint32_t tessera_juji_genre_count(void);
const char* tessera_juji_genre_name(uint32_t index);

const uint16_t* tessera_juji_screen(void);
uint32_t tessera_juji_screen_draws(void);
uint32_t tessera_juji_led_buttons(void);
uint32_t tessera_juji_led_keys(void);
int tessera_juji_is_playing(void);
uint32_t tessera_juji_bpm(void);
uint32_t tessera_juji_voices_sounding(void);

size_t tessera_juji_state_max(void);
size_t tessera_juji_state_save(uint8_t* dst, size_t cap);
int tessera_juji_state_load(const uint8_t* src, size_t len);

#ifdef __cplusplus
}
#endif

#endif  /* JUJIDAW_TESSERA_BRIDGE_H */
