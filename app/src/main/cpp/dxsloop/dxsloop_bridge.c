/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream sloopDX core. */
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#ifndef FELUCCA_ARRANGER
#define FELUCCA_ARRANGER 1
#endif
#ifndef FELUCCA_FLASH
#define FELUCCA_FLASH 1
#endif
#ifndef FELUCCA_OTA
#define FELUCCA_OTA 0
#endif
#ifndef FELUCCA_CDC
#define FELUCCA_CDC 0
#endif
#ifndef FELUCCA_ICONS
#define FELUCCA_ICONS 1
#endif
#ifndef FELUCCA_VERSION
#define FELUCCA_VERSION "sloopDX 4.0.1"
#endif

/* Prefix every global symbol emitted by hostsim.c and the sloopDX modules so
 * libdxsloop_core.a exports exclusively `dxsloop_*` symbols with zero collisions. */
#define bootguard dxsloop_internal_bootguard
#define felucca_memcmp dxsloop_internal_felucca_memcmp
#define felucca_memcpy dxsloop_internal_felucca_memcpy
#define felucca_memset dxsloop_internal_felucca_memset
#define panel dxsloop_internal_panel
#define proj_slot dxsloop_internal_proj_slot
#define settings dxsloop_internal_settings
#define main dxsloop_internal_hostsim_main

#include "../third_party/dxsloop/tests/hostsim.c"
#undef main

static uint16_t dx_fb[240u * 240u];
static uint32_t dx_blits = 0u;
static void lcd_sync(void) {}
static void lcd_blit(uint32_t x, uint32_t y, uint32_t w, uint32_t h, const uint16_t* p) {
    for (uint32_t j = 0u; j < h && y + j < 240u; ++j) {
        for (uint32_t i = 0u; i < w && x + i < 240u; ++i) {
            dx_fb[(y + j) * 240u + x + i] = p[j * w + i];
        }
    }
    ++dx_blits;
}

#include "../third_party/dxsloop/firmware/src/gfx.c"

static void lcd_fill(uint32_t x, uint32_t y, uint32_t w, uint32_t h, uint16_t c) {
    const uint16_t s = swap16(c);
    for (uint32_t j = 0u; j < h && y + j < 240u; ++j) {
        for (uint32_t i = 0u; i < w && x + i < 240u; ++i) {
            dx_fb[(y + j) * 240u + x + i] = s;
        }
    }
    ++dx_blits;
}

static int32_t dx_encs[7];
static uint32_t fm1_ticks(void) { return fm1_ms * 1000u * 24u; }
#define FM1_TICKS_PER_US 24u
static int32_t fm1_enc_take(uint32_t e) {
    const int32_t s = (e < 7u) ? dx_encs[e] : 0;
    if (e < 7u) dx_encs[e] = 0;
    return s;
}

static uint8_t fm1_led[16], fm1_led_dim[16], fm1_led_bg[16];
static volatile uint16_t fm1_led_bg_ns;
#define FM1_NCOL 16u
static const int8_t FM1_KEYMAP[5][16] = {
    {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1},
    {5, 11, 4, 10, 3, 9, 2, 8, -1, -1, -1, -1, -1, -1, -1, -1},
    {34, 35, 36, 37, 38, 40, 39, 13, 7, 6, 12, -1, -1, -1, -1, -1},
    {23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, -1, -1, -1, -1, -1},
    {0, 1, 15, 14, 17, 16, 19, 18, 20, 21, 22, -1, -1, -1, -1, -1}
};
static void fm1_led_key(uint32_t id, int on) { (void)id; (void)on; }
static uint32_t dx_edges_btn = 0u, dx_notes_seen = 0u;
static uint32_t fm1_input_edges(int x) {
    const uint32_t e = dx_edges_btn;
    (void)x;
    dx_edges_btn = 0u;
    return e;
}
static uint32_t fm1_input_note_edges(void) {
    const uint32_t e = fm1_in.notes & ~dx_notes_seen;
    dx_notes_seen = fm1_in.notes;
    return e;
}
static void fm1_wdt_feed(void) {}
static int32_t fm1_adc_read(int c) { (void)c; return -1; }
static struct { uint32_t magic, stage, page, home, ui_frames; } felucca_dbg;
#define SCOPE_N 512u
static int16_t scope_buf[SCOPE_N];
static uint32_t scope_w = 0u;

#include "../third_party/dxsloop/firmware/src/panel.c"
#include "../third_party/dxsloop/firmware/src/ui.c"

#define DX_FLASH_SIZE 0x100000u
#define DX_FLASH_SECTORS (DX_FLASH_SIZE / 4096u)
static uint8_t dx_nor[DX_FLASH_SIZE];
static uint8_t flash_ok = 1;
#define FL_JEDEC_OK(id) ((id) == 0x856014u || (id) == 0xB36014u)
#define FL_FAR(fn) (fn)
static uint32_t fl_jedec_ram(void) { return 0x856014u; }
static void fl_plain_window_init(void) {}
static uint32_t irq_save(void) { return 0u; }
static void irq_restore(uint32_t f) { (void)f; }
static int st_read(uint32_t off, void* dst, uint32_t n) {
    if (off > DX_FLASH_SIZE || n > DX_FLASH_SIZE - off) return -1;
    memcpy(dst, dx_nor + off, n);
    return 0;
}
static int st_erase(uint32_t off) {
    if (off > DX_FLASH_SIZE - 4096u || (off & 0xFFFu)) return -8;
    memset(dx_nor + off, 0xFF, 4096u);
    return 0;
}
static int st_prog(uint32_t off, const void* src, uint32_t n) {
    if (off > DX_FLASH_SIZE || n > DX_FLASH_SIZE - off) return -8;
    const uint8_t* const s = (const uint8_t*)src;
    for (uint32_t i = 0u; i < n; ++i) {
        dx_nor[off + i] &= s[i];
    }
    return 0;
}
#define ST_XIP_PTR(off) ((const void*)(dx_nor + (off)))

#include "../third_party/dxsloop/firmware/src/storage.c"
#include "../third_party/dxsloop/firmware/src/upreset.c"
#include "../third_party/dxsloop/firmware/src/project.c"

static void fm1_reboot(void) {}
#include "../third_party/dxsloop/firmware/src/ui_song.c"
#include "../third_party/dxsloop/firmware/src/ui_studio.c"
#include "../third_party/dxsloop/firmware/src/ui_voice.c"
#include "../third_party/dxsloop/firmware/src/icons.c"
#include "../third_party/dxsloop/firmware/src/ui_draw.c"
#include "../third_party/dxsloop/firmware/src/ui_layers.c"
#include "../third_party/dxsloop/firmware/src/ui_menu.c"
#include "../third_party/dxsloop/firmware/src/ui_input.c"

#include "dxsloop_bridge.h"

#define DX_FRAME_SAMPLES (FS * 15u / 1000u)

static int s_booted = 0;
static uint32_t s_prevButtons = 0u;
static uint32_t s_masterRaw = 800u;
static int32_t s_masterKnob = 800 * 16;
static uint64_t s_samples = 0u;
static uint64_t s_nextFrameSample = 0u;
static int32_t s_blockOut[CTL * 2u];
static uint32_t s_blockPos = CTL;

typedef struct {
    char magic[4];
    uint32_t version;
    uint32_t sectorCount;
    uint32_t masterRaw;
    int16_t gSync;
    int16_t gRoute;
    int16_t gCh[3];
    int16_t gDrch;
    int16_t gChoth;
    int16_t gBend;
    int16_t gDrmap;
    int16_t gClkout;
    uint8_t dxBankCur;
    uint8_t reserved[3];
    project_t liveProj;
} dxsloop_state_hdr_t;

static void dxsloop_copy_str(char* dst, size_t cap, const char* src) {
    if (!dst || cap == 0u) return;
    if (!src) {
        dst[0] = '\0';
        return;
    }
    size_t i = 0u;
    for (; i + 1u < cap && src[i] != '\0'; ++i) {
        dst[i] = src[i];
    }
    dst[i] = '\0';
}

static void dxsloop_ui_frame(void) {
    const int32_t a = (int32_t)s_masterRaw;
    s_masterKnob += (a * 16 - s_masterKnob) / 8;
    const uint32_t k10 = (uint32_t)(s_masterKnob / 16);
    song.master_q12 = (k10 * k10) >> 8;
    ++felucca_dbg.ui_frames;
    felucca_dbg.page = ui.page;
    felucca_dbg.home = ui.home;
    midi_pc_take();
    ui_input();
    ui_leds();
    ui_draw();
}

static int dxsloop_led_lit(uint32_t id) {
    for (uint32_t p = 0u; p < FM1_NCOL; ++p) {
        for (uint32_t r = 1u; r < 5u; ++r) {
            if (FM1_KEYMAP[r][p] == (int8_t)id) {
                return (fm1_led[p] >> r) & 1u;
            }
        }
    }
    return 0;
}

static int dxsloop_sector_is_erased(const uint8_t* sector) {
    for (uint32_t i = 0u; i < 4096u; ++i) {
        if (sector[i] != 0xFFu) return 0;
    }
    return 1;
}

static void dxsloop_release_track_voices(uint32_t ch) {
    if (ch >= NTRK) return;
    if (ch < NPART) {
        track_t* const t = &trk[ch];
        for (uint32_t v = 0u; v < NVOICE; ++v) {
            t->v[v].active = 0u;
            t->v[v].gate = 0u;
            t->v[v].stage = 0u;
            t->v[v].env = 0;
        }
        sus_set(t, 0);
        memset(kh_set[ch], 0, sizeof kh_set[ch]);
        memset(kh_mo[ch], 0, sizeof kh_mo[ch]);
        kh_phys[ch] = 0u;
        trk_all_off(t);
        t->nheld = 0u;
        t->arp_note = t->arp_ch[0] = t->arp_ch[1] = t->arp_ch[2] = 0u;
    } else {
        for (uint32_t d = 0u; d < NDRUM; ++d) {
            drums.v[d].active = 0u;
        }
        drums.tail = 0;
    }
}

static void dxsloop_apply_host_routing(void) {
    song.g[G_CH1] = 1;
    song.g[G_CH2] = 2;
    song.g[G_CH3] = 3;
    song.g[G_DRCH] = 4;
    song.g[G_ROUTE] = 0;
    song.g[G_CHOTH] = 1;
    song.g[G_DRMAP] = 0;
    midi_set[0] = 1;
    midi_set[1] = 2;
    midi_set[2] = 3;
    midi_set[3] = 4;
    midi_set[4] = 1;
    midi_set[7] = 0;
}

static void dxsloop_drain_midi_now(void) {
    while (mi_r != mi_w) {
        const uint32_t pkt = midi_in_q[mi_r % MQ];
        const uint32_t st = (pkt >> 8) & 0xF0u;
        const uint32_t ch = (pkt >> 8) & 0x0Fu;
        const uint32_t d1 = (pkt >> 16) & 0x7Fu;
        const uint32_t d2 = (pkt >> 24) & 0x7Fu;
        track_t* t = NULL;
        ++mi_r;
        if ((pkt & 15u) == 0xFu) {
            mclk_event((pkt >> 8) & 0xFFu, ((pkt >> 4) & 15u) ? 2u : 1u);
            continue;
        }
        if (st == 0xB0u) {
            if (!song.g[G_ROUTE] && (t = midi_track(ch)) != 0) {
                if (d1 == 64u) {
                    midi_pedal(ch, t, d2);
                }
                midi_cc(t, d1, d2);
            } else if (!song.g[G_ROUTE]) {
                (void)midi_learned(d1, d2);
            }
            continue;
        }
        if (st == 0xC0u) {
            if (!song.g[G_ROUTE] && (t = midi_track(ch)) != 0) {
                midi_pc[trk_index(t) % NTRK] = (uint8_t)(d1 + 1u);
            }
            continue;
        }
        if (st == 0xE0u) {
            if (!song.g[G_ROUTE] && (t = midi_track(ch)) != 0 && !is_drum(t)) {
                midi_bend(ch, t, d1, d2);
            }
            continue;
        }
        if (st != 0x90u && st != 0x80u) {
            continue;
        }
        t = midi_route(ch, d1, st == 0x90u && d2);
        if (!t) {
            continue;
        }
        if (is_drum(t)) {
            if (st == 0x90u && d2) {
                drum_input(midi_drum_lane(d1), vel_lvl(d2), 0, 1);
            }
        } else if (st == 0x90u && d2) {
            input_on(t, d1, d2);
        } else {
            input_off(t, d1);
        }
    }
}

int dxsloop_juji_booted(void) {
    return s_booted;
}

static void dxsloop_init_state(void) {
    memset(trk, 0, sizeof trk);
    memset(&song, 0, sizeof song);
    memset(&drums, 0, sizeof drums);
    memset(&dext, 0, sizeof dext);
    memset(&mclk, 0, sizeof mclk);
    memset(midi_sel_on, 0, sizeof midi_sel_on);
    memset(sus_on, 0, sizeof sus_on);
    memset(sus_wait, 0, sizeof sus_wait);
    memset(kh_set, 0, sizeof kh_set);
    memset(kh_mo, 0, sizeof kh_mo);
    memset(kh_phys, 0, sizeof kh_phys);
    memset(s_blockOut, 0, sizeof s_blockOut);

    for (uint32_t i = 0u; i < G_COUNT; ++i) {
        song.g[i] = GP[i].def;
    }
    for (uint32_t i = 0u; i < NTRK; ++i) {
        track_t* const t = &trk[i];
        track_defaults(t);
        if (i < NPART) {
            t->eng_req = (uint8_t)TRK_DEF[i][0];
            t->engine = t->eng_req;
            apply_preset_to(t, TRK_DEF[i][1]);
            t->engine = t->eng_req;
        }
        steps_clear(t);
        t->xf_on = 0u;
        t->xf = 0u;
        t->pold = 0u;
        t->xp_n = 0u;
        t->att = 0;
    }
    TDRUM->p[P_E0] = DRUM_DEFAULT_KIT;
    song.sel = 0u;
    song.master_q12 = 2048u;
    autosave_resume();
    layers_init();
    go_home();
    ui.force = 1;
    panic_req = 0u;
    transport_req = 0u;
}

int dxsloop_juji_boot(uint32_t seed, int skipSplash) {
    (void)seed;
    (void)skipSplash;

    memset(dx_nor, 0xFF, sizeof dx_nor);
    memset(dx_fb, 0, sizeof dx_fb);
    memset(&felucca_dbg, 0, sizeof felucca_dbg);
    felucca_dbg.magic = 0x44424731u;

    s_prevButtons = 0u;
    fm1_in.buttons = 0u;
    fm1_in.notes = 0u;
    dx_edges_btn = 0u;
    dx_notes_seen = 0u;
    memset(dx_encs, 0, sizeof dx_encs);
    memset(fm1_led, 0, sizeof fm1_led);
    s_masterRaw = 800u;
    s_masterKnob = 800 * 16;
    s_samples = 0u;
    fm1_ms = 0u;
    s_blockPos = CTL;
    mi_r = 0u;
    mi_w = 0u;
    memset((void*)midi_pc, 0, sizeof midi_pc);
    transport_req = 0u;
    panic_req = 0u;

    bank_resolve();
    persist_boot();
    settings_init();
    panel_init();
    dxsloop_init_state();
    s_nextFrameSample = DX_FRAME_SAMPLES;
    dxsloop_ui_frame();
    s_booted = 1;
    return 0;
}

void dxsloop_juji_configure_host(void) {
    if (!s_booted) return;
    dxsloop_apply_host_routing();
    mix_block(s_blockOut, CTL);
    panic_req = 0u;
    s_blockPos = CTL;
    ui_leds();
    ui_draw();
}

const char* dxsloop_juji_version(void) {
    return FELUCCA_VERSION;
}

void dxsloop_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, (size_t)frames * sizeof(float));
        memset(right, 0, (size_t)frames * sizeof(float));
        return;
    }
    for (uint32_t i = 0u; i < frames; ++i) {
        if (s_blockPos >= CTL) {
            if (s_samples >= s_nextFrameSample) {
                dxsloop_ui_frame();
                s_nextFrameSample += DX_FRAME_SAMPLES;
            }
            mix_block(s_blockOut, CTL);
            s_samples += CTL;
            fm1_ms = (uint32_t)((s_samples * 1000ull) / (uint64_t)FS);
            s_blockPos = 0u;
        }
        left[i] = (float)s_blockOut[2u * s_blockPos] * (1.0f / 65536.0f);
        right[i] = (float)s_blockOut[2u * s_blockPos + 1u] * (1.0f / 65536.0f);
        ++s_blockPos;
    }
}

void dxsloop_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    const uint32_t st = (uint32_t)(status & 0xF0u);
    const uint32_t ch = (uint32_t)(status & 0x0Fu);
    if (st < 0x80u || st > 0xE0u) return;

    const uint32_t data1 = (uint32_t)(d1 & 0x7Fu);
    const uint32_t data2 = (uint32_t)(d2 & 0x7Fu);

    if (st == 0xC0u) {
        if (ch < NTRK) {
            dxsloop_release_track_voices(ch);
            midi_pc[ch] = (uint8_t)(data1 + 1u);
            midi_pc_take();
            panic_req &= (uint8_t)~(1u << ch);
            trk[ch].xf_on = 0u;
            trk[ch].xf = 0u;
            trk[ch].pold = 0u;
            trk[ch].xp_n = 0u;
        }
        return;
    }

    if (st == 0xB0u) {
        if (data1 == 120u || data1 == 123u) {
            if (ch < NTRK) {
                dxsloop_release_track_voices(ch);
            }
            return;
        }
        if (data1 == 0u || data1 == 32u) {
            return;
        }
        /* Host Quick Controls for DX7 BRIGHT (CC 16), FDBK (CC 17), DIST (CC 18) when not MIDI Learned. */
        if (!ml_arm && ch < NPART) {
            uint32_t learned = 0u;
            for (uint32_t i = 0u; i < ML_N; ++i) {
                if ((ml_tab[i] >> 9) && (ml_tab[i] & 127u) == data1) {
                    learned = 1u;
                    break;
                }
            }
            if (!learned) {
                if (data1 == 16u) {
                    midi_cc_set(&trk[ch], P_E1, data2);
                    ui.force = 1;
                    return;
                }
                if (data1 == 17u) {
                    midi_cc_set(&trk[ch], P_E5, data2);
                    ui.force = 1;
                    return;
                }
                if (data1 == 18u) {
                    midi_cc_set(&trk[ch], P_DIST, data2);
                    ui.force = 1;
                    return;
                }
            }
        }
        if (mi_w - mi_r < MQ) {
            midi_in_q[mi_w++ % MQ] = 0x0Bu | ((uint32_t)status << 8) | (data1 << 16) | (data2 << 24);
        }
        dxsloop_drain_midi_now();
        return;
    }

    const uint32_t cin = (st == 0x80u) ? 0x08u : (st == 0xE0u) ? 0x0Eu : 0x09u;
    if (mi_w - mi_r < MQ) {
        midi_in_q[mi_w++ % MQ] = cin | ((uint32_t)status << 8) | (data1 << 16) | (data2 << 24);
    }
    dxsloop_drain_midi_now();
}

int dxsloop_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted || !song.g[G_SYNC]) return 0;
    if (status == 0xF8u || status == 0xFAu || status == 0xFBu || status == 0xFCu) {
        if (mi_w - mi_r < MQ) {
            midi_in_q[mi_w++ % MQ] = 0x0Fu | ((uint32_t)status << 8);
        }
        return 1;
    }
    return 0;
}

void dxsloop_juji_all_notes_off(void) {
    if (!s_booted) return;
    seq_stop();
    transport_req = 0u;
    for (uint32_t ch = 0u; ch < NTRK; ++ch) {
        dxsloop_release_track_voices(ch);
    }
    mi_r = mi_w;
    memset((void*)midi_pc, 0, sizeof midi_pc);
}

void dxsloop_juji_set_buttons(uint32_t buttonMask) {
    if (!s_booted) return;
    uint32_t hwMask = 0u;
    for (uint32_t b = 0u; b < NB; ++b) {
        if ((buttonMask >> b) & 1u) {
            hwMask |= (1u << panel.btn[b]);
        }
    }
    dx_edges_btn |= hwMask & ~s_prevButtons;
    fm1_in.buttons = hwMask;
    s_prevButtons = hwMask;
}

void dxsloop_juji_set_keys(uint32_t keyMask) {
    if (!s_booted) return;
    fm1_in.notes = keyMask & ((1u << 27) - 1u);
}

void dxsloop_juji_turn_encoder(uint32_t encoderIndex, int32_t steps) {
    if (!s_booted || encoderIndex >= NE || steps == 0) return;
    dx_encs[panel.enc[encoderIndex]] += steps * panel.dir[encoderIndex];
}

void dxsloop_juji_set_master(uint32_t raw0To1023) {
    s_masterRaw = (raw0To1023 > 1023u) ? 1023u : raw0To1023;
}

void dxsloop_juji_set_play(int playing) {
    if (!s_booted) return;
    if (playing) {
        if (song.g[G_SYNC]) {
            transport_req = 3u;
        } else {
            seq_start();
            transport_req = 0u;
        }
    } else {
        seq_stop();
        transport_req = 0u;
    }
}

void dxsloop_juji_set_clock_external(int external) {
    if (!s_booted) return;
    const int16_t target = external ? 1 : 0;
    if (song.g[G_SYNC] == target) return;
    seq_stop();
    transport_req = 0u;
    song.g[G_SYNC] = target;
    lights_sync = (uint8_t)target;
    memset(&mclk, 0, sizeof mclk);
    ui.force = 1;
}

void dxsloop_juji_select_track(uint32_t channel) {
    if (!s_booted || channel >= NTRK || channel == song.sel) return;
    song.sel = (uint8_t)channel;
    sync_reload = 1;
    ui.force = 1;
    panic_req &= (uint8_t)~(1u << channel);
}

void dxsloop_juji_reset_channel_default(uint32_t channel) {
    if (!s_booted || channel >= NTRK) return;
    dxsloop_release_track_voices(channel);
    track_t* const t = &trk[channel];
    track_defaults(t);
    steps_clear(t);
    if (channel < NPART) {
        t->eng_req = (uint8_t)TRK_DEF[channel][0];
        t->engine = t->eng_req;
        apply_preset_to(t, TRK_DEF[channel][1]);
        t->engine = t->eng_req;
        t->xf_on = 0u;
        t->xf = 0u;
        t->pold = 0u;
        t->xp_n = 0u;
    } else {
        TDRUM->p[P_E0] = DRUM_DEFAULT_KIT;
        memset(&dext, 0, sizeof dext);
    }
    sync_reload = 1;
    ui.force = 1;
    panic_req &= (uint8_t)~(1u << channel);
}

int dxsloop_juji_selected_track(void) {
    return s_booted ? (int)song.sel : 0;
}

int dxsloop_juji_channel_eng_preset(uint32_t channel, int* outEngine, int* outPreset) {
    if (!s_booted || channel >= NTRK) return 0;
    if (channel == TRK_DRUM) {
        if (outEngine) *outEngine = 1;
        if (outPreset) *outPreset = (int)drum_kit();
        return 1;
    }
    if (outEngine) *outEngine = (int)trk[channel].eng_req;
    if (outPreset) *outPreset = (int)trk[channel].preset;
    return 1;
}

int dxsloop_juji_channel_program(uint32_t channel) {
    if (!s_booted || channel >= NTRK) return -1;
    if (channel == TRK_DRUM) {
        return (int)drum_kit();
    }
    if (!bank_ready) {
        bank_resolve();
    }
    const track_t* const t = &trk[channel];
    const uint32_t v = (uint32_t)t->p[P_E0] % DX_NVOICES;
    if (v >= DX_NSYNTH && NBANKV) {
        return (int)(NBANK + (v - DX_NSYNTH));
    }
    for (uint32_t i = 0u; i < NBANK; ++i) {
        if (BANK[i].e == t->eng_req && bank_pi[i] == t->preset) {
            return (int)i;
        }
    }
    return -1;
}

const uint16_t* dxsloop_juji_screen(void) {
    return dx_fb;
}

uint32_t dxsloop_juji_screen_draws(void) {
    return dx_blits;
}

uint32_t dxsloop_juji_led_buttons(void) {
    if (!s_booted) return 0u;
    uint32_t m = 0u;
    for (uint32_t b = 0u; b < NB; ++b) {
        m |= (uint32_t)dxsloop_led_lit(panel.btn[b]) << b;
    }
    return m;
}

uint32_t dxsloop_juji_led_keys(void) {
    if (!s_booted) return 0u;
    uint32_t m = 0u;
    for (uint32_t n = 0u; n < 27u; ++n) {
        m |= (uint32_t)dxsloop_led_lit(14u + n) << n;
    }
    return m;
}

int dxsloop_juji_is_playing(void) {
    if (!s_booted) return 0;
    if (transport_req == 1u || transport_req == 3u) return 1;
    if (transport_req == 2u) return 0;
    return song.playing ? 1 : 0;
}

uint32_t dxsloop_juji_bpm(void) {
    if (!s_booted) return 90u;
    const int16_t bpm = song.g[G_BPM];
    return (bpm >= 40 && bpm <= 240) ? (uint32_t)bpm : 90u;
}

uint32_t dxsloop_juji_voices_sounding(void) {
    if (!s_booted) return 0u;
    uint32_t active = 0u;
    for (uint32_t p = 0u; p < NPART; ++p) {
        for (uint32_t v = 0u; v < NVOICE; ++v) {
            if (trk[p].v[v].active) ++active;
        }
    }
    for (uint32_t d = 0u; d < NDRUM; ++d) {
        if (drums.v[d].active) ++active;
    }
    return active;
}

size_t dxsloop_juji_state_max(void) {
    return sizeof(dxsloop_state_hdr_t) + (size_t)DX_FLASH_SECTORS * (sizeof(uint16_t) + 4096u);
}

size_t dxsloop_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(dxsloop_state_hdr_t)) return 0u;

    uint32_t activeSectors = 0u;
    for (uint32_t s = 0u; s < DX_FLASH_SECTORS; ++s) {
        if (!dxsloop_sector_is_erased(dx_nor + s * 4096u)) {
            ++activeSectors;
        }
    }

    const size_t needed = sizeof(dxsloop_state_hdr_t) + (size_t)activeSectors * (sizeof(uint16_t) + 4096u);
    if (needed > cap) return 0u;

    dxsloop_state_hdr_t hdr;
    memset(&hdr, 0, sizeof hdr);
    hdr.magic[0] = 'D';
    hdr.magic[1] = 'X';
    hdr.magic[2] = 'S';
    hdr.magic[3] = '1';
    hdr.version = 1u;
    hdr.sectorCount = activeSectors;
    hdr.masterRaw = s_masterRaw;
    hdr.gSync = song.g[G_SYNC];
    hdr.gRoute = song.g[G_ROUTE];
    hdr.gCh[0] = song.g[G_CH1];
    hdr.gCh[1] = song.g[G_CH2];
    hdr.gCh[2] = song.g[G_CH3];
    hdr.gDrch = song.g[G_DRCH];
    hdr.gChoth = song.g[G_CHOTH];
    hdr.gBend = song.g[G_BEND];
    hdr.gDrmap = song.g[G_DRMAP];
    hdr.gClkout = song.g[G_CLKOUT];
    hdr.dxBankCur = dx_bank_cur;
    proj_capture(&hdr.liveProj);

    memcpy(dst, &hdr, sizeof hdr);
    size_t off = sizeof hdr;
    for (uint32_t s = 0u; s < DX_FLASH_SECTORS; ++s) {
        const uint8_t* const sector = dx_nor + s * 4096u;
        if (!dxsloop_sector_is_erased(sector)) {
            const uint16_t idx = (uint16_t)s;
            memcpy(dst + off, &idx, sizeof idx);
            off += sizeof idx;
            memcpy(dst + off, sector, 4096u);
            off += 4096u;
        }
    }
    return off;
}

int dxsloop_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(dxsloop_state_hdr_t)) return -1;

    dxsloop_state_hdr_t hdr;
    memcpy(&hdr, src, sizeof hdr);
    if (memcmp(hdr.magic, "DXS1", 4) != 0 || hdr.version != 1u) {
        return -1;
    }
    if (hdr.sectorCount > DX_FLASH_SECTORS) {
        return -1;
    }
    const size_t expected =
        sizeof(dxsloop_state_hdr_t) + (size_t)hdr.sectorCount * (sizeof(uint16_t) + 4096u);
    if (len != expected) {
        return -1;
    }
    if (hdr.masterRaw > 1023u || hdr.dxBankCur >= DX_NBANKS ||
        hdr.gSync < 0 || hdr.gSync > 2 ||
        hdr.gRoute < 0 || hdr.gRoute > 17 ||
        hdr.gCh[0] < 0 || hdr.gCh[0] > 16 ||
        hdr.gCh[1] < 0 || hdr.gCh[1] > 16 ||
        hdr.gCh[2] < 0 || hdr.gCh[2] > 16 ||
        hdr.gDrch < 0 || hdr.gDrch > 16) {
        return -1;
    }

    project_t importedProj;
    if (!proj_import(&importedProj, &hdr.liveProj, sizeof hdr.liveProj)) {
        return -1;
    }
    uint32_t totalSteps = 0u;
    for (uint32_t k = 0u; k < NTRK; ++k) {
        totalSteps += importedProj.t[k].nst;
    }
    if (totalSteps > STEP_POOL) {
        return -1;
    }

    size_t scanOff = sizeof hdr;
    for (uint32_t i = 0u; i < hdr.sectorCount; ++i) {
        uint16_t idx = 0u;
        memcpy(&idx, src + scanOff, sizeof idx);
        if (idx >= DX_FLASH_SECTORS) {
            return -1;
        }
        scanOff += sizeof idx + 4096u;
    }

    dxsloop_juji_all_notes_off();
    memset(dx_nor, 0xFF, sizeof dx_nor);
    size_t off = sizeof hdr;
    for (uint32_t i = 0u; i < hdr.sectorCount; ++i) {
        uint16_t idx = 0u;
        memcpy(&idx, src + off, sizeof idx);
        off += sizeof idx;
        memcpy(dx_nor + (size_t)idx * 4096u, src + off, 4096u);
        off += 4096u;
    }

    persist_boot();
    settings_init();
    panel_init();
    dxsloop_init_state();
    dx_bank_read(hdr.dxBankCur);
    dx_bank_cur = hdr.dxBankCur;

    project_apply(&importedProj);
    s_masterRaw = hdr.masterRaw;
    s_masterKnob = (int32_t)(s_masterRaw * 16u);
    song.master_q12 = (s_masterRaw * s_masterRaw) >> 8;

    song.g[G_SYNC] = hdr.gSync;
    song.g[G_ROUTE] = hdr.gRoute;
    song.g[G_CH1] = hdr.gCh[0];
    song.g[G_CH2] = hdr.gCh[1];
    song.g[G_CH3] = hdr.gCh[2];
    song.g[G_DRCH] = hdr.gDrch;
    song.g[G_CHOTH] = (int16_t)clamp(hdr.gChoth, 0, 1);
    song.g[G_BEND] = (int16_t)clamp(hdr.gBend, 1, 12);
    song.g[G_DRMAP] = (int16_t)clamp(hdr.gDrmap, 0, 1);
    song.g[G_CLKOUT] = (int16_t)clamp(hdr.gClkout, 0, 1);
    lights_sync = (uint8_t)song.g[G_SYNC];
    memset(&mclk, 0, sizeof mclk);
    transport_req = 0u;
    panic_req = 0u;

    ui.force = 1;
    dxsloop_ui_frame();
    return 0;
}

uint32_t dxsloop_juji_preset_count(void) {
    return (uint32_t)NBANK;
}

int dxsloop_juji_preset_info(uint32_t index, char* outName, size_t nameCap,
                             char* outCategory, size_t catCap) {
    if (index >= NBANK) return 0;
    dxsloop_copy_str(outName, nameCap, BANK[index].name);
    dxsloop_copy_str(outCategory, catCap, BANK_KIND[BANK[index].kind]);
    return 1;
}
