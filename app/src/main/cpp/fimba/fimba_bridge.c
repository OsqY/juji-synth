/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream FiMba-1 core. */
#ifndef OM_HOST
#define OM_HOST 1
#endif
#ifndef OM_WEB
#define OM_WEB 1
#endif
#ifndef OM_VERSION
#define OM_VERSION "0.7.0"
#endif

/* Prefix every non-fimba_* external symbol emitted by kalimba.c / kalimba_host.c / app / plat
 * so libfimba_core.a exports exclusively `fimba_*` symbols with zero collision risk. */
#define KM_NOTE_NAME       fimba_internal_KM_NOTE_NAME
#define km_param_info      fimba_internal_km_param_info
#define km_param_text      fimba_internal_km_param_text
#define km_material        fimba_internal_km_material
#define km_body_hole       fimba_internal_km_body_hole
#define km_scale_len       fimba_internal_km_scale_len
#define km_degree_cents    fimba_internal_km_degree_cents
#define km_white_cents     fimba_internal_km_white_cents
#define km_keyboard_cents  fimba_internal_km_keyboard_cents
#define km_chord_cents     fimba_internal_km_chord_cents
#define km_chord_name      fimba_internal_km_chord_name
#define km_white_pos       fimba_internal_km_white_pos
#define km_just_cents      fimba_internal_km_just_cents
#define km_tonic_cents     fimba_internal_km_tonic_cents
#define km_init            fimba_internal_km_init
#define km_set             fimba_internal_km_set
#define km_pluck           fimba_internal_km_pluck
#define km_damp            fimba_internal_km_damp
#define km_damp_all        fimba_internal_km_damp_all
#define km_sustain         fimba_internal_km_sustain
#define km_hole            fimba_internal_km_hole
#define km_bend            fimba_internal_km_bend
#define km_freeze          fimba_internal_km_freeze
#define km_panic           fimba_internal_km_panic
#define km_pattern         fimba_internal_km_pattern
#define km_pool            fimba_internal_km_pool
#define km_clock           fimba_internal_km_clock
#define km_render          fimba_internal_km_render
#define km_voice_level     fimba_internal_km_voice_level
#define km_voice_cents     fimba_internal_km_voice_cents
#define km_frozen          fimba_internal_km_frozen
#define km_grains_on       fimba_internal_km_grains_on
#define km_hole_open       fimba_internal_km_hole_open
#define km_buzz_level      fimba_internal_km_buzz_level
#define km_dropped         fimba_internal_km_dropped
#define km_out_level       fimba_internal_km_out_level
#define km_pat_on          fimba_internal_km_pat_on
#define km_pat_pulse       fimba_internal_km_pat_pulse
#define km_ext             fimba_internal_km_ext

#define plat_ms            fimba_internal_plat_ms
#define plat_buttons       fimba_internal_plat_buttons
#define plat_keys          fimba_internal_plat_keys
#define plat_enc           fimba_internal_plat_enc
#define plat_master        fimba_internal_plat_master
#define plat_leds          fimba_internal_plat_leds
#define plat_midi_in       fimba_internal_plat_midi_in
#define plat_midi_out      fimba_internal_plat_midi_out
#define plat_store_load    fimba_internal_plat_store_load
#define plat_store_save    fimba_internal_plat_store_save
#define plat_cpu_pct       fimba_internal_plat_cpu_pct
#define plat_xruns         fimba_internal_plat_xruns

#define proj               fimba_internal_proj
#define project_defaults   fimba_internal_project_defaults
#define project_load       fimba_internal_project_load
#define project_save       fimba_internal_project_save
#define project_apply      fimba_internal_project_apply
#define ui_init            fimba_internal_ui_init
#define ui_frame           fimba_internal_ui_frame
#define ui_input_only      fimba_internal_ui_input_only
#define ui_dirty           fimba_internal_ui_dirty
#define ui_say             fimba_internal_ui_say

#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

static void web_audio(const int32_t *blk, uint32_t n);
static void web_said(const uint8_t *p, uint32_t n);

#include "../third_party/fm1_fimba/firmware/src/dsp/kalimba.c"
#include "../third_party/fm1_fimba/host/kalimba_host.c"

#undef __attribute__

#include "fimba_bridge.h"

#define FIMBA_RING_FRAMES 4096u
static float s_ring[FIMBA_RING_FRAMES * 2u];
static uint32_t s_ring_w = 0u;
static uint32_t s_ring_r = 0u;
static int s_booted = 0;
static int s_clock_external = 0;

static void web_audio(const int32_t *blk, uint32_t n) {
    for (uint32_t k = 0u; k < n; ++k) {
        const uint32_t idx = (s_ring_w++ % FIMBA_RING_FRAMES) * 2u;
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
    project_t proj;
    uint8_t view;
    uint8_t frozen;
    uint8_t pat_on;
    uint8_t reserved;
} fimba_state_blob_t;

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

int fimba_juji_booted(void) {
    return s_booted;
}

int fimba_juji_boot(uint32_t seed, int skipSplash) {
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
    dim_keys = 0u;
    mi_w = 0u;
    mi_r = 0u;
    s_ring_w = 0u;
    s_ring_r = 0u;
    s_clock_external = 0;
    for (int i = 0; i < OBJ_NOBJ; ++i) {
        store_len[i] = -1;
    }
    store_writes = 0u;

    boot();
    s_booted = 1;
    /* Advance slightly past boot splash / initial redraw so screen() is populated at rest. */
    run_ms(20u);
    return 0;
}

void fimba_juji_configure_host(void) {
    if (!s_booted) return;
    proj.par[P_MIDICH] = 0;       /* Omni channel so DAW track MIDI always plays cleanly */
    proj.par[P_THEME] = THEME_DARK;
    master = 3072u;
    project_apply();
    ui.dirty = 0;
    ui.sig[0] ^= 1u;
    ui_frame();
}

const char* fimba_juji_version(void) {
    return "FiMba-1 " OM_VERSION;
}

void fimba_juji_render(float* left, float* right, uint32_t frames) {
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
            const uint32_t idx = (s_ring_r++ % FIMBA_RING_FRAMES) * 2u;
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

void fimba_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    const uint32_t cin = (status >= 0xF0u) ? 0x0Fu : (uint32_t)(status >> 4);
    if (mi_w - mi_r < MQ) {
        min_q[mi_w++ % MQ] =
            cin | ((uint32_t)status << 8) | ((uint32_t)(d1 & 0x7Fu) << 16) | ((uint32_t)(d2 & 0x7Fu) << 24);
    }
    midi_in();
}

int fimba_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted) return 0;
    if (status == 0xF8u) {
        km_clock(KM_CLK_TICK);
        return 1;
    }
    if (status == 0xFAu) {
        if (s_clock_external && !ui.pat_on) {
            pattern(1);
        }
        km_clock(KM_CLK_START);
        return 1;
    }
    if (status == 0xFBu) {
        km_clock(KM_CLK_CONTINUE);
        return 1;
    }
    if (status == 0xFCu) {
        km_clock(KM_CLK_STOP);
        if (s_clock_external && ui.pat_on) {
            pattern(0);
        }
        return 1;
    }
    return 0;
}

void fimba_juji_all_notes_off(void) {
    if (!s_booted) return;
    held_keys = 0u;
    ui.midi_held = 0u;
    if (ui.pat_on) {
        pattern(0);
    }
    km_panic();
}

void fimba_juji_set_buttons(uint32_t heldMask) {
    if (!s_booted) return;
    held_btn = heldMask;
    ui_input_only();
}

void fimba_juji_set_keys(uint32_t heldMask) {
    if (!s_booted) return;
    held_keys = heldMask;
    ui_input_only();
}

void fimba_juji_turn_encoder(int role, int32_t steps) {
    if (!s_booted || role < 0 || role >= NE || steps == 0) return;
    enc_acc[role] += steps;
    ui_input_only();
}

void fimba_juji_set_master(uint32_t level) {
    if (!s_booted) return;
    master = (level >= 1023u) ? 4096u : (level << 2);
}

void fimba_juji_set_play(int on) {
    if (!s_booted) return;
    const int want = (on != 0) ? 1 : 0;
    if (ui.pat_on != want) {
        pattern(want);
    }
}

void fimba_juji_set_clock_external(int on) {
    s_clock_external = (on != 0) ? 1 : 0;
}

void fimba_juji_reset_channel_default(uint32_t channel) {
    if (!s_booted || channel != 0u) return;
    if (ui.pat_on) {
        pattern(0);
    }
    km_panic();
    ui.frozen = 0u;
    km_freeze(0);
    project_defaults();
    proj.par[P_MIDICH] = 0;
    proj.par[P_THEME] = THEME_DARK;
    project_apply();
    ui.dirty = 0;
    ui.sig[0] ^= 1u;
    ui_frame();
}

int fimba_juji_channel_program(uint32_t channel) {
    if (!s_booted || channel != 0u) return -1;
    return (int)proj.par[P_MATERIAL];
}

const uint16_t* fimba_juji_screen(void) {
    return fb;
}

uint32_t fimba_juji_screen_draws(void) {
    return blits;
}

uint32_t fimba_juji_led_buttons(void) {
    return lit_btn;
}

uint32_t fimba_juji_led_keys(void) {
    return lit_keys;
}

int fimba_juji_is_playing(void) {
    return (s_booted && ui.pat_on) ? 1 : 0;
}

uint32_t fimba_juji_bpm(void) {
    const int v = s_booted ? proj.par[P_PTEMPO] : 96;
    return (v >= 40) ? (uint32_t)v : 96u;
}

uint32_t fimba_juji_voices_sounding(void) {
    if (!s_booted) return 0u;
    uint32_t count = 0u;
    for (int i = 0; i < KM_NVOICE; ++i) {
        if (km_voice_level[i] > 1e-4f) {
            ++count;
        }
    }
    return count;
}

size_t fimba_juji_state_max(void) {
    return sizeof(fimba_state_blob_t);
}

size_t fimba_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(fimba_state_blob_t)) return 0u;
    fimba_state_blob_t blob;
    memset(&blob, 0, sizeof blob);
    blob.magic[0] = 'F';
    blob.magic[1] = 'M';
    blob.magic[2] = 'B';
    blob.magic[3] = '1';
    blob.version = 1u;
    blob.proj = proj;
    blob.view = ui.view;
    blob.frozen = ui.frozen;
    blob.pat_on = ui.pat_on;
    memcpy(dst, &blob, sizeof blob);
    return sizeof blob;
}

int fimba_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(fimba_state_blob_t)) return -1;
    fimba_state_blob_t blob;
    memcpy(&blob, src, sizeof blob);
    if (memcmp(blob.magic, "FMB1", 4) != 0 || blob.version != 1u) {
        return -1;
    }
    project_t savedProj = proj;
    proj = blob.proj;
    if (!project_valid((int)sizeof(project_t))) {
        proj = savedProj;
        return -1;
    }
    project_save();
    project_apply();
    ui.view = (blob.view < NVIEWS) ? blob.view : 0u;
    ui.frozen = (blob.frozen != 0u) ? 1u : 0u;
    km_freeze(ui.frozen);
    const uint8_t wantPat = (blob.pat_on != 0u) ? 1u : 0u;
    if (wantPat != 0u) {
        pattern(1);
    } else {
        ui.pat_on = 0u;
        km_pattern(0);
    }
    ui.dirty = 0;
    ui.sig[0] ^= 1u;
    ui_frame();
    return 0;
}

uint32_t fimba_juji_preset_count(void) {
    return (uint32_t)MAT_N;
}

int fimba_juji_preset_info(
    uint32_t index,
    char* nameBuf,
    size_t nameCap,
    char* engineBuf,
    size_t engineCap) {
    if (index >= (uint32_t)MAT_N) return 0;
    copy_cstr(nameBuf, nameCap, km_material((int)index)->name);
    copy_cstr(engineBuf, engineCap, "Modal Kalimba");
    return 1;
}
