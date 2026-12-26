/* SPDX-License-Identifier: MIT
 * SCREW-1 Fixed-Point DSP Engine
 * Zero malloc, zero double, zero 64-bit divisions. */
#include "screw_dsp.h"
#include "screw_samples.h"

/* Quarter-wave sine LUT (65 entries, Q15) */
static const int16_t SIN_QTR[65] = {
        0,   804,  1608,  2410,  3212,  4011,  4808,  5602,
     6393,  7179,  7962,  8739,  9512, 10278, 11039, 11793,
    12539, 13279, 14010, 14732, 15446, 16151, 16846, 17530,
    18204, 18868, 19519, 20159, 20787, 21403, 22005, 22594,
    23170, 23731, 24279, 24811, 25329, 25832, 26319, 26790,
    27245, 27683, 28105, 28510, 28898, 29268, 29621, 29956,
    30273, 30571, 30852, 31113, 31356, 31580, 31785, 31971,
    32137, 32285, 32412, 32521, 32609, 32678, 32728, 32757,
    32767
};

int16_t screw_sin_q15(uint8_t phase8) {
    uint8_t q = phase8 >> 6;
    uint8_t idx = phase8 & 63u;
    switch (q) {
        case 0u: return SIN_QTR[idx];
        case 1u: return SIN_QTR[64u - idx];
        case 2u: return (int16_t)(-SIN_QTR[idx]);
        default: return (int16_t)(-SIN_QTR[64u - idx]);
    }
}

/* Pitch ratios for semitones -12..+15 in Q16 (65536 = 1.0x) */
static const uint32_t SEMI_LUT[28] = {
    32768u, 34716u, 36781u, 38968u, 41285u, 43740u, 46341u, 49097u,
    52016u, 55109u, 58386u, 61858u, 65536u, 69433u, 73562u, 77936u,
    82570u, 87480u, 92682u, 98193u, 104032u, 110218u, 116772u, 123715u,
    131072u, 138866u, 147123u, 155872u
};

uint32_t screw_semi_ratio_q16(int32_t semi) {
    int32_t idx = screw_clamp32(semi + 12, 0, 27);
    return SEMI_LUT[idx];
}

/* Phase increment per 44100 Hz sample for MIDI notes 24..84 (65536 = 1 full cycle) */
static const uint32_t MIDI_INC_44K[61] = {
     49u,  52u,  55u,  58u,  61u,  65u,  69u,  73u,  77u,  82u,  87u,  92u,
     97u, 103u, 109u, 116u, 122u, 130u, 137u, 146u, 154u, 163u, 173u, 183u,
    194u, 206u, 218u, 231u, 245u, 259u, 275u, 291u, 308u, 327u, 346u, 367u,
    389u, 412u, 436u, 462u, 490u, 519u, 550u, 582u, 617u, 654u, 693u, 734u,
    777u, 824u, 873u, 925u, 980u, 1038u, 1100u, 1165u, 1234u, 1308u, 1385u, 1468u,
    1555u
};

uint32_t screw_midi_phase_inc_q16(int32_t note) {
    int32_t idx = screw_clamp32(note - 24, 0, 60);
    return MIDI_INC_44K[idx];
}

/* Large delay / slip buffers in .pool SRAM */
PLAT_POOL static int16_t g_slip_buf[SCREW_SLIP_LEN];
PLAT_POOL static int16_t g_echo_l[SCREW_ECHO_L_LEN];
PLAT_POOL static int16_t g_echo_r[SCREW_ECHO_R_LEN];

/* Internal runtime voice state */
static uint32_t g_pos_int = 0u;
static uint32_t g_pos_frac = 0u; /* 0..65535 */
static uint32_t g_slice_start = 0u;
static uint32_t g_slice_end = 0u;
static uint8_t  g_playing_sample = 0u;
static uint8_t  g_slice_dir_rev = 0u;
static int32_t  g_voice_vel_q15 = 32767;
static int32_t  g_xfade_env = 0;       /* 0..32767 */
static int32_t  g_prev_sample = 0;

/* Slip / stutter state */
static uint32_t g_slip_wr = 0u;
static uint32_t g_slip_rd = 0u;
static uint32_t g_slip_anchor = 0u;
static uint32_t g_slip_loop_len = 5512u;
static uint8_t  g_slip_active = 0u;
static uint32_t g_slip_count = 0u;

/* Drum synth state */
static uint32_t g_kick_ph = 0u;
static int32_t  g_kick_env = 0;
static int32_t  g_kick_pitch_env = 0;
static int32_t  g_snare_env = 0;
static int32_t  g_snare_body_env = 0;
static uint32_t g_snare_ph = 0u;
static int32_t  g_hat_env = 0;
static int32_t  g_hat_hp_prev = 0;
static uint8_t  g_hat_roll_rem = 0u;
static uint32_t g_hat_roll_timer = 0u;
static int32_t  g_hat_roll_vel = 0;

/* Texture / FX state */
static uint32_t g_wow_ph = 0u;
static uint32_t g_rng = 0x5C4E0001u;
static int32_t  g_crush_hold = 0;
static uint32_t g_crush_cnt = 0u;
static int32_t  g_lp_l = 0, g_lp_r = 0;
static int32_t  g_echo_lp_l = 0, g_echo_lp_r = 0;
static uint32_t g_echo_wr_l = 0u, g_echo_wr_r = 0u;
static int32_t  g_crackle_lp = 0;

static uint32_t window_abs_sum(const int16_t *pcm, uint32_t start, uint32_t end) {
    uint32_t sum = 0u;
    uint32_t j;
    for (j = start; j < end; j += 4u) {
        int32_t v = pcm[j];
        sum += (uint32_t)(v < 0 ? -v : v);
    }
    return sum;
}

static uint32_t snap_zero_crossing(const int16_t *pcm, uint32_t pos, uint32_t lo, uint32_t hi) {
    uint32_t best = pos;
    uint32_t best_dist = 1000u;
    uint32_t best_abs_pos = pos;
    int32_t  best_abs = 32768;
    uint32_t j;
    uint32_t w0 = (pos > lo + 64u) ? (pos - 64u) : lo;
    uint32_t w1 = (pos + 64u < hi) ? (pos + 64u) : hi;
    if (w0 < 1u) w0 = 1u;
    for (j = w0; j < w1; j++) {
        int32_t a = pcm[j - 1u];
        int32_t b = pcm[j];
        int32_t av = (b < 0) ? -b : b;
        if (av < best_abs) {
            best_abs = av;
            best_abs_pos = j;
        }
        if ((a <= 0 && b > 0) || (a >= 0 && b < 0)) {
            uint32_t dist = (j > pos) ? (j - pos) : (pos - j);
            if (dist < best_dist) {
                best_dist = dist;
                best = j;
            }
        }
    }
    return (best_dist < 1000u) ? best : best_abs_pos;
}

void screw_dsp_auto_slice_ex(screw_dsp_t *d,
                             const int16_t *pcm,
                             uint32_t sample_len,
                             uint8_t transient_mode) {
    uint32_t bounds[SCREW_NUM_SLICES + 1u];
    uint32_t i;
    uint32_t chunk = (sample_len >= SCREW_NUM_SLICES) ? (sample_len / SCREW_NUM_SLICES) : 1u;

    bounds[0] = 0u;
    for (i = 1u; i < SCREW_NUM_SLICES; i++) {
        uint32_t nom = i * chunk;
        bounds[i] = (nom < sample_len) ? nom : sample_len;
    }
    bounds[SCREW_NUM_SLICES] = sample_len;

    if (transient_mode != 0u && pcm != 0 && sample_len >= 512u) {
        uint32_t search = chunk >> 2;
        if (search > 1024u) search = 1024u;
        uint32_t min_gap = (chunk > 64u) ? 64u : 1u;

        for (i = 1u; i < SCREW_NUM_SLICES; i++) {
            uint32_t nom = bounds[i];
            uint32_t lo = (nom > search) ? (nom - search) : min_gap;
            uint32_t hi = (nom + search < sample_len) ? (nom + search) : sample_len;
            if (lo < bounds[i - 1u] + min_gap) lo = bounds[i - 1u] + min_gap;
            if (lo < 64u) lo = 64u;
            if (hi + 64u > sample_len) hi = (sample_len > 64u) ? (sample_len - 64u) : 0u;

            uint32_t chosen = nom;
            if (hi > lo + 16u) {
                int32_t best_delta = 2048;
                uint32_t best_pos = nom;
                uint32_t p;
                for (p = lo; p <= hi; p += 16u) {
                    uint32_t pre = window_abs_sum(pcm, p - 64u, p);
                    uint32_t post = window_abs_sum(pcm, p, p + 64u);
                    int32_t delta = (int32_t)post - (int32_t)pre;
                    if (delta > best_delta) {
                        best_delta = delta;
                        best_pos = p;
                    }
                }
                chosen = best_pos;
            }
            if (hi > lo) {
                uint32_t max_b = (sample_len > min_gap) ? (sample_len - min_gap) : sample_len;
                chosen = snap_zero_crossing(pcm, chosen, bounds[i - 1u] + min_gap, max_b);
            }
            if (chosen < bounds[i - 1u] + min_gap) chosen = bounds[i - 1u] + min_gap;
            if (chosen + min_gap > sample_len) chosen = (sample_len > min_gap) ? (sample_len - min_gap) : sample_len;
            bounds[i] = chosen;
        }
    }

    for (i = 0u; i < SCREW_NUM_SLICES; i++) {
        uint32_t s = bounds[i];
        uint32_t e = bounds[i + 1u];
        if (s >= sample_len) s = 0u;
        if (e > sample_len) e = sample_len;
        if (e <= s && sample_len > 0u) e = sample_len;
        d->slices[i].start = s;
        d->slices[i].end = e;
        d->slices[i].pitch_semi = 0;
        d->slices[i].gain = 110u;
        d->slices[i].reverse = 0u;
        d->slices[i].pad = 0u;
    }
}

void screw_dsp_auto_slice(screw_dsp_t *d, uint32_t sample_len) {
    screw_dsp_auto_slice_ex(d, screw_samples_active_pcm(), sample_len, d->slice_mode);
}

void screw_dsp_init(screw_dsp_t *d) {
    uint32_t i;
    d->screw_pct   = SCREW_SPEED_DEFAULT;
    d->tape_lp     = 96;
    d->chop_size   = CHOP_1_4;
    d->drum_mix    = 96;
    d->syrup_mix   = 56;
    d->kick_decay  = 90;
    d->kick_tune   = 44;
    d->wow_amt     = 34;
    d->crunch      = 22;
    d->brake_speed = 64;
    d->crackle     = 18;
    d->echo_fdbk   = 62;
    d->echo_time   = 78;
    d->wow_on      = 1u;
    d->song_mode   = 0u;
    d->melody_mode = 0u;
    d->melody_slice = 0u;
    d->step_pitch_semi = 0;
    d->master_gain = 112u;
    d->slice_mode  = 0u;
    d->sample_mute = 0u;
    d->drum_mute   = 0u;
    d->active_slice = 0u;
    d->live_fx_mask = 0u;
    d->step_fx_mask = 0u;
    d->play_pos     = 0u;
    d->vinyl_angle  = 0u;
    d->brake_vel_q15 = 32768;
    d->peak_l       = 0;
    d->peak_r       = 0;
    d->voice_active = 0u;

    for (i = 0u; i < SCREW_SLIP_LEN; i++)   g_slip_buf[i] = 0;
    for (i = 0u; i < SCREW_ECHO_L_LEN; i++) g_echo_l[i] = 0;
    for (i = 0u; i < SCREW_ECHO_R_LEN; i++) g_echo_r[i] = 0;

    g_pos_int = 0u;
    g_pos_frac = 0u;
    g_playing_sample = 0u;
    g_slip_active = 0u;
    g_kick_env = 0;
    g_snare_env = 0;
    g_hat_env = 0;
    g_hat_roll_rem = 0u;
    g_hat_roll_timer = 0u;
    g_hat_roll_vel = 0;
    g_lp_l = 0;
    g_lp_r = 0;
    g_echo_lp_l = 0;
    g_echo_lp_r = 0;

    screw_dsp_auto_slice(d, screw_samples_active_len());
}

void screw_dsp_start_song(screw_dsp_t *d, uint32_t start_pos) {
    uint32_t len = screw_samples_active_len();
    if (len == 0u) return;
    if (start_pos >= len) start_pos = 0u;
    g_slice_start = 0u;
    g_slice_end = len;
    g_slice_dir_rev = 0u;
    g_pos_int = start_pos;
    g_pos_frac = 0u;
    g_playing_sample = 1u;
    g_xfade_env = 0;
    g_voice_vel_q15 = 32767;
    uint32_t chunk = len / SCREW_NUM_SLICES;
    if (chunk == 0u) chunk = 1u;
    uint32_t sec = start_pos / chunk;
    if (sec >= SCREW_NUM_SLICES) sec = SCREW_NUM_SLICES - 1u;
    d->active_slice = (uint8_t)sec;
}

void screw_dsp_trigger_slice(screw_dsp_t *d, int slice_idx, int vel) {
    screw_dsp_trigger_slice_pitched(d, slice_idx, vel, 0);
}

void screw_dsp_trigger_slice_pitched(screw_dsp_t *d, int slice_idx, int vel, int8_t pitch_offset) {
    uint32_t len = screw_samples_active_len();
    if (len == 0u) return;
    int s = screw_clamp32(slice_idx, 0, (int)SCREW_NUM_SLICES - 1);
    const screw_slice_t *sl = &d->slices[s];
    uint32_t st = (sl->start < len) ? sl->start : 0u;
    uint32_t en = (sl->end <= len && sl->end > st) ? sl->end : len;

    d->active_slice = (uint8_t)s;
    d->step_pitch_semi = (int8_t)screw_clamp32((int32_t)pitch_offset, -12, 15);
    if (d->song_mode) {
        /* Full-song cue jump: jump to slice start and keep playing across the entire song */
        g_slice_start = 0u;
        g_slice_end = len;
        g_slice_dir_rev = sl->reverse;
        g_pos_int = st;
    } else {
        g_slice_start = st;
        g_slice_end = en;
        g_slice_dir_rev = sl->reverse;
        g_pos_int = g_slice_dir_rev ? (en > 0u ? en - 1u : 0u) : st;
    }
    g_pos_frac = 0u;
    g_playing_sample = 1u;
    g_xfade_env = 0; /* smooth fade-in to prevent click */
    int v = screw_clamp32(vel, 1, 127);
    g_voice_vel_q15 = (v * 258); /* 127 -> ~32766 */
}

void screw_dsp_trigger_drum(screw_dsp_t *d, uint32_t drum_mask, int vel) {
    int32_t v = screw_clamp32(vel, 1, 127) * 258;
    (void)d;
    if (drum_mask & DRUM_KICK_808) {
        g_kick_env = v;
        g_kick_pitch_env = 32767;
        g_kick_ph = 0u;
    }
    if (drum_mask & DRUM_SNARE) {
        g_snare_env = v;
        g_snare_body_env = v;
        g_snare_ph = 0u;
    }
    if (drum_mask & (DRUM_HAT | DRUM_HAT_ROLL)) {
        g_hat_env = v;
        if (drum_mask & DRUM_HAT_ROLL) {
            /* Schedule 2 rapid re-hits (~54 ms apart) for crisp Memphis/trap hat rolls */
            g_hat_roll_rem = 2u;
            g_hat_roll_timer = 2400u;
            g_hat_roll_vel = (v * 3) >> 2;
        }
    }
}

void screw_dsp_stop_sample(screw_dsp_t *d) {
    g_playing_sample = 0u;
    d->voice_active = 0u;
}

void screw_dsp_all_off(screw_dsp_t *d) {
    g_playing_sample = 0u;
    g_kick_env = 0;
    g_snare_env = 0;
    g_hat_env = 0;
    g_hat_roll_rem = 0u;
    g_hat_roll_timer = 0u;
    g_slip_active = 0u;
    d->live_fx_mask = 0u;
    d->step_fx_mask = 0u;
    d->voice_active = 0u;
}

static uint32_t chop_loop_len_from_mask(uint32_t fx_mask, int32_t chop_size) {
    if (fx_mask & FX_BIT_STUT16) return 2756u;  /* ~62 ms */
    if (fx_mask & FX_BIT_STUT8)  return 5512u;  /* ~125 ms */
    if (fx_mask & FX_BIT_STUT4)  return 11025u; /* ~250 ms */
    if (fx_mask & FX_BIT_CHOP2)  return 16537u; /* ~375 ms double chop */
    switch (chop_size) {
        case CHOP_1_1:  return 22000u;
        case CHOP_1_2:  return 16537u;
        case CHOP_1_4:  return 11025u;
        case CHOP_1_8:  return 5512u;
        case CHOP_1_16: return 2756u;
        default:        return 7350u;
    }
}

void screw_dsp_render_stereo(screw_dsp_t *d,
                             int16_t *out_l,
                             int16_t *out_r,
                             uint32_t frames) {
    const int16_t *pcm = screw_samples_active_pcm();
    const uint32_t len = screw_samples_active_len();
    const uint32_t fx_mask = d->live_fx_mask | d->step_fx_mask;
    const uint8_t rev_active = (uint8_t)(g_slice_dir_rev ^ ((fx_mask & FX_BIT_REV) ? 1u : 0u));
    const uint8_t drop_active = (uint8_t)((fx_mask & FX_BIT_DROP) ? 1u : 0u);
    const uint8_t brake_active = (uint8_t)((fx_mask & FX_BIT_BRAKE) ? 1u : 0u);
    const uint8_t half_active = (uint8_t)((fx_mask & FX_BIT_HALF) ? 1u : 0u);
    const uint8_t stutter_req = (uint8_t)((fx_mask & (FX_BIT_CHOP2 | FX_BIT_STUT4 | FX_BIT_STUT8 | FX_BIT_STUT16)) ? 1u : 0u);

    if (stutter_req && !g_slip_active) {
        g_slip_active = 1u;
        g_slip_loop_len = chop_loop_len_from_mask(fx_mask, d->chop_size);
        if (g_slip_loop_len >= SCREW_SLIP_LEN) g_slip_loop_len = SCREW_SLIP_LEN - 1u;
        g_slip_anchor = (g_slip_wr + SCREW_SLIP_LEN - g_slip_loop_len) % SCREW_SLIP_LEN;
        g_slip_rd = g_slip_anchor;
        g_slip_count = 0u;
    } else if (!stutter_req && g_slip_active) {
        g_slip_active = 0u;
    }

    /* Base varispeed ratio in Q16: 22050/44100 = 0.5x => 32768 at 100% screw */
    int32_t base_inc = (d->screw_pct * 328); /* 100 * 328 = 32800 (~0.5x) */
    int32_t total_semi = (int32_t)d->slices[d->active_slice].pitch_semi + (int32_t)d->step_pitch_semi;
    uint32_t semi_r = screw_semi_ratio_q16(total_semi);
    /* Multiply in 32-bit safely: (base_inc >> 4) * (semi_r >> 4) >> 8 */
    uint32_t pitch_inc = ((uint32_t)(base_inc >> 2) * (semi_r >> 6)) >> 8;
    if (half_active) pitch_inc >>= 1;

    int32_t lp_coeff = 1400 + (d->tape_lp * 230);
    if (lp_coeff > 31500) lp_coeff = 31500;

    int32_t echo_tap_l = 2400 + (d->echo_time * 105);
    int32_t echo_tap_r = (echo_tap_l * 3) >> 2; /* 3/4 dotted feel */
    if (echo_tap_l >= (int32_t)SCREW_ECHO_L_LEN) echo_tap_l = (int32_t)SCREW_ECHO_L_LEN - 1;
    if (echo_tap_r >= (int32_t)SCREW_ECHO_R_LEN) echo_tap_r = (int32_t)SCREW_ECHO_R_LEN - 1;

    int32_t fdbk_q15 = (d->echo_fdbk * 200);
    if (fdbk_q15 > 26000) fdbk_q15 = 26000;
    int32_t syrup_q15 = (d->syrup_mix * 258);
    int32_t drum_q15  = (d->drum_mix * 258);
    int32_t slice_gain_q15 = ((int32_t)d->slices[d->active_slice].gain * 258);
    int32_t master_q15 = ((int32_t)d->master_gain * 258);

    uint32_t brake_step = (uint32_t)(4 + (d->brake_speed >> 2));
    uint32_t crush_dec = (d->crunch > 10) ? (uint32_t)(1 + (d->crunch >> 5)) : 1u;
    int32_t  crush_shift = (d->crunch > 12) ? (d->crunch >> 4) : 0;

    /* Kick pitch scales smoothly with screw_pct */
    uint32_t kick_base_f = ((uint32_t)(60 + d->kick_tune) * (uint32_t)d->screw_pct) / 100u;
    int32_t  kick_dec_step = 1 + ((127 - d->kick_decay) >> 4);

    int32_t peak_l = 0, peak_r = 0;
    uint32_t n;

    for (n = 0u; n < frames; n++) {
        /* Tape brake slew */
        if (brake_active) {
            if (d->brake_vel_q15 > (int32_t)brake_step) d->brake_vel_q15 -= (int32_t)brake_step;
            else d->brake_vel_q15 = 0;
        } else {
            int32_t up = (int32_t)(brake_step << 1);
            if (d->brake_vel_q15 + up < 32768) d->brake_vel_q15 += up;
            else d->brake_vel_q15 = 32768;
        }

        /* Tape Wow / Flutter LFO */
        int32_t wow_mod = 0;
        if (d->wow_on && d->wow_amt > 0) {
            g_wow_ph += 1u;
            int32_t s = screw_sin_q15((uint8_t)(g_wow_ph >> 6));
            wow_mod = (s * d->wow_amt) >> 13;
        }

        int32_t inc = (int32_t)(((pitch_inc >> 1) * (uint32_t)(d->brake_vel_q15 >> 4)) >> 10) + wow_mod;
        if (inc < 0) inc = 0;

        /* Spin vinyl angle proportionally to live varispeed */
        d->vinyl_angle = (d->vinyl_angle + (uint32_t)(inc >> 9)) & 0xFFFFu;

        /* Render sample chopper */
        int32_t samp = 0;
        if (g_playing_sample && len > 0u) {
            uint32_t i0 = g_pos_int;
            if (i0 >= len) i0 = len - 1u;
            uint32_t i1 = rev_active ? (i0 > 0u ? i0 - 1u : 0u) : (i0 + 1u < len ? i0 + 1u : i0);
            int32_t y0 = pcm[i0];
            int32_t y1 = pcm[i1];
            samp = y0 + (((y1 - y0) * (int32_t)(g_pos_frac >> 4)) >> 12);

            /* Anti-click fade-in on trigger */
            if (g_xfade_env < 32767) {
                g_xfade_env += 512;
                if (g_xfade_env > 32767) g_xfade_env = 32767;
                samp = ((samp * g_xfade_env) + (g_prev_sample * (32767 - g_xfade_env))) >> 15;
            }
            samp = (samp * g_voice_vel_q15) >> 15;
            samp = (samp * slice_gain_q15) >> 15;
            g_prev_sample = samp;

            /* Advance Q16.16 split phase with defensive bounds clamp */
            {
                uint32_t sl_end = (g_slice_end > 0u && g_slice_end <= len) ? g_slice_end : len;
                uint32_t sl_start = (g_slice_start < sl_end) ? g_slice_start : 0u;
                if (!rev_active) {
                    g_pos_frac += (uint32_t)inc;
                    g_pos_int += (g_pos_frac >> 16);
                    g_pos_frac &= 0xFFFFu;
                    if (g_pos_int >= sl_end) {
                        g_pos_int = sl_start;
                    }
                } else {
                    uint32_t step_i = (uint32_t)inc >> 16;
                    uint32_t step_f = (uint32_t)inc & 0xFFFFu;
                    if (g_pos_frac < step_f) {
                        g_pos_frac = (g_pos_frac + 65536u) - step_f;
                        step_i++;
                    } else {
                        g_pos_frac -= step_f;
                    }
                    if (g_pos_int <= sl_start + step_i) {
                        g_pos_int = sl_end - 1u;
                    } else {
                        g_pos_int -= step_i;
                    }
                }
            }
            d->play_pos = g_pos_int;
            if (d->song_mode && len >= SCREW_NUM_SLICES) {
                uint32_t chunk = len / SCREW_NUM_SLICES;
                uint32_t sec = g_pos_int / chunk;
                if (sec >= SCREW_NUM_SLICES) sec = SCREW_NUM_SLICES - 1u;
                d->active_slice = (uint8_t)sec;
            }
        }

        /* Slip / stutter ring buffer with 32-sample anti-click crossfade at loop seam */
        if (!g_slip_active) {
            g_slip_buf[g_slip_wr] = screw_sat16(samp);
            g_slip_wr++;
            if (g_slip_wr >= SCREW_SLIP_LEN) g_slip_wr = 0u;
        } else {
            int32_t s_cur = g_slip_buf[g_slip_rd];
            if (g_slip_loop_len > 64u && g_slip_count + 32u >= g_slip_loop_len) {
                uint32_t tail_idx = g_slip_count + 32u - g_slip_loop_len; /* 0..31 */
                uint32_t head_pos = g_slip_anchor + tail_idx;
                if (head_pos >= SCREW_SLIP_LEN) head_pos -= SCREW_SLIP_LEN;
                int32_t s_head = g_slip_buf[head_pos];
                int32_t fade_in = (int32_t)((tail_idx + 1u) * 1024u); /* 1024..32768 */
                int32_t fade_out = 32768 - fade_in;
                samp = ((s_cur * fade_out) + (s_head * fade_in)) >> 15;
            } else {
                samp = s_cur;
            }
            g_slip_rd++;
            g_slip_count++;
            if (g_slip_rd >= SCREW_SLIP_LEN) g_slip_rd = 0u;
            if (g_slip_count >= g_slip_loop_len) {
                g_slip_rd = g_slip_anchor;
                g_slip_count = 0u;
            }
        }

        /* Beat Drop or Sample Mute silences sample while drums + echo ring */
        if (drop_active || d->sample_mute) {
            samp = 0;
        }

        /* 12-bit Lo-Fi crunch & decimation */
        g_crush_cnt++;
        if (g_crush_cnt >= crush_dec) {
            g_crush_cnt = 0u;
            if (crush_shift > 0) {
                int32_t mask = ~((1 << crush_shift) - 1);
                g_crush_hold = samp & mask;
            } else {
                g_crush_hold = samp;
            }
        }
        samp = g_crush_hold;

        /* Render screwed 808 & Drums */
        int32_t drum_out = 0;
        if (g_kick_env > 0) {
            uint32_t k_inc = kick_base_f + (uint32_t)(g_kick_pitch_env >> 6);
            g_kick_ph += k_inc;
            int32_t k = (screw_sin_q15((uint8_t)(g_kick_ph >> 8)) * g_kick_env) >> 15;
            drum_out += screw_softclip(k + (k >> 1));
            g_kick_env -= kick_dec_step;
            if (g_kick_env < 0) g_kick_env = 0;
            g_kick_pitch_env -= 18;
            if (g_kick_pitch_env < 0) g_kick_pitch_env = 0;
        }
        if (g_snare_env > 0) {
            int32_t nz = (int32_t)(screw_rng32(&g_rng) >> 17) - 16384;
            g_snare_ph += 260u;
            int32_t body = (screw_sin_q15((uint8_t)(g_snare_ph >> 8)) * g_snare_body_env) >> 16;
            drum_out += ((nz * g_snare_env) >> 15) + body;
            g_snare_env -= 14;
            if (g_snare_env < 0) g_snare_env = 0;
            g_snare_body_env -= 28;
            if (g_snare_body_env < 0) g_snare_body_env = 0;
        }
        if (g_hat_roll_rem > 0u) {
            if (g_hat_roll_timer > 0u) {
                g_hat_roll_timer--;
            } else {
                g_hat_env = g_hat_roll_vel;
                g_hat_roll_rem--;
                g_hat_roll_timer = 2400u;
            }
        }
        if (g_hat_env > 0) {
            int32_t nz = (int32_t)(screw_rng32(&g_rng) >> 17) - 16384;
            int32_t hp = nz - g_hat_hp_prev;
            g_hat_hp_prev = nz;
            drum_out += (hp * g_hat_env) >> 16;
            g_hat_env -= 36;
            if (g_hat_env < 0) g_hat_env = 0;
        }
        drum_out = (drum_out * drum_q15) >> 15;
        if (d->drum_mute) {
            drum_out = 0;
        }

        /* Vinyl crackle texture */
        int32_t crk = 0;
        if (d->crackle > 0) {
            uint32_t r = screw_rng32(&g_rng);
            if ((r & 0x1FFFu) == 0u) {
                crk = (((int32_t)(r >> 18)) - 8192) * d->crackle >> 7;
            }
            g_crackle_lp += ((crk - g_crackle_lp) * 9000) >> 15;
            crk = g_crackle_lp;
        }

        /* Warm Tape Low-Pass & soft saturation */
        int32_t dry = samp + drum_out + crk;
        g_lp_l += ((dry - g_lp_l) * lp_coeff) >> 15;
        g_lp_r += ((dry - g_lp_r) * lp_coeff) >> 15;
        int32_t sat_l = screw_softclip(g_lp_l);
        int32_t sat_r = screw_softclip(g_lp_r);

        /* Dark Stereo Tape Echo / Syrup Wash */
        uint32_t rd_l = (g_echo_wr_l + SCREW_ECHO_L_LEN - (uint32_t)echo_tap_l) % SCREW_ECHO_L_LEN;
        uint32_t rd_r = (g_echo_wr_r + SCREW_ECHO_R_LEN - (uint32_t)echo_tap_r) % SCREW_ECHO_R_LEN;
        int32_t wet_l = g_echo_l[rd_l];
        int32_t wet_r = g_echo_r[rd_r];

        /* Low-pass damp the echo feedback loop for syrupy warmth */
        g_echo_lp_l += ((wet_l - g_echo_lp_l) * 6500) >> 15;
        g_echo_lp_r += ((wet_r - g_echo_lp_r) * 6500) >> 15;

        g_echo_l[g_echo_wr_l] = screw_sat16(sat_l + ((g_echo_lp_r * fdbk_q15) >> 15));
        g_echo_r[g_echo_wr_r] = screw_sat16(sat_r + ((g_echo_lp_l * fdbk_q15) >> 15));
        g_echo_wr_l++;
        if (g_echo_wr_l >= SCREW_ECHO_L_LEN) g_echo_wr_l = 0u;
        g_echo_wr_r++;
        if (g_echo_wr_r >= SCREW_ECHO_R_LEN) g_echo_wr_r = 0u;

        int32_t mix_l = sat_l + ((wet_l * syrup_q15) >> 15);
        int32_t mix_r = sat_r + ((wet_r * syrup_q15) >> 15);
        int32_t final_l = screw_sat16((mix_l * master_q15) >> 15);
        int32_t final_r = screw_sat16((mix_r * master_q15) >> 15);

        out_l[n] = (int16_t)final_l;
        out_r[n] = (int16_t)final_r;

        int32_t al = (final_l < 0) ? -final_l : final_l;
        int32_t ar = (final_r < 0) ? -final_r : final_r;
        if (al > peak_l) peak_l = al;
        if (ar > peak_r) peak_r = ar;
    }

    d->peak_l = peak_l;
    d->peak_r = peak_r;
    d->voice_active = (uint8_t)(g_playing_sample || g_kick_env > 0 || g_snare_env > 0 || g_hat_env > 0);
}

uint32_t screw_dsp_voices_sounding(const screw_dsp_t *d) {
    uint32_t c = 0u;
    if (g_playing_sample) c++;
    if (g_kick_env > 0) c++;
    if (g_snare_env > 0) c++;
    if (g_hat_env > 0) c++;
    (void)d;
    return c;
}
