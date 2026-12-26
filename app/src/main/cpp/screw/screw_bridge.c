/* Juji DAW isolation & bridge wrapper around vendored MIT SCREW-1 (fm1-screw) core.
 * All internal symbols are static or prefixed `screw_internal_*` so libscrew_core.a
 * exports exclusively `screw_juji_*`. */
#include <stddef.h>
#include <stdint.h>
#include <string.h>

#define PLAT_HOST 1
/* Keep SCREW_HOST_LARGE_BUF undefined so g_user[2] stays small (~264 KB instead of 42 MB .bss).
 * Full 8-minute user songs are owned by Fm1ModuleHost and swapped via O(1) pointer handoff. */

/* Prefix internal global symbols so only screw_juji_* are exported */
#define plat_ms                  screw_internal_plat_ms
#define plat_buttons             screw_internal_plat_buttons
#define plat_keys                screw_internal_plat_keys
#define plat_enc                 screw_internal_plat_enc
#define plat_master              screw_internal_plat_master
#define plat_leds                screw_internal_plat_leds
#define plat_play_red            screw_internal_plat_play_red
#define plat_lcd_fb              screw_internal_plat_lcd_fb
#define plat_lcd_commit          screw_internal_plat_lcd_commit

#define screw_sin_q15            screw_internal_sin_q15
#define screw_semi_ratio_q16     screw_internal_semi_ratio_q16
#define screw_midi_phase_inc_q16 screw_internal_midi_phase_inc_q16

#define screw_samples_init          screw_internal_samples_init
#define screw_samples_load_factory  screw_internal_samples_load_factory
#define screw_samples_select_bank   screw_internal_samples_select_bank
#define screw_samples_load_user_pcm screw_internal_samples_load_user_pcm
#define screw_samples_active_pcm    screw_internal_samples_active_pcm
#define screw_samples_active_len    screw_internal_samples_active_len
#define screw_samples_active_peaks  screw_internal_samples_active_peaks
#define screw_samples_bank_name     screw_internal_samples_bank_name
#define screw_samples_bank_loaded   screw_internal_samples_bank_loaded
#define screw_samples_bank_len      screw_internal_samples_bank_len

#define screw_dsp_init            screw_internal_dsp_init
#define screw_dsp_auto_slice      screw_internal_dsp_auto_slice
#define screw_dsp_auto_slice_ex   screw_internal_dsp_auto_slice_ex
#define screw_dsp_start_song      screw_internal_dsp_start_song
#define screw_dsp_trigger_slice   screw_internal_dsp_trigger_slice
#define screw_dsp_trigger_slice_pitched screw_internal_dsp_trigger_slice_pitched
#define screw_dsp_trigger_drum    screw_internal_dsp_trigger_drum
#define screw_dsp_stop_sample     screw_internal_dsp_stop_sample
#define screw_dsp_all_off         screw_internal_dsp_all_off
#define screw_dsp_render_stereo   screw_internal_dsp_render_stereo
#define screw_dsp_voices_sounding screw_internal_dsp_voices_sounding

#define screw_seq_init            screw_internal_seq_init
#define screw_seq_update_tempo    screw_internal_seq_update_tempo
#define screw_seq_effective_bpm   screw_internal_seq_effective_bpm
#define screw_seq_set_play        screw_internal_seq_set_play
#define screw_seq_trigger_step    screw_internal_seq_trigger_step
#define screw_seq_advance_samples screw_internal_seq_advance_samples
#define screw_seq_midi_clock      screw_internal_seq_midi_clock
#define screw_seq_pattern_name    screw_internal_seq_pattern_name

#define screw_ui_draw             screw_internal_ui_draw

#define screw_init                screw_internal_init
#define screw_step_ms             screw_internal_step_ms
#define screw_render_stereo_i16   screw_internal_render_stereo_i16
#define screw_midi_in             screw_internal_midi_in
#define screw_all_notes_off       screw_internal_all_notes_off
#define screw_set_play            screw_internal_set_play
#define screw_set_clock_external  screw_internal_set_clock_external
#define screw_set_master          screw_internal_set_master
#define screw_select_pattern      screw_internal_select_pattern
#define screw_select_bank         screw_internal_select_bank
#define screw_set_screen          screw_internal_set_screen
#define screw_load_user_sample    screw_internal_load_user_sample
#define screw_is_playing          screw_internal_is_playing
#define screw_is_song_mode        screw_internal_is_song_mode
#define screw_is_melody_mode      screw_internal_is_melody_mode
#define screw_is_sample_muted     screw_internal_is_sample_muted
#define screw_is_drum_muted       screw_internal_is_drum_muted
#define screw_slice_mode          screw_internal_slice_mode
#define screw_bpm                 screw_internal_bpm
#define screw_voices_sounding     screw_internal_voices_sounding
#define screw_screen_draws        screw_internal_screen_draws
#define screw_current_pattern     screw_internal_current_pattern
#define screw_current_bank        screw_internal_current_bank
#define screw_current_screw_pct   screw_internal_current_screw_pct
#define screw_brake_velocity_q15  screw_internal_brake_velocity_q15
#define screw_preset_count        screw_internal_preset_count
#define screw_preset_info         screw_internal_preset_info
#define screw_state_max           screw_internal_state_max
#define screw_state_save          screw_internal_state_save
#define screw_state_load          screw_internal_state_load

#include "../third_party/fm1_screw/core/screw_samples.c"
#include "../third_party/fm1_screw/core/screw_dsp.c"
#include "../third_party/fm1_screw/core/screw_seq.c"
#include "../third_party/fm1_screw/core/screw_ui.c"
#include "../third_party/fm1_screw/core/screw_app.c"

#include "screw_bridge.h"

static int      s_booted = 0;
static uint32_t s_ms = 0u;
static uint32_t s_ms_acc = 0u;
static uint32_t s_buttons = 0u;
static uint32_t s_keys = 0u;
static int32_t  s_enc[NE];
static uint32_t s_master = 3600u;
static uint32_t s_led_buttons = 0u;
static uint32_t s_led_keys = 0u;
static int      s_play_red = 0;
static uint16_t s_fb[LCD_W * LCD_H];
static uint32_t s_commits = 0u;

typedef struct {
    const int16_t* pcm;
    uint32_t len;
    uint8_t peaks[SCREW_PEAK_BINS];
    char name[SCREW_NAME_LEN];
    uint8_t loaded;
} screw_ext_slot_t;

static screw_ext_slot_t s_ext_user[SCREW_NUM_USER_SLOTS];
static screw_ext_slot_t s_staged_user;
static uint32_t s_staged_slot = 0u;
static int s_staged_ready = 0;

/* Juji button order (Fm1NativeBridge.BTN_*): FX SCL ENV LFO EDIT GLO HOME SAVE ARP SEQ PLAY REC OCTDN OCTUP
 * fm1-base / screw order (plat.h):          FX SEL ENV LFO EDIT GLO HOME SAVE ARP SEQ PLAY REC OCTDN OCTUP
 * Exact 1:1 match! */
uint32_t plat_ms(void) { return s_ms; }
uint32_t plat_buttons(void) { return s_buttons; }
uint32_t plat_keys(void) { return s_keys; }
int32_t plat_enc(int role) {
    if (role < 0 || role >= NE) return 0;
    int32_t v = s_enc[role];
    s_enc[role] = 0;
    return v;
}
uint32_t plat_master(void) { return s_master; }
void plat_leds(uint32_t buttons, uint32_t keys) {
    s_led_buttons = buttons;
    s_led_keys = keys;
}
void plat_play_red(int red) { s_play_red = red; }
uint16_t* plat_lcd_fb(void) { return s_fb; }
void plat_lcd_commit(void) { s_commits++; }

int screw_juji_booted(void) { return s_booted; }

int screw_juji_boot(uint32_t seed, int skipSplash) {
    int i;
    (void)skipSplash;
    s_ms = 0u;
    s_ms_acc = 0u;
    s_buttons = 0u;
    s_keys = 0u;
    for (i = 0; i < NE; i++) s_enc[i] = 0;
    s_led_buttons = 0u;
    s_led_keys = 0u;
    s_play_red = 0;
    s_commits = 0u;
    memset(s_ext_user, 0, sizeof s_ext_user);
    memset(&s_staged_user, 0, sizeof s_staged_user);
    s_staged_slot = 0u;
    s_staged_ready = 0;
    screw_init(seed);
    s_booted = 1;
    return 1;
}

void screw_juji_configure_host(void) {}

const char* screw_juji_version(void) { return "SCREW-1 0.1.0"; }

static void screw_sync_active_ext_user(void) {
    if (g_current_bank >= (int)SCREW_NUM_FACTORY_BANKS) {
        int sl = g_current_bank - (int)SCREW_NUM_FACTORY_BANKS;
        if (sl >= 0 && sl < (int)SCREW_NUM_USER_SLOTS &&
            s_ext_user[sl].loaded && s_ext_user[sl].pcm != NULL) {
            g_active_pcm = s_ext_user[sl].pcm;
            g_active_len = s_ext_user[sl].len;
            g_active_peaks = s_ext_user[sl].peaks;
        }
    }
}

void screw_juji_render(float* left, float* right, uint32_t frames) {
    if (!s_booted || !left || !right || frames == 0u) return;

    screw_sync_active_ext_user();

    int16_t buf_l[64];
    int16_t buf_r[64];
    uint32_t done = 0u;
    const float inv = 1.0f / 32768.0f;

    while (done < frames) {
        uint32_t n = frames - done;
        if (n > 64u) n = 64u;

        /* Advance simulated 1 ms ticks roughly matching 44100 Hz */
        s_ms_acc += n;
        while (s_ms_acc >= 44u) {
            s_ms_acc -= 44u;
            s_ms++;
            screw_step_ms();
        }

        screw_sync_active_ext_user();
        screw_render_stereo_i16(buf_l, buf_r, n);
        for (uint32_t i = 0u; i < n; i++) {
            left[done + i]  = (float)buf_l[i] * inv;
            right[done + i] = (float)buf_r[i] * inv;
        }
        done += n;
    }
}

void screw_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    screw_midi_in(status, d1, d2);
    screw_sync_active_ext_user();
}

int screw_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return 0;
    screw_midi_in(status, d1, d2);
    screw_sync_active_ext_user();
    return 1;
}

void screw_juji_all_notes_off(void) {
    if (!s_booted) return;
    screw_all_notes_off();
}

void screw_juji_set_buttons(uint32_t heldMask) { s_buttons = heldMask; }
void screw_juji_set_keys(uint32_t heldMask) { s_keys = heldMask; }

void screw_juji_turn_encoder(int role, int32_t steps) {
    if (role >= 0 && role < NE) s_enc[role] += steps;
}

void screw_juji_set_master(uint32_t level) {
    uint32_t lvl = (level > 127u) ? (level >> 5) : level;
    s_master = level;
    if (s_booted) screw_set_master(lvl > 127u ? 127u : lvl);
}

void screw_juji_set_play(int on) {
    if (s_booted) screw_set_play(on);
}

void screw_juji_set_clock_external(int on) {
    if (s_booted) screw_set_clock_external(on);
}

int screw_juji_channel_program(uint32_t channel) {
    (void)channel;
    return s_booted ? screw_current_pattern() : 0;
}

uint32_t screw_juji_preset_count(void) {
    return screw_preset_count();
}

int screw_juji_preset_info(
    uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) {
    return screw_preset_info(index, nameBuf, nameCap, engBuf, engCap) == 0 ? 1 : 0;
}

const uint16_t* screw_juji_screen(void) { return s_fb; }
uint32_t screw_juji_screen_draws(void) { return s_commits; }
uint32_t screw_juji_led_buttons(void) {
    uint32_t out = s_led_buttons;
    if (s_play_red) out |= (1u << B_REC);
    return out;
}
uint32_t screw_juji_led_keys(void) { return s_led_keys; }
int screw_juji_is_playing(void) { return s_booted ? screw_is_playing() : 0; }
uint32_t screw_juji_bpm(void) { return s_booted ? screw_bpm() : 86u; }
uint32_t screw_juji_voices_sounding(void) { return s_booted ? screw_voices_sounding() : 0u; }

size_t screw_juji_state_max(void) { return screw_state_max(); }
size_t screw_juji_state_save(uint8_t* dst, size_t cap) {
    return s_booted ? screw_state_save(dst, cap) : 0u;
}
int screw_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted) return -1;
    int rc = screw_state_load(src, len);
    if (rc == 0) {
        screw_sync_active_ext_user();
    }
    return rc;
}

int screw_juji_load_user_sample(
    uint32_t slot,
    const int16_t* pcm,
    uint32_t frames,
    uint32_t sampleRate,
    const char* name) {
    if (!s_booted) return -1;
    return screw_load_user_sample(slot, pcm, frames, sampleRate, name);
}

int screw_juji_prepare_user_sample(
    uint32_t slot,
    const int16_t* pcm,
    uint32_t frames,
    uint32_t sampleRate,
    const char* name) {
    if (slot >= SCREW_NUM_USER_SLOTS || pcm == NULL || frames == 0u ||
        frames > 10584000u || sampleRate != SCREW_SAMPLE_SR) {
        return -1;
    }
    memset(&s_staged_user, 0, sizeof s_staged_user);
    s_staged_user.pcm = pcm;
    s_staged_user.len = frames;
    s_staged_user.loaded = 1u;
    compute_peaks_buf(pcm, frames, s_staged_user.peaks);
    copy_name(s_staged_user.name, name ? name : ((slot == 0u) ? "USER 1" : "USER 2"));
    s_staged_slot = slot;
    s_staged_ready = 1;
    return 0;
}

int screw_juji_commit_user_sample(void) {
    if (!s_booted || !s_staged_ready || s_staged_slot >= SCREW_NUM_USER_SLOTS) {
        return -1;
    }
    const uint32_t slot = s_staged_slot;
    s_ext_user[slot] = s_staged_user;
    s_staged_ready = 0;

    g_user[slot].loaded = 1u;
    g_user[slot].len = s_ext_user[slot].len;
    memcpy(g_user[slot].peaks, s_ext_user[slot].peaks, sizeof g_user[slot].peaks);
    copy_name(g_user[slot].name, s_ext_user[slot].name);

    g_active_pcm = s_ext_user[slot].pcm;
    g_active_len = s_ext_user[slot].len;
    g_active_peaks = s_ext_user[slot].peaks;
    g_current_bank = (int)SCREW_NUM_FACTORY_BANKS + (int)slot;
    g_app.cur_bank = g_current_bank;

    screw_dsp_all_off(&g_app.dsp);
    screw_dsp_auto_slice(&g_app.dsp, g_active_len);
    g_app.dsp.song_mode = (g_active_len > SCREW_SAMPLE_SR * 10u) ? 1u : 0u;
    if (g_app.dsp.song_mode) {
        g_app.dsp.melody_mode = 0u;
    }
    g_app.dirty_ui = 1u;
    return 0;
}
