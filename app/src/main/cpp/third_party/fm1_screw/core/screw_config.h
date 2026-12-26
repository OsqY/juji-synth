/* SPDX-License-Identifier: MIT
 * SCREW-1 Core Constants & Pure Integer Fixed-Point Helpers
 * Zero malloc, zero double, zero 64-bit divisions. */
#pragma once

#include <stdint.h>
#include "plat.h"

#define SCREW_OUT_SR            44100u
#define SCREW_SAMPLE_SR         22050u
#define SCREW_BLOCK             64u
#define SCREW_NUM_SLICES        16u
#define SCREW_NUM_STEPS         16u
#define SCREW_NUM_FACTORY_BANKS 12u
#define SCREW_NUM_USER_SLOTS    2u
#define SCREW_NUM_BANKS         (SCREW_NUM_FACTORY_BANKS + SCREW_NUM_USER_SLOTS)
#define SCREW_NUM_PATTERNS      16u
#define SCREW_PEAK_BINS         160u
#define SCREW_NAME_LEN          20u

#define SCREW_SPEED_MIN         50
#define SCREW_SPEED_MAX         125
#define SCREW_SPEED_DEFAULT     74

#define SCREW_SLIP_LEN          22050u
#define SCREW_ECHO_L_LEN        16384u
#define SCREW_ECHO_R_LEN        12288u

/* Screens */
enum {
    SCR_HOME = 0,
    SCR_EDIT = 1,
    SCR_ENV  = 2,
    SCR_FX   = 3,
    SCR_SEQ  = 4,
    SCR_GLO  = 5,
    SCR_COUNT
};

/* Chop size divisions (relative to 16th/beat grid) */
enum {
    CHOP_1_1  = 0,
    CHOP_1_2  = 1,
    CHOP_1_4  = 2,
    CHOP_1_8  = 3,
    CHOP_1_16 = 4,
    CHOP_TRIP = 5,
    CHOP_COUNT
};

/* Performance / Step FX types */
enum {
    SFX_NONE   = 0,
    SFX_CHOP2  = 1,
    SFX_STUT4  = 2,
    SFX_STUT8  = 3,
    SFX_STUT16 = 4,
    SFX_BRAKE  = 5,
    SFX_REV    = 6,
    SFX_DROP   = 7,
    SFX_HALF   = 8,
    SFX_COUNT
};

/* Drum trigger bitmask */
#define DRUM_KICK_808  (1u << 0)
#define DRUM_SNARE     (1u << 1)
#define DRUM_HAT       (1u << 2)
#define DRUM_HAT_ROLL  (1u << 3)

/* Active live FX mask bits (keys 16..23 / MIDI 52..59) */
#define FX_BIT_CHOP2   (1u << 0)
#define FX_BIT_STUT4   (1u << 1)
#define FX_BIT_STUT8   (1u << 2)
#define FX_BIT_STUT16  (1u << 3)
#define FX_BIT_BRAKE   (1u << 4)
#define FX_BIT_REV     (1u << 5)
#define FX_BIT_DROP    (1u << 6)
#define FX_BIT_HALF    (1u << 7)

static inline int32_t screw_clamp32(int32_t v, int32_t lo, int32_t hi) {
    return (v < lo) ? lo : (v > hi) ? hi : v;
}

static inline int16_t screw_sat16(int32_t v) {
    if (v > 32767) return 32767;
    if (v < -32768) return -32768;
    return (int16_t)v;
}

static inline uint32_t screw_rng32(uint32_t *state) {
    uint32_t x = *state;
    if (x == 0u) x = 0x5C8E19A7u;
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    *state = x;
    return x;
}

/* Soft cubic tape saturation in Q15: x - x^3/3, input/output in [-32768..32767] */
static inline int32_t screw_softclip(int32_t x) {
    if (x > 32767) return 21845;
    if (x < -32768) return -21845;
    int32_t x2 = (x * x) >> 15;
    int32_t x3 = (x2 * x) >> 15;
    return x - (x3 / 3);
}

/* Sine LUT (256-entry full wave, Q15) defined in screw_dsp.c */
int16_t screw_sin_q15(uint8_t phase8);
/* Pitch ratio LUT for semitones -12..+15 in Q16 (65536 = 1.0x) */
uint32_t screw_semi_ratio_q16(int32_t semi);
/* MIDI note (24..84) to Q16 phase increment per 44100 Hz sample (16-bit full cycle = 65536) */
uint32_t screw_midi_phase_inc_q16(int32_t note);
