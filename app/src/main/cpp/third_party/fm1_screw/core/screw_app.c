/* SPDX-License-Identifier: MIT
 * SCREW-1 Top-Level Firmware State Machine & API
 * Pure integer C99: zero malloc, zero double, zero 64-bit divisions. */
#include "screw_app.h"
#include "screw_samples.h"
#include "screw_dsp.h"
#include "screw_seq.h"
#include "screw_ui.h"

typedef struct {
    screw_dsp_t dsp;
    screw_seq_t seq;
    int         screen;
    int         cur_bank;
    uint32_t    prev_buttons;
    uint32_t    prev_keys;
    uint32_t    midi_fx_mask;
    uint32_t    ui_ms_acc;
    uint32_t    screen_draws;
    uint8_t     dirty_ui;
} screw_state_t;

static screw_state_t g_app;

/* Binary save format header */
typedef struct {
    uint8_t  magic[4];
    uint16_t version;
    uint16_t payload_len;
    uint32_t checksum;
} screw_save_hdr_t;

typedef struct {
    int32_t         screw_pct;
    int32_t         tape_lp;
    int32_t         chop_size;
    int32_t         drum_mix;
    int32_t         syrup_mix;
    int32_t         kick_decay;
    int32_t         kick_tune;
    int32_t         wow_amt;
    int32_t         crunch;
    int32_t         brake_speed;
    int32_t         crackle;
    int32_t         echo_fdbk;
    int32_t         echo_time;
    uint8_t         wow_on;
    uint8_t         master_gain;
    uint8_t         cur_bank;
    uint8_t         cur_pat;
    uint8_t         screen;
    uint8_t         auto_chop;
    uint8_t         quantize;
    uint8_t         song_mode;
    uint8_t         melody_mode;
    uint8_t         melody_slice;
    uint8_t         slice_mode;
    uint8_t         sample_mute;
    uint8_t         drum_mute;
    uint8_t         pad_hdr[3];
    screw_slice_t   slices[SCREW_NUM_SLICES];
    screw_pattern_t patterns[SCREW_NUM_PATTERNS];
} screw_save_payload_t;

static uint32_t fnv1a_32(const uint8_t *data, size_t len) {
    uint32_t h = 2166136261u;
    size_t i;
    for (i = 0u; i < len; i++) {
        h ^= (uint32_t)data[i];
        h *= 16777619u;
    }
    return h;
}

static void mem_copy_bytes(uint8_t *dst, const uint8_t *src, size_t n) {
    size_t i;
    for (i = 0u; i < n; i++) dst[i] = src[i];
}

void screw_init(uint32_t seed) {
    (void)seed;
    screw_samples_init();
    screw_dsp_init(&g_app.dsp);
    screw_seq_init(&g_app.seq);
    g_app.screen = SCR_HOME;
    g_app.cur_bank = 0;
    g_app.prev_buttons = 0u;
    g_app.prev_keys = 0u;
    g_app.midi_fx_mask = 0u;
    g_app.ui_ms_acc = 0u;
    g_app.screen_draws = 0u;
    g_app.dirty_ui = 1u;
    screw_ui_draw(g_app.screen, g_app.cur_bank, &g_app.dsp, &g_app.seq);
    g_app.screen_draws++;
}

static void handle_encoder(int role, int32_t delta) {
    if (delta == 0) return;
    g_app.dirty_ui = 1u;

    if (role == EN_SELECT) {
        g_app.dsp.screw_pct = screw_clamp32(g_app.dsp.screw_pct + delta, SCREW_SPEED_MIN, SCREW_SPEED_MAX);
        screw_seq_update_tempo(&g_app.seq, g_app.dsp.screw_pct);
        return;
    }
    if (role == EN_ALGO) {
        int next = screw_clamp32(g_app.cur_bank + delta, 0, (int)SCREW_NUM_BANKS - 1);
        screw_select_bank(next);
        return;
    }
    if (role == EN_PRESET) {
        int next = screw_clamp32((int)g_app.seq.cur_pat + delta, 0, (int)SCREW_NUM_PATTERNS - 1);
        screw_select_pattern(next);
        return;
    }

    switch (g_app.screen) {
        case SCR_HOME:
            if (role == EN_K1) g_app.dsp.tape_lp   = screw_clamp32(g_app.dsp.tape_lp + delta * 3, 0, 127);
            if (role == EN_K2) g_app.dsp.chop_size = screw_clamp32(g_app.dsp.chop_size + delta, 0, CHOP_COUNT - 1);
            if (role == EN_K3) g_app.dsp.drum_mix  = screw_clamp32(g_app.dsp.drum_mix + delta * 3, 0, 127);
            if (role == EN_K4) g_app.dsp.syrup_mix = screw_clamp32(g_app.dsp.syrup_mix + delta * 3, 0, 127);
            break;
        case SCR_EDIT: {
            screw_slice_t *sl = &g_app.dsp.slices[g_app.dsp.active_slice];
            uint32_t len = screw_samples_active_len();
            if (len == 0u) break;
            int32_t d = screw_clamp32(delta, -64, 64);
            uint32_t step = (len > 100u) ? (len / 50u) : 1u;
            uint32_t min_len = (len > 128u) ? 128u : 1u;
            if (role == EN_K1) {
                int32_t max_start = (sl->end > min_len) ? (int32_t)(sl->end - min_len) : 0;
                int32_t ns = (int32_t)sl->start + d * (int32_t)step;
                if (ns < 0) ns = 0;
                if (ns > max_start) ns = max_start;
                sl->start = (uint32_t)ns;
            }
            if (role == EN_K2) {
                int32_t min_end = (int32_t)(sl->start + min_len);
                if (min_end > (int32_t)len) min_end = (int32_t)len;
                int32_t ne = (int32_t)sl->end + d * (int32_t)step;
                if (ne < min_end) ne = min_end;
                if (ne > (int32_t)len) ne = (int32_t)len;
                sl->end = (uint32_t)ne;
            }
            if (role == EN_K3) sl->pitch_semi = (int8_t)screw_clamp32(sl->pitch_semi + delta, -12, 12);
            if (role == EN_K4) sl->reverse = (delta > 0) ? 1u : 0u;
            break;
        }
        case SCR_ENV:
            if (role == EN_K1) g_app.dsp.kick_decay = screw_clamp32(g_app.dsp.kick_decay + delta * 3, 0, 127);
            if (role == EN_K2) g_app.dsp.kick_tune  = screw_clamp32(g_app.dsp.kick_tune + delta * 3, 0, 127);
            if (role == EN_K3) g_app.dsp.wow_amt    = screw_clamp32(g_app.dsp.wow_amt + delta * 3, 0, 127);
            if (role == EN_K4) g_app.dsp.crunch     = screw_clamp32(g_app.dsp.crunch + delta * 3, 0, 127);
            break;
        case SCR_FX:
            if (role == EN_K1) g_app.dsp.brake_speed = screw_clamp32(g_app.dsp.brake_speed + delta * 3, 0, 127);
            if (role == EN_K2) g_app.dsp.crackle     = screw_clamp32(g_app.dsp.crackle + delta * 3, 0, 127);
            if (role == EN_K3) g_app.dsp.echo_fdbk   = screw_clamp32(g_app.dsp.echo_fdbk + delta * 3, 0, 127);
            if (role == EN_K4) g_app.dsp.echo_time   = screw_clamp32(g_app.dsp.echo_time + delta * 3, 0, 127);
            break;
        case SCR_SEQ: {
            if (role == EN_K1) {
                g_app.seq.step_cursor = (uint8_t)screw_clamp32((int)g_app.seq.step_cursor + delta, 0, 15);
            } else {
                screw_step_t *st = &g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.step_cursor & 15u];
                if (role == EN_K2) st->slice = (int8_t)screw_clamp32((int)st->slice + delta, -1, 15);
                if (role == EN_K3) st->fx = (uint8_t)screw_clamp32((int)st->fx + delta, 0, SFX_COUNT - 1);
                if (role == EN_K4) st->drums = (uint8_t)((st->drums + delta) & 0x0Fu);
            }
            break;
        }
        default:
            break;
    }
}

void screw_step_ms(void) {
    uint32_t btns = plat_buttons();
    uint32_t bdown = btns & ~g_app.prev_buttons;
    g_app.prev_buttons = btns;

    if (bdown & (1u << B_HOME))  { g_app.screen = SCR_HOME; g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_EDIT))  { g_app.screen = SCR_EDIT; g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_ENV))   { g_app.screen = SCR_ENV;  g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_FX))    { g_app.screen = SCR_FX;   g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_SEQ))   { g_app.screen = SCR_SEQ;  g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_GLO))   { g_app.screen = SCR_GLO;  g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_PLAY))  { screw_set_play(!g_app.seq.playing); }
    if (bdown & (1u << B_REC))   { g_app.seq.recording ^= 1u; g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_ARP))   { g_app.seq.auto_chop ^= 1u; g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_SEL)) {
        /* 4-way cycle: CHOP Q:ON -> CHOP FREE -> MELO -> SONG DECK */
        if (g_app.dsp.song_mode) {
            g_app.dsp.song_mode = 0u;
            g_app.dsp.melody_mode = 0u;
            g_app.seq.quantize = 1u;
        } else if (g_app.dsp.melody_mode) {
            g_app.dsp.melody_mode = 0u;
            g_app.dsp.song_mode = 1u;
        } else if (g_app.seq.quantize) {
            g_app.seq.quantize = 0u;
        } else {
            g_app.dsp.melody_slice = g_app.dsp.active_slice;
            g_app.dsp.melody_mode = 1u;
        }
        g_app.dirty_ui = 1u;
    }
    if (bdown & (1u << B_LFO))   { g_app.dsp.wow_on ^= 1u; g_app.dirty_ui = 1u; }
    if (bdown & (1u << B_SAVE))  {
        if (g_app.screen == SCR_SEQ) {
            screw_step_t *st = &g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.step_cursor & 15u];
            st->slice = -1;
            st->fx = SFX_NONE;
            st->drums = 0u;
            st->pitch_semi = 0;
        } else if (g_app.screen == SCR_EDIT) {
            g_app.dsp.slice_mode ^= 1u;
            screw_dsp_auto_slice(&g_app.dsp, screw_samples_active_len());
        } else {
            screw_dsp_auto_slice(&g_app.dsp, screw_samples_active_len());
        }
        g_app.dirty_ui = 1u;
    }
    if (bdown & (1u << B_OCTDN)) { handle_encoder(EN_SELECT, -5); }
    if (bdown & (1u << B_OCTUP)) { handle_encoder(EN_SELECT, +5); }

    int role;
    for (role = 0; role < NE; role++) {
        int32_t d = plat_enc(role);
        if (d != 0) handle_encoder(role, d);
    }

    uint32_t keys = plat_keys();
    uint32_t kdown = keys & ~g_app.prev_keys;
    g_app.prev_keys = keys;

    /* Keys 0..15: 16 slices OR chromatic melody notes (0..+15 st) in MELO mode */
    int k;
    for (k = 0; k < 16; k++) {
        if (kdown & (1u << k)) {
            int trig_slice = g_app.dsp.melody_mode ? (int)g_app.dsp.melody_slice : k;
            int8_t trig_pitch = g_app.dsp.melody_mode ? (int8_t)k : (int8_t)0;
            if (g_app.seq.recording && g_app.seq.playing) {
                screw_step_t *st = &g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.cur_step & 15u];
                st->slice = (int8_t)trig_slice;
                st->pitch_semi = trig_pitch;
            } else if (!g_app.seq.playing && g_app.screen == SCR_SEQ) {
                screw_step_t *st = &g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.step_cursor & 15u];
                st->slice = (int8_t)trig_slice;
                st->pitch_semi = trig_pitch;
            }
            if (g_app.seq.playing && g_app.seq.quantize && !g_app.dsp.melody_mode) {
                g_app.seq.pending_slice = (int8_t)trig_slice;
                g_app.seq.pending_pitch = trig_pitch;
            } else {
                screw_dsp_trigger_slice_pitched(&g_app.dsp, trig_slice, 118, trig_pitch);
            }
            g_app.dirty_ui = 1u;
        }
    }

    /* Keys 16..23: 8 Screw Performance FX (momentary hold, OR'd with MIDI FX) */
    g_app.dsp.live_fx_mask = ((keys >> 16) & 0xFFu) | g_app.midi_fx_mask;

    /* Keys 24..26: 808 Boom / Snare / Hat (live REC when playing+recording, step toggle on SEQ) */
    if (kdown & (1u << 24)) {
        screw_dsp_trigger_drum(&g_app.dsp, DRUM_KICK_808, 120);
        if (g_app.seq.recording && g_app.seq.playing) {
            g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.cur_step & 15u].drums |= DRUM_KICK_808;
        } else if (!g_app.seq.playing && g_app.screen == SCR_SEQ) {
            g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.step_cursor & 15u].drums ^= DRUM_KICK_808;
        }
        g_app.dirty_ui = 1u;
    }
    if (kdown & (1u << 25)) {
        screw_dsp_trigger_drum(&g_app.dsp, DRUM_SNARE, 115);
        if (g_app.seq.recording && g_app.seq.playing) {
            g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.cur_step & 15u].drums |= DRUM_SNARE;
        } else if (!g_app.seq.playing && g_app.screen == SCR_SEQ) {
            g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.step_cursor & 15u].drums ^= DRUM_SNARE;
        }
        g_app.dirty_ui = 1u;
    }
    if (kdown & (1u << 26)) {
        screw_dsp_trigger_drum(&g_app.dsp, DRUM_HAT, 100);
        if (g_app.seq.recording && g_app.seq.playing) {
            g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.cur_step & 15u].drums |= DRUM_HAT;
        } else if (!g_app.seq.playing && g_app.screen == SCR_SEQ) {
            uint8_t *dm = &g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.step_cursor & 15u].drums;
            if ((*dm & DRUM_HAT_ROLL) != 0u) *dm &= (uint8_t)~(DRUM_HAT | DRUM_HAT_ROLL);
            else if ((*dm & DRUM_HAT) != 0u) { *dm &= (uint8_t)~DRUM_HAT; *dm |= DRUM_HAT_ROLL; }
            else *dm |= DRUM_HAT;
        }
        g_app.dirty_ui = 1u;
    }

    /* LED feedback */
    uint32_t led_b = 0u;
    if (g_app.seq.playing)   led_b |= (1u << B_PLAY);
    if (g_app.seq.recording) led_b |= (1u << B_REC);
    if (g_app.seq.auto_chop) led_b |= (1u << B_ARP);
    if (g_app.seq.quantize)  led_b |= (1u << B_SEL);
    if (g_app.dsp.wow_on)    led_b |= (1u << B_LFO);
    uint32_t led_k = (1u << g_app.dsp.active_slice) | (g_app.dsp.live_fx_mask << 16);
    plat_leds(led_b, led_k);
    plat_play_red(g_app.seq.recording ? 1 : 0);

    /* Refresh OLED ~30 Hz (every 33 ms) */
    g_app.ui_ms_acc++;
    if (g_app.ui_ms_acc >= 33u || g_app.dirty_ui) {
        g_app.ui_ms_acc = 0u;
        g_app.dirty_ui = 0u;
        screw_ui_draw(g_app.screen, g_app.cur_bank, &g_app.dsp, &g_app.seq);
        g_app.screen_draws++;
    }
}

void screw_render_stereo_i16(int16_t *out_l, int16_t *out_r, uint32_t frames) {
    if (!out_l || !out_r || frames == 0u) return;
    uint32_t done = 0u;
    while (done < frames) {
        uint32_t chunk = frames - done;
        if (chunk > SCREW_BLOCK) chunk = SCREW_BLOCK;
        screw_seq_advance_samples(&g_app.seq, chunk, &g_app.dsp);
        screw_dsp_render_stereo(&g_app.dsp, out_l + done, out_r + done, chunk);
        done += chunk;
    }
}

void screw_midi_in(uint8_t status, uint8_t d1, uint8_t d2) {
    if (status >= 0xF8u) {
        screw_seq_midi_clock(&g_app.seq, status, &g_app.dsp);
        return;
    }
    uint8_t type = status & 0xF0u;
    if (type == 0x90u && d2 > 0u) {
        if (d1 >= 36u && d1 <= 51u) {
            int k = (int)(d1 - 36u);
            int trig_slice = g_app.dsp.melody_mode ? (int)g_app.dsp.melody_slice : k;
            int8_t trig_pitch = g_app.dsp.melody_mode ? (int8_t)k : (int8_t)0;
            screw_dsp_trigger_slice_pitched(&g_app.dsp, trig_slice, (int)d2, trig_pitch);
            if (g_app.seq.recording && g_app.seq.playing) {
                screw_step_t *st = &g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.cur_step & 15u];
                st->slice = (int8_t)trig_slice;
                st->pitch_semi = trig_pitch;
            }
            g_app.dirty_ui = 1u;
        } else if (d1 >= 52u && d1 <= 59u) {
            g_app.midi_fx_mask |= (1u << (d1 - 52u));
            g_app.dsp.live_fx_mask |= g_app.midi_fx_mask;
            g_app.dirty_ui = 1u;
        } else if (d1 == 60u) {
            screw_dsp_trigger_drum(&g_app.dsp, DRUM_KICK_808, (int)d2);
            if (g_app.seq.recording && g_app.seq.playing) {
                g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.cur_step & 15u].drums |= DRUM_KICK_808;
            }
        } else if (d1 == 61u) {
            screw_dsp_trigger_drum(&g_app.dsp, DRUM_SNARE, (int)d2);
            if (g_app.seq.recording && g_app.seq.playing) {
                g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.cur_step & 15u].drums |= DRUM_SNARE;
            }
        } else if (d1 == 62u) {
            screw_dsp_trigger_drum(&g_app.dsp, DRUM_HAT, (int)d2);
            if (g_app.seq.recording && g_app.seq.playing) {
                g_app.seq.patterns[g_app.seq.cur_pat].steps[g_app.seq.cur_step & 15u].drums |= DRUM_HAT;
            }
        }
    } else if (type == 0x80u || (type == 0x90u && d2 == 0u)) {
        if (d1 >= 52u && d1 <= 59u) {
            g_app.midi_fx_mask &= ~(1u << (d1 - 52u));
            g_app.dsp.live_fx_mask = ((g_app.prev_keys >> 16) & 0xFFu) | g_app.midi_fx_mask;
            g_app.dirty_ui = 1u;
        }
    } else if (type == 0xC0u) {
        screw_select_pattern((int)(d1 % SCREW_NUM_PATTERNS));
    } else if (type == 0xB0u) {
        switch (d1) {
            case 16u:
                g_app.dsp.screw_pct = SCREW_SPEED_MIN + (((int32_t)d2 * (SCREW_SPEED_MAX - SCREW_SPEED_MIN)) / 127);
                screw_seq_update_tempo(&g_app.seq, g_app.dsp.screw_pct);
                break;
            case 74u: g_app.dsp.tape_lp     = (int32_t)d2; break;
            case 17u: g_app.dsp.chop_size   = ((int32_t)d2 * (CHOP_COUNT - 1)) / 127; break;
            case 7u:  g_app.dsp.drum_mix    = (int32_t)d2; break;
            case 91u: g_app.dsp.syrup_mix   = (int32_t)d2; break;
            case 18u: g_app.dsp.wow_amt     = (int32_t)d2; break;
            case 19u: g_app.dsp.crunch      = (int32_t)d2; break;
            case 94u: g_app.dsp.echo_fdbk   = (int32_t)d2; break;
            case 93u: g_app.dsp.echo_time   = (int32_t)d2; break;
            case 72u: g_app.dsp.kick_decay  = (int32_t)d2; break;
            case 20u: g_app.dsp.brake_speed = (int32_t)d2; break;
            case 21u: g_app.dsp.crackle     = (int32_t)d2; break;
            case 22u:
                if (d2 < 43u) {
                    g_app.dsp.song_mode = 0u;
                    g_app.dsp.melody_mode = 0u;
                } else if (d2 < 85u) {
                    g_app.dsp.song_mode = 0u;
                    g_app.dsp.melody_slice = g_app.dsp.active_slice;
                    g_app.dsp.melody_mode = 1u;
                } else {
                    g_app.dsp.melody_mode = 0u;
                    g_app.dsp.song_mode = 1u;
                }
                break;
            case 23u:
                g_app.dsp.slice_mode = (d2 >= 64u) ? 1u : 0u;
                screw_dsp_auto_slice(&g_app.dsp, screw_samples_active_len());
                break;
            case 24u: g_app.dsp.sample_mute = (d2 >= 64u) ? 1u : 0u; break;
            case 25u: g_app.dsp.drum_mute   = (d2 >= 64u) ? 1u : 0u; break;
            default: break;
        }
        g_app.dirty_ui = 1u;
    }
}

void screw_all_notes_off(void) {
    g_app.midi_fx_mask = 0u;
    screw_dsp_all_off(&g_app.dsp);
    g_app.dirty_ui = 1u;
}

void screw_set_play(int on) {
    screw_seq_set_play(&g_app.seq, on, &g_app.dsp);
    g_app.dirty_ui = 1u;
}

void screw_set_clock_external(int on) {
    g_app.seq.clock_external = on ? 1u : 0u;
    g_app.dirty_ui = 1u;
}

void screw_set_master(uint32_t level_0_to_127) {
    g_app.dsp.master_gain = (uint8_t)screw_clamp32((int32_t)level_0_to_127, 0, 127);
}

void screw_select_pattern(int pat_idx) {
    g_app.seq.cur_pat = (uint8_t)screw_clamp32(pat_idx, 0, (int)SCREW_NUM_PATTERNS - 1);
    screw_seq_update_tempo(&g_app.seq, g_app.dsp.screw_pct);
    g_app.dirty_ui = 1u;
}

void screw_select_bank(int bank_idx) {
    int chosen = screw_samples_select_bank(bank_idx);
    g_app.cur_bank = chosen;
    uint32_t len = screw_samples_active_len();
    screw_dsp_stop_sample(&g_app.dsp);
    screw_dsp_auto_slice(&g_app.dsp, len);
    /* Auto-switch to SONG MODE for full songs (> 10 s), back to CHOP for factory loops */
    if (chosen < (int)SCREW_NUM_FACTORY_BANKS) {
        g_app.dsp.song_mode = 0u;
    } else if (len > 220500u) {
        g_app.dsp.song_mode = 1u;
        g_app.dsp.melody_mode = 0u;
    }
    g_app.dirty_ui = 1u;
}

void screw_set_screen(int screen) {
    g_app.screen = screw_clamp32(screen, 0, SCR_COUNT - 1);
    g_app.dirty_ui = 1u;
}

int screw_load_user_sample(uint32_t slot,
                           const int16_t *pcm,
                           uint32_t frames,
                           uint32_t src_sr,
                           const char *name) {
    int rc = screw_samples_load_user_pcm(slot, pcm, frames, src_sr, name);
    if (rc == 0) {
        g_app.cur_bank = (int)SCREW_NUM_FACTORY_BANKS + (int)slot;
        uint32_t len = screw_samples_active_len();
        screw_dsp_auto_slice(&g_app.dsp, len);
        /* Auto-enable full-song deck mode whenever loaded audio exceeds 10 seconds */
        if (len > 220500u) {
            g_app.dsp.song_mode = 1u;
            g_app.dsp.melody_mode = 0u;
        }
        g_app.dirty_ui = 1u;
    }
    return rc;
}

int      screw_is_playing(void)        { return (int)g_app.seq.playing; }
int      screw_is_song_mode(void)      { return (int)g_app.dsp.song_mode; }
int      screw_is_melody_mode(void)    { return (int)g_app.dsp.melody_mode; }
int      screw_is_sample_muted(void)   { return (int)g_app.dsp.sample_mute; }
int      screw_is_drum_muted(void)     { return (int)g_app.dsp.drum_mute; }
int      screw_slice_mode(void)        { return (int)g_app.dsp.slice_mode; }
uint32_t screw_bpm(void)               { return screw_seq_effective_bpm(&g_app.seq, g_app.dsp.screw_pct); }
uint32_t screw_voices_sounding(void)   { return screw_dsp_voices_sounding(&g_app.dsp); }
uint32_t screw_screen_draws(void)      { return g_app.screen_draws; }
int      screw_current_pattern(void)   { return (int)g_app.seq.cur_pat; }
int      screw_current_bank(void)      { return g_app.cur_bank; }
int      screw_current_screw_pct(void) { return (int)g_app.dsp.screw_pct; }
int32_t  screw_brake_velocity_q15(void){ return g_app.dsp.brake_vel_q15; }

uint32_t screw_preset_count(void) { return SCREW_NUM_PATTERNS; }

int screw_preset_info(uint32_t index,
                      char *name_buf, size_t name_cap,
                      char *eng_buf, size_t eng_cap) {
    if (index >= SCREW_NUM_PATTERNS) return -1;
    const char *nm = screw_seq_pattern_name(&g_app.seq, (int)index);
    const char *en = "SCREW-1";
    size_t i = 0u;
    if (name_buf && name_cap > 0u) {
        while (i + 1u < name_cap && nm[i] != '\0') { name_buf[i] = nm[i]; i++; }
        name_buf[i] = '\0';
    }
    i = 0u;
    if (eng_buf && eng_cap > 0u) {
        while (i + 1u < eng_cap && en[i] != '\0') { eng_buf[i] = en[i]; i++; }
        eng_buf[i] = '\0';
    }
    return 0;
}

size_t screw_state_max(void) {
    return sizeof(screw_save_hdr_t) + sizeof(screw_save_payload_t);
}

size_t screw_state_save(uint8_t *dst, size_t cap) {
    size_t need = screw_state_max();
    if (!dst || cap < need) return 0u;

    screw_save_payload_t pl;
    pl.screw_pct   = g_app.dsp.screw_pct;
    pl.tape_lp     = g_app.dsp.tape_lp;
    pl.chop_size   = g_app.dsp.chop_size;
    pl.drum_mix    = g_app.dsp.drum_mix;
    pl.syrup_mix   = g_app.dsp.syrup_mix;
    pl.kick_decay  = g_app.dsp.kick_decay;
    pl.kick_tune   = g_app.dsp.kick_tune;
    pl.wow_amt     = g_app.dsp.wow_amt;
    pl.crunch      = g_app.dsp.crunch;
    pl.brake_speed = g_app.dsp.brake_speed;
    pl.crackle     = g_app.dsp.crackle;
    pl.echo_fdbk   = g_app.dsp.echo_fdbk;
    pl.echo_time   = g_app.dsp.echo_time;
    pl.wow_on      = g_app.dsp.wow_on;
    pl.master_gain = g_app.dsp.master_gain;
    pl.cur_bank    = (uint8_t)g_app.cur_bank;
    pl.cur_pat     = g_app.seq.cur_pat;
    pl.screen      = (uint8_t)g_app.screen;
    pl.auto_chop   = g_app.seq.auto_chop;
    pl.quantize    = g_app.seq.quantize;
    pl.song_mode   = g_app.dsp.song_mode;
    pl.melody_mode = g_app.dsp.melody_mode;
    pl.melody_slice = g_app.dsp.melody_slice;
    pl.slice_mode  = g_app.dsp.slice_mode;
    pl.sample_mute = g_app.dsp.sample_mute;
    pl.drum_mute   = g_app.dsp.drum_mute;
    pl.pad_hdr[0]  = 0u;
    pl.pad_hdr[1]  = 0u;
    pl.pad_hdr[2]  = 0u;
    mem_copy_bytes((uint8_t *)pl.slices, (const uint8_t *)g_app.dsp.slices, sizeof(pl.slices));
    mem_copy_bytes((uint8_t *)pl.patterns, (const uint8_t *)g_app.seq.patterns, sizeof(pl.patterns));

    screw_save_hdr_t hdr;
    hdr.magic[0] = 'S'; hdr.magic[1] = 'C'; hdr.magic[2] = 'W'; hdr.magic[3] = '1';
    hdr.version = 1u;
    hdr.payload_len = (uint16_t)sizeof(screw_save_payload_t);
    hdr.checksum = fnv1a_32((const uint8_t *)&pl, sizeof(pl));

    mem_copy_bytes(dst, (const uint8_t *)&hdr, sizeof(hdr));
    mem_copy_bytes(dst + sizeof(hdr), (const uint8_t *)&pl, sizeof(pl));
    return need;
}

int screw_state_load(const uint8_t *src, size_t len) {
    size_t need = screw_state_max();
    if (!src || len < need) return -1;

    screw_save_hdr_t hdr;
    mem_copy_bytes((uint8_t *)&hdr, src, sizeof(hdr));
    if (hdr.magic[0] != 'S' || hdr.magic[1] != 'C' || hdr.magic[2] != 'W' || hdr.magic[3] != '1') return -1;
    if (hdr.version != 1u || hdr.payload_len != (uint16_t)sizeof(screw_save_payload_t)) return -1;

    const uint8_t *pl_bytes = src + sizeof(hdr);
    if (fnv1a_32(pl_bytes, sizeof(screw_save_payload_t)) != hdr.checksum) return -1;

    screw_save_payload_t pl;
    mem_copy_bytes((uint8_t *)&pl, pl_bytes, sizeof(pl));

    g_app.dsp.screw_pct   = screw_clamp32(pl.screw_pct, SCREW_SPEED_MIN, SCREW_SPEED_MAX);
    g_app.dsp.tape_lp     = screw_clamp32(pl.tape_lp, 0, 127);
    g_app.dsp.chop_size   = screw_clamp32(pl.chop_size, 0, CHOP_COUNT - 1);
    g_app.dsp.drum_mix    = screw_clamp32(pl.drum_mix, 0, 127);
    g_app.dsp.syrup_mix   = screw_clamp32(pl.syrup_mix, 0, 127);
    g_app.dsp.kick_decay  = screw_clamp32(pl.kick_decay, 0, 127);
    g_app.dsp.kick_tune   = screw_clamp32(pl.kick_tune, 0, 127);
    g_app.dsp.wow_amt     = screw_clamp32(pl.wow_amt, 0, 127);
    g_app.dsp.crunch      = screw_clamp32(pl.crunch, 0, 127);
    g_app.dsp.brake_speed = screw_clamp32(pl.brake_speed, 0, 127);
    g_app.dsp.crackle     = screw_clamp32(pl.crackle, 0, 127);
    g_app.dsp.echo_fdbk   = screw_clamp32(pl.echo_fdbk, 0, 127);
    g_app.dsp.echo_time   = screw_clamp32(pl.echo_time, 0, 127);
    g_app.dsp.wow_on      = pl.wow_on ? 1u : 0u;
    g_app.dsp.master_gain = (uint8_t)screw_clamp32((int32_t)pl.master_gain, 0, 127);
    g_app.screen          = screw_clamp32((int32_t)pl.screen, 0, SCR_COUNT - 1);
    g_app.seq.auto_chop   = pl.auto_chop ? 1u : 0u;
    g_app.seq.quantize    = pl.quantize ? 1u : 0u;

    screw_select_bank((int)pl.cur_bank);
    screw_dsp_stop_sample(&g_app.dsp);
    g_app.dsp.song_mode = pl.song_mode ? 1u : 0u;
    g_app.dsp.melody_mode = (pl.melody_mode && !g_app.dsp.song_mode) ? 1u : 0u;
    g_app.dsp.melody_slice = (uint8_t)screw_clamp32((int32_t)pl.melody_slice, 0, (int)SCREW_NUM_SLICES - 1);
    g_app.dsp.slice_mode = pl.slice_mode ? 1u : 0u;
    g_app.dsp.sample_mute = pl.sample_mute ? 1u : 0u;
    g_app.dsp.drum_mute = pl.drum_mute ? 1u : 0u;
    g_app.seq.cur_pat = (uint8_t)screw_clamp32((int)pl.cur_pat, 0, (int)SCREW_NUM_PATTERNS - 1);
    mem_copy_bytes((uint8_t *)g_app.dsp.slices, (const uint8_t *)pl.slices, sizeof(pl.slices));
    mem_copy_bytes((uint8_t *)g_app.seq.patterns, (const uint8_t *)pl.patterns, sizeof(pl.patterns));

    /* Sanitize slices against active sample length and bounds */
    {
        uint32_t active_len = screw_samples_active_len();
        uint32_t chunk = (active_len >= SCREW_NUM_SLICES) ? (active_len / SCREW_NUM_SLICES) : 1u;
        uint32_t i;
        for (i = 0u; i < SCREW_NUM_SLICES; i++) {
            screw_slice_t *sl = &g_app.dsp.slices[i];
            if (active_len == 0u) {
                sl->start = 0u;
                sl->end = 0u;
            } else {
                if (sl->start >= active_len) {
                    sl->start = i * chunk;
                    sl->end = (i + 1u == SCREW_NUM_SLICES) ? active_len : (sl->start + chunk);
                }
                if (sl->end > active_len) sl->end = active_len;
                if (sl->end <= sl->start) sl->end = active_len;
            }
            sl->pitch_semi = (int8_t)screw_clamp32((int32_t)sl->pitch_semi, -12, 12);
            sl->gain = (uint8_t)screw_clamp32((int32_t)sl->gain, 0, 127);
            sl->reverse = sl->reverse ? 1u : 0u;
            sl->pad = 0u;
        }
    }

    /* Sanitize patterns and steps against enum/table bounds */
    {
        uint32_t p, s;
        for (p = 0u; p < SCREW_NUM_PATTERNS; p++) {
            screw_pattern_t *pat = &g_app.seq.patterns[p];
            pat->name[SCREW_NAME_LEN - 1u] = '\0';
            if (pat->base_bpm < 40u) pat->base_bpm = 40u;
            if (pat->base_bpm > 220u) pat->base_bpm = 220u;
            for (s = 0u; s < SCREW_NUM_STEPS; s++) {
                screw_step_t *st = &pat->steps[s];
                st->slice = (int8_t)screw_clamp32((int32_t)st->slice, -1, 15);
                st->fx = (uint8_t)screw_clamp32((int32_t)st->fx, 0, SFX_COUNT - 1);
                st->drums &= 0x0Fu;
                st->vel = (uint8_t)screw_clamp32((int32_t)st->vel, 1, 127);
                st->pitch_semi = (int8_t)screw_clamp32((int32_t)st->pitch_semi, -12, 15);
            }
        }
    }

    screw_seq_update_tempo(&g_app.seq, g_app.dsp.screw_pct);
    g_app.dirty_ui = 1u;
    return 0;
}
