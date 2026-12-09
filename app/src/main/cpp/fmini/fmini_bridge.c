/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream FMini-1 web/emu/felucca_web.c. */
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#define bootguard              fmini_internal_bootguard
#define felucca_memcmp         fmini_internal_felucca_memcmp
#define felucca_memcpy         fmini_internal_felucca_memcpy
#define felucca_memset         fmini_internal_felucca_memset
#define panel                  fmini_internal_panel
#define proj_slot              fmini_internal_proj_slot
#define settings               fmini_internal_settings
#define main                   fmini_internal_hostsim_main
#define hostsim_main           fmini_internal_hostsim_main_fn
#define isr_alnk0              fmini_internal_isr_alnk0
#define isr_timer5             fmini_internal_isr_timer5
#define fm1_alnk0_irq          fmini_internal_fm1_alnk0_irq
#define fm1_cstart             fmini_internal_fm1_cstart
#define fm1_timer5_irq         fmini_internal_fm1_timer5_irq
#define _bss_end               fmini_internal_bss_end
#define _bss_start             fmini_internal_bss_start
#define _c1_end                fmini_internal_c1_end
#define _c1_load               fmini_internal_c1_load
#define _c1_start              fmini_internal_c1_start
#define _data_end              fmini_internal_data_end
#define _data_load             fmini_internal_data_load
#define _data_start            fmini_internal_data_start
#define _pool_end              fmini_internal_pool_end
#define _pool_start            fmini_internal_pool_start
#define _rt_end                fmini_internal_rt_end
#define _rt_load               fmini_internal_rt_load
#define _rt_start              fmini_internal_rt_start
#define cpu_crit               fmini_internal_cpu_crit
#define felucca_dbg            fmini_internal_felucca_dbg
#define fm_bend_mode           fmini_internal_fm_bend_mode
#define fm_vel_sens            fmini_internal_fm_vel_sens
#define glo_note_prio          fmini_internal_glo_note_prio
#define glo_transpose          fmini_internal_glo_transpose
#define glo_tune_c             fmini_internal_glo_tune_c
#define midi_mon_clear         fmini_internal_midi_mon_clear
#define midi_mon_get           fmini_internal_midi_mon_get
#define midi_mon_rx            fmini_internal_midi_mon_rx
#define midi_mon_seq           fmini_internal_midi_mon_seq
#define midi_mon_total         fmini_internal_midi_mon_total
#define midi_mon_trs           fmini_internal_midi_mon_trs
#define sus_boot               fmini_internal_sus_boot
#define sus_rev                fmini_internal_sus_rev
#define web_now_ms             fmini_internal_web_now_ms
#define web_playing            fmini_internal_web_playing
#define web_sample_rate        fmini_internal_web_sample_rate
#define web_screen             fmini_internal_web_screen
#define web_screen_draws       fmini_internal_web_screen_draws
#define web_test_heavy         fmini_internal_web_test_heavy
#define web_test_user_preset   fmini_internal_web_test_user_preset

/* Prefix every EXPORT'd web_* symbol from felucca_web.c so libfmini_core.a exports ONLY fmini_juji_* */
#define web_out_l              fmini_internal_web_out_l
#define web_out_r              fmini_internal_web_out_r
#define web_render             fmini_internal_web_render
#define web_nor                fmini_internal_web_nor
#define web_nor_size           fmini_internal_web_nor_size
#define web_nor_erase          fmini_internal_web_nor_erase
#define web_flash_writes_count fmini_internal_web_flash_writes_count
#define web_boot               fmini_internal_web_boot
#define web_buttons            fmini_internal_web_buttons
#define web_keys               fmini_internal_web_keys
#define web_enc                fmini_internal_web_enc
#define web_master             fmini_internal_web_master
#define web_midi               fmini_internal_web_midi
#define web_lit_buttons        fmini_internal_web_lit_buttons
#define web_lit_keys           fmini_internal_web_lit_keys
#define web_dim_buttons        fmini_internal_web_dim_buttons
#define web_dim_keys           fmini_internal_web_dim_keys
#define web_dim_level          fmini_internal_web_dim_level
#define web_breath_buttons     fmini_internal_web_breath_buttons
#define web_breath_keys        fmini_internal_web_breath_keys
#define web_mid_keys           fmini_internal_web_mid_keys
#define web_anim_levels        fmini_internal_web_anim_levels
#define web_fb                 fmini_internal_web_fb
#define web_lcd_writes         fmini_internal_web_lcd_writes
#define web_play_green         fmini_internal_web_play_green
#define web_version            fmini_internal_web_version
#define web_cpu                fmini_internal_web_cpu
#define web_audio_drop         fmini_internal_web_audio_drop
#define web_master_get         fmini_internal_web_master_get

#include "../third_party/fmini/web/emu/felucca_web.c"
#undef main

#include "fmini_bridge.h"

#define FM_FLASH_SIZE 0x100000u
#define FM_FLASH_SECTORS (FM_FLASH_SIZE / 4096u)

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

int fmini_juji_booted(void) {
    return s_booted;
}

int fmini_juji_boot(uint32_t seed, int skipSplash) {
    (void)seed;
    web_nor_erase();
    web_boot();
    if (skipSplash && web_boot_ms) {
        web_boot_ms = 0u;
        kb_boot_hold = 0;
        lcd_fill(0, 0, 240, 240, T_BG);
        web_last_frame = fm1_ms - 15u;
        web_frame();
    }
    s_booted = 1;
    return 1;
}

void fmini_juji_configure_host(void) {
    web_master(800u);
}

const char* fmini_juji_version(void) {
    return FELUCCA_VERSION;
}

void fmini_juji_render(float* left, float* right, uint32_t frames) {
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

void fmini_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    web_midi(status, d1, d2);
}

int fmini_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted) return 0;
    return (int)web_midi(status, 0u, 0u);
}

void fmini_juji_all_notes_off(void) {
    if (!s_booted) return;
    for (uint32_t ch = 0u; ch < 16u; ++ch) {
        web_midi((uint8_t)(0xB0u | ch), 123u, 0u);
    }
}

void fmini_juji_set_buttons(uint32_t heldMask) {
    if (s_booted) web_buttons(heldMask);
}

void fmini_juji_set_keys(uint32_t heldMask) {
    if (s_booted) web_keys(heldMask);
}

void fmini_juji_turn_encoder(int role, int32_t steps) {
    if (s_booted && role >= 0) web_enc((uint32_t)role, steps);
}

void fmini_juji_set_master(uint32_t level) {
    if (s_booted) web_master(level);
}

void fmini_juji_set_play(int on) {
    if (!s_booted) return;
    song.playing = on ? 1u : 0u;
}

void fmini_juji_set_clock_external(int on) {
    (void)on;
}

int fmini_juji_channel_program(uint32_t channel) {
    (void)channel;
    return s_booted ? (int)fa_preset : 0;
}

const uint16_t* fmini_juji_screen(void) {
    return web_fb;
}

uint32_t fmini_juji_screen_draws(void) {
    return fm1_ms;
}

uint32_t fmini_juji_led_buttons(void) {
    return web_lit_buttons();
}

uint32_t fmini_juji_led_keys(void) {
    return web_lit_keys();
}

int fmini_juji_is_playing(void) {
    return s_booted ? (song.playing ? 1 : 0) : 0;
}

uint32_t fmini_juji_bpm(void) {
    return 120u;
}

uint32_t fmini_juji_voices_sounding(void) {
    return 0u;
}

typedef struct {
    char magic[4];
    uint32_t version;
    uint32_t sectorCount;
} fmini_state_hdr_t;

static int fmini_sector_is_erased(const uint8_t* s) {
    for (uint32_t i = 0u; i < 4096u; ++i) {
        if (s[i] != 0xFFu) return 0;
    }
    return 1;
}

size_t fmini_juji_state_max(void) {
    return sizeof(fmini_state_hdr_t) + (size_t)FM_FLASH_SECTORS * (sizeof(uint16_t) + 4096u);
}

size_t fmini_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(fmini_state_hdr_t)) return 0u;
    uint32_t activeSectors = 0u;
    for (uint32_t s = 0u; s < FM_FLASH_SECTORS; ++s) {
        if (!fmini_sector_is_erased(nor + s * 4096u)) ++activeSectors;
    }
    const size_t needed = sizeof(fmini_state_hdr_t) + (size_t)activeSectors * (sizeof(uint16_t) + 4096u);
    if (cap < needed) return 0u;
    fmini_state_hdr_t hdr;
    hdr.magic[0] = 'F';
    hdr.magic[1] = 'M';
    hdr.magic[2] = 'N';
    hdr.magic[3] = '1';
    hdr.version = 1u;
    hdr.sectorCount = activeSectors;
    memcpy(dst, &hdr, sizeof hdr);
    size_t off = sizeof hdr;
    for (uint32_t s = 0u; s < FM_FLASH_SECTORS; ++s) {
        const uint8_t* sector = nor + s * 4096u;
        if (!fmini_sector_is_erased(sector)) {
            const uint16_t idx = (uint16_t)s;
            memcpy(dst + off, &idx, sizeof idx);
            off += sizeof idx;
            memcpy(dst + off, sector, 4096u);
            off += 4096u;
        }
    }
    return off;
}

int fmini_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(fmini_state_hdr_t)) return -1;
    fmini_state_hdr_t hdr;
    memcpy(&hdr, src, sizeof hdr);
    if (hdr.magic[0] != 'F' || hdr.magic[1] != 'M' ||
        hdr.magic[2] != 'N' || hdr.magic[3] != '1' ||
        hdr.version != 1u || hdr.sectorCount > FM_FLASH_SECTORS) {
        return -1;
    }
    const size_t expected = sizeof(fmini_state_hdr_t) + (size_t)hdr.sectorCount * (sizeof(uint16_t) + 4096u);
    if (len < expected) return -1;
    memset(nor, 0xFF, sizeof nor);
    size_t off = sizeof hdr;
    for (uint32_t i = 0u; i < hdr.sectorCount; ++i) {
        uint16_t idx = 0u;
        memcpy(&idx, src + off, sizeof idx);
        off += sizeof idx;
        if (idx >= FM_FLASH_SECTORS) return -1;
        memcpy(nor + (size_t)idx * 4096u, src + off, 4096u);
        off += 4096u;
    }
    fmini_juji_all_notes_off();
    fa_init();
    fa_draw();
    return 0;
}

uint32_t fmini_juji_preset_count(void) {
    return (uint32_t)FMINI_NFACTORY;
}

int fmini_juji_preset_info(uint32_t index, char* nameBuf, size_t nameCap, char* engBuf, size_t engCap) {
    if (index >= (uint32_t)FMINI_NFACTORY) return 0;
    copy_cstr(nameBuf, nameCap, FMINI_PRESETS[index].name);
    copy_cstr(engBuf, engCap, "FMINI");
    return 1;
}
