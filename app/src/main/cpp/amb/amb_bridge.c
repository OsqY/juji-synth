/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream AMB-1 core. */
#ifndef OM_HOST
#define OM_HOST 1
#endif
#ifndef OM_WEB
#define OM_WEB 1
#endif
#ifndef APP_VERSION
#define APP_VERSION "AMB-1"
#endif

/* Prefix every non-amb_* external symbol emitted by amb.c / app.c / project.c / ui.c / plat_host.c
 * so libamb_core.a exports exclusively `amb_juji_*` symbols with zero collision risk. */
#define EN_MODE_NAME      amb_internal_EN_MODE_NAME
#define EN_MODE_POOL      amb_internal_EN_MODE_POOL
#define EN_NOTE_NAME      amb_internal_EN_NOTE_NAME
#define EN_LOOP_LEN       amb_internal_EN_LOOP_LEN
#define EN_DRUM_N         amb_internal_EN_DRUM_N
#define en_param_info     amb_internal_en_param_info
#define en_param_text     amb_internal_en_param_text
#define en_init           amb_internal_en_init
#define en_set            amb_internal_en_set
#define en_pool           amb_internal_en_pool
#define en_play           amb_internal_en_play
#define en_next           amb_internal_en_next
#define en_freeze         amb_internal_en_freeze
#define en_seed           amb_internal_en_seed
#define en_panic          amb_internal_en_panic
#define en_regrow         amb_internal_en_regrow
#define en_clock          amb_internal_en_clock
#define en_render         amb_internal_en_render
#define en_note_on        amb_internal_en_note_on
#define en_note_off       amb_internal_en_note_off
#define en_cc             amb_internal_en_cc
#define en_pb             amb_internal_en_pb
#define en_midi_in        amb_internal_en_midi_in
#define en_playing        amb_internal_en_playing
#define en_frozen         amb_internal_en_frozen
#define en_voices         amb_internal_en_voices
#define en_chord_root     amb_internal_en_chord_root
#define en_chord_mask     amb_internal_en_chord_mask
#define en_pad_level      amb_internal_en_pad_level
#define en_bell_level     amb_internal_en_bell_level
#define en_bass_level     amb_internal_en_bass_level
#define en_pulse_level    amb_internal_en_pulse_level
#define en_loop_note      amb_internal_en_loop_note
#define en_loop_pos       amb_internal_en_loop_pos
#define en_drum_pos       amb_internal_en_drum_pos
#define en_arc_pos        amb_internal_en_arc_pos

#define plat_ms           amb_internal_plat_ms
#define plat_buttons      amb_internal_plat_buttons
#define plat_keys         amb_internal_plat_keys
#define plat_enc          amb_internal_plat_enc
#define plat_master       amb_internal_plat_master
#define plat_leds         amb_internal_plat_leds
#define plat_lights       amb_internal_plat_lights
#define plat_lights_mid   amb_internal_plat_lights_mid
#define plat_glow         amb_internal_plat_glow
#define plat_play_red     amb_internal_plat_play_red
#define plat_dim_ns       amb_internal_plat_dim_ns
#define plat_headphones   amb_internal_plat_headphones
#define plat_battery      amb_internal_plat_battery
#define plat_battery_raw  amb_internal_plat_battery_raw
#define plat_battery_charging amb_internal_plat_battery_charging
#define plat_lock         amb_internal_plat_lock
#define plat_unlock       amb_internal_plat_unlock
#define plat_yield        amb_internal_plat_yield
#define plat_sense        amb_internal_plat_sense
#define plat_analog_mask  amb_internal_plat_analog_mask
#define plat_midi_count   amb_internal_plat_midi_count
#define plat_midi_out_room amb_internal_plat_midi_out_room
#define plat_midi_out_link amb_internal_plat_midi_out_link
#define plat_midi_ago     amb_internal_plat_midi_ago
#define plat_midi_in_from amb_internal_plat_midi_in_from
#define plat_midi_in_t24  amb_internal_plat_midi_in_t24
#define plat_midi_in      amb_internal_plat_midi_in
#define plat_midi_send    amb_internal_plat_midi_send
#define plat_usb_host     amb_internal_plat_usb_host
#define plat_usb_host_state amb_internal_plat_usb_host_state
#define plat_usb_host_msg amb_internal_plat_usb_host_msg
#define plat_usb_lost     amb_internal_plat_usb_lost
#define plat_usb_host_name amb_internal_plat_usb_host_name
#define plat_usb_host_raw amb_internal_plat_usb_host_raw
#define plat_usb_host_rx  amb_internal_plat_usb_host_rx
#define plat_store_load   amb_internal_plat_store_load
#define plat_store_save   amb_internal_plat_store_save
#define plat_cpu_pct      amb_internal_plat_cpu_pct
#define plat_xruns        amb_internal_plat_xruns

#define proj              amb_internal_proj
#define project_defaults  amb_internal_project_defaults
#define project_load      amb_internal_project_load
#define project_save      amb_internal_project_save
#define project_apply     amb_internal_project_apply
#define piece_name        amb_internal_piece_name
#define project_piece     amb_internal_project_piece
#define project_piece_reset amb_internal_project_piece_reset
#define ui_init           amb_internal_ui_init
#define ui_frame          amb_internal_ui_frame
#define ui_input_only     amb_internal_ui_input_only
#define ui_dirty          amb_internal_ui_dirty
#define ui_say            amb_internal_ui_say

#define app_expect        amb_internal_app_expect
#define app_frame         amb_internal_app_frame
#define app_host_cmd      amb_internal_app_host_cmd
#define app_host_reboot   amb_internal_app_host_reboot
#define app_init          amb_internal_app_init
#define app_input_only    amb_internal_app_input_only
#define app_panic         amb_internal_app_panic
#define app_render        amb_internal_app_render
#define app_say           amb_internal_app_say
#define app_speak_dump    amb_internal_app_speak_dump
#define app_ui_init       amb_internal_app_ui_init

#define en_arc            amb_internal_en_arc
#define en_bars           amb_internal_en_bars
#define en_chord          amb_internal_en_chord
#define en_chord_n        amb_internal_en_chord_n
#define en_chord_name     amb_internal_en_chord_name
#define en_chord_tones    amb_internal_en_chord_tones
#define en_drift          amb_internal_en_drift
#define en_drum_glow      amb_internal_en_drum_glow
#define en_drum_pat       amb_internal_en_drum_pat
#define en_euclid         amb_internal_en_euclid
#define en_ext            amb_internal_en_ext
#define en_loop_glow      amb_internal_en_loop_glow
#define en_midi_out       amb_internal_en_midi_out
#define en_pad_amp        amb_internal_en_pad_amp
#define en_pad_note       amb_internal_en_pad_note
#define en_piece          amb_internal_en_piece
#define en_piece_name     amb_internal_en_piece_name
#define en_pulse_rest     amb_internal_en_pulse_rest
#define en_scale          amb_internal_en_scale
#define en_voice_lead     amb_internal_en_voice_lead

#define plat_ble_connect       amb_internal_plat_ble_connect
#define plat_ble_connected     amb_internal_plat_ble_connected
#define plat_ble_device        amb_internal_plat_ble_device
#define plat_ble_disconnect    amb_internal_plat_ble_disconnect
#define plat_ble_enable        amb_internal_plat_ble_enable
#define plat_ble_found         amb_internal_plat_ble_found
#define plat_ble_link_info     amb_internal_plat_ble_link_info
#define plat_ble_linked        amb_internal_plat_ble_linked
#define plat_ble_log_line      amb_internal_plat_ble_log_line
#define plat_ble_log_total     amb_internal_plat_ble_log_total
#define plat_ble_passkey       amb_internal_plat_ble_passkey
#define plat_ble_radio         amb_internal_plat_ble_radio
#define plat_ble_rssi          amb_internal_plat_ble_rssi
#define plat_ble_scan          amb_internal_plat_ble_scan
#define plat_ble_start         amb_internal_plat_ble_start
#define plat_ble_state         amb_internal_plat_ble_state
#define plat_ble_stream        amb_internal_plat_ble_stream
#define plat_boot_read         amb_internal_plat_boot_read
#define plat_bta_job           amb_internal_plat_bta_job
#define plat_bta_job_inline    amb_internal_plat_bta_job_inline
#define plat_bta_job_keep      amb_internal_plat_bta_job_keep
#define plat_bta_job_pending   amb_internal_plat_bta_job_pending
#define plat_bta_streams       amb_internal_plat_bta_streams
#define plat_cache_ram         amb_internal_plat_cache_ram
#define plat_chip_uid          amb_internal_plat_chip_uid
#define plat_code_window       amb_internal_plat_code_window
#define plat_console_open      amb_internal_plat_console_open
#define plat_console_present   amb_internal_plat_console_present
#define plat_console_read      amb_internal_plat_console_read
#define plat_console_room      amb_internal_plat_console_room
#define plat_console_write     amb_internal_plat_console_write
#define plat_core              amb_internal_plat_core
#define plat_data              amb_internal_plat_data
#define plat_data_erase        amb_internal_plat_data_erase
#define plat_data_write        amb_internal_plat_data_write
#define plat_dev_id            amb_internal_plat_dev_id
#define plat_disk_idle_ms      amb_internal_plat_disk_idle_ms
#define plat_disk_mode         amb_internal_plat_disk_mode
#define plat_disk_poll         amb_internal_plat_disk_poll
#define plat_flash_held        amb_internal_plat_flash_held
#define plat_host_patience     amb_internal_plat_host_patience
#define plat_host_read         amb_internal_plat_host_read
#define plat_log               amb_internal_plat_log
#define plat_midi_out          amb_internal_plat_midi_out
#define plat_midi_rt           amb_internal_plat_midi_rt
#define plat_restart           amb_internal_plat_restart
#define plat_stack_least_ever  amb_internal_plat_stack_least_ever
#define plat_stack_left        amb_internal_plat_stack_left
#define plat_stats_enable      amb_internal_plat_stats_enable
#define plat_stats_on          amb_internal_plat_stats_on
#define plat_store_head        amb_internal_plat_store_head
#define plat_store_room        amb_internal_plat_store_room
#define plat_store_size        amb_internal_plat_store_size
#define plat_sysex_begin       amb_internal_plat_sysex_begin
#define plat_sysex_end         amb_internal_plat_sysex_end
#define plat_sysex_put         amb_internal_plat_sysex_put
#define plat_sysex_queued      amb_internal_plat_sysex_queued
#define plat_sysex_room        amb_internal_plat_sysex_room
#define plat_sysex_send        amb_internal_plat_sysex_send
#define plat_ticks24           amb_internal_plat_ticks24
#define plat_usb_audio_full    amb_internal_plat_usb_audio_full
#define plat_usb_audio_mem     amb_internal_plat_usb_audio_mem
#define plat_usb_audio_mem_bytes amb_internal_plat_usb_audio_mem_bytes
#define plat_usb_audio_rec     amb_internal_plat_usb_audio_rec
#define plat_usb_audio_stats   amb_internal_plat_usb_audio_stats
#define plat_usb_ch            amb_internal_plat_usb_ch
#define plat_usb_play_gain     amb_internal_plat_usb_play_gain
#define plat_usb_session       amb_internal_plat_usb_session

#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

static void web_audio(const int32_t* blk, uint32_t n);
static void web_said(const uint8_t* p, uint32_t n);

#define arc amb_dsp_static_arc
#include "../third_party/fm1_amb/app/dsp/amb.c"
#undef arc
#define main amb_internal_plat_main
#include "../third_party/fm1_amb/base/host/plat_host.c"
#undef main

#undef __attribute__

#include "amb_bridge.h"

#define AMB_RING_FRAMES 4096u
static float s_ring[AMB_RING_FRAMES * 2u];
static uint32_t s_ring_w = 0u;
static uint32_t s_ring_r = 0u;
static int s_booted = 0;
static int s_clock_external = 0;

static void web_audio(const int32_t* blk, uint32_t n) {
    for (uint32_t k = 0u; k < n; ++k) {
        const uint32_t idx = (s_ring_w++ % AMB_RING_FRAMES) * 2u;
        s_ring[idx] = (float)blk[2u * k] / 8388608.0f;
        s_ring[idx + 1u] = (float)blk[2u * k + 1u] / 8388608.0f;
    }
}

static void web_said(const uint8_t* p, uint32_t n) {
    (void)p;
    (void)n;
}

typedef struct {
    char magic[4];
    uint32_t version;
    project_t proj;
    uint8_t view;
    uint8_t playing;
    uint8_t frozen;
    uint8_t reserved;
} amb_state_blob_t;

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

int amb_juji_booted(void) {
    return s_booted;
}

int amb_juji_boot(uint32_t seed, int skipSplash) {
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
    lcd_changes = 0u;
    memset(fb, 0, sizeof fb);

    app_init();
    app_ui_init();
    app_frame();
    s_booted = 1;
    return 1;
}

void amb_juji_configure_host(void) {
    master = 3072u;
}

const char* amb_juji_version(void) {
    return EN_VERSION;
}

void amb_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, frames * sizeof(float));
        memset(right, 0, frames * sizeof(float));
        return;
    }
    uint32_t guard = 0u;
    while ((s_ring_w - s_ring_r) < frames && guard++ < 64u) {
        run_ms(1u);
    }
    for (uint32_t i = 0u; i < frames; ++i) {
        const uint32_t idx = (s_ring_r++ % AMB_RING_FRAMES) * 2u;
        left[i] = s_ring[idx];
        right[i] = s_ring[idx + 1u];
    }
}

void amb_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    if (status >= 0xF8u) {
        if (s_clock_external) {
            if (status == 0xF8u) en_clock(EN_CLK_TICK);
            else if (status == 0xFAu) en_clock(EN_CLK_START);
            else if (status == 0xFBu) en_clock(EN_CLK_CONTINUE);
            else if (status == 0xFCu) en_clock(EN_CLK_STOP);
        }
        return;
    }
    const uint8_t type = status & 0xF0u;
    if (type == 0xC0u) {
        const int piece = (int)(d1 % (uint8_t)NPIECES);
        project_piece(piece);
        return;
    }
    if (type == 0x90u && d2 > 0u) {
        toggle_note((int)(d1 % 12u));
        return;
    }
    if (type == 0xB0u) {
        if (d1 == 123u) {
            en_panic();
            return;
        }
        int p = -1;
        switch (d1) {
            case 7u:  p = P_PAD; break;
            case 16u: p = P_BELLS; break;
            case 17u: p = P_BASS; break;
            case 18u: p = P_PULSE; break;
            case 19u: p = P_EVOLVE; break;
            case 20u: p = P_MOTION; break;
            case 91u: p = P_REVERB; break;
            case 94u: p = P_ECHO; break;
            case 74u: p = P_BRIGHT; break;
            case 73u: p = P_SWELL; break;
            case 71u: p = P_BTONE; break;
            case 10u: p = P_DENSITY; break;
            default: break;
        }
        if (p >= 0 && p < P_NPARAMS) {
            const en_param_t* info = en_param_info(p);
            if (info) {
                const int span = (int)info->hi - (int)info->lo;
                const int val = (int)info->lo + ((int)d2 * span + 63) / 127;
                proj.par[p] = (int16_t)val;
                en_set(p, val);
            }
        }
        return;
    }
    (void)d2;
}

int amb_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted) return 0;
    if (s_clock_external) {
        if (status == 0xF8u) en_clock(EN_CLK_TICK);
        else if (status == 0xFAu) en_clock(EN_CLK_START);
        else if (status == 0xFBu) en_clock(EN_CLK_CONTINUE);
        else if (status == 0xFCu) en_clock(EN_CLK_STOP);
    }
    return 1;
}

void amb_juji_all_notes_off(void) {
    if (s_booted) en_panic();
}

void amb_juji_set_buttons(uint32_t heldMask) {
    held_btn = heldMask;
}

void amb_juji_set_keys(uint32_t heldMask) {
    held_keys = heldMask & 0x07FFFFFFu;
}

void amb_juji_turn_encoder(int role, int32_t steps) {
    if (role >= 0 && role < NE) {
        enc_acc[role] += steps;
    }
}

void amb_juji_set_master(uint32_t level) {
    if (level > 4095u) level = 4095u;
    master = level;
}

void amb_juji_set_play(int on) {
    if (!s_booted) return;
    en_play(on ? 1 : 0);
}

void amb_juji_set_clock_external(int on) {
    s_clock_external = on ? 1 : 0;
}

int amb_juji_channel_program(uint32_t channel) {
    (void)channel;
    return s_booted ? (int)proj.piece : 0;
}

const uint16_t* amb_juji_screen(void) {
    return fb;
}

uint32_t amb_juji_screen_draws(void) {
    return lcd_changes;
}

uint32_t amb_juji_led_buttons(void) {
    return lit_btn;
}

uint32_t amb_juji_led_keys(void) {
    return lit_keys;
}

int amb_juji_is_playing(void) {
    return s_booted ? (en_playing ? 1 : 0) : 0;
}

uint32_t amb_juji_bpm(void) {
    return s_booted ? (uint32_t)proj.par[P_TEMPO] : 72u;
}

uint32_t amb_juji_voices_sounding(void) {
    return s_booted ? (en_playing ? 4u : 0u) : 0u;
}

size_t amb_juji_state_max(void) {
    return sizeof(amb_state_blob_t);
}

size_t amb_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(amb_state_blob_t)) return 0u;
    amb_state_blob_t blob;
    memset(&blob, 0, sizeof blob);
    blob.magic[0] = 'A';
    blob.magic[1] = 'M';
    blob.magic[2] = 'B';
    blob.magic[3] = '1';
    blob.version = 1u;
    blob.proj = proj;
    blob.view = ui.view;
    blob.playing = (uint8_t)(en_playing ? 1u : 0u);
    blob.frozen = (uint8_t)(en_frozen ? 1u : 0u);
    memcpy(dst, &blob, sizeof blob);
    return sizeof blob;
}

int amb_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(amb_state_blob_t)) return -1;
    amb_state_blob_t blob;
    memcpy(&blob, src, sizeof blob);
    if (blob.magic[0] != 'A' || blob.magic[1] != 'M' ||
        blob.magic[2] != 'B' || blob.magic[3] != '1' ||
        blob.version != 1u) {
        return -1;
    }
    proj = blob.proj;
    project_apply();
    if (blob.view < NVIEWS) ui.view = blob.view;
    en_play(blob.playing ? 1 : 0);
    en_freeze(blob.frozen ? 1 : 0);
    app_frame();
    return 0;
}

uint32_t amb_juji_preset_count(void) {
    return (uint32_t)NPIECES;
}

int amb_juji_preset_info(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) {
    if (index >= (uint32_t)NPIECES) return 0;
    copy_cstr(nameBuf, nameCap, piece_name((int)index));
    copy_cstr(engBuf, engCap, "AMB-1");
    return 1;
}
