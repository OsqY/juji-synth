/* Juji DAW isolation & bridge wrapper around unmodified vendored marksweiss/tastywaves (GPL-3.0-only). */
#include "tastywaves_bridge.h"

#include <stddef.h>
#include <stdint.h>
#include <string.h>

#ifndef APP_NAME
#define APP_NAME "TASTYWAVES"
#endif
#ifndef APP_VER
#define APP_VER "1.0"
#endif

#define FS 44100u
#define HALF_FRAMES 256u
#define FM1_TICKS_PER_US 24u

/* Dinghy panel enums (matching third_party/tastywaves/firmware/src/platform.c) */
enum {
    BTN_OCT_DOWN = 0, BTN_OCT_UP = 1, BTN_FX = 2, BTN_SEL = 3,
    BTN_ENV = 4, BTN_LFO = 5, BTN_EDIT = 6, BTN_GLO = 7,
    BTN_HOME = 8, BTN_SAVE = 9, BTN_ARP = 10, BTN_SEQ = 11,
    BTN_PLAY = 12, BTN_REC = 13
};
enum {
    ENC_SELECT = 0, ENC_ALGORITHM = 1, ENC_KNOB1 = 2, ENC_KNOB2 = 3,
    ENC_KNOB3 = 4, ENC_KNOB4 = 5, ENC_PRESETS = 6
};
#define KEY_LED(k) (14u + (k))

#include "../third_party/tastywaves/firmware/src/usertab.h"

static uint64_t s_totalSamples = 0;
static volatile uint32_t fm1_ms = 0;
static uint32_t s_screenDraws = 0;
static uint32_t s_booted = 0;

static uint32_t fm1_ticks(void) {
    /* Deterministic sample-derived 24 MHz clock (zero syscalls on audio thread). */
    return (uint32_t)((s_totalSamples * 24000000ull) / FS);
}

static uint32_t wt_ui_poll(void) { return 0u; }
static void wt_user_poll(uint32_t t1, uint32_t t2) { (void)t1; (void)t2; }

static struct { uint32_t notes, buttons, frames; uint8_t raw[11]; } fm1_in;
static uint32_t s_prevButtons = 0;
static uint32_t s_prevNotes = 0;
static int32_t s_enc[7];
static uint32_t s_ledButtons = 0;
static uint32_t s_ledKeys = 0;

static uint32_t fm1_input_edges(uint32_t* released) {
    const uint32_t cur = fm1_in.buttons;
    const uint32_t down = cur & ~s_prevButtons;
    if (released) *released = s_prevButtons & ~cur;
    s_prevButtons = cur;
    return down;
}

static uint32_t fm1_input_note_edges(void) {
    const uint32_t cur = fm1_in.notes;
    const uint32_t down = cur & ~s_prevNotes;
    s_prevNotes = cur;
    return down;
}

static int32_t fm1_enc_take(uint32_t e) {
    if (e >= 7u) return 0;
    const int32_t d = s_enc[e];
    s_enc[e] = 0;
    return d;
}

static void fm1_led_key(uint32_t id, int on) {
    if (id < 14u) {
        if (on) s_ledButtons |= (1u << id);
        else s_ledButtons &= ~(1u << id);
    } else if (id < 14u + 27u) {
        const uint32_t k = id - 14u;
        if (on) s_ledKeys |= (1u << k);
        else s_ledKeys &= ~(1u << k);
    }
}

static uint16_t fb[240u * 240u];
static void lcd_sync(void) {}

static void lcd_fill(uint32_t x, uint32_t y, uint32_t w, uint32_t h, uint16_t c) {
    for (uint32_t j = y; j < y + h && j < 240u; ++j) {
        for (uint32_t i = x; i < x + w && i < 240u; ++i) {
            fb[j * 240u + i] = c;
        }
    }
    ++s_screenDraws;
}

static void lcd_blit(uint32_t x, uint32_t y, uint32_t w, uint32_t h, const uint16_t* px) {
    for (uint32_t j = 0; j < h; ++j) {
        for (uint32_t i = 0; i < w; ++i) {
            if (x + i < 240u && y + j < 240u) {
                const uint16_t c = px[j * w + i];
                fb[(y + j) * 240u + x + i] = (uint16_t)((c >> 8) | (c << 8));
            }
        }
    }
    ++s_screenDraws;
}

#define CV_MAX (240u * 64u)
#include "../third_party/tastywaves/firmware/src/gfx.c"

static uint8_t s_settingsBuf[256u + 4u];
static int settings_load(void* p, uint32_t n) {
    if (s_settingsBuf[0] != 1u || n > 256u) return -1;
    memcpy(p, s_settingsBuf + 4u, n);
    return 0;
}
static int settings_save(const void* p, uint32_t n) {
    if (n > 256u) return -1;
    s_settingsBuf[0] = 1u;
    memcpy(s_settingsBuf + 4u, p, n);
    return 0;
}

static uint8_t s_flash[0x10000u];
static uint8_t flash_ok = 1u;
#define PL_W_LO 0x000E5000u
#define PL_W_HI 0x000E9000u
static void fm1_wdt_feed(void) {}

static uint32_t crc32(const uint8_t* p, uint32_t n) {
    uint32_t c = 0xFFFFFFFFu;
    while (n--) {
        c ^= *p++;
        for (uint32_t k = 0; k < 8u; ++k) {
            c = (c & 1u) ? ((c >> 1) ^ 0xEDB88320u) : (c >> 1);
        }
    }
    return ~c;
}

static int st_read(uint32_t off, void* dst, uint32_t n) {
    if (off < PL_W_LO || off + n > PL_W_HI) return -2;
    memcpy(dst, s_flash + (off - PL_W_LO), n);
    return 0;
}
static int fl_erase4k(uint32_t off, uint32_t* took) {
    if (off < PL_W_LO || off + 0x1000u > PL_W_HI || (off & 0xFFFu)) return -1;
    memset(s_flash + (off - PL_W_LO), 0xFF, 0x1000u);
    if (took) *took = 17000u;
    return 0;
}
static int fl_write(uint32_t off, const uint8_t* s, uint32_t n) {
    if (off < PL_W_LO || off + n > PL_W_HI) return -1;
    for (uint32_t i = 0; i < n; ++i) {
        s_flash[(off - PL_W_LO) + i] &= s[i];
    }
    return 0;
}

#include "../third_party/tastywaves/firmware/src/patchlog.h"
static int quiet(void);
#include "../third_party/tastywaves/firmware/src/patchlink.h"

static int midi_get(uint8_t* st, uint8_t* d1, uint8_t* d2) {
    (void)st; (void)d1; (void)d2;
    return 0;
}
static void host_arp_trace(int on, uint32_t n) { (void)on; (void)n; }
static void midi_send(uint32_t st, uint32_t d1, uint32_t d2) { (void)st; (void)d1; (void)d2; }

static void app_audio(int32_t* out, uint32_t n);

static void platform_poll(void) {}

#include "../third_party/tastywaves/firmware/src/engine.h"
#include "../third_party/tastywaves/firmware/src/ui.h"
#include "../third_party/tastywaves/firmware/src/ui_screens.h"

typedef struct {
    uint8_t ver;
    int8_t oct;
    uint8_t look;
    uint8_t slot;
    uint8_t uslot;
    uint8_t pad[3];
    int16_t uval[P_COUNT_V1];
} app_set_t;

static uint32_t boot_btn, boot_frames;
static uint8_t boot_raw[11];

#include "../third_party/tastywaves/firmware/src/panel.h"

static void seq_stop(void) { sq_run = 0; }

/* Non-blocking host UI & main-loop state (mirrors tastywaves.c app_main). */
static app_set_t s_set;
static uint32_t s_prevKeys = 0, s_started = 0, s_tChange = 0, s_dirty = 0;
static uint32_t s_tCpu = 0, s_cpu = 0, s_cpuMx = 0;
static uint8_t s_held[27];
static uint32_t s_routePrev = 0, s_tRejoin = 0, s_tRec = 0, s_recArm = 0;
static uint8_t s_latch = 0, s_lat[16];

static int32_t s_half[HALF_FRAMES * 2u];
static uint32_t s_halfPos = HALF_FRAMES;
static uint32_t s_masterRaw = 1023u;
static int32_t s_masterQ12 = 4096;

/* Juji/Felucca button bit -> TastyWaves BTN_* bit */
static const uint8_t kJujiToTwBtn[14] = {
    BTN_FX, BTN_SEL, BTN_ENV, BTN_LFO, BTN_EDIT, BTN_GLO, BTN_HOME,
    BTN_SAVE, BTN_ARP, BTN_SEQ, BTN_PLAY, BTN_REC, BTN_OCT_DOWN, BTN_OCT_UP
};

/* Juji/Felucca encoder role -> TastyWaves ENC_* index */
static const uint8_t kJujiToTwEnc[7] = {
    ENC_SELECT, ENC_ALGORITHM, ENC_PRESETS, ENC_KNOB1, ENC_KNOB2, ENC_KNOB3, ENC_KNOB4
};

static void tastywaves_step_ui(void) {
    uint32_t keys, down, up, rel, b, hb, lit, base, m, save_shown, rec_pass;
    hb = fm1_in.buttons;
    b = fm1_input_edges(&rel);
    {
        int shift = 0;
        if ((b & (1u << BTN_OCT_DOWN)) && s_set.oct > -2) { s_set.oct--; shift -= 12; s_dirty = 1u; s_tChange = fm1_ms; }
        if ((b & (1u << BTN_OCT_UP)) && s_set.oct < 2) { s_set.oct++; shift += 12; s_dirty = 1u; s_tChange = fm1_ms; }
        if (shift && s_latch) {
            uint8_t nl[16] = {0};
            for (uint32_t k = 0; k < 128u; ++k) {
                if ((s_lat[k >> 3] >> (k & 7u)) & 1u) stop((uint8_t)k);
            }
            for (uint32_t k = 0; k < 128u; ++k) {
                if ((s_lat[k >> 3] >> (k & 7u)) & 1u) {
                    const int n = (int)k + shift;
                    if (n < 0 || n > 127) continue;
                    nl[n >> 3] |= (uint8_t)(1u << (n & 7u));
                    play((uint8_t)n, 100);
                }
            }
            memcpy(s_lat, nl, 16u);
        }
    }
    if (pn.clr && ((b & ~(1u << BTN_REC)) || fm1_ms - pn.t_clr > 5000u)) pn.clr = 0;
    if ((b & (1u << BTN_REC)) && pn.clr) {
        seq_pat_t* P = LP(pn_seq_lane());
        pn.clr = 0;
        P->len = 0; sq.cur = 0;
        for (uint32_t k = 0; k < SEQ_MAXN; ++k) {
            P->note[k] = 0; P->vel[k] = 0; P->tie[k] = 0;
            if (P == &sq) ml[k] = 0;
        }
        pn_msg("CLEARED", 0, 0);
    } else if ((b & (1u << BTN_REC)) && (pn.page == UI_P_SEQ || sq.rec)) {
        s_recArm = 1u;
        s_tRec = fm1_ms;
    }
    if (s_recArm) {
        if (!((hb >> BTN_REC) & 1u)) {
            s_recArm = 0;
            if (!sq.rec) {
                sq_lane = (uint8_t)pn_seq_lane(); sq.cur = 0; sq.rec = 1;
                pn_goto(UI_P_SEQ, sq_lane * 2u);
            } else {
                if (sq.cur) LP(sq_lane)->len = sq.cur;
                sq.rec = 0; seq_stop();
            }
        } else if (fm1_ms - s_tRec >= 700u) {
            s_recArm = 0;
            if (LP(pn_seq_lane())->len || sq.rec) { pn.clr = 1; pn.t_clr = fm1_ms; }
        }
    }
    rec_pass = sq.rec;
    if (sq.rec && (b & (1u << BTN_PLAY)) && sq.cur < SEQ_MAXN) {
        seq_pat_t* P = LP(sq_lane);
        P->note[sq.cur] = 0; P->vel[sq.cur] = 0; P->tie[sq.cur] = 0;
        sq.cur++;
    }
    if (sq.rec && (b & (1u << BTN_SEQ)) && sq.cur && sq.cur < SEQ_MAXN) {
        seq_pat_t* P = LP(sq_lane);
        P->note[sq.cur] = P->note[sq.cur - 1u]; P->vel[sq.cur] = P->vel[sq.cur - 1u]; P->tie[sq.cur] = 1;
        sq.cur++;
    }
    if (sq.rec && sq.cur >= SEQ_MAXN) { LP(sq_lane)->len = SEQ_MAXN; sq.rec = 0; seq_stop(); }
    if (!rec_pass && (b & (1u << BTN_PLAY)) && patch_get(P_SEQ)) {
        if (sq_run) seq_stop();
        else if (sq.len || sq2.len) sq_run = 1;
        else pn_msg("NO PATTERN", 0, 0);
    } else if (!rec_pass && (b & (1u << BTN_PLAY))) {
        s_latch ^= 1u;
        for (uint32_t k = 0; k < 27u; ++k) {
            if (s_latch && ((s_started >> k) & 1u)) {
                s_lat[s_held[k] >> 3] |= (uint8_t)(1u << (s_held[k] & 7u));
                s_started &= ~(1u << k);
            }
        }
        if (!s_latch) {
            for (uint32_t k = 0; k < 128u; ++k) {
                if ((s_lat[k >> 3] >> (k & 7u)) & 1u) stop((uint8_t)k);
            }
            memset(s_lat, 0, 16u);
        }
    }
    {
        const uint8_t look = s_set.look;
        const uint32_t d0 = s_dirty;
        pn_buttons(rec_pass ? (b & ~(1u << BTN_SEQ)) : b, hb, &s_set, &s_dirty);
        if (sq.rec && pn.page != UI_P_SEQ) {
            if (sq.cur) LP(sq_lane)->len = sq.cur;
            sq.rec = 0; seq_stop();
        }
        if (look != s_set.look || s_dirty != d0) s_tChange = fm1_ms;
    }
    {
        const uint32_t am = sq.rec ? 0u : (patch_get(P_SEQ) && (sq.len || sq2.len)) ? 2u : patch_get(P_ARP) ? 1u : 0u;
        if (am && am != s_routePrev) s_tRejoin = fm1_ms + 15u;
        s_routePrev = am;
        if (s_tRejoin && fm1_ms >= s_tRejoin) {
            s_tRejoin = 0;
            if (am) {
                for (uint32_t k = 0; k < 128u; ++k) {
                    if (s_latch && ((s_lat[k >> 3] >> (k & 7u)) & 1u)) { stop((uint8_t)k); play((uint8_t)k, 100); }
                }
                for (uint32_t k = 0; k < 27u; ++k) {
                    if ((s_started >> k) & 1u) { stop(s_held[k]); play(s_held[k], 100); }
                }
            }
        }
    }

    keys = fm1_in.notes;
    down = keys & ~s_prevKeys;
    up = s_prevKeys & ~keys;
    s_prevKeys = keys;
    base = (uint32_t)(KEY0 + 12 * s_set.oct);
    for (uint32_t k = 0; k < 27u; ++k) {
        if ((down >> k) & 1u) {
            if (s_latch && !rec_pass) {
                const uint32_t n = base + k;
                if ((s_lat[n >> 3] >> (n & 7u)) & 1u) {
                    s_lat[n >> 3] &= (uint8_t)~(1u << (n & 7u));
                    stop((uint8_t)n);
                } else {
                    s_lat[n >> 3] |= (uint8_t)(1u << (n & 7u));
                    play((uint8_t)n, 100);
                }
            } else {
                s_started |= (1u << k);
                s_held[k] = (uint8_t)(base + k);
                play(s_held[k], 100);
                if (rec_pass) s_lat[s_held[k] >> 3] &= (uint8_t)~(1u << (s_held[k] & 7u));
                if (sq.rec && sq.cur < SEQ_MAXN) {
                    seq_pat_t* P = LP(sq_lane);
                    P->note[sq.cur] = s_held[k]; P->vel[sq.cur] = 100; P->tie[sq.cur] = 0;
                    sq.cur++;
                }
            }
        }
        if (((up >> k) & 1u) && ((s_started >> k) & 1u)) {
            s_started &= ~(1u << k);
            stop(s_held[k]);
        }
    }

    pn_encoders();
    if (pn.look != s_set.look) { s_set.look = pn.look; s_dirty = 1u; s_tChange = fm1_ms; }
    fx_sync();
    if (pn.browse_pend && fm1_ms - pn.t_browse >= 400u) {
        pn_load(pn.browse, &s_set);
        if (s_latch) {
            for (uint32_t k = 0; k < 128u; ++k) {
                if ((s_lat[k >> 3] >> (k & 7u)) & 1u) play((uint8_t)k, 100);
            }
        }
        if (s_set.slot != pn.slot) { s_set.slot = pn.slot; s_dirty = 1u; s_tChange = fm1_ms; }
    }
    save_shown = pn_save_poll(&s_set, &s_dirty);
    if (save_shown) s_tChange = fm1_ms;

    if (fm1_ms - s_tCpu >= 250u) {
        const uint32_t t = cpu_max > 4000000u ? 4000000u : cpu_max;
        s_tCpu = fm1_ms;
        s_cpu = (eng_cpu_permille() + 5u) / 10u;
        s_cpuMx = (t * 1000u / AUDIO_BUDGET_TICKS + 5u) / 10u;
    }
    for (uint32_t k = 0; k < 16u; ++k) pn.held[k] = s_lat[k];
    for (uint32_t k = 0; k < 27u; ++k) {
        if ((s_started >> k) & 1u) pn.held[s_held[k] >> 3] |= (uint8_t)(1u << (s_held[k] & 7u));
    }
    pn_view_fill(s_cpu, s_cpuMx, eng_voices_busy(), fm1_ms < pn.t_flash);
    pn_view.latch = s_latch;
    ui_draw(&pn_view, &pn_shadow);

    lit = eng_lit(base);
    if (sq.rec) {
        lit = sq.cur >= 27u ? 0x7FFFFFFu : ((1u << sq.cur) - 1u);
        if (sq.cur < 27u && ((fm1_ms >> 8) & 1u)) lit |= (1u << sq.cur);
    } else if (pn.page == UI_P_SEQ && sq_tap.on) {
        const uint32_t st = pn_seq_lane() ? sq_tap.step2 : sq_tap.step;
        if (LP(pn_seq_lane())->len && st < 27u) lit = (1u << st);
    }
    for (uint32_t k = 0; k < 27u; ++k) {
        fm1_led_key(KEY_LED(k), (int)((lit >> k) & 1u));
    }
    m = ui_button_leds(&pn_view, (fm1_ms >> 8) & 1u);
    if (fm1_ms < pn.t_flash) m |= (1u << BTN_SAVE);
    if (patch_get(P_SEQ) ? (sq_run && (sq.len || sq2.len)) : s_latch) m |= (1u << BTN_PLAY);
    if (patch_get(P_ARP)) m |= (1u << BTN_ARP);
    if (patch_get(P_SEQ)) m |= (1u << BTN_SEQ);
    if (sq.rec) m |= (1u << BTN_REC);
    if (s_set.oct < 0) m |= (1u << BTN_OCT_DOWN);
    if (s_set.oct > 0) m |= (1u << BTN_OCT_UP);
    for (uint32_t k = 0; k < 14u; ++k) {
        fm1_led_key(k, (int)((m >> k) & 1u));
    }
}

int tastywaves_juji_booted(void) { return (int)s_booted; }

int tastywaves_juji_boot(uint32_t seed, int skipSplash) {
    (void)seed; (void)skipSplash;
    if (s_booted) return 0;
    memset(s_flash, 0xFF, sizeof(s_flash));
    memset(s_settingsBuf, 0, sizeof(s_settingsBuf));
    memset(&fm1_in, 0, sizeof(fm1_in));
    memset(s_enc, 0, sizeof(s_enc));
    memset(&s_set, 0, sizeof(s_set));
    memset(s_held, 0, sizeof(s_held));
    memset(s_lat, 0, sizeof(s_lat));
    memset(fb, 0, sizeof(fb));
    s_totalSamples = 0;
    fm1_ms = 0;
    s_prevButtons = s_prevNotes = s_prevKeys = s_started = 0;
    s_ledButtons = s_ledKeys = 0;
    s_halfPos = HALF_FRAMES;
    s_masterRaw = 1023u;
    s_masterQ12 = 4096;

    pn_validate(&s_set);
    pl_init();
    pn_init(&s_set);
    lcd_fill(0, 0, 240u, 240u, C_BLACK);
    memset(&pn_shadow, 0, sizeof(pn_shadow));
    s_booted = 1u;
    tastywaves_step_ui();
    return 0;
}

void tastywaves_juji_configure_host(void) {}

const char* tastywaves_juji_version(void) { return "TastyWaves " APP_VER; }

void tastywaves_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, (size_t)frames * sizeof(float));
        memset(right, 0, (size_t)frames * sizeof(float));
        return;
    }
    for (uint32_t i = 0u; i < frames; ++i) {
        if (s_halfPos >= HALF_FRAMES) {
            memset(s_half, 0, sizeof(s_half));
            app_audio(s_half, HALF_FRAMES);
            s_halfPos = 0u;
            fm1_ms += (HALF_FRAMES * 1000u) / FS;
            tastywaves_step_ui();
        }
        const int32_t l = (s_half[2u * s_halfPos] * s_masterQ12) >> 12;
        const int32_t r = (s_half[2u * s_halfPos + 1u] * s_masterQ12) >> 12;
        left[i] = (float)l * (1.0f / 32768.0f);
        right[i] = (float)r * (1.0f / 32768.0f);
        ++s_halfPos;
        ++s_totalSamples;
    }
}

void tastywaves_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    const uint8_t st = status & 0xF0u;
    if (st == 0xC0u) {
        pn_load((uint32_t)d1 % PN_PRESETS, &s_set);
        s_set.slot = pn.slot;
        return;
    }
    if (st == 0xB0u && (d1 == 120u || d1 == 123u)) {
        memset(s_lat, 0, 16u);
    }
    eng_midi(status, d1, d2);
}

int tastywaves_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1; (void)d2;
    if (!s_booted) return 0;
    if (status == 0xF8u) { arp_ext.ticks++; return 1; }
    if (status == 0xFAu) { arp_ext.start++; return 1; }
    if (status == 0xFCu) { seq_stop(); return 1; }
    return 0;
}

void tastywaves_juji_all_notes_off(void) {
    if (!s_booted) return;
    memset(s_lat, 0, 16u);
    s_started = 0;
    eng_midi(0xB0u, 120u, 0u);
    eng_midi(0xB0u, 123u, 0u);
}

void tastywaves_juji_set_buttons(uint32_t heldMask) {
    uint32_t mapped = 0u;
    for (uint32_t j = 0u; j < 14u; ++j) {
        if ((heldMask >> j) & 1u) mapped |= (1u << kJujiToTwBtn[j]);
    }
    fm1_in.buttons = mapped;
}

void tastywaves_juji_set_keys(uint32_t heldMask) {
    fm1_in.notes = heldMask & 0x07FFFFFFu;
}

void tastywaves_juji_turn_encoder(int role, int32_t steps) {
    if (role < 0 || role >= 7) return;
    s_enc[kJujiToTwEnc[role]] += steps;
}

void tastywaves_juji_set_master(uint32_t level) {
    if (level > 1023u) level = 1023u;
    s_masterRaw = level;
    s_masterQ12 = (int32_t)((level * level * 4096u) / (1023u * 1023u));
}

void tastywaves_juji_set_play(int on) {
    if (!s_booted) return;
    if (on) {
        if (sq.len || sq2.len) sq_run = 1;
    } else {
        seq_stop();
    }
}

void tastywaves_juji_set_clock_external(int on) {
    (void)on;
}

int tastywaves_juji_channel_program(uint32_t channel) {
    (void)channel;
    return s_booted ? (int)(pn.slot % PN_PRESETS) : -1;
}

uint32_t tastywaves_juji_preset_count(void) { return PN_PRESETS; }

int tastywaves_juji_preset_info(
    uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) {
    if (index >= PN_PRESETS) return 0;
    if (nameBuf && nameCap > 0u) {
        strncpy(nameBuf, PRESET[index].name, nameCap - 1u);
        nameBuf[nameCap - 1u] = '\0';
    }
    if (engBuf && engCap > 0u) {
        strncpy(engBuf, "WAVETABLE", engCap - 1u);
        engBuf[engCap - 1u] = '\0';
    }
    return 1;
}

const uint16_t* tastywaves_juji_screen(void) { return fb; }
uint32_t tastywaves_juji_screen_draws(void) { return s_screenDraws; }

uint32_t tastywaves_juji_led_buttons(void) {
    uint32_t out = 0u;
    for (uint32_t j = 0u; j < 14u; ++j) {
        if ((s_ledButtons >> kJujiToTwBtn[j]) & 1u) out |= (1u << j);
    }
    return out;
}

uint32_t tastywaves_juji_led_keys(void) { return s_ledKeys; }
int tastywaves_juji_is_playing(void) { return (sq_run != 0u) ? 1 : 0; }
uint32_t tastywaves_juji_bpm(void) { return 120u; }
uint32_t tastywaves_juji_voices_sounding(void) { return eng_voices_busy(); }

#define TW_STATE_MAGIC 0x54575331u
#define TW_STATE_VER   1u

typedef struct {
    uint32_t magic;
    uint32_t version;
    app_set_t set;
    int32_t params[P_COUNT];
    uint8_t slot;
    uint8_t page;
    uint8_t sub;
    uint32_t masterRaw;
    seq_pat_t seq1;
    seq_pat_t seq2;
    uint8_t motion[SEQ_MAXN];
} tw_state_t;

size_t tastywaves_juji_state_max(void) { return sizeof(tw_state_t); }

size_t tastywaves_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(tw_state_t)) return 0u;
    tw_state_t st;
    memset(&st, 0, sizeof(st));
    st.magic = TW_STATE_MAGIC;
    st.version = TW_STATE_VER;
    st.set = s_set;
    for (uint32_t i = 0; i < P_COUNT; ++i) st.params[i] = patch.p[i];
    st.slot = pn.slot;
    st.page = pn.page;
    st.sub = pn.sub;
    st.masterRaw = s_masterRaw;
    st.seq1 = sq;
    st.seq2 = sq2;
    memcpy(st.motion, ml, sizeof(st.motion));
    memcpy(dst, &st, sizeof(st));
    return sizeof(tw_state_t);
}

int tastywaves_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len != sizeof(tw_state_t)) return -1;
    tw_state_t st;
    memcpy(&st, src, sizeof(st));
    if (st.magic != TW_STATE_MAGIC || st.version != TW_STATE_VER) return -1;
    s_set = st.set;
    pn_validate(&s_set);
    for (uint32_t i = 0; i < P_COUNT; ++i) patch_set(i, st.params[i]);
    pn.slot = st.slot % PN_ENTRIES;
    pn.browse = pn.slot;
    pn.page = st.page;
    pn.sub = st.sub;
    sq = st.seq1;
    sq2 = st.seq2;
    memcpy(ml, st.motion, sizeof(ml));
    tastywaves_juji_set_master(st.masterRaw);
    fx_sync();
    memset(&pn_shadow, 0, sizeof(pn_shadow));
    return 0;
}
