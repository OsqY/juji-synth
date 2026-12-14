/* Juji DAW isolation & bridge wrapper around the unmodified vendored zvenson/zp12 firmware (GPL-3.0-only).
 *
 * zp12's firmware sources are compiled as one translation unit against upstream's own simulator HAL
 * (third_party/zp12/sim/hal). Instead of upstream's coroutine main loop (ucontext / Asyncify) the bridge drives one
 * non-blocking pass of the main loop per simulated millisecond from the render call, on the caller's thread. */
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#define ZP12_SIM 1
/* Keep the big FX / sequencer buffers in ordinary .bss (upstream places them in the FM-1's .pool section). */
#define SP_POOL

/* fm1_cstart's linker symbols: never used (the bridge never calls fm1_cstart), kept empty. */
static uint32_t zp12_internal_nil[1];
#define _data_start zp12_internal_nil
#define _data_end zp12_internal_nil
#define _data_load zp12_internal_nil
#define _bss_start zp12_internal_nil
#define _bss_end zp12_internal_nil
#define _pool_start zp12_internal_nil
#define _pool_end zp12_internal_nil
#define _rt_start zp12_internal_nil
#define _rt_end zp12_internal_nil
#define _rt_load zp12_internal_nil

/* Prefix every global symbol the firmware emits so libzp12_core.a exports only `zp12_*`. */
#define memset zp12_internal_memset
#define memcpy zp12_internal_memcpy
#define memcmp zp12_internal_memcmp
#define bootguard zp12_internal_bootguard
#define fm1_timer5_irq zp12_internal_fm1_timer5_irq
#define fm1_alnk0_irq zp12_internal_fm1_alnk0_irq
#define fm1_cstart zp12_internal_fm1_cstart

/* sim/hal forward-declares these; a host that never parks the main loop just lets time pass. */
static void sim_yield(void);
static void sim_halt(uint32_t why);

#include "../third_party/zp12/firmware/src/zp12.c"

#undef memset
#undef memcpy
#undef memcmp

static void sim_yield(void) {
    /* Only reachable from delay helpers used on the (unused) boot / update paths: let time pass. */
    sim_ticks += 1000u;
}
static void sim_halt(uint32_t why) { (void)why; }

void zp12_internal_isr_timer5(void) {}
void zp12_internal_isr_alnk0(void) {}

#include "zp12_bridge.h"

/* ---- Juji <-> zp12 panel mapping ----------------------------------------------------------------------
 * Juji button indices (Fm1NativeBridge.BTN_*): FX SCL ENV LFO EDIT GLO HOME SAVE ARP SEQ PLAY REC OCTDN OCTUP
 * zp12 button ids (sp_ui.c): OCTDN OCTUP FX SEL ENV LFO EDIT GLO HOME SAVE ARP SEQ PLAY REC.
 * Juji encoder roles: SELECT ALGO PRESET K1 K2 K3 K4  ->  zp12 encoders: 0 1 6 2 3 4 5. */
static uint32_t zp12_btn_to_hw(uint32_t j) { return j < 12u ? j + 2u : j - 12u; }
static uint32_t zp12_hw_to_btn(uint32_t h) { return h < 2u ? h + 12u : h - 2u; }
static int zp12_enc_to_hw(int role) {
    static const int8_t MAP[7] = {0, 1, 6, 2, 3, 4, 5};
    return (role >= 0 && role < 7) ? MAP[role] : -1;
}

#define ZP_FRAME_MS 16u

static int s_booted = 0;
static uint32_t s_prevNotes = 0u;
static uint32_t s_prevButtons = 0u;
static uint32_t s_keyHost = 0u, s_keyNew = 0u;
static uint32_t s_btnNew = 0u, s_btnRelLate = 0u;
static uint32_t s_seqDown = 0u, s_seqUsed = 0u;
static uint32_t s_tFrame = 0u;
static uint32_t s_screenDraws = 0u;
static uint32_t s_masterRaw = 900u;
static int32_t s_knobAvg = 900 * 16;
static uint64_t s_samples = 0u;
static uint32_t s_msAcc = 0u;
static uint32_t s_halfPos = HALF_FRAMES;
static int s_clockExternal = 0;
static uint64_t s_clockWindowStart = 0u;
static uint32_t s_clockTicks = 0u;

static void zp12_clear_fx(void) {
    memset(&fx, 0, sizeof fx);
    memset(dly_buf, 0, sizeof dly_buf);
    memset(cho_buf, 0, sizeof cho_buf);
    memset(rev_line, 0, sizeof rev_line);
    memset(rev_ap, 0, sizeof rev_ap);
    memset(pre_buf, 0, sizeof pre_buf);
}

static void zp12_defaults_fx(void) {
    fxp.crate = 40;
    fxp.cdepth = 60;
    fxp.cmix = 127;
    fxp.dtime = 1;
    fxp.fdbk = 60;
    fxp.colr = 70;
    fxp.dmix = 90;
    fxp.size = 90;
    fxp.damp = 60;
    fxp.pre = 0;
}

static void zp12_reset_sq_state(void) {
    sq.playing = 0;
    sq.recording = 0;
    sq.song_mode = 0;
    sq.rec_arm = 0;
    sq.seg = 0;
    sq.next_seg = 0xFF;
    sq.quant = 3;
    sq.swing = 0;
    sq.click = 1;
    sq.cin_bars = 1;
    sq.dub_bar = 0;
    sq.dub_wait = 0;
    sq.song_sel = 0;
    sq.song_i = 0;
    sq.song_rep = 0;
    sq.bpm10 = 900;
    sq.pos = 0;
    sq.countin = 0;
    sq.cin_len = SQ_BAR;
    sq.erase = 0;
    sq.beat = 0;
    sq.played = 0;
    sq.gen = 0;
    sq.turn = 0;
}

static void zp12_factory_reset_state(void) {
    uint32_t i;
    ui.back = 1;
    sp_smooth = 1;
    for (i = 0; i < SP_NSOUND; i++) sp_sound[i] = KIT_PADS[i];
    for (i = 0; i < SP_NCH; i++) ui.mix[i] = sp_mix[i] = 100;
    zp12_defaults_fx();
    sq_init();
    memset(sq_songs, 0, sizeof sq_songs);
    memset(sq_song_len, 0, sizeof sq_song_len);
    zp12_reset_sq_state();
    sp_mute = sp_solo = 0;
    ui.force = 1;
}

/* One non-blocking pass of zp12_main()'s loop body (zp12.c), one simulated millisecond. */
static void zp12_step_ms(void) {
    uint32_t i, rel = 0u, b;
    const uint32_t n = fm1_in.notes;
    const uint32_t down = n & ~s_prevNotes;
    sim_ticks += 1000u * FM1_TICKS_PER_US;
    fm1_ms++;
    s_prevNotes = n;
    {
        uint32_t bt = fm1_in.buttons, er = 0u, k;
        ui.held = bt;
        ui.keys = n;
        if ((bt >> B_LFO) & 1u)
            for (k = 0; k < 27u; k++)
                if ((n >> k) & 1u) {
                    uint32_t pd = ui.multi ? ui.sel : key_pad(k);
                    if (pd < 32u) er |= 1u << pd;
                }
        sq.erase = er;
        {
            int32_t px = -1;
            if ((bt >> B_FX) & 1u)
                for (k = 0; k < 27u; k++)
                    if ((n >> k) & 1u && white_of(k) < PN_NFX) px = (int32_t)white_of(k);
            pn.req = (int8_t)px;
            sp_thr_req = (bt >> B_FX) & 1u ? (uint8_t)((bt >> B_OCTDN & 1u) | (bt >> B_OCTUP & 1u) << 1) : 0u;
        }
        {
            uint32_t d = down;
            for (i = 0; d; i++, d >>= 1)
                if (d & 1u) key_down(i, (bt >> B_LFO) & 1u);
        }
    }
    b = fm1_input_edges(&rel);
    b = ui_holds(fm1_in.buttons, b, rel);
    if (b & (1u << B_FX)) {
        ui.fx_used = 0;
        b &= ~(1u << B_FX);
    }
    if (rel & (1u << B_FX) && !ui.fx_used) button(B_FX);
    if (b & (1u << B_LFO)) {
        ui.lfo_used = 0;
        b &= ~(1u << B_LFO);
    }
    if (rel & (1u << B_LFO) && !ui.lfo_used) button(B_LFO);
    if (b & (1u << B_GLO)) {
        ui.glo_used = 0;
        b &= ~(1u << B_GLO);
    }
    if (rel & (1u << B_GLO) && !ui.glo_used) button(B_GLO);
    if (b & (1u << B_SEQ)) {
        s_seqDown = fm1_ms;
        s_seqUsed = 0u;
        ui.steps = 1;
        ui.force = 1;
        b &= ~(1u << B_SEQ);
    }
    if (ui.steps && (b & ((1u << B_OCTDN) | (1u << B_OCTUP)) || down)) s_seqUsed = 1u;
    for (i = 0; b; i++, b >>= 1)
        if (b & 1u) button(i);
    if (rel & (1u << B_SEQ) && ui.steps) {
        ui.steps = 0;
        ui.force = 1;
        if ((uint32_t)(fm1_ms - s_seqDown) < 350u && !s_seqUsed) button(B_SEQ);
    }
    {
        uint32_t lb, lk, lg, id, c, r;
        uint8_t nl[FM1_NCOL], nd[FM1_NCOL];
        ui_leds(&lb, &lk, &lg);
        memset(nl, 0, sizeof nl);
        memset(nd, 0, sizeof nd);
        for (c = 0; c < FM1_NCOL; c++)
            for (r = 1; r < 5u; r++) {
                int32_t kid = FM1_KEYMAP[r][c];
                if (kid < 0) continue;
                id = (uint32_t)kid;
                if (id < 14u ? (lb >> id) & 1u : (lk >> (id - 14u)) & 1u) nl[c] |= (uint8_t)(1u << r);
                if (id >= 14u && (lg >> (id - 14u)) & 1u) nd[c] |= (uint8_t)(1u << r);
            }
        memcpy(fm1_led, nl, sizeof nl);
        memcpy(fm1_led_dim, nd, sizeof nd);
    }
    {
        int32_t d;
        for (i = 0; i < 4u; i++)
            if ((d = fm1_enc_take(2u + i)) != 0) knob(i, d);
        if ((d = fm1_enc_take(0)) != 0) sq.bpm10 = (uint16_t)sp_clamp((int32_t)sq.bpm10 + d * 5, 400, 2400);
        if ((d = fm1_enc_take(1)) != 0)
            ui.sel = (uint8_t)((ui.sel + SP_NSOUND + (d > 0 ? 1 : SP_NSOUND - 1)) % SP_NSOUND);
        if ((d = fm1_enc_take(6)) != 0) ui_preset(d);
    }
    while (mi_r != mi_w) {
        uint32_t pk = midi_in_q[mi_r % MQ], st = (pk >> 8) & 0xF0u, nt = (pk >> 16) & 0x7Fu, vel = pk >> 24 & 0x7Fu;
        mi_r++;
        if (st == 0x90u && vel && nt >= 36u && nt < 68u)
            pad_hit(nt - 36u, vel);
        else if (st == 0xC0u && nt < SQ_NSEG)
            ui_loop(nt);
    }
    {
        int32_t a = (int32_t)s_masterRaw;
        uint32_t k10;
        s_knobAvg += (a * 16 - s_knobAvg) / 8;
        k10 = (uint32_t)(s_knobAvg / 16);
        master_q12 = (int32_t)((k10 * k10) >> 8);
    }
    fx_bpm10 = sq.bpm10;
    if ((uint32_t)(fm1_ms - s_tFrame) >= ZP_FRAME_MS) {
        s_tFrame = fm1_ms;
        ui_draw();
        ++s_screenDraws;
    }
    if (ui.factory_req) {
        ui.factory_req = 0;
        zp12_factory_reset_state();
        ui.back = 1;
        ui_say("FACTORY RESET");
    }
    /* taps shorter than one pass still count for exactly one pass (as upstream's simulator) */
    s_keyNew = 0u;
    fm1_in.notes = s_keyHost;
    if (s_btnRelLate) {
        fm1_in.buttons &= ~s_btnRelLate;
        fm1_in.released |= s_btnRelLate;
        s_btnRelLate = 0u;
    }
    s_btnNew = 0u;
}

int zp12_juji_booted(void) { return s_booted; }

int zp12_juji_boot(uint32_t seed, int skipSplash) {
    uint32_t i;
    (void)seed;
    (void)skipSplash;
    s_booted = 0;
    s_prevNotes = s_prevButtons = 0u;
    s_keyHost = s_keyNew = s_btnNew = s_btnRelLate = 0u;
    s_seqDown = s_seqUsed = 0u;
    s_tFrame = 0u;
    s_screenDraws = 0u;
    s_masterRaw = 900u;
    s_knobAvg = 900 * 16;
    s_samples = 0u;
    s_msAcc = 0u;
    s_halfPos = HALF_FRAMES;
    s_clockExternal = 0;
    s_clockWindowStart = 0u;
    s_clockTicks = 0u;

    memset(sim_flash, 0xFF, sizeof sim_flash);
    memcpy(sim_flash + ZK_LO, KIT_DATA, KIT_BYTES);
    flash_ok = 1;
    memset(sim_fb, 0, sizeof sim_fb);
    memset(&sim_lcd, 0, sizeof sim_lcd);
    memset((void*)&fm1_in, 0, sizeof fm1_in);
    memset(fm1_led, 0, sizeof fm1_led);
    memset(fm1_led_dim, 0, sizeof fm1_led_dim);
    fm1_ms = 0u;
    sim_ticks = 0u;
    mi_r = mi_w = 0u;
    sq_rq_r = sq_rq_w = 0u;
    memset(abuf, 0, sizeof abuf);

    memset(sp_ch, 0, sizeof sp_ch);
    memset(sp_bus, 0, sizeof sp_bus);
    memset(sp_thr, 0, sizeof sp_thr);
    sp_thr_req = 0;
    sp_mute = sp_solo = 0;
    sp_smooth = 1;
    zp12_clear_fx();
    zp12_defaults_fx();
    memset(&pn, 0, sizeof pn);
    pn.req = -1;
    memset(&ui, 0, sizeof ui);
    ui.back = 1;
    for (i = 0; i < SP_NCH; i++) sp_mix[i] = 100;

    for (i = 0; i < KIT_NWAVE; i++) {
        sp_wave[i].d = (const uint8_t*)FL_XIP(ZK_LO + KIT_WAVE[i].off);
        sp_wave[i].rate = 26040;
    }
    for (i = 0; i < SP_NSOUND; i++) sp_sound[i] = KIT_PADS[i];
    memset(sq_songs, 0, sizeof sq_songs);
    memset(sq_song_len, 0, sizeof sq_song_len);
    sq_init();
    zp12_reset_sq_state();
    zu_load();
    ui.back = 1;
    if (zs_load()) zs_saved_sig = zs_sig();
    ui_init();

    fm1_audio_init(abuf, HALF_WORDS, zp12_internal_isr_alnk0, 3);
    lcd_fill(0, 0, 240, 240, P_NAVY);
    ui.force = 1;
    ui_draw();
    ++s_screenDraws;
    s_booted = 1;
    return 0;
}

void zp12_juji_configure_host(void) {}

const char* zp12_juji_version(void) { return ZP12_VERSION; }

void zp12_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, (size_t)frames * sizeof(float));
        memset(right, 0, (size_t)frames * sizeof(float));
        return;
    }
    for (uint32_t i = 0u; i < frames; ++i) {
        if (s_halfPos >= HALF_FRAMES) {
            sim_ahalf ^= 1u;
            fm1_alnk0_irq();
            s_halfPos = 0u;
        }
        const int32_t l = abuf[sim_ahalf * HALF_WORDS + 2u * s_halfPos] >> 8;
        const int32_t r = abuf[sim_ahalf * HALF_WORDS + 2u * s_halfPos + 1u] >> 8;
        left[i] = (float)l * (1.0f / 32768.0f);
        right[i] = (float)r * (1.0f / 32768.0f);
        ++s_halfPos;
        ++s_samples;
        if ((s_msAcc += 1000u) >= SP_FS) {
            s_msAcc -= SP_FS;
            zp12_step_ms();
        }
    }
}

static int32_t s_busHalf[SP_NCH][HALF_WORDS];

void zp12_juji_render_multi_bus(
    float* masterL, float* masterR,
    float* const* busL, float* const* busR,
    uint32_t busCount, uint32_t frames) {
    if (!masterL || !masterR || frames == 0u) return;
    const uint32_t nBuses = (busCount < (uint32_t)SP_NCH) ? busCount : (uint32_t)SP_NCH;
    if (!s_booted) {
        memset(masterL, 0, (size_t)frames * sizeof(float));
        memset(masterR, 0, (size_t)frames * sizeof(float));
        for (uint32_t ch = 0u; ch < nBuses; ++ch) {
            if (busL && busL[ch]) memset(busL[ch], 0, (size_t)frames * sizeof(float));
            if (busR && busR[ch]) memset(busR[ch], 0, (size_t)frames * sizeof(float));
        }
        return;
    }
    for (uint32_t i = 0u; i < frames; ++i) {
        if (s_halfPos >= HALF_FRAMES) {
            sim_ahalf ^= 1u;
            int32_t* const o = &abuf[sim_ahalf * HALF_WORDS];
            memset(o, 0, (size_t)HALF_WORDS * sizeof(int32_t));
            for (uint32_t b = 0u; b < HALF_FRAMES; b += SP_BLK) {
                sq_block();
                memset(sp_bus, 0, sizeof(sp_bus));
                int32_t* const mo = o + 2u * b;
                for (uint32_t ch = 0u; ch < SP_NCH; ++ch) {
                    int32_t* const bo = s_busHalf[ch] + 2u * b;
                    memset(bo, 0, (size_t)SP_BLK * 2u * sizeof(int32_t));
                    sp_channel((int)ch, bo);
                    for (uint32_t k = 0u; k < SP_BLK * 2u; ++k) {
                        mo[k] += bo[k];
                    }
                }
                sp_fx_block(mo);
                sp_click_block(mo);
            }
            sp_punch(o, HALF_FRAMES);
            smp_monitor(o, HALF_FRAMES);
            for (uint32_t k = 0u; k < HALF_WORDS; ++k) {
                o[k] = sp_out((o[k] * master_q12) >> 12) << 8;
            }
            for (uint32_t ch = 0u; ch < SP_NCH; ++ch) {
                int32_t* const bo = s_busHalf[ch];
                for (uint32_t k = 0u; k < HALF_WORDS; ++k) {
                    bo[k] = sp_out((bo[k] * master_q12) >> 12);
                }
            }
            s_halfPos = 0u;
        }
        const int32_t ml = abuf[sim_ahalf * HALF_WORDS + 2u * s_halfPos] >> 8;
        const int32_t mr = abuf[sim_ahalf * HALF_WORDS + 2u * s_halfPos + 1u] >> 8;
        masterL[i] = (float)ml * (1.0f / 32768.0f);
        masterR[i] = (float)mr * (1.0f / 32768.0f);
        for (uint32_t ch = 0u; ch < nBuses; ++ch) {
            if (busL && busL[ch]) {
                busL[ch][i] = (float)s_busHalf[ch][2u * s_halfPos] * (1.0f / 32768.0f);
            }
            if (busR && busR[ch]) {
                busR[ch][i] = (float)s_busHalf[ch][2u * s_halfPos + 1u] * (1.0f / 32768.0f);
            }
        }
        ++s_halfPos;
        ++s_samples;
        if ((s_msAcc += 1000u) >= SP_FS) {
            s_msAcc -= SP_FS;
            zp12_step_ms();
        }
    }
}

static void zp12_quick_cc(uint32_t cc, uint32_t v) {
    sp_sound_t* const s = &sp_sound[ui.sel % SP_NSOUND];
    switch (cc) {
        case 74: s->cut = (uint8_t)v; break;
        case 71: s->reso = (uint8_t)v; break;
        case 72: s->decay = (uint8_t)v; break;
        case 16: s->drive = (uint8_t)v; break;
        case 17: s->tune = (int8_t)(-24 + ((int32_t)v * 36 + 63) / 127); break;
        case 7: s->level = (uint8_t)v; break;
        case 10: s->pan = (int8_t)((int32_t)v - 64); break;
        case 93: s->send[0] = (uint8_t)v; break;
        case 94: s->send[1] = (uint8_t)v; break;
        case 91: s->send[2] = (uint8_t)v; break;
        default: return;
    }
    ui.force = 1;
}

void zp12_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    const uint32_t st = (uint32_t)(status & 0xF0u);
    const uint32_t a = (uint32_t)(d1 & 0x7Fu);
    const uint32_t b = (uint32_t)(d2 & 0x7Fu);
    if (st == 0x90u && b) {
        if (a >= 36u && a < 68u) {
            pad_hit(a - 36u, b);
        } else if (ui.multi) {
            pad_hit_at(ui.sel, b, (int32_t)a - 65);
        }
    } else if (st == 0xC0u) {
        if (a < SQ_NSEG) {
            ui_loop(a);
            ui.force = 1;
        }
    } else if (st == 0xB0u) {
        if (a == 120u || a == 123u) {
            zp12_juji_all_notes_off();
            return;
        }
        zp12_quick_cc(a, b);
    }
}

void zp12_juji_set_clock_external(int on) {
    s_clockExternal = on ? 1 : 0;
    s_clockTicks = 0u;
    s_clockWindowStart = s_samples;
}

int zp12_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted || !s_clockExternal) return 0;
    if (status == 0xFAu || status == 0xFBu) {
        s_clockTicks = 0u;
        s_clockWindowStart = s_samples;
        if (!sq.playing) {
            sq_play(1);
            ui.force = 1;
        }
        return 1;
    }
    if (status == 0xFCu) {
        s_clockTicks = 0u;
        s_clockWindowStart = s_samples;
        if (sq.playing) {
            sq_play(0);
            ui.force = 1;
        }
        return 1;
    }
    if (status == 0xF8u) {
        ++s_clockTicks;
        const uint64_t span = s_samples - s_clockWindowStart;
        if (span >= (uint64_t)SP_FS / 2u && s_clockTicks >= 12u) {
            uint64_t bpm10 = ((uint64_t)25u * s_clockTicks * SP_FS + span / 2u) / span;
            if (bpm10 < 400u) bpm10 = 400u;
            if (bpm10 > 2400u) bpm10 = 2400u;
            sq.bpm10 = (uint16_t)bpm10;
            fx_bpm10 = sq.bpm10;
            s_clockTicks = 0u;
            s_clockWindowStart = s_samples;
        }
        return 1;
    }
    return 0;
}

void zp12_juji_all_notes_off(void) {
    if (!s_booted) return;
    if (sq.playing) sq_play(0);
    for (uint32_t k = 0u; k < SP_NCH; ++k) {
        sp_ch[k].on = 0;
        sp_ch[k].tail = 0;
        sp_ch[k].env = 0;
    }
    mi_r = mi_w;
    sq_rq_r = sq_rq_w;
}

void zp12_juji_set_buttons(uint32_t heldMask) {
    if (!s_booted) return;
    uint32_t hw = 0u;
    for (uint32_t j = 0u; j < 14u; ++j)
        if ((heldMask >> j) & 1u) hw |= 1u << zp12_btn_to_hw(j);
    const uint32_t pressed = hw & ~s_prevButtons;
    const uint32_t released = s_prevButtons & ~hw;
    if (pressed) {
        fm1_in.buttons |= pressed;
        fm1_in.pressed |= pressed;
        s_btnNew |= pressed;
        s_btnRelLate &= ~pressed;
    }
    if (released) {
        const uint32_t late = released & s_btnNew;
        const uint32_t now = released & ~s_btnNew;
        s_btnRelLate |= late;
        fm1_in.buttons &= ~now;
        fm1_in.released |= now;
    }
    s_prevButtons = hw;
}

void zp12_juji_set_keys(uint32_t heldMask) {
    if (!s_booted) return;
    const uint32_t k = heldMask & ((1u << 27) - 1u);
    const uint32_t fresh = k & ~s_keyHost;
    s_keyNew |= fresh;
    fm1_in.notes_pressed |= fresh;
    s_keyHost = k;
    fm1_in.notes = k | s_keyNew;
}

void zp12_juji_turn_encoder(int role, int32_t steps) {
    if (!s_booted || steps == 0) return;
    const int hw = zp12_enc_to_hw(role);
    if (hw < 0 || hw >= (int)FM1_NENC) return;
    fm1_in.enc_steps[hw] = (int16_t)(fm1_in.enc_steps[hw] + steps);
}

void zp12_juji_set_master(uint32_t level) { s_masterRaw = level > 1023u ? 1023u : level; }

void zp12_juji_set_play(int on) {
    if (!s_booted) return;
    if (on && !sq.playing) sq_play(1);
    else if (!on && sq.playing) sq_play(0);
    ui.force = 1;
}

int zp12_juji_channel_program(uint32_t channel) {
    if (!s_booted || channel != 0u) return -1;
    return (int)sq.seg;
}

const uint16_t* zp12_juji_screen(void) { return sim_fb; }
uint32_t zp12_juji_screen_draws(void) { return s_screenDraws; }

static uint32_t zp12_led_bits(const uint8_t* cols, int keys) {
    uint32_t v = 0u;
    for (uint32_t c = 0u; c < FM1_NCOL; ++c)
        for (uint32_t r = 1u; r < 5u; ++r) {
            const int32_t id = FM1_KEYMAP[r][c];
            if (id < 0 || !((cols[c] >> r) & 1u)) continue;
            if (keys && id >= 14) v |= 1u << (id - 14);
            if (!keys && id < 14) v |= 1u << zp12_hw_to_btn((uint32_t)id);
        }
    return v;
}

uint32_t zp12_juji_led_buttons(void) { return s_booted ? zp12_led_bits(fm1_led, 0) : 0u; }
uint32_t zp12_juji_led_keys(void) { return s_booted ? zp12_led_bits(fm1_led, 1) : 0u; }
int zp12_juji_is_playing(void) { return s_booted && sq.playing ? 1 : 0; }
uint32_t zp12_juji_bpm(void) { return s_booted ? (uint32_t)((sq.bpm10 + 5u) / 10u) : 90u; }

uint32_t zp12_juji_voices_sounding(void) {
    if (!s_booted) return 0u;
    uint32_t n = 0u;
    for (uint32_t k = 0u; k < SP_NCH; ++k)
        if (sp_ch[k].on) ++n;
    return n;
}

/* ---- binary state: zp12's own persistence record (zs_pack / zs_unpack) plus a small host header ---------- */
typedef struct {
    char magic[4];
    uint32_t version;
    uint32_t masterRaw;
    uint32_t packedLen;
    uint32_t crc;
    uint8_t clockExternal, uiPair, uiSel, spMute, spSolo, reserved[3];
} zp12_state_hdr_t;

size_t zp12_juji_state_max(void) { return sizeof(zp12_state_hdr_t) + ZS_SLOT; }

size_t zp12_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(zp12_state_hdr_t)) return 0u;
    const uint32_t n = zs_pack(zs_buf + sizeof(zs_head_t));
    if (n > ZS_SLOT - sizeof(zs_head_t) || sizeof(zp12_state_hdr_t) + n > cap) return 0u;
    zp12_state_hdr_t h;
    memset(&h, 0, sizeof h);
    memcpy(h.magic, "ZP12", 4);
    h.version = 1u;
    h.masterRaw = s_masterRaw;
    h.packedLen = n;
    h.crc = 0u; /* Integrity CRC-32 is computed & verified off-thread by Fm1ModuleHost. */
    h.clockExternal = (uint8_t)s_clockExternal;
    h.uiPair = ui.pair;
    h.uiSel = ui.sel;
    h.spMute = sp_mute;
    h.spSolo = sp_solo;
    memcpy(dst, &h, sizeof h);
    memcpy(dst + sizeof h, zs_buf + sizeof(zs_head_t), n);
    return sizeof h + n;
}

int zp12_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(zp12_state_hdr_t)) return -1;
    zp12_state_hdr_t h;
    memcpy(&h, src, sizeof h);
    if (memcmp(h.magic, "ZP12", 4) != 0 || h.version != 1u) return -1;
    if (h.masterRaw > 1023u || h.uiPair > 1u || h.uiSel >= SP_NSOUND) return -1;
    if (h.packedLen > ZS_SLOT - sizeof(zs_head_t) || len != sizeof h + h.packedLen) return -1;
    for (uint32_t k = 0u; k < SP_NCH; ++k) {
        sp_ch[k].on = 0;
        sp_ch[k].tail = 0;
        sp_ch[k].env = 0;
    }
    if (sq.playing) sq_play(0);
    memcpy(zs_buf + sizeof(zs_head_t), src + sizeof h, h.packedLen);
    if (zs_unpack(zs_buf + sizeof(zs_head_t), h.packedLen, ZS_VER) != 0) return -1;
    s_masterRaw = h.masterRaw;
    s_clockExternal = h.clockExternal ? 1 : 0;
    ui.pair = h.uiPair;
    ui.sel = h.uiSel;
    sp_mute = h.spMute;
    sp_solo = h.spSolo;
    for (uint32_t i = 0u; i < SP_NCH; ++i) ui.mix[i] = sp_mix[i];
    fx_bpm10 = sq.bpm10;
    ui.force = 1;
    ui_draw();
    ++s_screenDraws;
    return 0;
}

uint32_t zp12_juji_preset_count(void) { return SQ_NSEG; }

int zp12_juji_preset_info(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) {
    if (index >= SQ_NSEG || !nameBuf || nameCap == 0u || !engBuf || engCap == 0u) return 0;
    snprintf(nameBuf, nameCap, "LOOP %02u", (unsigned)(index + 1u));
    snprintf(engBuf, engCap, "LOOPS");
    return 1;
}
