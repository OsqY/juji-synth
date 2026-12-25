/* SPDX-License-Identifier: MIT
 * SCREW-1 16-Step Chop, FX & 808 Sequencer */
#pragma once

#include <stdint.h>
#include "screw_config.h"
#include "screw_dsp.h"

typedef struct {
    int8_t  slice;      /* -1 = rest/hold, 0..15 = trigger slice */
    uint8_t fx;         /* SFX_* */
    uint8_t drums;      /* DRUM_* bitmask */
    uint8_t vel;        /* 1..127 */
    int8_t  pitch_semi; /* chromatic melody offset (-12..+15) */
    uint8_t pad[3];
} screw_step_t;

typedef struct {
    char         name[SCREW_NAME_LEN];
    uint16_t     base_bpm;
    screw_step_t steps[SCREW_NUM_STEPS];
} screw_pattern_t;

typedef struct {
    screw_pattern_t patterns[SCREW_NUM_PATTERNS];
    uint8_t cur_pat;
    uint8_t cur_step;
    uint8_t step_cursor;
    uint8_t playing;
    uint8_t recording;
    uint8_t auto_chop;
    uint8_t quantize;
    uint8_t clock_external;
    uint8_t midi_tick_acc;
    uint32_t sample_acc;
    uint32_t samples_per_step;
    int8_t   pending_slice;
    int8_t   pending_pitch;
} screw_seq_t;

void screw_seq_init(screw_seq_t *sq);
void screw_seq_load_pattern(screw_seq_t *sq, int pat_idx);
void screw_seq_update_tempo(screw_seq_t *sq, int32_t screw_pct);
uint32_t screw_seq_effective_bpm(const screw_seq_t *sq, int32_t screw_pct);
void screw_seq_set_play(screw_seq_t *sq, int on, screw_dsp_t *d);
void screw_seq_trigger_step(screw_seq_t *sq, uint8_t step_idx, screw_dsp_t *d);
void screw_seq_advance_samples(screw_seq_t *sq, uint32_t frames, screw_dsp_t *d);
void screw_seq_midi_clock(screw_seq_t *sq, uint8_t status, screw_dsp_t *d);
const char *screw_seq_pattern_name(const screw_seq_t *sq, int pat_idx);
