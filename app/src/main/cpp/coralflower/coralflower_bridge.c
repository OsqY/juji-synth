/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream CoralFlower tools/emu/web/emu_web.c. */
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#define emu_hal              coralflower_internal_emu_hal
#define emu_keymap           coralflower_internal_emu_keymap
#define emu_render_ms        coralflower_internal_emu_render_ms
#define emu_fw_options       coralflower_internal_emu_fw_options
#define emu_fw_boot_options  coralflower_internal_emu_fw_boot_options
#define emu_fw_init          coralflower_internal_emu_fw_init
#define emu_fw_midi_in       coralflower_internal_emu_fw_midi_in
#define emu_fw_midi_out_take coralflower_internal_emu_fw_midi_out_take
#define emu_fw_dump          coralflower_internal_emu_fw_dump
#define emu_flash            coralflower_internal_emu_flash
#define emu_flash_writes     coralflower_internal_emu_flash_writes
#define emu_flash_path       coralflower_internal_emu_flash_path
#define bootguard            coralflower_internal_bootguard
#define felucca_dbg          coralflower_internal_felucca_dbg
#define felucca_memcmp       coralflower_internal_felucca_memcmp
#define felucca_memcpy       coralflower_internal_felucca_memcpy
#define felucca_memset       coralflower_internal_felucca_memset
#define panel                coralflower_internal_panel
#define proj_slot            coralflower_internal_proj_slot
#define settings             coralflower_internal_settings

#define web_flash_stage      coralflower_internal_web_flash_stage
#define web_flash_stage_len  coralflower_internal_web_flash_stage_len
#define web_boot             coralflower_internal_web_boot
#define web_keys             coralflower_internal_web_keys
#define web_buttons          coralflower_internal_web_buttons
#define web_keys_tap         coralflower_internal_web_keys_tap
#define web_buttons_tap      coralflower_internal_web_buttons_tap
#define web_enc              coralflower_internal_web_enc
#define web_master           coralflower_internal_web_master
#define web_master_get       coralflower_internal_web_master_get
#define web_fb               coralflower_internal_web_fb
#define web_lcd_writes       coralflower_internal_web_lcd_writes
#define web_led              coralflower_internal_web_led
#define web_led_dim          coralflower_internal_web_led_dim
#define web_keymap           coralflower_internal_web_keymap
#define web_btn_id           coralflower_internal_web_btn_id
#define web_enc_id           coralflower_internal_web_enc_id
#define web_enc_dir          coralflower_internal_web_enc_dir
#define web_play_green       coralflower_internal_web_play_green
#define web_leds             coralflower_internal_web_leds
#define web_midi_out_take    coralflower_internal_web_midi_out_take
#define web_midi_in          coralflower_internal_web_midi_in
#define web_flash            coralflower_internal_web_flash
#define web_flash_size       coralflower_internal_web_flash_size
#define web_flash_dirty      coralflower_internal_web_flash_dirty
#define web_version          coralflower_internal_web_version
#define web_cpu              coralflower_internal_web_cpu
#define web_dump             coralflower_internal_web_dump
#define web_render           coralflower_internal_web_render
#define web_out_l            coralflower_internal_web_out_l
#define web_out_r            coralflower_internal_web_out_r
#define web_ms               coralflower_internal_web_ms
#define web_audio            coralflower_internal_web_audio
#define web_avail            coralflower_internal_web_avail
#define web_load_model       coralflower_internal_web_load_model
#define web_perf_on          coralflower_internal_web_perf_on
#define web_perf_print       coralflower_internal_web_perf_print
#define web_perf_reset       coralflower_internal_web_perf_reset
#define web_restore          coralflower_internal_web_restore
#define web_step             coralflower_internal_web_step
#define CF_ADDS              coralflower_internal_CF_ADDS
#define CF_SCALES            coralflower_internal_CF_SCALES
#define cf_adds_index        coralflower_internal_cf_adds_index
#define cf_adds_name         coralflower_internal_cf_adds_name
#define cf_auto_inversion    coralflower_internal_cf_auto_inversion
#define cf_bass_pc           coralflower_internal_cf_bass_pc
#define cf_button_form       coralflower_internal_cf_button_form
#define cf_chord_config      coralflower_internal_cf_chord_config
#define cf_chord_defaults    coralflower_internal_cf_chord_defaults
#define cf_chord_init        coralflower_internal_cf_chord_init
#define cf_chord_key         coralflower_internal_cf_chord_key
#define cf_chord_name        coralflower_internal_cf_chord_name
#define cf_chord_reset       coralflower_internal_cf_chord_reset
#define cf_diatonic_mask     coralflower_internal_cf_diatonic_mask
#define cf_form_label        coralflower_internal_cf_form_label
#define cf_form_mask         coralflower_internal_cf_form_mask
#define cf_is_off            coralflower_internal_cf_is_off
#define cf_key_is_upper      coralflower_internal_cf_key_is_upper
#define cf_key_prefers_flats coralflower_internal_cf_key_prefers_flats
#define cf_key_role          coralflower_internal_cf_key_role
#define cf_key_root_note     coralflower_internal_cf_key_root_note
#define cf_key_spell         coralflower_internal_cf_key_spell
#define cf_mask_snap         coralflower_internal_cf_mask_snap
#define cf_mask_tones        coralflower_internal_cf_mask_tones
#define cf_mask_type         coralflower_internal_cf_mask_type
#define cf_match             coralflower_internal_cf_match
#define cf_merge_forms       coralflower_internal_cf_merge_forms
#define cf_numeral           coralflower_internal_cf_numeral
#define cf_pc_name           coralflower_internal_cf_pc_name
#define cf_scale_index       coralflower_internal_cf_scale_index
#define cf_scale_size        coralflower_internal_cf_scale_size
#define cf_scale_step        coralflower_internal_cf_scale_step
#define cf_snap              coralflower_internal_cf_snap
#define cf_type_name         coralflower_internal_cf_type_name
#define cf_voice             coralflower_internal_cf_voice
#define cr_safe              coralflower_internal_cr_safe
#define emu_fw_audio         coralflower_internal_emu_fw_audio
#define emu_fw_frame         coralflower_internal_emu_fw_frame
#define emu_fw_idle          coralflower_internal_emu_fw_idle
#define emu_fw_keys          coralflower_internal_emu_fw_keys
#define emu_fw_stages        coralflower_internal_emu_fw_stages
#define emu_fw_stats         coralflower_internal_emu_fw_stats
#define emu_fw_tick          coralflower_internal_emu_fw_tick
#define emu_fw_ui_info       coralflower_internal_emu_fw_ui_info
#define flc_clear            coralflower_internal_flc_clear
#define flc_dot              coralflower_internal_flc_dot
#define flc_line             coralflower_internal_flc_line
#define flc_pset             coralflower_internal_flc_pset
#define flc_ramp_px          coralflower_internal_flc_ramp_px
#define flc_stroke           coralflower_internal_flc_stroke
#define flc_tri              coralflower_internal_flc_tri
#define flora_init           coralflower_internal_flora_init
#define flora_note_on        coralflower_internal_flora_note_on
#define flora_render         coralflower_internal_flora_render
#define flora_set_chord      coralflower_internal_flora_set_chord
#define flora_set_key        coralflower_internal_flora_set_key
#define flora_set_level      coralflower_internal_flora_set_level
#define flora_set_species    coralflower_internal_flora_set_species
#define flora_tick           coralflower_internal_flora_tick
#define fm1_alnk0_irq        coralflower_internal_fm1_alnk0_irq
#define isr_alnk0            coralflower_internal_isr_alnk0

#include "../third_party/coralflower/tools/emu/web/emu_web.c"

#include "coralflower_bridge.h"

#define CF_FLASH_SIZE 0x100000u
#define CF_FLASH_SECTORS (CF_FLASH_SIZE / 4096u)

static int s_booted = 0;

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

int coralflower_juji_booted(void) {
    return s_booted;
}

int coralflower_juji_boot(uint32_t seed, int skipSplash) {
    (void)seed;
    (void)skipSplash;
    web_flash_stage_len(0u);
    web_boot();
    s_booted = 1;
    return 1;
}

void coralflower_juji_configure_host(void) {
    web_master(800);
}

const char* coralflower_juji_version(void) {
    return web_version();
}

void coralflower_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, frames * sizeof(float));
        memset(right, 0, frames * sizeof(float));
        return;
    }
    uint32_t pos = 0u;
    while (pos < frames) {
        const uint32_t chunk = (frames - pos < 1024u) ? (frames - pos) : 1024u;
        web_render(chunk);
        const float* ol = web_out_l();
        const float* or_ = web_out_r();
        memcpy(left + pos, ol, chunk * sizeof(float));
        memcpy(right + pos, or_, chunk * sizeof(float));
        pos += chunk;
    }
}

void coralflower_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    const uint32_t pkt =
        ((uint32_t)(status >> 4) & 0x0Fu) |
        ((uint32_t)status << 8) |
        ((uint32_t)(d1 & 0x7Fu) << 16) |
        ((uint32_t)(d2 & 0x7Fu) << 24);
    web_midi_in((int)pkt);
}

int coralflower_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted) return 0;
    const uint32_t pkt = ((uint32_t)status << 8);
    return web_midi_in((int)pkt);
}

void coralflower_juji_all_notes_off(void) {
    if (!s_booted) return;
    for (uint32_t ch = 0u; ch < 16u; ++ch) {
        coralflower_juji_dispatch_midi_now((uint8_t)(0xB0u | ch), 123u, 0u);
    }
}

void coralflower_juji_set_buttons(uint32_t heldMask) {
    if (s_booted) web_buttons(heldMask);
}

void coralflower_juji_set_keys(uint32_t heldMask) {
    if (s_booted) web_keys(heldMask);
}

void coralflower_juji_turn_encoder(int role, int32_t steps) {
    if (s_booted) web_enc(role, steps);
}

void coralflower_juji_set_master(uint32_t level) {
    if (s_booted) web_master((int32_t)level);
}

void coralflower_juji_set_play(int on) {
    if (!s_booted) return;
    song.playing = on ? 1u : 0u;
}

void coralflower_juji_set_clock_external(int on) {
    (void)on;
}

int coralflower_juji_channel_program(uint32_t channel) {
    (void)channel;
    return 0;
}

const uint16_t* coralflower_juji_screen(void) {
    return web_fb();
}

uint32_t coralflower_juji_screen_draws(void) {
    return web_lcd_writes();
}

uint32_t coralflower_juji_led_buttons(void) {
    if (!s_booted) return 0u;
    const uint8_t* l = web_leds();
    uint32_t m = 0u;
    for (uint32_t i = 0u; i < 14u; ++i) {
        if (l[27u + i] == 2u) m |= (1u << i);
    }
    return m;
}

uint32_t coralflower_juji_led_keys(void) {
    if (!s_booted) return 0u;
    const uint8_t* l = web_leds();
    uint32_t m = 0u;
    for (uint32_t i = 0u; i < 27u; ++i) {
        if (l[i] == 2u) m |= (1u << i);
    }
    return m;
}

int coralflower_juji_is_playing(void) {
    return s_booted ? (song.playing ? 1 : 0) : 0;
}

uint32_t coralflower_juji_bpm(void) {
    return 120u;
}

uint32_t coralflower_juji_voices_sounding(void) {
    return 0u;
}

typedef struct {
    char magic[4];
    uint32_t version;
    uint32_t sectorCount;
} cf_state_hdr_t;

static int cf_sector_is_erased(const uint8_t* s) {
    for (uint32_t i = 0u; i < 4096u; ++i) {
        if (s[i] != 0xFFu) return 0;
    }
    return 1;
}

size_t coralflower_juji_state_max(void) {
    return sizeof(cf_state_hdr_t) + (size_t)CF_FLASH_SECTORS * (sizeof(uint16_t) + 4096u);
}

size_t coralflower_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(cf_state_hdr_t)) return 0u;
    const uint8_t* flash = web_flash();
    uint32_t activeSectors = 0u;
    for (uint32_t s = 0u; s < CF_FLASH_SECTORS; ++s) {
        if (!cf_sector_is_erased(flash + s * 4096u)) ++activeSectors;
    }
    const size_t needed = sizeof(cf_state_hdr_t) + (size_t)activeSectors * (sizeof(uint16_t) + 4096u);
    if (cap < needed) return 0u;
    cf_state_hdr_t hdr;
    hdr.magic[0] = 'C';
    hdr.magic[1] = 'F';
    hdr.magic[2] = 'L';
    hdr.magic[3] = '1';
    hdr.version = 1u;
    hdr.sectorCount = activeSectors;
    memcpy(dst, &hdr, sizeof hdr);
    size_t off = sizeof hdr;
    for (uint32_t s = 0u; s < CF_FLASH_SECTORS; ++s) {
        const uint8_t* sector = flash + s * 4096u;
        if (!cf_sector_is_erased(sector)) {
            const uint16_t idx = (uint16_t)s;
            memcpy(dst + off, &idx, sizeof idx);
            off += sizeof idx;
            memcpy(dst + off, sector, 4096u);
            off += 4096u;
        }
    }
    return off;
}

int coralflower_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(cf_state_hdr_t)) return -1;
    cf_state_hdr_t hdr;
    memcpy(&hdr, src, sizeof hdr);
    if (hdr.magic[0] != 'C' || hdr.magic[1] != 'F' ||
        hdr.magic[2] != 'L' || hdr.magic[3] != '1' ||
        hdr.version != 1u || hdr.sectorCount > CF_FLASH_SECTORS) {
        return -1;
    }
    const size_t expected = sizeof(cf_state_hdr_t) + (size_t)hdr.sectorCount * (sizeof(uint16_t) + 4096u);
    if (len < expected) return -1;
    uint8_t* flash = web_flash();
    memset(flash, 0xFF, CF_FLASH_SIZE);
    size_t off = sizeof hdr;
    for (uint32_t i = 0u; i < hdr.sectorCount; ++i) {
        uint16_t idx = 0u;
        memcpy(&idx, src + off, sizeof idx);
        off += sizeof idx;
        if (idx >= CF_FLASH_SECTORS) return -1;
        memcpy(flash + (size_t)idx * 4096u, src + off, 4096u);
        off += 4096u;
    }
    coralflower_juji_all_notes_off();
    return 0;
}

uint32_t coralflower_juji_preset_count(void) {
    return 8u;
}

int coralflower_juji_preset_info(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) {
    static const char* const kNames[8] = {
        "CORAL CHORD", "BOTANICAL", "WARM PAD", "BELL BLOOM",
        "GLASS ROOT", "PLUCK", "DRIFT", "ORGAN",
    };
    if (index >= 8u) return 0;
    copy_cstr(nameBuf, nameCap, kNames[index]);
    copy_cstr(engBuf, engCap, "CORAL");
    return 1;
}
