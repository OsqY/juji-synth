/* Juji DAW isolation & bridge wrapper around unmodified vendored Rastapopolix/tessera (GPL-3.0-only). */
#include "tessera_bridge.h"
#include "tessera_symbol_prefix.h"

#include "../third_party/tessera/platform/core/core_unit.c"

static uint32_t s_booted = 0u;
static float s_stemBuf[4][1024];

int tessera_juji_booted(void) { return (int)s_booted; }

int tessera_juji_boot(uint32_t seed, int skipSplash) {
    (void)seed;
    (void)skipSplash;
    if (s_booted) return 0;
    tess_core_boot();
    s_booted = 1u;
    return 0;
}

void tessera_juji_configure_host(void) {}

const char* tessera_juji_version(void) { return "Tessera"; }

void tessera_juji_render(float* left, float* right, uint32_t frames) {
    if (!left || !right || frames == 0u) return;
    if (!s_booted) {
        memset(left, 0, (size_t)frames * sizeof(float));
        memset(right, 0, (size_t)frames * sizeof(float));
        return;
    }
    uint32_t offset = 0u;
    while (offset < frames) {
        const uint32_t rem = frames - offset;
        const uint32_t m = rem < 1024u ? rem : 1024u;
        tess_core_render(left + offset, right + offset, NULL, m);
        offset += m;
    }
}

void tessera_juji_render_multi_bus(
    float* masterL, float* masterR,
    float* const* busL, float* const* busR,
    uint32_t busCount, uint32_t frames) {
    if (!masterL || !masterR || frames == 0u) return;
    const uint32_t nBuses = (busCount < 4u) ? busCount : 4u;
    if (!s_booted) {
        memset(masterL, 0, (size_t)frames * sizeof(float));
        memset(masterR, 0, (size_t)frames * sizeof(float));
        for (uint32_t ch = 0u; ch < nBuses; ++ch) {
            if (busL && busL[ch]) memset(busL[ch], 0, (size_t)frames * sizeof(float));
            if (busR && busR[ch]) memset(busR[ch], 0, (size_t)frames * sizeof(float));
        }
        return;
    }
    float* stemPtrs[4] = { s_stemBuf[0], s_stemBuf[1], s_stemBuf[2], s_stemBuf[3] };
    uint32_t offset = 0u;
    while (offset < frames) {
        const uint32_t rem = frames - offset;
        const uint32_t m = rem < 1024u ? rem : 1024u;
        tess_core_render(masterL + offset, masterR + offset, stemPtrs, m);
        for (uint32_t ch = 0u; ch < nBuses; ++ch) {
            float* const dstL = (busL != NULL) ? busL[ch] : NULL;
            float* const dstR = (busR != NULL) ? busR[ch] : NULL;
            if (!dstL && !dstR) continue;
            int32_t pan = trk[ch].p[P_PAN];
            if (pan < -64) pan = -64;
            if (pan > 63) pan = 63;
            const float normPan = (float)pan / 64.0f;
            const float gL = 0.5f * (1.0f - normPan);
            const float gR = 0.5f * (1.0f + normPan);
            const float* src = s_stemBuf[ch];
            for (uint32_t i = 0u; i < m; ++i) {
                const float s = src[i];
                if (dstL) dstL[offset + i] = s * gL;
                if (dstR) dstR[offset + i] = s * gR;
            }
        }
        offset += m;
    }
}

void tessera_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return;
    tess_core_midi(status, d1, d2);
}

int tessera_juji_enqueue_clock_midi(uint8_t status, uint8_t d1, uint8_t d2) {
    if (!s_booted) return 0;
    return (int)tess_core_midi(status, d1, d2);
}

void tessera_juji_all_notes_off(void) {
    if (!s_booted) return;
    for (uint8_t ch = 0u; ch < 4u; ++ch) {
        tess_core_midi((uint8_t)(0xB0u | ch), 120u, 0u);
        tess_core_midi((uint8_t)(0xB0u | ch), 123u, 0u);
    }
}

void tessera_juji_set_buttons(uint32_t heldMask) {
    if (!s_booted) return;
    tess_core_buttons(heldMask);
}

void tessera_juji_set_keys(uint32_t heldMask) {
    if (!s_booted) return;
    tess_core_keys(heldMask);
}

void tessera_juji_turn_encoder(int role, int32_t steps) {
    if (!s_booted || role < 0) return;
    tess_core_enc((uint32_t)role, steps);
}

void tessera_juji_set_master(uint32_t level) {
    if (!s_booted) return;
    tess_core_master(level);
}

void tessera_juji_set_play(int on) {
    if (!s_booted) return;
    tess_core_transport(on ? 1 : 0);
}

void tessera_juji_set_clock_external(int on) {
    (void)on;
}

void tessera_juji_generate(uint32_t genre, uint32_t seed, uint32_t energy, uint32_t form) {
    (void)energy;
    (void)form;
    if (!s_booted) return;
    const uint32_t count = tess_core_gen_styles();
    if (count == 0u) return;
    tess_core_generate(genre % count, seed == 0u ? 1u : seed, 100u, 0u);
}

void tessera_juji_select_track(uint32_t channel) {
    if (!s_booted) return;
    tess_core_track_select(channel);
}

int tessera_juji_selected_track(void) {
    return s_booted ? (int)tess_core_track() : 0;
}

int tessera_juji_channel_program(uint32_t channel) {
    (void)channel;
    return -1;
}

uint32_t tessera_juji_genre_count(void) {
    return tess_core_gen_styles();
}

const char* tessera_juji_genre_name(uint32_t index) {
    const char* name = tess_core_gen_style(index);
    return name ? name : "";
}

const uint16_t* tessera_juji_screen(void) {
    return host_screen;
}

uint32_t tessera_juji_screen_draws(void) {
    return (uint32_t)host_sent;
}

uint32_t tessera_juji_led_buttons(void) {
    return led_buttons(fm1_led);
}

uint32_t tessera_juji_led_keys(void) {
    return led_keys(fm1_led);
}

int tessera_juji_is_playing(void) {
    return s_booted ? (int)tess_core_playing() : 0;
}

uint32_t tessera_juji_bpm(void) {
    return s_booted ? tess_core_bpm() : 120u;
}

uint32_t tessera_juji_voices_sounding(void) {
    return (s_booted && tess_core_playing()) ? 1u : 0u;
}

size_t tessera_juji_state_max(void) {
    return (size_t)tess_core_tsp_max();
}

size_t tessera_juji_state_save(uint8_t* dst, size_t cap) {
    if (!s_booted || !dst || cap == 0u) return 0u;
    return (size_t)tess_core_save(dst, (uint32_t)cap);
}

int tessera_juji_state_load(const uint8_t* src, size_t len) {
    if (!s_booted || !src || len == 0u) return -1;
    const uint32_t rc = tess_core_load(src, (uint32_t)len);
    if (rc != 0u) return -1;
    ui.force = 1;
    return 0;
}
