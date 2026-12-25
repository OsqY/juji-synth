/* SPDX-License-Identifier: MIT
 * SCREW-1 Sample Bank & Deterministic Factory Loop Synthesizer
 * Zero-copy active bank pointer: 128 KiB factory buffer, up to 8 min user slots on host/juji-synth. */
#pragma once

#include <stdint.h>
#include "screw_config.h"

typedef struct {
    int16_t  pcm[SCREW_FACTORY_SAMPLES];
    uint32_t len;
    char     name[SCREW_NAME_LEN];
    uint8_t  peaks[SCREW_PEAK_BINS];
    uint8_t  loaded;
} screw_factory_sample_t;

typedef struct {
    int16_t  pcm[SCREW_USER_MAX_SAMPLES];
    uint32_t len;
    char     name[SCREW_NAME_LEN];
    uint8_t  peaks[SCREW_PEAK_BINS];
    uint8_t  loaded;
} screw_user_sample_t;

void screw_samples_init(void);
void screw_samples_load_factory(int bank_idx);
int  screw_samples_select_bank(int bank_idx);
int  screw_samples_load_user_pcm(uint32_t slot,
                                 const int16_t *pcm,
                                 uint32_t frames,
                                 uint32_t src_sr,
                                 const char *name);

const int16_t *screw_samples_active_pcm(void);
uint32_t       screw_samples_active_len(void);
const uint8_t *screw_samples_active_peaks(void);
const char    *screw_samples_bank_name(int bank_idx);
int            screw_samples_bank_loaded(int bank_idx);
uint32_t       screw_samples_bank_len(int bank_idx);
