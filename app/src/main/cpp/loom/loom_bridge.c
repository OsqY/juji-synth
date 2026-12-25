/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream LOOM-8 core. */
#ifndef PLAT_HOST
#define PLAT_HOST 1
#endif
#ifndef PLAT_WEB
#define PLAT_WEB 1
#endif
#ifndef FM1B_UAC
#define FM1B_UAC 1
#endif
#ifndef FM1B_UAC_OUT
#define FM1B_UAC_OUT 0
#endif
#ifndef FM1B_UAC_CH
#define FM1B_UAC_CH 10
#endif
#ifndef FM1B_BUILD
#define FM1B_BUILD 0x671D6489u
#endif
#ifndef LOOM_CARD
#define LOOM_CARD 0
#endif

#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

static void web_audio(const int32_t* blk, uint32_t n);
static void web_said(const uint8_t* p, uint32_t n);

#ifdef __ANDROID__
static inline int loom_internal_android_backtrace(void** buf, int size) {
    (void)buf;
    (void)size;
    return 0;
}
#define backtrace loom_internal_android_backtrace
#endif
#define main loom_internal_plat_main
#include "../third_party/fm1_loom/base/host/plat_host.c"
#undef main
#ifdef __ANDROID__
#undef backtrace
#endif

#include "loom_bridge.h"

#define LOOM_RING_FRAMES 4096u
#define LOOM_BUS_COUNT 8u

static float s_buf_l[LOOM_RING_FRAMES];
static float s_buf_r[LOOM_RING_FRAMES];
static float s_bus_ring[LOOM_BUS_COUNT][LOOM_RING_FRAMES];
static uint32_t s_ring_w = 0u;
static uint32_t s_ring_r = 0u;
static int s_booted = 0;
static int s_clock_external = 0;
static int s_capture_stems = 0;

static void web_audio(const int32_t* blk, uint32_t n) {
    for (uint32_t k = 0u; k < n; ++k) {
        const uint32_t slot = s_ring_w++ % LOOM_RING_FRAMES;
        s_buf_l[slot] = (float)blk[2u * k] / 8388608.0f;
        s_buf_r[slot] = (float)blk[2u * k + 1u] / 8388608.0f;
#if HOST_USB_CH
        if (s_capture_stems && k < APP_BLOCK) {
            for (uint32_t b = 0u; b < LOOM_BUS_COUNT; ++b) {
                s_bus_ring[b][slot] = (float)usb_ch[k][2u + b] / 32768.0f;
            }
        } else {
            for (uint32_t b = 0u; b < LOOM_BUS_COUNT; ++b) {
                s_bus_ring[b][slot] = 0.0f;
            }
        }
#else
        for (uint32_t b = 0u; b < LOOM_BUS_COUNT; ++b) {
            s_bus_ring[b][slot] = 0.0f;
        }
#endif
    }
}

static void web_said(const uint8_t* p, uint32_t n) {
    (void)p;
    (void)n;
}

typedef struct {
    char magic[4];
    uint32_t version;
    settings_t proj;
    patterns_t pats;
    uint8_t sel_trk;
    uint8_t playing;
    uint8_t clock_ext;
    uint8_t reserved;
} loom_state_blob_t;

static void copy_cstr(char* dst, size_t cap, const char* src) {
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

static uint32_t make_usb_midi_pkt(uint8_t status, uint8_t d1, uint8_t d2) {
    if (status >= 0xF8u) {
        return 0x0Fu | ((uint32_t)status << 8);
    }
    const uint8_t cin = (uint8_t)((status >> 4) & 0x0Fu);
    return (uint32_t)cin | ((uint32_t)status << 8) | ((uint32_t)d1 << 16) | ((uint32_t)d2 << 24);
}

static void push_midi_pkt(uint8_t status, uint8_t d1, uint8_t d2) {
    if ((mi_w - mi_r) >= MQ) return;
    min_q[mi_w % MQ] = make_usb_midi_pkt(status, d1, d2);
    min_port[mi_w++ % MQ] = (status >= 0xF8u) ? PORT_USB : PORT_BLE;
}

int loom_juji_booted(void) {
    return s_booted;
}

int loom_juji_boot(uint32_t seed, int skipSplash) {
    (void)seed;
    (void)skipSplash;

    now_ms = 0u;
    audio_due_ms = 0.0;
    ui_due = 0u;
    render_ns_total = 0.0;
    render_budget_ns_total = 0.0;
    held_btn = 0u;
    held_keys = 0u;
    memset(enc_acc, 0, sizeof enc_acc);
    master = 3072u;
    lit_btn = 0u;
    lit_keys = 0u;
    dim_btn = 0u;
    dim_keys = 0u;
    mi_w = 0u;
    mi_r = 0u;
    s_ring_w = 0u;
    s_ring_r = 0u;
    s_clock_external = 0;
    s_capture_stems = 0;
    usb_rec_now = 0;
    lcd_changes = 0u;
    memset(fb, 0, sizeof fb);
    memset(s_buf_l, 0, sizeof s_buf_l);
    memset(s_buf_r, 0, sizeof s_buf_r);
    memset(s_bus_ring, 0, sizeof s_bus_ring);

    app_init();
    app_ui_init();
    app_frame();
    s_booted = 1;
    return 1;
}

void loom_juji_configure_host(void) {
    master = 3072u;
}

const char* loom_juji_version(void) {
    return APP_NAME;
}

void loom_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, frames * sizeof(float));
        memset(right, 0, frames * sizeof(float));
        return;
    }
    s_capture_stems = 0;
    usb_rec_now = 0;
    uint32_t guard = 0u;
    while ((s_ring_w - s_ring_r) < frames && guard++ < 64u) {
        run_ms(1u);
    }
    for (uint32_t i = 0u; i < frames; ++i) {
        const uint32_t slot = s_ring_r++ % LOOM_RING_FRAMES;
        left[i] = s_buf_l[slot];
        right[i] = s_buf_r[slot];
    }
}

void loom_juji_render_multi_bus(
    float* masterL,
    float* masterR,
    float* const* busL,
    float* const* busR,
    uint32_t busCount,
    uint32_t frames) {
    if (!masterL || !masterR || frames == 0u) return;
    if (!s_booted) {
        memset(masterL, 0, frames * sizeof(float));
        memset(masterR, 0, frames * sizeof(float));
        if (busL && busR) {
            for (uint32_t b = 0u; b < busCount; ++b) {
                if (busL[b]) memset(busL[b], 0, frames * sizeof(float));
                if (busR[b]) memset(busR[b], 0, frames * sizeof(float));
            }
        }
        return;
    }
    s_capture_stems = 1;
    usb_rec_now = 1;
    eng_usb_stereo = 0;
    uint32_t guard = 0u;
    while ((s_ring_w - s_ring_r) < frames && guard++ < 64u) {
        run_ms(1u);
    }
    const uint32_t nBus = (busCount < LOOM_BUS_COUNT) ? busCount : LOOM_BUS_COUNT;
    for (uint32_t i = 0u; i < frames; ++i) {
        const uint32_t slot = s_ring_r++ % LOOM_RING_FRAMES;
        masterL[i] = s_buf_l[slot];
        masterR[i] = s_buf_r[slot];
        if (busL && busR) {
            for (uint32_t b = 0u; b < nBus; ++b) {
                const float s = s_bus_ring[b][slot];
                if (busL[b]) busL[b][i] = s;
                if (busR[b]) busR[b][i] = s;
            }
            for (uint32_t b = nBus; b < busCount; ++b) {
                if (busL[b]) busL[b][i] = 0.0f;
                if (busR[b]) busR[b][i] = 0.0f;
            }
        }
    }
}

void loom_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    if (status >= 0xF8u) {
        if (s_clock_external) {
            push_midi_pkt(status, 0u, 0u);
        }
        return;
    }
    push_midi_pkt(status, (uint8_t)(d1 & 0x7Fu), (uint8_t)(d2 & 0x7Fu));
}

int loom_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted) return 0;
    if (s_clock_external) {
        push_midi_pkt(status, 0u, 0u);
    }
    return 1;
}

void loom_juji_all_notes_off(void) {
    if (s_booted) app_panic();
}

void loom_juji_set_buttons(uint32_t heldMask) {
    held_btn = heldMask;
}

void loom_juji_set_keys(uint32_t heldMask) {
    held_keys = heldMask & 0x07FFFFFFu;
}

void loom_juji_turn_encoder(int role, int32_t steps) {
    if (role >= 0 && role < NE) {
        enc_acc[role] += steps;
    }
}

void loom_juji_set_master(uint32_t level) {
    if (level > 4095u) level = 4095u;
    master = level;
}

void loom_juji_set_play(int on) {
    if (!s_booted) return;
    engine_transport(on ? 1 : 0);
}

void loom_juji_set_clock_external(int on) {
    s_clock_external = on ? 1 : 0;
    if (s_booted) {
        seq.clock = s_clock_external ? SEQ_CLK_RECEIVE : SEQ_CLK_INTERNAL;
    }
}

void loom_juji_select_track(uint32_t channel) {
    if (!s_booted || channel >= (uint32_t)NTRK) return;
    proj.trk_sel = (uint8_t)channel;
    app_frame();
}

int loom_juji_selected_track(void) {
    return s_booted ? (int)proj.trk_sel : 0;
}

int loom_juji_channel_program(uint32_t channel) {
    if (!s_booted || channel >= (uint32_t)NTRK) return 0;
    return (int)proj.trk[channel].par[TP_ENGINE];
}

const uint16_t* loom_juji_screen(void) {
    return fb;
}

uint32_t loom_juji_screen_draws(void) {
    return lcd_changes;
}

uint32_t loom_juji_led_buttons(void) {
    return lit_btn;
}

uint32_t loom_juji_led_keys(void) {
    return lit_keys;
}

int loom_juji_is_playing(void) {
    return s_booted ? (seq.playing ? 1 : 0) : 0;
}

uint32_t loom_juji_bpm(void) {
    return s_booted ? (uint32_t)(proj.tempo_x10 / 10u) : 120u;
}

uint32_t loom_juji_voices_sounding(void) {
    return s_booted ? (uint32_t)eng_voices : 0u;
}

size_t loom_juji_state_max(void) {
    return sizeof(loom_state_blob_t);
}

size_t loom_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(loom_state_blob_t)) return 0u;
    loom_state_blob_t blob;
    memset(&blob, 0, sizeof blob);
    blob.magic[0] = 'L';
    blob.magic[1] = 'M';
    blob.magic[2] = '8';
    blob.magic[3] = 'S';
    blob.version = 1u;
    blob.proj = proj;
    blob.pats = pats;
    blob.sel_trk = proj.trk_sel;
    blob.playing = (uint8_t)(seq.playing ? 1u : 0u);
    blob.clock_ext = (uint8_t)(s_clock_external ? 1u : 0u);
    memcpy(dst, &blob, sizeof blob);
    return sizeof blob;
}

int loom_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(loom_state_blob_t)) return -1;
    loom_state_blob_t blob;
    memcpy(&blob, src, sizeof blob);
    if (blob.magic[0] != 'L' || blob.magic[1] != 'M' ||
        blob.magic[2] != '8' || blob.magic[3] != 'S' ||
        blob.version != 1u) {
        return -1;
    }
    proj = blob.proj;
    pats = blob.pats;
    project_apply();
    if (blob.sel_trk < NTRK) {
        proj.trk_sel = blob.sel_trk;
    }
    s_clock_external = blob.clock_ext ? 1 : 0;
    seq.clock = s_clock_external ? SEQ_CLK_RECEIVE : SEQ_CLK_INTERNAL;
    engine_transport(blob.playing ? 1 : 0);
    app_frame();
    return 0;
}

uint32_t loom_juji_preset_count(void) {
    return (uint32_t)NPRESETS;
}

int loom_juji_preset_info(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) {
    if (index >= (uint32_t)NPRESETS) return 0;
    copy_cstr(nameBuf, nameCap, PRESETS[index].name);
    const uint8_t eng = PRESETS[index].engine;
    copy_cstr(engBuf, engCap, (eng < NENGINE) ? EG_NAME[eng] : "LOOM");
    return 1;
}
