/* SPDX-License-Identifier: MIT
 * SCREW-1 Sequencer with 16 Chopped & Screwed Starter Patterns
 * Pure integer C99: zero malloc, zero double, zero 64-bit divisions. */
#include "screw_seq.h"

static void copy_pat_name(char *dst, const char *src) {
    uint32_t i = 0u;
    while (i + 1u < SCREW_NAME_LEN && src[i] != '\0') {
        dst[i] = src[i];
        i++;
    }
    dst[i] = '\0';
}

static void init_starter_patterns(screw_seq_t *sq) {
    uint32_t p, s;
    static const char *const NAMES[SCREW_NUM_PATTERNS] = {
        "H-TOWN BOUNCE",
        "DOUBLE CHOP",
        "SYRUP SLOW JAM",
        "MEMPHIS STUT",
        "BRAKE & DROP",
        "TRILL 808 ROLL",
        "REVERSE SWIRL",
        "FREE CHOP BLANK",
        "PURPLE LEAN",
        "SCREW TAPE CUT",
        "CANDY PAINT",
        "SWANG & BANG",
        "DIRTY SOUTH 3/4",
        "PHONK CHOPPER",
        "PHANTOM BRAKE",
        "CHOPPED OUTRO"
    };
    static const uint16_t BPMS[SCREW_NUM_PATTERNS] = {
        118u, 112u, 102u, 126u, 114u, 120u, 108u, 110u,
        106u, 116u, 122u, 115u, 104u, 130u, 100u, 96u
    };

    for (p = 0u; p < SCREW_NUM_PATTERNS; p++) {
        copy_pat_name(sq->patterns[p].name, NAMES[p]);
        sq->patterns[p].base_bpm = BPMS[p];
        for (s = 0u; s < SCREW_NUM_STEPS; s++) {
            sq->patterns[p].steps[s].slice = -1;
            sq->patterns[p].steps[s].fx = SFX_NONE;
            sq->patterns[p].steps[s].drums = 0u;
            sq->patterns[p].steps[s].vel = 110u;
            sq->patterns[p].steps[s].pitch_semi = 0;
            sq->patterns[p].steps[s].pad[0] = 0u;
            sq->patterns[p].steps[s].pad[1] = 0u;
            sq->patterns[p].steps[s].pad[2] = 0u;
        }
    }

    /* 0: H-TOWN BOUNCE */
    {
        static const int8_t sl[16] = {0, -1, 1, -1, 2, 2, 3, -1, 4, -1, 5, -1, 6, -1, 7, 7};
        static const uint8_t fx[16] = {0, 0, 0, 0, 0, SFX_CHOP2, 0, 0, 0, 0, 0, 0, 0, SFX_REV, 0, 0};
        static const uint8_t dr[16] = {
            DRUM_KICK_808 | DRUM_HAT, DRUM_HAT, DRUM_HAT, 0,
            DRUM_SNARE | DRUM_HAT, 0, DRUM_KICK_808 | DRUM_HAT, DRUM_HAT,
            DRUM_KICK_808 | DRUM_HAT, 0, DRUM_KICK_808 | DRUM_HAT, 0,
            DRUM_SNARE | DRUM_HAT, 0, DRUM_HAT, DRUM_HAT_ROLL
        };
        for (s = 0u; s < 16u; s++) {
            sq->patterns[0].steps[s].slice = sl[s];
            sq->patterns[0].steps[s].fx = fx[s];
            sq->patterns[0].steps[s].drums = dr[s];
        }
    }

    /* 1: DOUBLE CHOP */
    {
        static const int8_t sl[16] = {0, 0, 2, -1, 4, 4, 4, -1, 8, 8, 10, -1, 12, 12, 14, -1};
        static const uint8_t fx[16] = {0, SFX_CHOP2, 0, 0, 0, SFX_CHOP2, SFX_STUT4, 0, 0, SFX_CHOP2, 0, 0, 0, SFX_STUT8, 0, SFX_DROP};
        static const uint8_t dr[16] = {
            DRUM_KICK_808 | DRUM_HAT, 0, DRUM_HAT, 0,
            DRUM_SNARE | DRUM_HAT, 0, DRUM_KICK_808, DRUM_HAT,
            DRUM_KICK_808 | DRUM_HAT, 0, DRUM_HAT, 0,
            DRUM_SNARE | DRUM_HAT, 0, DRUM_HAT_ROLL, 0
        };
        for (s = 0u; s < 16u; s++) {
            sq->patterns[1].steps[s].slice = sl[s];
            sq->patterns[1].steps[s].fx = fx[s];
            sq->patterns[1].steps[s].drums = dr[s];
        }
    }

    /* 2: SYRUP SLOW JAM */
    {
        static const int8_t sl[16] = {0, -1, -1, -1, 4, -1, -1, 5, 8, -1, -1, -1, 12, -1, 10, -1};
        static const uint8_t dr[16] = {
            DRUM_KICK_808 | DRUM_HAT, 0, 0, DRUM_HAT,
            DRUM_SNARE, 0, DRUM_KICK_808, 0,
            DRUM_KICK_808 | DRUM_HAT, 0, 0, 0,
            DRUM_SNARE | DRUM_HAT, 0, 0, DRUM_HAT
        };
        for (s = 0u; s < 16u; s++) {
            sq->patterns[2].steps[s].slice = sl[s];
            sq->patterns[2].steps[s].drums = dr[s];
        }
        sq->patterns[2].steps[14].fx = SFX_HALF;
    }

    /* 3: MEMPHIS STUT */
    {
        for (s = 0u; s < 16u; s++) {
            sq->patterns[3].steps[s].slice = (int8_t)(s & 7u);
            sq->patterns[3].steps[s].drums = (s % 4u == 0u) ? DRUM_KICK_808 : 0u;
            if (s == 4u || s == 12u) sq->patterns[3].steps[s].drums |= DRUM_SNARE;
            if ((s & 1u) == 0u) sq->patterns[3].steps[s].drums |= DRUM_HAT;
            if (s == 7u || s == 15u) sq->patterns[3].steps[s].fx = SFX_STUT16;
            if (s == 11u) sq->patterns[3].steps[s].fx = SFX_STUT8;
        }
    }

    /* 4: BRAKE & DROP */
    {
        static const int8_t sl[16] = {0, -1, 4, -1, 8, -1, 6, -1, 12, -1, 14, -1, 14, -1, -1, -1};
        static const uint8_t fx[16] = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, SFX_BRAKE, SFX_BRAKE, SFX_DROP, SFX_DROP};
        for (s = 0u; s < 16u; s++) {
            sq->patterns[4].steps[s].slice = sl[s];
            sq->patterns[4].steps[s].fx = fx[s];
            if (s == 0u || s == 6u || s == 8u) sq->patterns[4].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[4].steps[s].drums |= DRUM_SNARE;
            sq->patterns[4].steps[s].drums |= DRUM_HAT;
        }
    }

    /* 5: TRILL 808 ROLL */
    {
        for (s = 0u; s < 16u; s++) {
            sq->patterns[5].steps[s].slice = (int8_t)((s / 2u) * 2u);
            if (s == 0u || s == 3u || s == 6u || s == 8u || s == 11u || s == 14u)
                sq->patterns[5].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[5].steps[s].drums |= DRUM_SNARE;
            sq->patterns[5].steps[s].drums |= (s >= 12u) ? DRUM_HAT_ROLL : DRUM_HAT;
        }
    }

    /* 6: REVERSE SWIRL */
    {
        for (s = 0u; s < 16u; s++) {
            sq->patterns[6].steps[s].slice = (int8_t)(15u - s);
            sq->patterns[6].steps[s].fx = (s & 1u) ? SFX_REV : SFX_NONE;
            if (s % 4u == 0u) sq->patterns[6].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[6].steps[s].drums |= DRUM_SNARE;
        }
    }
    /* 7: FREE CHOP BLANK (already empty) */

    /* 8: PURPLE LEAN */
    {
        static const int8_t sl[16] = {0, -1, 0, -1, 2, -1, 3, -1, 4, -1, 4, -1, 6, -1, 5, -1};
        static const uint8_t fx[16] = {0, 0, SFX_HALF, 0, 0, 0, SFX_CHOP2, 0, 0, 0, SFX_HALF, 0, 0, 0, SFX_REV, 0};
        for (s = 0u; s < 16u; s++) {
            sq->patterns[8].steps[s].slice = sl[s];
            sq->patterns[8].steps[s].fx = fx[s];
            if (s == 0u || s == 7u || s == 8u) sq->patterns[8].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[8].steps[s].drums |= DRUM_SNARE;
            if ((s & 1u) == 0u) sq->patterns[8].steps[s].drums |= DRUM_HAT;
        }
    }

    /* 9: SCREW TAPE CUT */
    {
        static const int8_t sl[16] = {0, 0, 4, 4, 8, 8, 12, -1, 2, 2, 6, 6, 10, 10, 14, -1};
        static const uint8_t fx[16] = {0, SFX_CHOP2, 0, SFX_CHOP2, 0, SFX_STUT4, SFX_DROP, 0, 0, SFX_CHOP2, 0, SFX_STUT8, 0, SFX_CHOP2, SFX_BRAKE, SFX_DROP};
        for (s = 0u; s < 16u; s++) {
            sq->patterns[9].steps[s].slice = sl[s];
            sq->patterns[9].steps[s].fx = fx[s];
            if (s == 0u || s == 4u || s == 8u) sq->patterns[9].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[9].steps[s].drums |= DRUM_SNARE;
            if (s % 2u == 0u) sq->patterns[9].steps[s].drums |= DRUM_HAT;
        }
    }

    /* 10: CANDY PAINT */
    {
        static const int8_t sl[16] = {0, -1, 1, 2, 3, -1, 4, -1, 8, -1, 9, 10, 11, -1, 12, 13};
        for (s = 0u; s < 16u; s++) {
            sq->patterns[10].steps[s].slice = sl[s];
            if (s == 0u || s == 3u || s == 8u || s == 10u) sq->patterns[10].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[10].steps[s].drums |= DRUM_SNARE;
            sq->patterns[10].steps[s].drums |= (s == 14u || s == 15u) ? DRUM_HAT_ROLL : DRUM_HAT;
            if (s == 15u) sq->patterns[10].steps[s].fx = SFX_STUT8;
        }
    }

    /* 11: SWANG & BANG */
    {
        static const int8_t sl[16] = {0, -1, -1, 2, 4, -1, 4, -1, 8, -1, -1, 10, 12, 12, 14, -1};
        static const uint8_t fx[16] = {0, 0, 0, SFX_REV, 0, 0, SFX_CHOP2, 0, 0, 0, 0, SFX_REV, 0, SFX_STUT4, 0, SFX_DROP};
        for (s = 0u; s < 16u; s++) {
            sq->patterns[11].steps[s].slice = sl[s];
            sq->patterns[11].steps[s].fx = fx[s];
            if (s == 0u || s == 6u || s == 8u || s == 11u) sq->patterns[11].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[11].steps[s].drums |= DRUM_SNARE;
            if (s % 4u != 1u) sq->patterns[11].steps[s].drums |= DRUM_HAT;
        }
    }

    /* 12: DIRTY SOUTH 3/4 */
    {
        for (s = 0u; s < 16u; s++) {
            sq->patterns[12].steps[s].slice = (s % 3u == 0u) ? (int8_t)(((s / 3u) * 2u) % 16u) : (int8_t)-1;
            if (s == 0u || s == 6u || s == 12u) sq->patterns[12].steps[s].drums |= DRUM_KICK_808;
            if (s == 3u || s == 9u || s == 15u) sq->patterns[12].steps[s].drums |= DRUM_SNARE;
            sq->patterns[12].steps[s].drums |= DRUM_HAT;
            if (s == 14u) sq->patterns[12].steps[s].fx = SFX_CHOP2;
        }
    }

    /* 13: PHONK CHOPPER */
    {
        static const int8_t sl[16] = {0, 1, 0, 2, 4, 4, 5, 6, 8, 9, 8, 10, 12, 13, 14, 15};
        for (s = 0u; s < 16u; s++) {
            sq->patterns[13].steps[s].slice = sl[s];
            if (s == 0u || s == 2u || s == 8u || s == 10u || s == 14u) sq->patterns[13].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[13].steps[s].drums |= DRUM_SNARE;
            sq->patterns[13].steps[s].drums |= (s % 2u == 1u) ? DRUM_HAT_ROLL : DRUM_HAT;
            if (s == 7u || s == 15u) sq->patterns[13].steps[s].fx = SFX_STUT16;
            if (s == 3u || s == 11u) sq->patterns[13].steps[s].fx = SFX_HALF;
        }
    }

    /* 14: PHANTOM BRAKE */
    {
        static const int8_t sl[16] = {0, -1, -1, -1, 6, -1, -1, -1, 12, -1, -1, -1, 14, -1, -1, -1};
        static const uint8_t fx[16] = {0, 0, SFX_REV, 0, 0, SFX_BRAKE, SFX_BRAKE, SFX_DROP, 0, 0, SFX_REV, 0, 0, SFX_BRAKE, SFX_DROP, SFX_DROP};
        for (s = 0u; s < 16u; s++) {
            sq->patterns[14].steps[s].slice = sl[s];
            sq->patterns[14].steps[s].fx = fx[s];
            if (s == 0u || s == 8u) sq->patterns[14].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 12u) sq->patterns[14].steps[s].drums |= DRUM_SNARE;
        }
    }

    /* 15: CHOPPED OUTRO */
    {
        static const int8_t sl[16] = {15, -1, 14, -1, 12, -1, 10, -1, 8, -1, 4, -1, 0, -1, -1, -1};
        static const uint8_t fx[16] = {SFX_HALF, 0, SFX_HALF, 0, SFX_REV, 0, SFX_REV, 0, SFX_CHOP2, 0, SFX_BRAKE, SFX_BRAKE, SFX_BRAKE, SFX_DROP, SFX_DROP, SFX_DROP};
        for (s = 0u; s < 16u; s++) {
            sq->patterns[15].steps[s].slice = sl[s];
            sq->patterns[15].steps[s].fx = fx[s];
            if (s == 0u || s == 8u) sq->patterns[15].steps[s].drums |= DRUM_KICK_808;
            if (s == 4u || s == 10u) sq->patterns[15].steps[s].drums |= DRUM_SNARE;
        }
    }
}

void screw_seq_update_tempo(screw_seq_t *sq, int32_t screw_pct) {
    uint32_t eff = screw_seq_effective_bpm(sq, screw_pct);
    if (eff < 20u) eff = 20u;
    /* 16th-note samples at 44100 Hz = (44100 * 60) / (eff * 4) = 661500 / eff */
    sq->samples_per_step = 661500u / eff;
}

uint32_t screw_seq_effective_bpm(const screw_seq_t *sq, int32_t screw_pct) {
    uint32_t base = sq->patterns[sq->cur_pat].base_bpm;
    uint32_t pct = (uint32_t)screw_clamp32(screw_pct, SCREW_SPEED_MIN, SCREW_SPEED_MAX);
    return (base * pct) / 100u;
}

void screw_seq_init(screw_seq_t *sq) {
    init_starter_patterns(sq);
    sq->cur_pat = 0u;
    sq->cur_step = 0u;
    sq->step_cursor = 0u;
    sq->playing = 0u;
    sq->recording = 0u;
    sq->auto_chop = 0u;
    sq->quantize = 1u;
    sq->clock_external = 0u;
    sq->midi_tick_acc = 0u;
    sq->sample_acc = 0u;
    sq->pending_slice = -1;
    sq->pending_pitch = 0;
    screw_seq_update_tempo(sq, SCREW_SPEED_DEFAULT);
}

void screw_seq_set_play(screw_seq_t *sq, int on, screw_dsp_t *d) {
    if (on) {
        sq->playing = 1u;
        sq->cur_step = 0u;
        sq->sample_acc = 0u;
        sq->midi_tick_acc = 0u;
        if (d->song_mode) {
            screw_dsp_start_song(d, 0u);
        } else {
            screw_seq_trigger_step(sq, 0u, d);
        }
    } else {
        sq->playing = 0u;
        sq->pending_slice = -1;
        sq->pending_pitch = 0;
        d->step_fx_mask = 0u;
        screw_dsp_stop_sample(d);
    }
}

static uint32_t fx_enum_to_mask(uint8_t fx) {
    switch (fx) {
        case SFX_CHOP2:  return FX_BIT_CHOP2;
        case SFX_STUT4:  return FX_BIT_STUT4;
        case SFX_STUT8:  return FX_BIT_STUT8;
        case SFX_STUT16: return FX_BIT_STUT16;
        case SFX_BRAKE:  return FX_BIT_BRAKE;
        case SFX_REV:    return FX_BIT_REV;
        case SFX_DROP:   return FX_BIT_DROP;
        case SFX_HALF:   return FX_BIT_HALF;
        default:         return 0u;
    }
}

void screw_seq_trigger_step(screw_seq_t *sq, uint8_t step_idx, screw_dsp_t *d) {
    const screw_step_t *st = &sq->patterns[sq->cur_pat].steps[step_idx & 15u];

    if (sq->pending_slice >= 0) {
        screw_dsp_trigger_slice_pitched(d, sq->pending_slice, 118, sq->pending_pitch);
        sq->pending_slice = -1;
        sq->pending_pitch = 0;
    } else if (st->slice >= 0) {
        screw_dsp_trigger_slice_pitched(d, st->slice, st->vel, st->pitch_semi);
    }

    if (st->drums != 0u) {
        screw_dsp_trigger_drum(d, st->drums, st->vel);
    }

    uint32_t mask = fx_enum_to_mask(st->fx);
    /* Auto-chop adds beat-synced Screw fills on beats 3 & 4 */
    if (sq->auto_chop && mask == 0u) {
        if (step_idx == 7u || step_idx == 14u) mask = FX_BIT_CHOP2;
        else if (step_idx == 15u) mask = FX_BIT_STUT8;
    }
    d->step_fx_mask = mask;
}

void screw_seq_advance_samples(screw_seq_t *sq, uint32_t frames, screw_dsp_t *d) {
    if (!sq->playing || sq->clock_external) return;
    if (sq->samples_per_step == 0u) return;

    sq->sample_acc += frames;
    while (sq->sample_acc >= sq->samples_per_step) {
        sq->sample_acc -= sq->samples_per_step;
        sq->cur_step = (uint8_t)((sq->cur_step + 1u) & 15u);
        if (d->song_mode) {
            /* In Song Mode keep song flowing continuously; apply optional AUTO-CHOP fills */
            if (sq->auto_chop && (sq->cur_step == 14u || sq->cur_step == 15u)) {
                d->step_fx_mask = (sq->cur_step == 14u) ? FX_BIT_CHOP2 : FX_BIT_STUT8;
            } else {
                d->step_fx_mask = 0u;
            }
        } else {
            screw_seq_trigger_step(sq, sq->cur_step, d);
        }
    }
}

void screw_seq_midi_clock(screw_seq_t *sq, uint8_t status, screw_dsp_t *d) {
    if (status == 0xFAu) { /* Start */
        sq->playing = 1u;
        sq->cur_step = 0u;
        sq->midi_tick_acc = 0u;
        if (d->song_mode) {
            screw_dsp_start_song(d, 0u);
        } else {
            screw_seq_trigger_step(sq, 0u, d);
        }
    } else if (status == 0xFCu) { /* Stop */
        screw_seq_set_play(sq, 0, d);
    } else if (status == 0xF8u && sq->playing && sq->clock_external) {
        sq->midi_tick_acc++;
        if (sq->midi_tick_acc >= 6u) { /* 24 PPQN / 4 = 6 ticks per 16th */
            sq->midi_tick_acc = 0u;
            sq->cur_step = (uint8_t)((sq->cur_step + 1u) & 15u);
            if (d->song_mode) {
                if (sq->auto_chop && (sq->cur_step == 14u || sq->cur_step == 15u)) {
                    d->step_fx_mask = (sq->cur_step == 14u) ? FX_BIT_CHOP2 : FX_BIT_STUT8;
                } else {
                    d->step_fx_mask = 0u;
                }
            } else {
                screw_seq_trigger_step(sq, sq->cur_step, d);
            }
        }
    }
}

const char *screw_seq_pattern_name(const screw_seq_t *sq, int pat_idx) {
    int p = screw_clamp32(pat_idx, 0, (int)SCREW_NUM_PATTERNS - 1);
    return sq->patterns[p].name;
}
