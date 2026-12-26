/* SPDX-License-Identifier: MIT
 * SCREW-1 Top-Level Firmware Application API */
#pragma once

#include <stddef.h>
#include <stdint.h>
#include "screw_config.h"

void     screw_init(uint32_t seed);
void     screw_step_ms(void);
void     screw_render_stereo_i16(int16_t *out_l, int16_t *out_r, uint32_t frames);
void     screw_midi_in(uint8_t status, uint8_t d1, uint8_t d2);
void     screw_all_notes_off(void);

void     screw_set_play(int on);
void     screw_set_clock_external(int on);
void     screw_set_master(uint32_t level_0_to_127);
void     screw_select_pattern(int pat_idx);
void     screw_select_bank(int bank_idx);
void     screw_set_screen(int screen);
int      screw_load_user_sample(uint32_t slot,
                                const int16_t *pcm,
                                uint32_t frames,
                                uint32_t src_sr,
                                const char *name);

int      screw_is_playing(void);
int      screw_is_song_mode(void);
int      screw_is_melody_mode(void);
int      screw_is_sample_muted(void);
int      screw_is_drum_muted(void);
int      screw_slice_mode(void);
uint32_t screw_bpm(void);
uint32_t screw_voices_sounding(void);
uint32_t screw_screen_draws(void);
int      screw_current_pattern(void);
int      screw_current_bank(void);
int      screw_current_screw_pct(void);
int32_t  screw_brake_velocity_q15(void);

uint32_t screw_preset_count(void);
int      screw_preset_info(uint32_t index,
                           char *name_buf, size_t name_cap,
                           char *eng_buf, size_t eng_cap);

size_t   screw_state_max(void);
size_t   screw_state_save(uint8_t *dst, size_t cap);
int      screw_state_load(const uint8_t *src, size_t len);
