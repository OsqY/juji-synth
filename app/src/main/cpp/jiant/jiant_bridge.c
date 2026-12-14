/* Juji DAW isolation & bridge wrapper around unmodified vendored upstream JIANT core. */
#ifndef FELUCCA_HOST_POWER
#define FELUCCA_HOST_POWER 1
#endif
#ifndef JIANT_NO_REAL_LOAD
#define JIANT_NO_REAL_LOAD 1
#endif

/* Prefix every non-jiant_* external symbol emitted by hostsim.c / felucca_web.c / firmware
 * so libjiant_core.a exports exclusively `jiant_*` symbols with zero collision risk. */
#define _bss_end jiant_internal__bss_end
#define _bss_start jiant_internal__bss_start
#define _data_end jiant_internal__data_end
#define _data_load jiant_internal__data_load
#define _data_start jiant_internal__data_start
#define _hot_end jiant_internal__hot_end
#define _hot_load jiant_internal__hot_load
#define _low_end jiant_internal__low_end
#define _pool_end jiant_internal__pool_end
#define _pool_start jiant_internal__pool_start
#define _rt_end jiant_internal__rt_end
#define _rt_load jiant_internal__rt_load
#define _rt_start jiant_internal__rt_start
#define bootguard jiant_internal_bootguard
#define felucca_dbg jiant_internal_felucca_dbg
#define felucca_memcmp jiant_internal_felucca_memcmp
#define felucca_memcpy jiant_internal_felucca_memcpy
#define felucca_memset jiant_internal_felucca_memset
#define fm1_alnk0_irq jiant_internal_fm1_alnk0_irq
#define fm1_cstart jiant_internal_fm1_cstart
#define fm1_timer5_irq jiant_internal_fm1_timer5_irq
#define fm1_timer5_top jiant_internal_fm1_timer5_top
#define hostsim_main jiant_internal_hostsim_main
#define isr_alnk0 jiant_internal_isr_alnk0
#define isr_timer5 jiant_internal_isr_timer5
#define panel jiant_internal_panel
#define proj_slot jiant_internal_proj_slot
#define settings jiant_internal_settings

#define web_anim_levels jiant_internal_web_anim_levels
#define web_beat_samples jiant_internal_web_beat_samples
#define web_bk_buf jiant_internal_web_bk_buf
#define web_bk_len jiant_internal_web_bk_len
#define web_bk_max jiant_internal_web_bk_max
#define web_bk_put jiant_internal_web_bk_put
#define web_boot jiant_internal_web_boot
#define web_breath_buttons jiant_internal_web_breath_buttons
#define web_breath_keys jiant_internal_web_breath_keys
#define web_buttons jiant_internal_web_buttons
#define web_dim_buttons jiant_internal_web_dim_buttons
#define web_dim_keys jiant_internal_web_dim_keys
#define web_dim_level jiant_internal_web_dim_level
#define web_enc jiant_internal_web_enc
#define web_flash_writes_count jiant_internal_web_flash_writes_count
#define web_gen jiant_internal_web_gen
#define web_gen_count jiant_internal_web_gen_count
#define web_gen_last jiant_internal_web_gen_last
#define web_gen_name jiant_internal_web_gen_name
#define web_keys jiant_internal_web_keys
#define web_lit_buttons jiant_internal_web_lit_buttons
#define web_lit_keys jiant_internal_web_lit_keys
#define web_master jiant_internal_web_master
#define web_mid_keys jiant_internal_web_mid_keys
#define web_midi jiant_internal_web_midi
#define web_midi_take jiant_internal_web_midi_take
#define web_midi_tap jiant_internal_web_midi_tap
#define web_mix_skip jiant_internal_web_mix_skip
#define web_nor jiant_internal_web_nor
#define web_nor_erase jiant_internal_web_nor_erase
#define web_nor_size jiant_internal_web_nor_size
#define web_now_ms jiant_internal_web_now_ms
#define web_out_l jiant_internal_web_out_l
#define web_out_r jiant_internal_web_out_r
#define web_play jiant_internal_web_play
#define web_playing jiant_internal_web_playing
#define web_render jiant_internal_web_render
#define web_sample_rate jiant_internal_web_sample_rate
#define web_screen jiant_internal_web_screen
#define web_screen_draws jiant_internal_web_screen_draws
#define web_seed jiant_internal_web_seed
#define web_song_bars jiant_internal_web_song_bars
#define web_song_cur jiant_internal_web_song_cur
#define web_song_end jiant_internal_web_song_end
#define web_song_play jiant_internal_web_song_play
#define web_song_rows jiant_internal_web_song_rows
#define web_song_select jiant_internal_web_song_select
#define web_stem_out jiant_internal_web_stem_out
#define web_stems jiant_internal_web_stems
#define web_test_heavy jiant_internal_web_test_heavy
#define web_test_user_preset jiant_internal_web_test_user_preset
#define web_trk_live jiant_internal_web_trk_live

#include "../third_party/jiant/ports/core/jiant_core.c"
#include "jiant_bridge.h"

#include <string.h>

static void jiant_copy_str(char* dst, size_t cap, const char* src)
{
    if (!dst || cap == 0u)
        return;
    if (!src) {
        dst[0] = '\0';
        return;
    }
    size_t i = 0u;
    for (; i + 1u < cap && src[i] != '\0'; ++i)
        dst[i] = src[i];
    dst[i] = '\0';
}

JC_API void jiant_juji_configure_multitimbral(void)
{
    song.g[G_ROUTE] = 0; /* ROUTE CH1-6 */
    trks_put(1u);        /* Enable all 6 synth parts (trk_live = NTRK = 6) */
}

JC_API uint32_t jiant_juji_preset_count(void)
{
    uint32_t all = 0u;
    preset_all_pos(&all);
    return all > 128u ? 128u : all;
}

JC_API int jiant_juji_preset_info(
    uint32_t index,
    char* nameBuf,
    size_t nameCap,
    char* engineBuf,
    size_t engineCap)
{
    uint32_t all = 0u;
    preset_all_pos(&all);
    if (all > 128u)
        all = 128u;
    if (index >= all)
        return 0;

    uint32_t k = 0u;
    uint32_t e = preset_all_at(index, &k);
    if (e < NENGINES && ENGINES[e] != NULL && ENGINES[e]->presets != NULL && k < ENGINES[e]->npresets) {
        jiant_copy_str(nameBuf, nameCap, ENGINES[e]->presets[k].name);
        jiant_copy_str(engineBuf, engineCap, ENGINES[e]->name);
        return 1;
    }
    return 0;
}

static void jiant_drain_midi_queue_now(void)
{
    const uint32_t clock_mode = (uint32_t)song.g[G_CLOCK];
    if (mi_r != mi_w && midi_clock.mode != clock_mode) {
        seq_stop();
        memset(&midi_clock, 0, sizeof midi_clock);
        midi_clock.mode = (uint8_t)clock_mode;
        midi_beat_samples = 0;
    }
    while (mi_r != mi_w) {
        const uint32_t at = mi_r % MQ;
        const uint32_t pkt = midi_in_q[at];
        const uint32_t status = (pkt >> 8) & 0xFFu;
        const uint32_t st = status & 0xF0u;
        const uint32_t ch = status & 0x0Fu;
        const uint32_t d1 = (pkt >> 16) & 0x7Fu;
        const uint32_t d2 = (pkt >> 24) & 0x7Fu;
        const uint32_t source = midi_in_source[at] ? midi_in_source[at] : 1u;
        const uint32_t ms = midi_in_ms[at];
        mi_r++;
        if (status >= 0xF8u) {
            if (clock_mode == source) {
                if (status == 0xF8u)
                    midi_clock_pulse(ms);
                else
                    midi_clock_transport(status, ms);
            }
        } else {
            midi_event(st, ch, d1, d2);
        }
    }
}

JC_API void jiant_juji_all_notes_off(void)
{
    jiant_drain_midi_queue_now();
    if (song.playing || cin_left) {
        seq_stop();
    }
    transport_req = 0;
    for (uint32_t ch = 0u; ch < 6u; ++ch) {
        midi_event(0xB0u, ch, 120u, 0u);
        midi_event(0xB0u, ch, 123u, 0u);
    }
}

JC_API void jiant_juji_select_track(uint32_t channel)
{
    if (channel >= NTRK)
        return;
    track_select(channel);
}

JC_API int jiant_juji_selected_track(void)
{
    return (song.sel < NTRK) ? (int)song.sel : 0;
}

static void jiant_settle_channel_reset(uint32_t channel)
{
    /* Reset param_kept() channel mix values so Program Change / project restore
     * leaves JIANT's track mix aligned with JiantModuleBackend defaults. */
    TSEL->p[P_LEVEL] = TP[P_LEVEL].def;
    TSEL->p[P_PAN] = TP[P_PAN].def;
    TSEL->p[P_MUTE] = 0;
    /* Settle pending panic / engine switch immediately on this track so subsequent
     * CCs and NoteOns in the same audio block target the new engine cleanly. */
    panic_req &= (uint8_t)~(1u << channel);
    midi_forget_track(channel);
    trk_all_off(TSEL);
    for (uint32_t v = 0u; v < NVOICE; ++v) {
        TSEL->v[v].active = TSEL->v[v].gate = 0;
        TSEL->v[v].stage = 0;
        TSEL->v[v].env = TSEL->v[v].env_out = 0;
    }
    TSEL->xf_on = TSEL->xf_dip = 0;
    TSEL->xf = 0;
    TSEL->xp_n = 0;
    if (xf_snap_t == channel)
        xf_snap_t = 0xFFu;
    engine_block(TSEL);
    ui.force = 1;
}

JC_API void jiant_juji_reset_channel_default(uint32_t channel)
{
    if (channel >= NTRK)
        return;
    const uint8_t prevSel = song.sel;
    song.sel = (uint8_t)channel;
    load_begin(TSEL, LOAD_SOUND | LOAD_PAT);
    track_defaults(TSEL);
    power_sound_of(TSEL, channel);
    motion_clear(TSEL);
    load_end(TSEL);
    jiant_settle_channel_reset(channel);
    song.sel = prevSel;
}

JC_API int jiant_juji_channel_eng_preset(uint32_t channel, int* outEngine, int* outPreset)
{
    if (channel >= NTRK)
        return 0;
    if (outEngine)
        *outEngine = (int)trk[channel].eng_req;
    if (outPreset)
        *outPreset = (int)trk[channel].preset;
    return 1;
}

JC_API int jiant_juji_channel_program(uint32_t channel)
{
    if (channel >= NTRK)
        return -1;
    const uint32_t eng = (uint32_t)trk[channel].eng_req;
    const uint32_t pr = (uint32_t)trk[channel].preset;
    const uint32_t total = jiant_juji_preset_count();
    for (uint32_t p = 0u; p < total; ++p) {
        uint32_t k = 0u;
        const uint32_t e = preset_all_at(p, &k);
        if (e == eng && k == pr)
            return (int)p;
    }
    return -1;
}

JC_API void jiant_juji_apply_program_now(uint32_t channel, uint32_t program)
{
    if (channel >= NTRK)
        return;
    const uint8_t prevSel = song.sel;
    uint32_t all = 0u;
    song.sel = (uint8_t)channel;
    preset_all_pos(&all);
    if (program < all) {
        uint32_t k = 0u;
        const uint32_t e = preset_all_at(program, &k);
        if (e == NENGINES) {
            up_load(k);
        } else if (e < NENGINES) {
            if (e != TSEL->eng_req)
                set_engine(e);
            apply_preset(k);
        }
        jiant_settle_channel_reset(channel);
    }
    song.sel = prevSel;
}

JC_API void jiant_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2)
{
    const uint32_t st = (uint32_t)(status & 0xF0u);
    const uint32_t ch = (uint32_t)(status & 0x0Fu);
    if (st < 0x80u || st > 0xE0u)
        return;

    jiant_drain_midi_queue_now();

    if (st == 0xC0u) {
        if (ch < NTRK) {
            jiant_juji_apply_program_now(ch, (uint32_t)(d1 & 0x7Fu));
        }
        return;
    }

    midi_event(st, ch, (uint32_t)(d1 & 0x7Fu), (uint32_t)(d2 & 0x7Fu));
}

JC_API void jiant_juji_render_multi_bus(
    float* masterL, float* masterR,
    float* const* busL, float* const* busR,
    uint32_t busCount, uint32_t frames)
{
    if (!masterL || !masterR || frames == 0u) return;
    if (!web_stems_on) {
        web_stems(1u);
    }
    const uint32_t nBuses = (busCount < (uint32_t)NTRK) ? busCount : (uint32_t)NTRK;
    uint32_t offset = 0u;
    while (offset < frames) {
        const uint32_t rem = frames - offset;
        const uint32_t m = rem < 1024u ? rem : 1024u;
        web_render(m);
        memcpy(masterL + offset, out_l, (size_t)m * sizeof(float));
        memcpy(masterR + offset, out_r, (size_t)m * sizeof(float));
        for (uint32_t ch = 0u; ch < nBuses; ++ch) {
            const float* stem = web_stem_out(ch);
            float* dstL = (busL != NULL) ? busL[ch] : NULL;
            float* dstR = (busR != NULL) ? busR[ch] : NULL;
            if (!dstL && !dstR) continue;
            int32_t pan = trk[ch].p[P_PAN];
            if (pan < -64) pan = -64;
            if (pan > 63) pan = 63;
            const float normPan = (float)pan / 64.0f;
            const float gL = 0.5f * (1.0f - normPan);
            const float gR = 0.5f * (1.0f + normPan);
            for (uint32_t i = 0u; i < m; ++i) {
                const float s = stem[i];
                if (dstL) dstL[offset + i] = s * gL;
                if (dstR) dstR[offset + i] = s * gR;
            }
        }
        offset += m;
    }
}
