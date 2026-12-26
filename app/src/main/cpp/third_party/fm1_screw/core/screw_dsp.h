/* SPDX-License-Identifier: MIT
 * SCREW-1 Audio DSP Engine (Chopper + Slip Stutter + 808 + Tape/Echo FX) */
#pragma once

#include <stdint.h>
#include "screw_config.h"

typedef struct {
    uint32_t start;
    uint32_t end;
    int8_t   pitch_semi; /* -12..+12 */
    uint8_t  gain;       /* 0..127 */
    uint8_t  reverse;    /* 0 or 1 */
    uint8_t  pad;
} screw_slice_t;

typedef struct {
    /* Global Screw & FX parameters (0..127 except screw_pct) */
    int32_t screw_pct;     /* 50..125, default 74 */
    int32_t tape_lp;       /* 0..127 */
    int32_t chop_size;     /* 0..CHOP_COUNT-1 */
    int32_t drum_mix;      /* 0..127 */
    int32_t syrup_mix;     /* 0..127 */
    int32_t kick_decay;    /* 0..127 */
    int32_t kick_tune;     /* 0..127 */
    int32_t wow_amt;       /* 0..127 */
    int32_t crunch;        /* 0..127 */
    int32_t brake_speed;   /* 0..127 */
    int32_t crackle;       /* 0..127 */
    int32_t echo_fdbk;     /* 0..127 */
    int32_t echo_time;     /* 0..127 */
    uint8_t wow_on;        /* 0 or 1 */
    uint8_t song_mode;     /* 0 = CHOP loop mode, 1 = SONG full-track deck */
    uint8_t melody_mode;   /* 1 = chromatic 16-levels keyboard playing melody_slice */
    uint8_t melody_slice;  /* slice index used in MELO mode (0..15) */
    int8_t  step_pitch_semi; /* live/sequenced semitone offset (-12..+15) */
    uint8_t master_gain;   /* 0..127 */
    uint8_t slice_mode;    /* 0 = EVEN, 1 = TRANSIENT + zero-crossing */
    uint8_t sample_mute;   /* 1 = mute sample chopper (drums + echo ring) */
    uint8_t drum_mute;     /* 1 = mute 808/snare/hat layer */

    /* Slice table */
    screw_slice_t slices[SCREW_NUM_SLICES];
    uint8_t active_slice;

    /* Live FX bitmask (keys 16..23 / MIDI 52..59 / step FX) */
    uint32_t live_fx_mask;
    uint32_t step_fx_mask;

    /* Playhead telemetry for UI */
    uint32_t play_pos;
    uint32_t vinyl_angle;   /* Q8 angle 0..65535 */
    int32_t  brake_vel_q15; /* 0..32768 */
    int32_t  peak_l;
    int32_t  peak_r;
    uint8_t  voice_active;
} screw_dsp_t;

void screw_dsp_init(screw_dsp_t *d);
void screw_dsp_auto_slice(screw_dsp_t *d, uint32_t sample_len);
void screw_dsp_auto_slice_ex(screw_dsp_t *d, const int16_t *pcm, uint32_t sample_len, uint8_t transient_mode);
void screw_dsp_start_song(screw_dsp_t *d, uint32_t start_pos);
void screw_dsp_trigger_slice(screw_dsp_t *d, int slice_idx, int vel);
void screw_dsp_trigger_slice_pitched(screw_dsp_t *d, int slice_idx, int vel, int8_t pitch_offset);
void screw_dsp_trigger_drum(screw_dsp_t *d, uint32_t drum_mask, int vel);
void screw_dsp_stop_sample(screw_dsp_t *d);
void screw_dsp_all_off(screw_dsp_t *d);
void screw_dsp_render_stereo(screw_dsp_t *d,
                             int16_t *out_l,
                             int16_t *out_r,
                             uint32_t frames);
uint32_t screw_dsp_voices_sounding(const screw_dsp_t *d);
