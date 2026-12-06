/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream X0X core. */
#ifndef X0X_HOST
#define X0X_HOST 1
#endif
#ifndef X0X_WEB
#define X0X_WEB 1
#endif
#ifndef X0X_VERSION
#define X0X_VERSION "X0X"
#endif

#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

static void web_audio(const int32_t *blk, uint32_t n);
static void web_said(const uint8_t *p, uint32_t n);

#include "../third_party/fm1_x0x/host/x0x_host.c"

#undef __attribute__

#include "x0x_bridge.h"

#define X0X_RING_FRAMES 4096u
static float s_ring[X0X_RING_FRAMES * 2u];
static uint32_t s_ring_w = 0u;
static uint32_t s_ring_r = 0u;
static int s_booted = 0;
static int s_clock_external = 0;

static void web_audio(const int32_t *blk, uint32_t n) {
    for (uint32_t k = 0u; k < n; ++k) {
        const uint32_t idx = (s_ring_w++ % X0X_RING_FRAMES) * 2u;
        s_ring[idx] = (float)blk[2u * k] / 8388608.0f;
        s_ring[idx + 1u] = (float)blk[2u * k + 1u] / 8388608.0f;
    }
}

static void web_said(const uint8_t *p, uint32_t n) {
    (void)p;
    (void)n;
}

typedef struct {
    char magic[4];
    uint32_t version;
    uint8_t selected_part;
    uint8_t reserved[2];
    uint8_t ppat[NPARTS];
    int32_t obj_len[OBJ_NOBJ];
} x0x_state_hdr_t;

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

static void push_usb_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    const uint32_t cin = (status >= 0xF0u) ? 0x0Fu : (uint32_t)(status >> 4);
    if (mi_w - mi_r < MQ) {
        min_q[mi_w++ % MQ] =
            cin | ((uint32_t)status << 8) | ((uint32_t)(d1 & 0x7Fu) << 16) | ((uint32_t)(d2 & 0x7Fu) << 24);
    }
}

int x0x_juji_booted(void) {
    return s_booted;
}

int x0x_juji_boot(uint32_t seed, int skipSplash) {
    (void)seed;
    (void)skipSplash;

    now_ms = 0u;
    audio_due_ms = 0.0;
    ui_due = 0u;
    last_pat = 0xFFu;
    load_force = 0;
    held_btn = 0u;
    held_keys = 0u;
    memset(enc_acc, 0, sizeof enc_acc);
    master = 3072u;
    lit_btn = 0u;
    lit_keys = 0u;
    dim_keys = 0u;
    mi_w = 0u;
    mi_r = 0u;
    host_moq = 0u;
    s_ring_w = 0u;
    s_ring_r = 0u;
    s_clock_external = 0;
    for (int i = 0; i < OBJ_NOBJ; ++i) {
        store_len[i] = -1;
        store_prev_len[i] = -1;
    }
    store_writes = 0u;

    boot();
    s_booted = 1;
    run_ms(20u);
    return 0;
}

void x0x_juji_configure_host(void) {
    if (!s_booted) return;
    /* Bind X0X parts (909, 808, 303A, 303B, BREAK) sequentially onto 0-based MIDI ch 0..4. */
    for (int p = 0; p < NPARTS; ++p) {
        proj.set.midi_ch[p] = (uint8_t)(p + 1);
    }
    proj.set.out_loud = 0;
    master = 3072u;
    project_apply_io();
    ui.dirty = 0;
    ui_redraw();
    ui_frame();
}

const char* x0x_juji_version(void) {
    return "X0X " X0X_VERSION;
}

void x0x_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, (size_t)frames * sizeof(float));
        memset(right, 0, (size_t)frames * sizeof(float));
        return;
    }
    uint32_t written = 0u;
    while (written < frames) {
        uint32_t safety = 0u;
        while ((s_ring_w - s_ring_r) < 1u && safety < 32u) {
            run_ms(1u);
            ++safety;
        }
        const uint32_t avail = s_ring_w - s_ring_r;
        if (avail == 0u) break;
        const uint32_t rem = frames - written;
        const uint32_t take = (rem < avail) ? rem : avail;
        for (uint32_t k = 0u; k < take; ++k) {
            const uint32_t idx = (s_ring_r++ % X0X_RING_FRAMES) * 2u;
            left[written + k] = s_ring[idx];
            right[written + k] = s_ring[idx + 1u];
        }
        written += take;
    }
    if (written < frames) {
        memset(left + written, 0, (size_t)(frames - written) * sizeof(float));
        memset(right + written, 0, (size_t)(frames - written) * sizeof(float));
    }
}

void x0x_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    const uint8_t type = status & 0xF0u;
    const uint8_t ch = status & 0x0Fu;
    if (type == 0xC0u) {
        if (ch < (uint8_t)NPARTS) {
            const int pat = (int)(d1 % (uint8_t)NPAT);
            if (seq.playing) {
                seq_cue_part(&seq, (int)ch, pat);
            } else {
                seq.ppat[ch] = (uint8_t)pat;
                if (ch == TRK_BRK) {
                    last_pat = seq.ppat[TRK_BRK];
                    engine_brk_loops();
                }
            }
        }
        return;
    }
    push_usb_midi(status, d1, d2);
}

int x0x_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted) return 0;
    if (status == 0xF8u) {
        seq_ext_clock(&seq);
        return 1;
    }
    if (status == 0xFAu) {
        seq_start(&seq);
        return 1;
    }
    if (status == 0xFBu) {
        seq_continue(&seq);
        return 1;
    }
    if (status == 0xFCu) {
        seq_stop(&seq);
        return 1;
    }
    return 0;
}

void x0x_juji_all_notes_off(void) {
    if (!s_booted) return;
    set_keys(0u);
    seq_stop(&seq);
    for (int ch = 0; ch < NPARTS; ++ch) {
        push_usb_midi((uint8_t)(0xB0u | (uint8_t)ch), 120u, 0u);
        push_usb_midi((uint8_t)(0xB0u | (uint8_t)ch), 123u, 0u);
    }
}

void x0x_juji_set_buttons(uint32_t heldMask) {
    if (!s_booted) return;
    held_btn = heldMask;
    ui_input_only();
}

void x0x_juji_set_keys(uint32_t heldMask) {
    if (!s_booted) return;
    set_keys(heldMask);
    ui_input_only();
}

void x0x_juji_turn_encoder(int role, int32_t steps) {
    if (!s_booted || role < 0 || role >= NE || steps == 0) return;
    enc_acc[role] += steps;
    ui_input_only();
}

void x0x_juji_set_master(uint32_t level) {
    if (!s_booted) return;
    master = (level >= 1023u) ? 4096u : (level << 2);
}

void x0x_juji_set_play(int on) {
    if (!s_booted) return;
    if (on != 0) {
        seq.req_stop = 0;
        if (!seq.playing) seq_start(&seq);
    } else {
        if (seq.playing || seq.req_start) seq_stop(&seq);
    }
}

void x0x_juji_set_clock_external(int on) {
    s_clock_external = (on != 0) ? 1 : 0;
    if (!s_clock_external) {
        seq.ext = 0u;
    }
}

void x0x_juji_select_track(uint32_t channel) {
    if (!s_booted || channel >= (uint32_t)NPARTS) return;
    ui.part = (uint8_t)channel;
    if (ui.view == V_GEN && channel != PART_303A && channel != PART_303B) {
        ui.view = V_PART;
    }
    ui.outline_ok = 0u;
    ui_redraw();
    ui_frame();
}

static void apply_sound_slice(int target, int voice) {
    const int np = engine_nparams(target, voice);
    for (int i = 0; i < np; ++i) {
        engine_set(target, voice, i, proj.sound.v[target][voice][i]);
    }
}

void x0x_juji_reset_channel_default(uint32_t channel) {
    if (!s_booted || channel >= (uint32_t)NPARTS) return;
    sound_t defSound;
    engine_sound_defaults(&defSound);
    const int tgt = (channel == PART_909) ? T_909
                  : (channel == PART_808) ? T_808
                  : (channel == PART_BRK) ? T_BRK
                  : T_303;
    if (tgt == T_303) {
        const int b = (channel == PART_303B) ? 1 : 0;
        memcpy(proj.sound.v[T_303][b], defSound.v[T_303][b], sizeof proj.sound.v[T_303][b]);
        apply_sound_slice(T_303, b);
    } else if (tgt == T_BRK) {
        memcpy(proj.sound.v[T_BRK][0], defSound.v[T_BRK][0], sizeof proj.sound.v[T_BRK][0]);
        apply_sound_slice(T_BRK, 0);
    } else {
        memcpy(proj.sound.v[tgt], defSound.v[tgt], sizeof proj.sound.v[tgt]);
        const int nv = engine_nvoices(tgt);
        for (int v = 0; v < nv; ++v) {
            apply_sound_slice(tgt, v);
        }
    }
    memcpy(proj.sound.v[T_MIX][channel], defSound.v[T_MIX][channel], sizeof proj.sound.v[T_MIX][channel]);
    apply_sound_slice(T_MIX, (int)channel);
    if (seq.playing) {
        seq_cue_part(&seq, (int)channel, 0);
    } else {
        seq.pcue[channel] = 0xFFu;
        seq.ppat[channel] = 0u;
        if (channel == TRK_BRK) {
            last_pat = 0u;
            engine_brk_loops();
        }
    }
    if (ui.part == (uint8_t)channel) {
        ui_redraw();
        ui_frame();
    }
}

int x0x_juji_selected_track(void) {
    return s_booted ? (int)ui.part : 0;
}

int x0x_juji_channel_program(uint32_t channel) {
    if (!s_booted || channel >= (uint32_t)NPARTS) return -1;
    const int queued = seq_cue_of(&seq, (int)channel);
    return (queued >= 0) ? queued : (int)seq.ppat[channel];
}

const uint16_t* x0x_juji_screen(void) {
    return fb;
}

uint32_t x0x_juji_screen_draws(void) {
    return blits;
}

uint32_t x0x_juji_led_buttons(void) {
    return lit_btn;
}

uint32_t x0x_juji_led_keys(void) {
    return lit_keys;
}

int x0x_juji_is_playing(void) {
    if (!s_booted) return 0;
    if (seq.req_start) return 1;
    if (seq.req_stop) return 0;
    return seq.playing ? 1 : 0;
}

uint32_t x0x_juji_bpm(void) {
    if (!s_booted) return 125u;
    const float t = seq_tempo(&seq);
    return (t >= 30.0f && t <= 300.0f) ? (uint32_t)(t + 0.5f) : 125u;
}

uint32_t x0x_juji_voices_sounding(void) {
    if (!s_booted) return 0u;
    uint32_t active = 0u;
    for (int p = 0; p < NPARTS; ++p) {
        if (eng_peak[p] > 16u) {
            ++active;
        }
    }
    return active;
}

size_t x0x_juji_state_max(void) {
    return sizeof(x0x_state_hdr_t) + (size_t)OBJ_NOBJ * (size_t)PLAT_STORE_MAX;
}

size_t x0x_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(x0x_state_hdr_t)) return 0u;
    cc_in_drain();
    if (project_save() != 0) {
        /* Proceed with currently stored objects + settings/sound if stream exceeds budget. */
    }
    x0x_state_hdr_t hdr;
    memset(&hdr, 0, sizeof hdr);
    hdr.magic[0] = 'X';
    hdr.magic[1] = '0';
    hdr.magic[2] = 'X';
    hdr.magic[3] = '1';
    hdr.version = 1u;
    hdr.selected_part = (ui.part < NPARTS) ? ui.part : 0u;
    for (int p = 0; p < NPARTS; ++p) {
        hdr.ppat[p] = (seq.ppat[p] < NPAT) ? seq.ppat[p] : 0u;
    }

    size_t needed = sizeof(hdr);
    for (int o = 0; o < OBJ_NOBJ; ++o) {
        const int n = store_len[o];
        hdr.obj_len[o] = (n >= 0 && (uint32_t)n <= PLAT_STORE_MAX) ? (int32_t)n : -1;
        if (hdr.obj_len[o] > 0) {
            needed += (size_t)hdr.obj_len[o];
        }
    }
    if (needed > cap) return 0u;

    memcpy(dst, &hdr, sizeof hdr);
    size_t off = sizeof(hdr);
    for (int o = 0; o < OBJ_NOBJ; ++o) {
        if (hdr.obj_len[o] > 0) {
            memcpy(dst + off, store[o], (size_t)hdr.obj_len[o]);
            off += (size_t)hdr.obj_len[o];
        }
    }
    return off;
}

int x0x_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(x0x_state_hdr_t)) return -1;
    x0x_state_hdr_t hdr;
    memcpy(&hdr, src, sizeof hdr);
    if (memcmp(hdr.magic, "X0X1", 4) != 0 || hdr.version != 1u) {
        return -1;
    }
    size_t expected = sizeof(hdr);
    for (int o = 0; o < OBJ_NOBJ; ++o) {
        const int32_t n = hdr.obj_len[o];
        if (n < -1 || n > (int32_t)PLAT_STORE_MAX) {
            return -1;
        }
        if (n > 0) {
            expected += (size_t)n;
        }
    }
    if (expected > len) {
        return -1;
    }

    size_t off = sizeof(hdr);
    for (int o = 0; o < OBJ_NOBJ; ++o) {
        store_prev_len[o] = -1;
        if (hdr.obj_len[o] >= 0) {
            if (hdr.obj_len[o] > 0) {
                memcpy(store[o], src + off, (size_t)hdr.obj_len[o]);
                off += (size_t)hdr.obj_len[o];
            }
            store_len[o] = hdr.obj_len[o];
        } else {
            store_len[o] = -1;
        }
    }
    seq_stop(&seq);
    app_restored();
    ui.part = (hdr.selected_part < NPARTS) ? hdr.selected_part : 0u;
    seq.chain_a = 0u;
    seq.chain_b = 0u;
    seq.song_on = 0u;
    seq.song_rec = 0u;
    seq.mute = 0u;
    seq.vmute = 0u;
    for (int t = 0; t < NTRACKS; ++t) {
        seq.pcue[t] = 0xFFu;
    }
    for (int p = 0; p < NPARTS; ++p) {
        seq.ppat[p] = (hdr.ppat[p] < NPAT) ? hdr.ppat[p] : 0u;
    }
    last_pat = seq.ppat[TRK_BRK];
    engine_brk_loops();
    ui_redraw();
    ui_frame();
    return 0;
}

uint32_t x0x_juji_preset_count(void) {
    return (uint32_t)NPAT;
}

int x0x_juji_preset_info(
    uint32_t index,
    char* nameBuf,
    size_t nameCap,
    char* engineBuf,
    size_t engineCap) {
    if (index >= (uint32_t)NPAT) return 0;
    char tmp[16];
    snprintf(tmp, sizeof tmp, "Pattern %02u", (unsigned)(index + 1u));
    copy_cstr(nameBuf, nameCap, tmp);
    copy_cstr(engineBuf, engineCap, "X0X Pattern");
    return 1;
}
