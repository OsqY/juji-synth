#ifndef JUJIDAW_SCREW_BRIDGE_H
#define JUJIDAW_SCREW_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int screw_juji_booted(void);
int screw_juji_boot(uint32_t seed, int skipSplash);
void screw_juji_configure_host(void);
const char* screw_juji_version(void);

void screw_juji_render(float* left, float* right, uint32_t frames);
void screw_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);
int screw_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2);
void screw_juji_all_notes_off(void);

void screw_juji_set_buttons(uint32_t heldMask);
void screw_juji_set_keys(uint32_t heldMask);
void screw_juji_turn_encoder(int role, int32_t steps);
void screw_juji_set_master(uint32_t level);
void screw_juji_set_play(int on);
void screw_juji_set_clock_external(int on);

int screw_juji_channel_program(uint32_t channel);
uint32_t screw_juji_preset_count(void);
int screw_juji_preset_info(
    uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap);

const uint16_t* screw_juji_screen(void);
uint32_t screw_juji_screen_draws(void);
uint32_t screw_juji_led_buttons(void);
uint32_t screw_juji_led_keys(void);
int screw_juji_is_playing(void);
uint32_t screw_juji_bpm(void);
uint32_t screw_juji_voices_sounding(void);

size_t screw_juji_state_max(void);
size_t screw_juji_state_save(uint8_t* dst, size_t cap);
int screw_juji_state_load(const uint8_t* src, size_t len);

int screw_juji_load_user_sample(
    uint32_t slot,
    const int16_t* pcm,
    uint32_t frames,
    uint32_t sampleRate,
    const char* name);
int screw_juji_prepare_user_sample(
    uint32_t slot,
    const int16_t* pcm,
    uint32_t frames,
    uint32_t sampleRate,
    const char* name);
int screw_juji_commit_user_sample(void);

#ifdef __cplusplus
}
#endif

#endif  /* JUJIDAW_SCREW_BRIDGE_H */
