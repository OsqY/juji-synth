/* SPDX-License-Identifier: MIT
 * SCREW-1 240x240 Houston Purple Tape UI Renderer
 * Pure integer C99: zero malloc, zero double, zero 64-bit divisions. */
#include "screw_ui.h"
#include "screw_font.h"
#include "screw_samples.h"

static uint16_t *g_fb = 0;

static void put_px(int x, int y, uint16_t c) {
    if (x >= 0 && x < LCD_W && y >= 0 && y < LCD_H) {
        g_fb[y * LCD_W + x] = c;
    }
}

static void fill_rect(int x, int y, int w, int h, uint16_t c) {
    int x0 = (x < 0) ? 0 : x;
    int y0 = (y < 0) ? 0 : y;
    int x1 = (x + w > LCD_W) ? LCD_W : (x + w);
    int y1 = (y + h > LCD_H) ? LCD_H : (y + h);
    int py, px;
    for (py = y0; py < y1; py++) {
        uint16_t *row = g_fb + (py * LCD_W);
        for (px = x0; px < x1; px++) {
            row[px] = c;
        }
    }
}

static void draw_rect(int x, int y, int w, int h, uint16_t c) {
    fill_rect(x, y, w, 1, c);
    fill_rect(x, y + h - 1, w, 1, c);
    fill_rect(x, y, 1, h, c);
    fill_rect(x + w - 1, y, 1, h, c);
}

static void draw_line(int x0, int y0, int x1, int y1, uint16_t c) {
    int dx = (x1 > x0) ? (x1 - x0) : (x0 - x1);
    int sx = (x0 < x1) ? 1 : -1;
    int dy = (y1 > y0) ? (y0 - y1) : (y1 - y0);
    int sy = (y0 < y1) ? 1 : -1;
    int err = dx + dy;
    for (;;) {
        put_px(x0, y0, c);
        if (x0 == x1 && y0 == y1) break;
        int e2 = err * 2;
        if (e2 >= dy) { err += dy; x0 += sx; }
        if (e2 <= dx) { err += dx; y0 += sy; }
    }
}

static void fill_circle(int cx, int cy, int r, uint16_t c) {
    int y, x;
    int r2 = r * r;
    for (y = -r; y <= r; y++) {
        int yy = y * y;
        for (x = -r; x <= r; x++) {
            if (x * x + yy <= r2) {
                put_px(cx + x, cy + y, c);
            }
        }
    }
}

static void draw_circle_ring(int cx, int cy, int r_out, int r_in, uint16_t c) {
    int y, x;
    int ro2 = r_out * r_out;
    int ri2 = r_in * r_in;
    for (y = -r_out; y <= r_out; y++) {
        int yy = y * y;
        for (x = -r_out; x <= r_out; x++) {
            int d2 = x * x + yy;
            if (d2 <= ro2 && d2 >= ri2) {
                put_px(cx + x, cy + y, c);
            }
        }
    }
}

static void draw_char(int x, int y, char ch, uint16_t c, int scale) {
    if (ch >= 'a' && ch <= 'z') ch = (char)(ch - ('a' - 'A'));
    if (ch < 32 || ch > 95) ch = ' ';
    const uint8_t *glyph = SCREW_FONT5X7[ch - 32];
    int col, row;
    for (col = 0; col < 5; col++) {
        uint8_t bits = glyph[col];
        for (row = 0; row < 7; row++) {
            if (bits & (1u << row)) {
                if (scale == 1) {
                    put_px(x + col, y + row, c);
                } else {
                    fill_rect(x + col * scale, y + row * scale, scale, scale, c);
                }
            }
        }
    }
}

static void draw_text(int x, int y, const char *s, uint16_t c, int scale) {
    int cx = x;
    int adv = 6 * scale;
    while (*s && cx < LCD_W) {
        draw_char(cx, y, *s, c, scale);
        cx += adv;
        s++;
    }
}

static void u32_to_str(uint32_t v, char *buf) {
    char tmp[12];
    int n = 0;
    if (v == 0u) {
        buf[0] = '0';
        buf[1] = '\0';
        return;
    }
    while (v > 0u && n < 11) {
        tmp[n++] = (char)('0' + (v % 10u));
        v /= 10u;
    }
    int i;
    for (i = 0; i < n; i++) buf[i] = tmp[n - 1 - i];
    buf[n] = '\0';
}

static void i32_to_str(int32_t v, char *buf) {
    if (v < 0) {
        buf[0] = '-';
        u32_to_str(0u - (uint32_t)v, buf + 1);
    } else {
        u32_to_str((uint32_t)v, buf);
    }
}

static void draw_hud_card(int idx, const char *label, const char *val, int pct, uint16_t accent) {
    int x = 4 + idx * 59;
    int y = 178;
    int w = 55;
    int h = 56;
    fill_rect(x, y, w, h, COL_PANEL);
    draw_rect(x, y, w, h, COL_BORDER);
    draw_text(x + 5, y + 6, label, COL_DIM, 1);
    draw_text(x + 5, y + 20, val, COL_TEXT, 1);
    /* Bar gauge */
    int bx = x + 5;
    int by = y + 38;
    int bw = w - 10;
    fill_rect(bx, by, bw, 10, COL_BG);
    draw_rect(bx, by, bw, 10, COL_BORDER);
    int fill = (screw_clamp32(pct, 0, 100) * (bw - 2)) / 100;
    if (fill > 0) fill_rect(bx + 1, by + 1, fill, 8, accent);
}

static void draw_header(const screw_dsp_t *d, const screw_seq_t *sq, const char *page_tag) {
    char num[12];
    fill_rect(0, 0, LCD_W, 24, COL_PANEL);
    fill_rect(0, 24, LCD_W, 1, COL_BORDER);

    draw_text(6, 7, "SCREW-1", COL_GOLD, 1);

    /* Screw % pill */
    u32_to_str((uint32_t)d->screw_pct, num);
    fill_rect(58, 4, 34, 16, COL_GOLD);
    int pct_len = (d->screw_pct >= 100) ? 3 : 2;
    draw_text(62, 8, num, COL_BG, 1);
    draw_text(62 + pct_len * 6, 8, "%", COL_BG, 1);

    /* Effective BPM */
    uint32_t bpm = screw_seq_effective_bpm(sq, d->screw_pct);
    u32_to_str(bpm, num);
    draw_text(104, 8, num, COL_TEXT, 1);
    draw_text(124, 8, "BPM", COL_DIM, 1);

    /* Play / Rec / Stop badges */
    if (sq->recording) {
        fill_rect(148, 5, 30, 14, COL_RED);
        draw_text(154, 8, "REC", COL_BG, 1);
    } else if (sq->playing) {
        fill_rect(148, 5, 30, 14, COL_MINT);
        draw_text(151, 8, "PLAY", COL_BG, 1);
    } else {
        fill_rect(148, 5, 30, 14, COL_BG);
        draw_text(151, 8, "STOP", COL_DIM, 1);
    }

    draw_text(184, 8, page_tag, sq->auto_chop ? COL_MAGENTA : COL_VIOLET, 1);
}

static const char *fx_banner_text(uint32_t mask) {
    if (mask & FX_BIT_BRAKE)  return "TAPE BRAKE";
    if (mask & FX_BIT_DROP)   return "BEAT DROP";
    if (mask & FX_BIT_STUT16) return "STUTTER 1/16";
    if (mask & FX_BIT_STUT8)  return "STUTTER 1/8";
    if (mask & FX_BIT_STUT4)  return "STUTTER 1/4";
    if (mask & FX_BIT_CHOP2)  return "DOUBLE CHOP";
    if (mask & FX_BIT_REV)    return "REVERSE CHOP";
    if (mask & FX_BIT_HALF)   return "HALF-TIME -1";
    return 0;
}

static void draw_vinyl_reel(int cx, int cy, uint32_t angle_q8, uint32_t fx_mask) {
    uint16_t rim_col = (fx_mask != 0u) ? COL_MAGENTA : COL_VIOLET;
    fill_circle(cx, cy, 34, 0x0802u);
    draw_circle_ring(cx, cy, 34, 32, rim_col);
    draw_circle_ring(cx, cy, 26, 25, COL_BORDER);
    draw_circle_ring(cx, cy, 19, 18, COL_BORDER);
    fill_circle(cx, cy, 12, COL_GOLD);
    fill_circle(cx, cy, 3, COL_BG);

    /* Rotating needle/spoke synced to varispeed */
    uint8_t a8 = (uint8_t)(angle_q8 >> 8);
    int dx = (screw_sin_q15((uint8_t)(a8 + 64u)) * 30) >> 15;
    int dy = (screw_sin_q15(a8) * 30) >> 15;
    draw_line(cx + (dx / 3), cy + (dy / 3), cx + dx, cy + dy, (fx_mask & FX_BIT_BRAKE) ? COL_RED : COL_TEXT);
}

static void draw_waveform_box(int x, int y, int w, int h, const screw_dsp_t *d, int zoomed) {
    const uint8_t *peaks = screw_samples_active_peaks();
    uint32_t len = screw_samples_active_len();
    int i;

    fill_rect(x, y, w, h, COL_BG);
    draw_rect(x, y, w, h, COL_BORDER);

    int mid = y + (h >> 1);
    int max_amp = (h >> 1) - 4;
    int inner_w = w - 4;

    /* Active slice highlight */
    if (len > 0u) {
        const screw_slice_t *sl = &d->slices[d->active_slice];
        int sx = x + 2 + (int)((sl->start / (len / (uint32_t)inner_w + 1u)));
        int ex = x + 2 + (int)((sl->end   / (len / (uint32_t)inner_w + 1u)));
        if (sx < x + 2) sx = x + 2;
        if (sx > x + w - 2) sx = x + w - 2;
        if (ex < x + 2) ex = x + 2;
        if (ex > x + w - 2) ex = x + w - 2;
        if (ex > sx) {
            fill_rect(sx, y + 1, ex - sx, h - 2, COL_PANEL2);
        }
    }

    /* Waveform bars */
    for (i = 0; i < inner_w; i++) {
        uint32_t bin = ((uint32_t)i * SCREW_PEAK_BINS) / (uint32_t)inner_w;
        if (bin >= SCREW_PEAK_BINS) bin = SCREW_PEAK_BINS - 1u;
        int bar = (peaks[bin] * max_amp) / 100;
        if (bar < 1) bar = 1;
        fill_rect(x + 2 + i, mid - bar, 1, bar * 2, (d->live_fx_mask | d->step_fx_mask) ? COL_MAGENTA : COL_VIOLET);
    }

    /* 16 slice ticks */
    for (i = 1; i < (int)SCREW_NUM_SLICES; i++) {
        int tx = x + 2 + (i * inner_w) / (int)SCREW_NUM_SLICES;
        fill_rect(tx, y + 2, 1, zoomed ? h - 4 : 6, COL_BORDER);
    }

    /* Edit brackets when zoomed */
    if (zoomed && len > 0u) {
        const screw_slice_t *sl = &d->slices[d->active_slice];
        int bx0 = x + 2 + (int)(sl->start / (len / (uint32_t)inner_w + 1u));
        int bx1 = x + 2 + (int)(sl->end   / (len / (uint32_t)inner_w + 1u));
        if (bx0 < x + 2) bx0 = x + 2;
        if (bx0 > x + w - 3) bx0 = x + w - 3;
        if (bx1 < x + 2) bx1 = x + 2;
        if (bx1 > x + w - 3) bx1 = x + w - 3;
        fill_rect(bx0, y + 1, 2, h - 2, COL_GOLD);
        fill_rect(bx1, y + 1, 2, h - 2, COL_MAGENTA);
    }

    /* Playhead */
    if (len > 0u) {
        int px = x + 2 + (int)(d->play_pos / (len / (uint32_t)inner_w + 1u));
        if (px >= x + 2 && px < x + w - 2) {
            fill_rect(px, y + 1, 2, h - 2, COL_GOLD);
        }
    }
}

static void format_mmss(uint32_t samples, char *out) {
    uint32_t sec = samples / SCREW_SAMPLE_SR;
    uint32_t m = sec / 60u;
    uint32_t s = sec % 60u;
    if (m > 99u) m = 99u;
    out[0] = (char)('0' + (m / 10u));
    out[1] = (char)('0' + (m % 10u));
    out[2] = ':';
    out[3] = (char)('0' + (s / 10u));
    out[4] = (char)('0' + (s % 10u));
    out[5] = '\0';
}

static void draw_screen_home(int cur_bank, const screw_dsp_t *d, const screw_seq_t *sq) {
    char num[12];
    static const char *const CHOP_LABELS[CHOP_COUNT] = {"1/1", "1/2", "1/4", "1/8", "1/16", "1/3"};
    uint32_t fx_mask = d->live_fx_mask | d->step_fx_mask;
    const char *banner = fx_banner_text(fx_mask);

    draw_header(d, sq, "HOME");

    /* Left Vinyl Card */
    fill_rect(6, 30, 86, 92, COL_PANEL);
    draw_rect(6, 30, 86, 92, COL_BORDER);
    draw_vinyl_reel(49, 69, d->vinyl_angle, fx_mask);
    if (d->sample_mute) {
        fill_rect(8, 33, 40, 10, COL_RED);
        draw_text(10, 34, "SAMPLE", COL_BG, 1);
    }
    if (d->drum_mute) {
        fill_rect(52, 33, 36, 10, COL_RED);
        draw_text(54, 34, "DRUMS", COL_BG, 1);
    }
    draw_text(10, 108, screw_samples_bank_name(cur_bank), COL_GOLD, 1);

    /* Right Waveform Card */
    fill_rect(98, 30, 136, 92, COL_PANEL);
    draw_rect(98, 30, 136, 92, COL_BORDER);
    draw_text(104, 36, screw_seq_pattern_name(sq, sq->cur_pat), COL_TEXT, 1);
    draw_waveform_box(103, 49, 126, 56, d, 0);
    if (d->song_mode) {
        char tc[6], tot[6];
        format_mmss(d->play_pos, tc);
        format_mmss(screw_samples_active_len(), tot);
        draw_text(104, 110, tc, COL_GOLD, 1);
        draw_text(134, 110, "/", COL_DIM, 1);
        draw_text(140, 110, tot, COL_TEXT, 1);
        draw_text(196, 110, "SONG", COL_MAGENTA, 1);
    } else if (d->melody_mode) {
        draw_text(104, 110, "SLICE", COL_DIM, 1);
        u32_to_str((uint32_t)d->melody_slice + 1u, num);
        draw_text(136, 110, num, COL_GOLD, 1);
        if (d->step_pitch_semi >= 0) {
            draw_text(154, 110, "+", COL_MINT, 1);
            u32_to_str((uint32_t)d->step_pitch_semi, num);
            draw_text(160, 110, num, COL_MINT, 1);
        } else {
            i32_to_str((int32_t)d->step_pitch_semi, num);
            draw_text(154, 110, num, COL_MINT, 1);
        }
        draw_text(196, 110, "NOTES", COL_MINT, 1);
    } else {
        draw_text(104, 110, "SLICE", COL_DIM, 1);
        u32_to_str((uint32_t)d->active_slice + 1u, num);
        draw_text(138, 110, num, COL_GOLD, 1);
        draw_text(158, 110, sq->quantize ? "SNAP" : "FREE", sq->quantize ? COL_MINT : COL_DIM, 1);
        draw_text(196, 110, d->wow_on ? "WOW" : "FLAT", d->wow_on ? COL_VIOLET : COL_DIM, 1);
    }

    /* Middle 16-slice pad strip OR FX Flash Banner */
    if (banner != 0) {
        fill_rect(6, 130, 228, 38, COL_MAGENTA);
        draw_rect(6, 130, 228, 38, COL_GOLD);
        draw_text(22, 142, banner, COL_BG, 2);
    } else {
        fill_rect(6, 130, 228, 38, COL_PANEL);
        draw_rect(6, 130, 228, 38, COL_BORDER);
        int i;
        int lit_pad = d->melody_mode ? screw_clamp32((int)d->step_pitch_semi, 0, 15) : (int)d->active_slice;
        for (i = 0; i < 16; i++) {
            int px = 11 + i * 13 + ((i >= 8) ? 8 : 0);
            int py = 138;
            uint16_t pc = (i == lit_pad) ? (d->melody_mode ? COL_MINT : COL_VIOLET) :
                          (i == (int)sq->cur_step && sq->playing) ? COL_GOLD : COL_BG;
            fill_rect(px, py, 11, 22, pc);
            draw_rect(px, py, 11, 22, COL_BORDER);
        }
    }

    /* Bottom 4 HUD Cards */
    u32_to_str((uint32_t)d->tape_lp, num);
    draw_hud_card(0, "TAPE", num, (d->tape_lp * 100) / 127, COL_VIOLET);
    draw_hud_card(1, "CHOP", CHOP_LABELS[screw_clamp32(d->chop_size, 0, CHOP_COUNT - 1)],
                  ((d->chop_size + 1) * 100) / CHOP_COUNT, COL_GOLD);
    u32_to_str((uint32_t)d->drum_mix, num);
    draw_hud_card(2, "DRUMS", num, (d->drum_mix * 100) / 127, COL_MAGENTA);
    u32_to_str((uint32_t)d->syrup_mix, num);
    draw_hud_card(3, "SYRUP", num, (d->syrup_mix * 100) / 127, COL_MINT);
}

static void draw_screen_edit(int cur_bank, const screw_dsp_t *d, const screw_seq_t *sq) {
    char num[12];
    const screw_slice_t *sl = &d->slices[d->active_slice];
    (void)cur_bank;
    draw_header(d, sq, "EDIT");

    fill_rect(6, 32, 228, 136, COL_PANEL);
    draw_rect(6, 32, 228, 136, COL_BORDER);
    draw_text(12, 40, "SLICE", COL_DIM, 1);
    u32_to_str((uint32_t)d->active_slice + 1u, num);
    draw_text(46, 40, num, COL_GOLD, 1);
    draw_text(66, 40, d->slice_mode ? "AUTO" : "EVEN", d->slice_mode ? COL_GOLD : COL_DIM, 1);
    draw_text(98, 40, sl->reverse ? "REVERSE" : "FORWARD", sl->reverse ? COL_MAGENTA : COL_MINT, 1);
    draw_text(154, 40, "PITCH", COL_DIM, 1);
    i32_to_str(sl->pitch_semi, num);
    draw_text(190, 40, num, COL_TEXT, 1);

    draw_waveform_box(12, 56, 216, 100, d, 1);

    uint32_t len = screw_samples_active_len();
    int sp = (len > 0u) ? (int)((sl->start / (len / 100u + 1u))) : 0;
    int ep = (len > 0u) ? (int)((sl->end   / (len / 100u + 1u))) : 100;
    u32_to_str((uint32_t)sp, num);
    draw_hud_card(0, "START", num, sp, COL_GOLD);
    u32_to_str((uint32_t)ep, num);
    draw_hud_card(1, "END", num, ep, COL_MAGENTA);
    i32_to_str(sl->pitch_semi, num);
    draw_hud_card(2, "PITCH", num, ((sl->pitch_semi + 12) * 100) / 24, COL_VIOLET);
    draw_hud_card(3, "REVERSE", sl->reverse ? "ON" : "OFF", sl->reverse ? 100 : (sl->gain * 100) / 127, COL_MINT);
}

static void draw_screen_seq(int cur_bank, const screw_dsp_t *d, const screw_seq_t *sq) {
    char num[12];
    static const char *const FX_TAGS[SFX_COUNT] = {"--", "C2", "S4", "S8", "S6", "BK", "RV", "DP", "HF"};
    static const char *const FX_NAMES[SFX_COUNT] = {"NONE", "CHOP 2", "1/4", "1/8", "1/16", "BRAKE", "REVERSE", "DROP", "HALF"};
    (void)cur_bank;
    draw_header(d, sq, "STEPS");

    fill_rect(6, 30, 228, 138, COL_PANEL);
    draw_rect(6, 30, 228, 138, COL_BORDER);
    draw_text(12, 36, screw_seq_pattern_name(sq, sq->cur_pat), COL_GOLD, 1);

    int i;
    for (i = 0; i < 16; i++) {
        int col = i & 3;
        int row = i >> 2;
        int x = 12 + col * 55;
        int y = 50 + row * 28;
        const screw_step_t *st = &sq->patterns[sq->cur_pat].steps[i];
        uint16_t bg = (i == (int)sq->cur_step && sq->playing) ? COL_GOLD :
                      (i == (int)sq->step_cursor) ? COL_PANEL2 : COL_BG;
        uint16_t fg = (i == (int)sq->cur_step && sq->playing) ? COL_BG : COL_TEXT;
        fill_rect(x, y, 51, 24, bg);
        draw_rect(x, y, 51, 24, (i == (int)sq->step_cursor) ? COL_MAGENTA : COL_BORDER);

        if (st->slice >= 0) {
            u32_to_str((uint32_t)st->slice + 1u, num);
            draw_text(x + 4, y + 4, num, fg, 1);
        } else {
            draw_text(x + 4, y + 4, "..", COL_DIM, 1);
        }
        if (st->fx != SFX_NONE) {
            draw_text(x + 24, y + 4, FX_TAGS[screw_clamp32(st->fx, 0, SFX_COUNT - 1)], COL_MAGENTA, 1);
        } else if (st->pitch_semi != 0) {
            uint16_t pc = (i == (int)sq->cur_step && sq->playing) ? COL_BG : COL_MINT;
            i32_to_str((int32_t)st->pitch_semi, num);
            if (st->pitch_semi > 0) {
                draw_text(x + 22, y + 4, "+", pc, 1);
                draw_text(x + 28, y + 4, num, pc, 1);
            } else {
                draw_text(x + 22, y + 4, num, pc, 1);
            }
        } else {
            draw_text(x + 24, y + 4, "--", COL_DIM, 1);
        }

        /* Drum dots: K, S, H */
        int is_play_step = (i == (int)sq->cur_step && sq->playing);
        fill_rect(x + 5,  y + 16, 6, 4, (st->drums & DRUM_KICK_808) ? (is_play_step ? COL_BG : COL_GOLD) : COL_BORDER);
        fill_rect(x + 15, y + 16, 6, 4, (st->drums & DRUM_SNARE)    ? COL_MAGENTA : COL_BORDER);
        fill_rect(x + 25, y + 16, 6, 4, (st->drums & (DRUM_HAT | DRUM_HAT_ROLL)) ? (is_play_step ? COL_PANEL : COL_MINT) : COL_BORDER);
    }

    const screw_step_t *cs = &sq->patterns[sq->cur_pat].steps[sq->step_cursor & 15u];
    u32_to_str((uint32_t)sq->step_cursor + 1u, num);
    draw_hud_card(0, "STEP", num, ((sq->step_cursor + 1) * 100) / 16, COL_GOLD);
    if (cs->slice >= 0) u32_to_str((uint32_t)cs->slice + 1u, num);
    else { num[0] = 'O'; num[1] = 'F'; num[2] = 'F'; num[3] = '\0'; }
    draw_hud_card(1, "SLICE", num, (cs->slice >= 0) ? ((cs->slice + 1) * 100) / 16 : 0, COL_VIOLET);
    draw_hud_card(2, "EFFECT", FX_NAMES[screw_clamp32(cs->fx, 0, SFX_COUNT - 1)],
                  (cs->fx * 100) / (SFX_COUNT - 1), COL_MAGENTA);
    {
        uint8_t dm = cs->drums & 0x0Fu;
        const char *dlabel = "OFF";
        uint8_t has_k = (uint8_t)(dm & DRUM_KICK_808);
        uint8_t has_s = (uint8_t)(dm & DRUM_SNARE);
        uint8_t has_h = (uint8_t)(dm & (DRUM_HAT | DRUM_HAT_ROLL));
        if (has_k && has_s && has_h) dlabel = "ALL";
        else if (has_k && has_s) dlabel = "K+S";
        else if (has_k && has_h) dlabel = "K+H";
        else if (has_s && has_h) dlabel = "S+H";
        else if (has_k) dlabel = "KICK";
        else if (has_s) dlabel = "SNARE";
        else if (dm & DRUM_HAT_ROLL) dlabel = "ROLL";
        else if (dm & DRUM_HAT) dlabel = "HAT";
        draw_hud_card(3, "DRUMS", dlabel, ((int)dm * 100) / 15, COL_MINT);
    }
}

static void draw_screen_env(int cur_bank, const screw_dsp_t *d, const screw_seq_t *sq) {
    char num[12];
    (void)cur_bank;
    draw_header(d, sq, "DRUMS");

    fill_rect(6, 32, 228, 136, COL_PANEL);
    draw_rect(6, 32, 228, 136, COL_BORDER);
    draw_text(16, 44, "SCREWED 808 AND TAPE", COL_GOLD, 1);

    /* Stereo peak meters */
    draw_text(16, 72, "L", COL_DIM, 1);
    draw_text(16, 98, "R", COL_DIM, 1);
    fill_rect(30, 70, 190, 14, COL_BG);
    fill_rect(30, 96, 190, 14, COL_BG);
    int pl = (d->peak_l * 188) >> 15;
    int pr = (d->peak_r * 188) >> 15;
    if (pl > 188) pl = 188;
    if (pr > 188) pr = 188;
    if (pl > 0) fill_rect(31, 71, pl, 12, COL_VIOLET);
    if (pr > 0) fill_rect(31, 97, pr, 12, COL_MAGENTA);

    draw_text(16, 130, d->wow_on ? "WOW: ON" : "WOW: OFF", d->wow_on ? COL_MINT : COL_DIM, 1);
    draw_text(110, 130, "VOICES:", COL_DIM, 1);
    u32_to_str(screw_dsp_voices_sounding(d), num);
    draw_text(160, 130, num, COL_GOLD, 1);

    u32_to_str((uint32_t)d->kick_decay, num);
    draw_hud_card(0, "DECAY", num, (d->kick_decay * 100) / 127, COL_GOLD);
    u32_to_str((uint32_t)d->kick_tune, num);
    draw_hud_card(1, "TUNE", num, (d->kick_tune * 100) / 127, COL_MAGENTA);
    u32_to_str((uint32_t)d->wow_amt, num);
    draw_hud_card(2, "WOW", num, (d->wow_amt * 100) / 127, COL_VIOLET);
    u32_to_str((uint32_t)d->crunch, num);
    draw_hud_card(3, "CRUNCH", num, (d->crunch * 100) / 127, COL_MINT);
}

static void draw_screen_fx(int cur_bank, const screw_dsp_t *d, const screw_seq_t *sq) {
    char num[12];
    (void)cur_bank;
    draw_header(d, sq, "EFFECTS");

    fill_rect(6, 32, 228, 136, COL_PANEL);
    draw_rect(6, 32, 228, 136, COL_BORDER);
    draw_text(14, 42, "PERFORMANCE EFFECT KEYS", COL_GOLD, 1);
    draw_text(14, 62, "17 CHOP 1/2   18 REPEAT 1/4", COL_VIOLET, 1);
    draw_text(14, 78, "19 REPEAT 1/8 20 REPEAT 1/16", COL_MAGENTA, 1);
    draw_text(14, 94, "21 BRAKE  22 REVERSE  23 DROP", COL_GOLD, 1);
    draw_text(14, 110, "24 HALF  25 808  26 SNARE 27 HAT", COL_MINT, 1);
    draw_text(14, 128, d->sample_mute ? "SAMPLE: MUTE" : "SAMPLE: ON", d->sample_mute ? COL_RED : COL_DIM, 1);
    draw_text(122, 128, d->drum_mute ? "DRUMS: MUTE" : "DRUMS: ON", d->drum_mute ? COL_RED : COL_DIM, 1);
    draw_text(14, 144, "TAPE SPEED", COL_DIM, 1);
    int bpct = (d->brake_vel_q15 * 100) >> 15;
    fill_rect(84, 142, 136, 12, COL_BG);
    fill_rect(85, 143, (bpct * 134) / 100, 10, COL_GOLD);

    u32_to_str((uint32_t)d->brake_speed, num);
    draw_hud_card(0, "BRAKE", num, (d->brake_speed * 100) / 127, COL_RED);
    u32_to_str((uint32_t)d->crackle, num);
    draw_hud_card(1, "VINYL", num, (d->crackle * 100) / 127, COL_GOLD);
    u32_to_str((uint32_t)d->echo_fdbk, num);
    draw_hud_card(2, "ECHO", num, (d->echo_fdbk * 100) / 127, COL_VIOLET);
    u32_to_str((uint32_t)d->echo_time, num);
    draw_hud_card(3, "DELAY", num, (d->echo_time * 100) / 127, COL_MINT);
}

static void draw_screen_glo(int cur_bank, const screw_dsp_t *d, const screw_seq_t *sq) {
    const int vis_rows = 8;
    int max_start = (int)SCREW_NUM_BANKS - vis_rows;
    if (max_start < 0) max_start = 0;
    int win_start = screw_clamp32(cur_bank - 3, 0, max_start);
    int r;
    draw_header(d, sq, "BANKS");

    fill_rect(6, 30, 228, 198, COL_PANEL);
    draw_rect(6, 30, 228, 198, COL_BORDER);
    draw_text(14, 38, "BANKS: 12 BUILT-IN + 2 USER", COL_GOLD, 1);

    for (r = 0; r < vis_rows; r++) {
        int i = win_start + r;
        if (i >= (int)SCREW_NUM_BANKS) break;
        int y = 54 + r * 19;
        uint16_t bg = (i == cur_bank) ? COL_PANEL2 : COL_BG;
        fill_rect(12, y, 210, 17, bg);
        draw_rect(12, y, 210, 17, (i == cur_bank) ? COL_GOLD : COL_BORDER);
        draw_text(18, y + 5, screw_samples_bank_name(i),
                  (i == cur_bank) ? COL_GOLD : COL_TEXT, 1);
        draw_text(168, y + 5, screw_samples_bank_loaded(i) ? "READY" : "EMPTY",
                  screw_samples_bank_loaded(i) ? COL_MINT : COL_DIM, 1);
    }

    /* Scrollbar track & thumb */
    fill_rect(226, 54, 4, 150, COL_BG);
    int thumb_h = (vis_rows * 150) / (int)SCREW_NUM_BANKS;
    int thumb_y = 54 + ((win_start * (150 - thumb_h)) / (max_start > 0 ? max_start : 1));
    fill_rect(226, thumb_y, 4, thumb_h, COL_VIOLET);

    draw_text(14, 210, sq->clock_external ? "CLOCK: MIDI" : "CLOCK: INTERNAL", COL_VIOLET, 1);
    draw_text(128, 210, sq->auto_chop ? "AUTO-CHOP: ON" : "AUTO-CHOP: OFF", COL_MAGENTA, 1);
}

void screw_ui_draw(int screen,
                   int cur_bank,
                   const screw_dsp_t *d,
                   const screw_seq_t *sq) {
    g_fb = plat_lcd_fb();
    if (!g_fb) return;

    fill_rect(0, 0, LCD_W, LCD_H, COL_BG);

    switch (screen) {
        case SCR_HOME: draw_screen_home(cur_bank, d, sq); break;
        case SCR_EDIT: draw_screen_edit(cur_bank, d, sq); break;
        case SCR_ENV:  draw_screen_env(cur_bank, d, sq);  break;
        case SCR_FX:   draw_screen_fx(cur_bank, d, sq);   break;
        case SCR_SEQ:  draw_screen_seq(cur_bank, d, sq);  break;
        case SCR_GLO:  draw_screen_glo(cur_bank, d, sq);  break;
        default:       draw_screen_home(cur_bank, d, sq); break;
    }

    plat_lcd_commit();
}
