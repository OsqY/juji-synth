/* SPDX-License-Identifier: MIT
 * SCREW-1 Platform Hardware Abstraction Layer
 * Matches fm1-base button/encoder/key enums for M-VAVE FM-1 (AC791N / pi32v2). */
#pragma once

#include <stdint.h>

#ifdef PLAT_HOST
#define PLAT_POOL
#define PLAT_SPARE
#else
#define PLAT_POOL  __attribute__((section(".pool")))
#define PLAT_SPARE __attribute__((section(".spare")))
#endif

#define SCREW_FACTORY_SAMPLES 65536u

#ifndef SCREW_USER_MAX_SAMPLES
#ifdef SCREW_HOST_LARGE_BUF
/* 8 full minutes @ 22050 Hz mono int16_t (~21 MB demand-paged .bss on host/juji-synth) */
#define SCREW_USER_MAX_SAMPLES 10584000u
#else
#define SCREW_USER_MAX_SAMPLES 65536u
#endif
#endif

#ifndef SCREW_MAX_SAMPLES
#define SCREW_MAX_SAMPLES SCREW_USER_MAX_SAMPLES
#endif

/* Panel buttons, matching fm1-base order */
enum {
    B_FX = 0,
    B_SEL,
    B_ENV,
    B_LFO,
    B_EDIT,
    B_GLO,
    B_HOME,
    B_SAVE,
    B_ARP,
    B_SEQ,
    B_PLAY,
    B_REC,
    B_OCTDN,
    B_OCTUP,
    NB
};

/* Panel encoders, matching fm1-base order */
enum {
    EN_SELECT = 0,
    EN_ALGO,
    EN_PRESET,
    EN_K1,
    EN_K2,
    EN_K3,
    EN_K4,
    NE
};

#define NKEYS 27
#define LCD_W 240
#define LCD_H 240

uint32_t plat_ms(void);
uint32_t plat_buttons(void);
uint32_t plat_keys(void);
int32_t  plat_enc(int role);
uint32_t plat_master(void);
void     plat_leds(uint32_t buttons, uint32_t keys);
void     plat_play_red(int red);
uint16_t *plat_lcd_fb(void);
void     plat_lcd_commit(void);
