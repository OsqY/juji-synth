/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream Hortator core. */
#include <stddef.h>
#include <stdint.h>
#include <string.h>

#ifndef FELUCCA_VERSION
#define FELUCCA_VERSION "DRUM-1.0.1"
#endif

/* Prefix every global symbol emitted by sim_core.c / sim_host.h / sim_lab.c so
 * libhortator_core.a exports exclusively `hortator_*` symbols with zero collision risk. */
#define bootguard hortator_internal_bootguard
#define felucca_dbg hortator_internal_felucca_dbg
#define felucca_memcmp hortator_internal_felucca_memcmp
#define felucca_memcpy hortator_internal_felucca_memcpy
#define felucca_memset hortator_internal_felucca_memset
#define fm1_alnk0_irq hortator_internal_fm1_alnk0_irq
#define isr_alnk0 hortator_internal_isr_alnk0

#define lab_buf hortator_internal_lab_buf
#define lab_global hortator_internal_lab_global
#define lab_grids hortator_internal_lab_grids
#define lab_hit hortator_internal_lab_hit
#define lab_knob hortator_internal_lab_knob
#define lab_model hortator_internal_lab_model
#define lab_motion hortator_internal_lab_motion
#define lab_motion_clear hortator_internal_lab_motion_clear
#define lab_mute hortator_internal_lab_mute
#define lab_note hortator_internal_lab_note
#define lab_param hortator_internal_lab_param
#define lab_perf hortator_internal_lab_perf
#define lab_play hortator_internal_lab_play
#define lab_probe_clear hortator_internal_lab_probe_clear
#define lab_probe_count hortator_internal_lab_probe_count
#define lab_probe_size hortator_internal_lab_probe_size
#define lab_probes hortator_internal_lab_probes
#define lab_render_mono hortator_internal_lab_render_mono
#define lab_reset hortator_internal_lab_reset
#define lab_select hortator_internal_lab_select
#define lab_step hortator_internal_lab_step
#define lab_voice hortator_internal_lab_voice
#define lab_watch hortator_internal_lab_watch

#define panel hortator_internal_panel
#define proj_slot hortator_internal_proj_slot
#define settings hortator_internal_settings

#define sim_audio hortator_internal_sim_audio
#define sim_btn hortator_internal_sim_btn
#define sim_enc hortator_internal_sim_enc
#define sim_fb hortator_internal_sim_fb
#define sim_flash hortator_internal_sim_flash
#define sim_flash_clean hortator_internal_sim_flash_clean
#define sim_flash_dirty hortator_internal_sim_flash_dirty
#define sim_flash_reset hortator_internal_sim_flash_reset
#define sim_frame hortator_internal_sim_frame
#define sim_init hortator_internal_sim_init
#define sim_key hortator_internal_sim_key
#define sim_key_leds hortator_internal_sim_key_leds
#define sim_leds hortator_internal_sim_leds
#define sim_master hortator_internal_sim_master
#define sim_playing hortator_internal_sim_playing
#define sim_render hortator_internal_sim_render

#include "../third_party/hortator/tests/sim_core.c"
#include "hortator_bridge.h"

#define HORTATOR_FLASH_SECTORS (SIM_FLASH_SIZE / 4096u)
#define HORTATOR_PC_PRESET_CAP 128u

static int s_booted = 0;
static uint32_t s_prevButtons = 0u;
static uint32_t s_prevKeys = 0u;
static uint32_t s_masterRaw = 800u;

typedef struct {
    char magic[4];
    uint32_t version;
    uint32_t sectorCount;
    uint32_t masterRaw;
    int16_t globals[G_COUNT];
    uint8_t sel;
    uint8_t seqMode;
    uint8_t rec;
    int8_t octave;
    uint8_t muteQ;
    uint8_t solo;
    uint8_t lslot;
    uint8_t reserved0;
    lk_bank_t lockBank;
    var_bank_t activeVarBank;
    int16_t trackParams[NTRK][P_COUNT];
    step_t trackSteps[NTRK][NSTEP];
    uint16_t trackPre[NTRK];
    uint8_t trackPreEd[NTRK];
    uint8_t trackModel[NTRK];
    int8_t trackKeyNt[NTRK];
} hortator_state_hdr_t;

static void hortator_copy_str(char* dst, size_t cap, const char* src) {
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

static uint32_t hortator_find_draw_count(void) {
    return felucca_dbg.ui_frames;
}

static int hortator_cc_is_learned(uint32_t cc) {
    for (uint32_t i = 0u; i < ML_N; ++i) {
        if (ml_map[i].code != 0u && ml_map[i].src == ML_CC && ml_map[i].num == cc) {
            return 1;
        }
    }
    return 0;
}

static int hortator_cc_param_id(uint32_t cc) {
    switch (cc) {
        case 7u: return P_LEVEL;
        case 10u: return P_PAN;
        case 16u: return P_E0;
        case 17u: return P_E1;
        case 18u: return P_E2;
        case 19u: return P_E3;
        case 20u: return P_E4;
        case 21u: return P_E5;
        case 22u: return P_E6;
        case 23u: return P_E7;
        case 71u: return P_FRESO;
        case 72u: return P_FDEC;
        case 73u: return P_FTYPE;
        case 74u: return P_FCUT;
        case 75u: return P_RMIX;
        case 76u: return P_RDECAY;
        case 77u: return P_IMIX;
        case 91u: return P_REV;
        case 92u: return P_DIST;
        case 93u: return P_CHOR;
        case 94u: return P_DLY;
        default: return -1;
    }
}

static int hortator_sector_is_erased(const uint8_t* sector) {
    for (uint32_t i = 0u; i < 4096u; ++i) {
        if (sector[i] != 0xFFu) return 0;
    }
    return 1;
}

int hortator_juji_booted(void) {
    return s_booted;
}

int hortator_juji_boot(uint32_t seed, int skipSplash) {
    (void)seed;
    (void)skipSplash;
    s_prevButtons = 0u;
    s_prevKeys = 0u;
    s_masterRaw = 800u;
    sim_samples = 0u;
    sim_ms_skew = 0u;
    sim_pos = HALF_FRAMES;
    sim_next_frame = 0u;
    sim_master_raw = s_masterRaw;
    sim_knob = (int32_t)(s_masterRaw * 16u);
    memset(&fm1_in, 0, sizeof fm1_in);
    memset(sim_enc_acc, 0, sizeof sim_enc_acc);
    transport_req = 0u;
    panic_req = 0u;

    sim_init(1);
    sim_flash_clean();
    s_booted = 1;
    return 0;
}

void hortator_juji_configure_host(void) {
    if (!s_booted) return;
    /* Track MIDI channels 1..8 (0-based 0..7) route directly to Hortator tracks 1..8 chromatically from C4. */
    song.g[G_ROUTE] = RT_TRACK;
    sim_master(s_masterRaw);
    sim_frame();
}

const char* hortator_juji_version(void) {
    return "Hortator " FELUCCA_VERSION;
}

void hortator_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, (size_t)frames * sizeof(float));
        memset(right, 0, (size_t)frames * sizeof(float));
        return;
    }
    uint32_t done = 0u;
    while (done < frames) {
        const uint32_t chunk = (frames - done > SIM_MAX_FRAMES) ? SIM_MAX_FRAMES : (frames - done);
        sim_render(chunk);
        const float* src = sim_audio();
        for (uint32_t i = 0u; i < chunk; ++i) {
            left[done + i] = src[2u * i];
            right[done + i] = src[2u * i + 1u];
        }
        done += chunk;
    }
}

static int16_t s_busHalf[NTRK][HALF_FRAMES];

void hortator_juji_render_multi_bus(
    float* masterL, float* masterR,
    float* const* busL, float* const* busR,
    uint32_t busCount, uint32_t frames) {
    if (!masterL || !masterR || frames == 0u) return;
    const uint32_t nBuses = (busCount < (uint32_t)NTRK) ? busCount : (uint32_t)NTRK;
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
        if (sim_pos == HALF_FRAMES) {
            if (sim_samples >= sim_next_frame) {
                sim_frame();
                sim_next_frame += SIM_FRAME_SAMPLES;
            }
            sim_half ^= 1u;
            usb10 = 1u;
            int32_t* const r = &abuf[sim_half * HALF_WORDS];
            for (uint32_t b = 0u; b < HALF_FRAMES; b += CTL) {
                audio_block(r + 2u * b, CTL);
                for (uint32_t k = 0u; k < (uint32_t)NTRK; ++k) {
                    memcpy(&s_busHalf[k][b], usb8_tap[k], (size_t)CTL * sizeof(int16_t));
                }
            }
            sim_samples += HALF_FRAMES;
            sim_ms_update();
            if (sim_half_hook) {
                sim_half_hook();
            }
            sim_pos = 0u;
        }
        const int32_t* const h = &abuf[sim_half * HALF_WORDS];
        masterL[i] = (float)h[2u * sim_pos] * (1.0f / 8388608.0f);
        masterR[i] = (float)h[2u * sim_pos + 1u] * (1.0f / 8388608.0f);
        for (uint32_t ch = 0u; ch < nBuses; ++ch) {
            float* const dstL = (busL != NULL) ? busL[ch] : NULL;
            float* const dstR = (busR != NULL) ? busR[ch] : NULL;
            if (!dstL && !dstR) continue;
            const float s = (float)s_busHalf[ch][sim_pos] * (1.0f / 32768.0f);
            int32_t pan = trk[ch].p[P_PAN];
            if (pan < -64) pan = -64;
            if (pan > 63) pan = 63;
            const float normPan = (float)pan / 64.0f;
            const float gL = 0.5f * (1.0f - normPan);
            const float gR = 0.5f * (1.0f + normPan);
            if (dstL) dstL[i] = s * gL;
            if (dstR) dstR[i] = s * gR;
        }
        ++sim_pos;
    }
}

void hortator_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    const uint32_t st = (uint32_t)(status & 0xF0u);
    const uint32_t ch = (uint32_t)(status & 0x0Fu);
    if (st < 0x80u || st > 0xE0u) return;

    const uint32_t data1 = (uint32_t)(d1 & 0x7Fu);
    const uint32_t data2 = (uint32_t)(d2 & 0x7Fu);

    if (st == 0xC0u) {
        if (ch < NTRK && data1 < PRE_NFACT) {
            if (preset_load(&trk[ch], data1) == 0) {
                ui.force = 1;
            }
        }
        return;
    }

    if (st == 0xB0u) {
        if (data1 == 120u || data1 == 123u) {
            if (ch < NTRK) {
                drum_cut(&trk[ch]);
            }
            return;
        }
        if (data1 == 0u || data1 == 32u) {
            return;
        }
        if (ml_arm || hortator_cc_is_learned(data1)) {
            const uint32_t pkt = 0x0Bu | ((uint32_t)status << 8) | (data1 << 16) | (data2 << 24);
            midi_in_event(pkt);
            midi_block();
            return;
        }
        if (ch < NTRK) {
            const int paramId = hortator_cc_param_id(data1);
            if (paramId >= 0) {
                ml_set(&trk[ch], (uint32_t)paramId, data2);
                ui.force = 1;
            }
        }
        return;
    }

    if (st == 0x80u || st == 0x90u) {
        const uint32_t cin = (st == 0x80u) ? 0x08u : 0x09u;
        const uint32_t pkt = cin | ((uint32_t)status << 8) | (data1 << 16) | (data2 << 24);
        midi_in_event(pkt);
        midi_block();
    }
}

int hortator_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    (void)d1;
    (void)d2;
    if (!s_booted || !song.g[G_CLOCK]) return 0;
    if (status == 0xF8u || status == 0xFAu || status == 0xFBu || status == 0xFCu) {
        const uint32_t pkt = 0x0Fu | ((uint32_t)status << 8);
        midi_in_event(pkt);
        return 1;
    }
    return 0;
}

void hortator_juji_all_notes_off(void) {
    if (!s_booted) return;
    seq_stop();
    transport_req = 0u;
    for (uint32_t k = 0u; k < NTRK; ++k) {
        drum_cut(&trk[k]);
    }
    mi_r = mi_w;
    midi_in_overflow = 0;
}

void hortator_juji_set_buttons(uint32_t buttonMask) {
    if (!s_booted) return;
    const uint32_t changed = buttonMask ^ s_prevButtons;
    for (uint32_t b = 0u; b < NB; ++b) {
        if ((changed >> b) & 1u) {
            sim_btn(b, (int)((buttonMask >> b) & 1u));
        }
    }
    s_prevButtons = buttonMask;
}

void hortator_juji_set_keys(uint32_t keyMask) {
    if (!s_booted) return;
    const uint32_t mask27 = keyMask & ((1u << 27) - 1u);
    const uint32_t changed = mask27 ^ s_prevKeys;
    for (uint32_t n = 0u; n < 27u; ++n) {
        if ((changed >> n) & 1u) {
            sim_key(n, (int)((mask27 >> n) & 1u));
        }
    }
    s_prevKeys = mask27;
}

void hortator_juji_turn_encoder(uint32_t encoderIndex, int32_t steps) {
    if (!s_booted || encoderIndex >= NE || steps == 0) return;
    sim_enc(encoderIndex, steps);
}

void hortator_juji_set_master(uint32_t raw0To1023) {
    s_masterRaw = (raw0To1023 > 1023u) ? 1023u : raw0To1023;
    if (!s_booted) return;
    sim_master(s_masterRaw);
}

void hortator_juji_set_play(int playing) {
    if (!s_booted) return;
    if (playing) {
        if (song.g[G_CLOCK]) {
            transport_req = 1u;
        } else {
            seq_start();
            transport_req = 0u;
        }
    } else {
        seq_stop();
        transport_req = 0u;
    }
}

void hortator_juji_set_clock_external(int external) {
    if (!s_booted) return;
    const int16_t target = external ? 1 : 0;
    if (song.g[G_CLOCK] == target) return;
    seq_stop();
    song.g[G_CLOCK] = target;
    memset(&midi_clock, 0, sizeof midi_clock);
    midi_clock.mode = (uint8_t)target;
    midi_beat_samples = 0;
    ui.force = 1;
}

void hortator_juji_select_track(uint32_t channel) {
    if (!s_booted || channel >= NTRK) return;
    track_select(channel);
}

void hortator_juji_reset_channel_default(uint32_t channel) {
    if (!s_booted || channel >= NTRK) return;
    track_t* const t = &trk[channel];
    drum_cut(t);
    for (uint32_t i = 0u; i < P_COUNT; ++i) {
        if (i < P_E0 || i > P_E7) {
            t->p[i] = TP[i].def;
        }
    }
    memset(t->step, 0, sizeof t->step);
    drum_set_model(t, KIT_DEF[channel][0]);
    t->p[P_NOTE] = KIT_DEF[channel][1];
    t->pre_ed = 0u;
    motion_rebase(channel);
    ui.force = 1;
}

int hortator_juji_selected_track(void) {
    return s_booted ? (int)song.sel : 0;
}

int hortator_juji_channel_eng_preset(uint32_t channel, int* outEngine, int* outPreset) {
    if (!s_booted || channel >= NTRK) return 0;
    if (outEngine) *outEngine = (int)trk[channel].model;
    if (outPreset) *outPreset = (int)trk[channel].pre;
    return 1;
}

int hortator_juji_channel_program(uint32_t channel) {
    if (!s_booted || channel >= NTRK) return -1;
    const uint32_t pre = trk[channel].pre;
    return (pre < HORTATOR_PC_PRESET_CAP && pre < PRE_NFACT) ? (int)pre : -1;
}

const uint16_t* hortator_juji_screen(void) {
    return sim_fb();
}

uint32_t hortator_juji_screen_draws(void) {
    return s_booted ? hortator_find_draw_count() : 0u;
}

uint32_t hortator_juji_led_buttons(void) {
    return s_booted ? sim_leds() : 0u;
}

uint32_t hortator_juji_led_keys(void) {
    return s_booted ? sim_key_leds() : 0u;
}

int hortator_juji_is_playing(void) {
    if (!s_booted) return 0;
    if (transport_req == 1u) return 1;
    if (transport_req == 2u) return 0;
    return sim_playing() ? 1 : 0;
}

uint32_t hortator_juji_bpm(void) {
    if (!s_booted) return 120u;
    const int16_t bpm = song.g[G_BPM];
    return (bpm >= 40 && bpm <= 240) ? (uint32_t)bpm : 120u;
}

uint32_t hortator_juji_voices_sounding(void) {
    if (!s_booted) return 0u;
    uint32_t active = 0u;
    for (uint32_t k = 0u; k < NTRK; ++k) {
        if (trk[k].dtail != 0 || trk[k].rs.ring) {
            ++active;
            continue;
        }
        int found = 0;
        for (uint32_t v = 0u; v < NDV; ++v) {
            if (trk[k].v[v].active || trk[k].lv[v].active) {
                found = 1;
                break;
            }
        }
        if (found) ++active;
    }
    return active;
}

size_t hortator_juji_state_max(void) {
    return sizeof(hortator_state_hdr_t) + (size_t)HORTATOR_FLASH_SECTORS * (sizeof(uint16_t) + 4096u);
}

size_t hortator_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap < sizeof(hortator_state_hdr_t)) return 0u;

    uint32_t activeSectors = 0u;
    for (uint32_t s = 0u; s < HORTATOR_FLASH_SECTORS; ++s) {
        if (!hortator_sector_is_erased(hflash + s * 4096u)) {
            ++activeSectors;
        }
    }

    const size_t needed = sizeof(hortator_state_hdr_t) + (size_t)activeSectors * (sizeof(uint16_t) + 4096u);
    if (needed > cap) return 0u;

    hortator_state_hdr_t hdr;
    memset(&hdr, 0, sizeof hdr);
    hdr.magic[0] = 'H';
    hdr.magic[1] = 'R';
    hdr.magic[2] = 'T';
    hdr.magic[3] = '1';
    hdr.version = 1u;
    hdr.sectorCount = activeSectors;
    hdr.masterRaw = s_masterRaw;
    for (uint32_t i = 0u; i < G_COUNT; ++i) {
        hdr.globals[i] = song.g[i];
    }
    hdr.sel = (song.sel < NTRK) ? song.sel : 0u;
    hdr.seqMode = song.seq_mode;
    hdr.rec = song.rec;
    hdr.octave = song.octave;
    hdr.muteQ = song.mute_q;
    hdr.solo = song.solo;
    hdr.lslot = song.lslot;
    hdr.lockBank = mo.b;
    if (hdr.lockBank.magic == 0u) {
        lk_seal(&hdr.lockBank, hdr.lockBank.slot & 3u);
    }
    hdr.activeVarBank = var_buf[var_play];
    if (hdr.activeVarBank.magic == 0u && hdr.activeVarBank.used == 0u) {
        var_empty(&hdr.activeVarBank, hdr.activeVarBank.slot & 3u);
    }
    for (uint32_t k = 0u; k < NTRK; ++k) {
        for (uint32_t p = 0u; p < P_COUNT; ++p) {
            hdr.trackParams[k][p] = trk[k].p[p];
        }
        memcpy(hdr.trackSteps[k], trk[k].step, sizeof hdr.trackSteps[k]);
        hdr.trackPre[k] = trk[k].pre;
        hdr.trackPreEd[k] = trk[k].pre_ed;
        hdr.trackModel[k] = trk[k].model;
        hdr.trackKeyNt[k] = trk[k].key_nt;
    }

    memcpy(dst, &hdr, sizeof hdr);
    size_t off = sizeof hdr;
    for (uint32_t s = 0u; s < HORTATOR_FLASH_SECTORS; ++s) {
        const uint8_t* sector = hflash + s * 4096u;
        if (!hortator_sector_is_erased(sector)) {
            const uint16_t idx = (uint16_t)s;
            memcpy(dst + off, &idx, sizeof idx);
            off += sizeof idx;
            memcpy(dst + off, sector, 4096u);
            off += 4096u;
        }
    }
    return off;
}

int hortator_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len < sizeof(hortator_state_hdr_t)) return -1;

    hortator_state_hdr_t hdr;
    memcpy(&hdr, src, sizeof hdr);
    if (memcmp(hdr.magic, "HRT1", 4) != 0 || hdr.version != 1u) {
        return -1;
    }
    if (hdr.sectorCount > HORTATOR_FLASH_SECTORS) {
        return -1;
    }
    const size_t expected =
        sizeof(hortator_state_hdr_t) + (size_t)hdr.sectorCount * (sizeof(uint16_t) + 4096u);
    if (len != expected) {
        return -1;
    }

    /* Validate all header invariants, banks, parameters, and sector indices before mutating live state. */
    if (hdr.masterRaw > 1023u || hdr.sel >= NTRK || hdr.seqMode > 3u || hdr.lslot >= 4u) {
        return -1;
    }
    if (hdr.lockBank.slot >= 4u || !lk_valid(&hdr.lockBank, hdr.lockBank.slot)) {
        return -1;
    }
    if (hdr.activeVarBank.slot >= 4u ||
        !var_valid(&hdr.activeVarBank, hdr.activeVarBank.slot, 8u + hdr.activeVarBank.used)) {
        return -1;
    }
    for (uint32_t k = 0u; k < NTRK; ++k) {
        if (hdr.trackModel[k] >= NMODELS ||
            hdr.trackParams[k][P_MODEL] < 0 || (uint32_t)hdr.trackParams[k][P_MODEL] >= NMODELS ||
            hdr.trackParams[k][P_SLEN] < 1 || hdr.trackParams[k][P_SLEN] > NSTEP ||
            (hdr.trackPre[k] != PRE_NONE && hdr.trackPre[k] >= PRE_NID)) {
            return -1;
        }
    }

    size_t scanOff = sizeof hdr;
    for (uint32_t i = 0u; i < hdr.sectorCount; ++i) {
        uint16_t idx = 0u;
        memcpy(&idx, src + scanOff, sizeof idx);
        if (idx >= HORTATOR_FLASH_SECTORS) {
            return -1;
        }
        scanOff += sizeof idx + 4096u;
    }

    seq_stop();
    transport_req = 0u;
    for (uint32_t k = 0u; k < NTRK; ++k) {
        drum_cut(&trk[k]);
    }
    mi_r = mi_w;
    midi_in_overflow = 0;

    sim_flash_reset();
    size_t off = sizeof hdr;
    for (uint32_t i = 0u; i < hdr.sectorCount; ++i) {
        uint16_t idx = 0u;
        memcpy(&idx, src + off, sizeof idx);
        off += sizeof idx;
        memcpy(hflash + (size_t)idx * 4096u, src + off, 4096u);
        off += 4096u;
    }
    sim_flash_clean();

    persist_boot();
    panel_init();
    drum_boot_init();

    s_masterRaw = hdr.masterRaw;
    sim_master(s_masterRaw);
    sim_knob = (int32_t)(s_masterRaw * 16u);
    for (uint32_t i = 0u; i < G_COUNT; ++i) {
        song.g[i] = (GP[i].max >= GP[i].min) ? (int16_t)clamp(hdr.globals[i], GP[i].min, GP[i].max) : 0;
    }
    song.sel = hdr.sel;
    song.seq_mode = hdr.seqMode;
    song.rec = hdr.rec;
    song.octave = (int8_t)clamp(hdr.octave, -2, 2);
    song.mute_q = hdr.muteQ;
    song.solo = hdr.solo;
    song.lslot = hdr.lslot;

    mo.b = hdr.lockBank;
    var_buf[var_play] = hdr.activeVarBank;

    for (uint32_t k = 0u; k < NTRK; ++k) {
        trk[k].p[P_MODEL] = hdr.trackParams[k][P_MODEL];
        trk[k].model = (uint8_t)trk[k].p[P_MODEL];
        trk[k].p[P_ITYPE] = (int16_t)clamp(hdr.trackParams[k][P_ITYPE], TP[P_ITYPE].min, TP[P_ITYPE].max);
        trk[k].p[P_RMODEL] = (int16_t)clamp(hdr.trackParams[k][P_RMODEL], TP[P_RMODEL].min, TP[P_RMODEL].max);
        for (uint32_t p = 0u; p < P_COUNT; ++p) {
            if (p == P_MODEL || p == P_ITYPE || p == P_RMODEL) continue;
            const param_desc_t* const d = track_desc(&trk[k], p);
            if (d && d->max >= d->min) {
                trk[k].p[p] = (int16_t)clamp(hdr.trackParams[k][p], d->min, d->max);
            } else {
                trk[k].p[p] = hdr.trackParams[k][p];
            }
        }
        trk[k].p[P_SLEN] = (int16_t)clamp(trk[k].p[P_SLEN], 1, NSTEP);
        memcpy(trk[k].step, hdr.trackSteps[k], sizeof trk[k].step);
        trk[k].pre = hdr.trackPre[k];
        trk[k].pre_ed = hdr.trackPreEd[k];
        trk[k].key_nt = hdr.trackKeyNt[k];
        motion_rebase(k);
    }

    memset(&midi_clock, 0, sizeof midi_clock);
    midi_clock.mode = (uint8_t)song.g[G_CLOCK];
    midi_beat_samples = 0;

    ui.force = 1;
    sim_frame();
    return 0;
}

uint32_t hortator_juji_preset_count(void) {
    return (PRE_NFACT < HORTATOR_PC_PRESET_CAP) ? PRE_NFACT : HORTATOR_PC_PRESET_CAP;
}

int hortator_juji_preset_info(uint32_t index, char* outName, size_t nameCap,
                              char* outCategory, size_t catCap) {
    const uint32_t count = hortator_juji_preset_count();
    if (index >= count) return 0;
    const preset_t* const pr = &PRE_FACTORY[index];
    const uint32_t bankIdx =
        (index < PRE_BANK_START[1]) ? PB_MD : (index < PRE_BANK_START[2]) ? PB_MODERN : PB_CLASSIC;
    hortator_copy_str(outName, nameCap, pr->name);
    hortator_copy_str(outCategory, catCap, N_PBANK[bankIdx]);
    return 1;
}
