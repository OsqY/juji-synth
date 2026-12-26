/* SPDX-License-Identifier: MIT
 * SCREW-1 Factory Loop Synthesizer & User WAV/Song Loader
 * Zero-copy active bank pointer; pure integer C99: zero malloc, zero double, zero 64-bit division. */
#include "screw_samples.h"

/* Factory loop buffer in .pool SRAM (always 128 KiB) */
PLAT_POOL static screw_factory_sample_t g_factory;

#ifdef PLAT_HOST
/* Host / juji-synth holds 2 independent full-song slots (up to 8 min @ 22050 Hz each) */
PLAT_POOL static screw_user_sample_t g_user[SCREW_NUM_USER_SLOTS];
#else
/* Tight FM-1 target: single user slot metadata */
static struct {
    uint32_t len;
    char     name[SCREW_NAME_LEN];
    uint8_t  loaded;
} g_user_meta[SCREW_NUM_USER_SLOTS];
#endif

static const int16_t *g_active_pcm   = 0;
static uint32_t       g_active_len   = 0u;
static const uint8_t *g_active_peaks = 0;

static const char *const FACTORY_NAMES[SCREW_NUM_FACTORY_BANKS] = {
    "PURPLE RHODES",
    "HOUSTON BRASS",
    "MEMPHIS BELLS",
    "G-FUNK LEAD",
    "CHOPPED CHOIR",
    "DUSTY BREAK",
    "SOUTH ORGAN",
    "SCREW GUITAR",
    "PHONK COWBELL",
    "SOUL STRINGS",
    "TRUNK BASS",
    "VINYL PIANO"
};

static int g_current_bank = 0;

static void copy_name(char *dst, const char *src) {
    uint32_t i = 0u;
    if (!src) src = "EMPTY";
    while (i + 1u < SCREW_NAME_LEN && src[i] != '\0') {
        char c = src[i];
        if (c >= 'a' && c <= 'z') c = (char)(c - ('a' - 'A'));
        if (c < 32 || c > 95) c = ' ';
        dst[i] = c;
        i++;
    }
    dst[i] = '\0';
}

static void compute_peaks_buf(const int16_t *pcm, uint32_t len, uint8_t *peaks) {
    uint32_t i;
    if (len == 0u || !pcm) {
        for (i = 0u; i < SCREW_PEAK_BINS; i++) peaks[i] = 0u;
        return;
    }
    uint32_t bin_step = len / SCREW_PEAK_BINS;
    if (bin_step == 0u) bin_step = 1u;
    /* Keep peak computation instant even on 10.5M-sample full songs */
    uint32_t stride = (bin_step > 256u) ? (bin_step >> 6) : 1u;
    for (i = 0u; i < SCREW_PEAK_BINS; i++) {
        uint32_t start = i * bin_step;
        uint32_t end = start + bin_step;
        if (end > len) end = len;
        if (start >= len) {
            peaks[i] = 0u;
            continue;
        }
        int32_t peak = 0;
        uint32_t j;
        for (j = start; j < end; j += stride) {
            int32_t v = pcm[j];
            if (v < 0) v = -v;
            if (v > peak) peak = v;
        }
        uint32_t p = (uint32_t)((peak * 100) >> 15);
        if (p > 100u) p = 100u;
        peaks[i] = (uint8_t)p;
    }
}

static void set_active_factory(void) {
    g_active_pcm   = g_factory.pcm;
    g_active_len   = g_factory.len;
    g_active_peaks = g_factory.peaks;
}

static void synth_purple_rhodes(screw_factory_sample_t *s) {
    static const int8_t chords[4][4] = {
        {50, 53, 57, 64},
        {46, 53, 57, 62},
        {43, 50, 55, 62},
        {45, 52, 57, 61}
    };
    const uint32_t len = 64000u;
    uint32_t ph[4] = {0u, 0u, 0u, 0u};
    uint32_t bass_ph = 0u, trem_ph = 0u, i;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t bar_seg = i / 16000u;
        if (bar_seg > 3u) bar_seg = 3u;
        uint32_t seg_pos = i - (bar_seg * 16000u);
        int32_t env = (seg_pos < 220u) ? (int32_t)((seg_pos * 32767u) / 220u)
                                       : 32767 - (int32_t)(((seg_pos - 220u) * 24000u) / 16000u);
        if (env < 6000) env = 6000;
        trem_ph += 12u;
        int32_t trem = 27000 + (screw_sin_q15((uint8_t)(trem_ph >> 8)) >> 3);
        int32_t acc = 0, v;
        for (v = 0; v < 4; v++) {
            uint32_t inc = screw_midi_phase_inc_q16(chords[bar_seg][v]) << 1;
            ph[v] += inc;
            uint8_t p8 = (uint8_t)(ph[v] >> 8);
            int32_t tine = screw_sin_q15((uint8_t)(p8 * 3u)) >> 3;
            int32_t body = screw_sin_q15(p8);
            acc += (body + (tine * (env >> 10) >> 5)) >> 2;
        }
        bass_ph += screw_midi_phase_inc_q16(chords[bar_seg][0] - 12) << 1;
        acc += screw_sin_q15((uint8_t)(bass_ph >> 8)) >> 2;
        int32_t out = (acc * env) >> 15;
        out = (out * trem) >> 15;
        s->pcm[i] = screw_sat16(screw_softclip(out + (out >> 2)));
    }
    copy_name(s->name, FACTORY_NAMES[0]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

static void synth_houston_brass(screw_factory_sample_t *s) {
    static const int8_t chords[4][3] = {
        {43, 50, 58}, {41, 48, 57}, {39, 46, 55}, {43, 50, 55}
    };
    const uint32_t len = 64000u;
    uint32_t phA[3] = {0u, 0u, 0u}, phB[3] = {0u, 0u, 0u}, i;
    int32_t lp = 0;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t seg = i / 16000u;
        if (seg > 3u) seg = 3u;
        uint32_t pos = i - (seg * 16000u);
        int32_t env = (pos < 800u) ? (int32_t)((pos * 32767u) / 800u)
                                   : 32767 - (int32_t)(((pos - 800u) * 18000u) / 16000u);
        if (env < 8000) env = 8000;
        int32_t acc = 0, v;
        for (v = 0; v < 3; v++) {
            uint32_t inc = screw_midi_phase_inc_q16(chords[seg][v]) << 1;
            phA[v] += inc;
            phB[v] += inc + (inc >> 7);
            int32_t sawA = ((int32_t)(uint16_t)phA[v]) - 32768;
            int32_t sawB = ((int32_t)(uint16_t)phB[v]) - 32768;
            acc += (sawA + sawB) >> 3;
        }
        lp += ((acc - lp) * (2200 + (env >> 3))) >> 15;
        s->pcm[i] = screw_sat16(screw_softclip((lp * env) >> 14));
    }
    copy_name(s->name, FACTORY_NAMES[1]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

static void synth_memphis_bells(screw_factory_sample_t *s) {
    static const int8_t arp[8] = {60, 63, 67, 70, 68, 67, 63, 62};
    const uint32_t len = 64000u;
    uint32_t c_ph = 0u, m_ph = 0u, bass_ph = 0u, i;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t step = i / 8000u;
        if (step > 7u) step = 7u;
        uint32_t pos = i - (step * 8000u);
        uint32_t inc = screw_midi_phase_inc_q16(arp[step]) << 1;
        m_ph += inc * 3u;
        int32_t mod_env = (pos < 4000u) ? (int32_t)(32767u - ((pos * 32000u) / 4000u)) : 0;
        int32_t mod = (screw_sin_q15((uint8_t)(m_ph >> 8)) * mod_env) >> 15;
        c_ph += inc;
        int32_t bell = screw_sin_q15((uint8_t)((c_ph >> 8) + (uint32_t)(mod >> 9)));
        int32_t amp = (pos < 100u) ? (int32_t)((pos * 32767u) / 100u)
                                   : 32767 - (int32_t)(((pos - 100u) * 28000u) / 8000u);
        if (amp < 1500) amp = 1500;
        bass_ph += screw_midi_phase_inc_q16((step < 4u) ? 36 : 32) << 1;
        int32_t bass = screw_sin_q15((uint8_t)(bass_ph >> 8)) >> 1;
        s->pcm[i] = screw_sat16(screw_softclip(((bell * amp) >> 16) + bass));
    }
    copy_name(s->name, FACTORY_NAMES[2]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

static void synth_gfunk_lead(screw_factory_sample_t *s) {
    static const int8_t lead[8] = {74, 77, 81, 79, 77, 74, 72, 74};
    static const int8_t bass[4] = {38, 38, 41, 43};
    const uint32_t len = 64000u;
    uint32_t l_ph = 0u, b_ph = 0u, vib_ph = 0u, i;
    uint32_t l_inc_cur = screw_midi_phase_inc_q16(lead[0]) << 1;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t step = i / 8000u;
        if (step > 7u) step = 7u;
        uint32_t target = screw_midi_phase_inc_q16(lead[step]) << 1;
        l_inc_cur = (uint32_t)((int32_t)l_inc_cur + (((int32_t)target - (int32_t)l_inc_cur) >> 8));
        vib_ph += 18u;
        int32_t vib = screw_sin_q15((uint8_t)(vib_ph >> 8)) >> 7;
        l_ph += (uint32_t)((int32_t)l_inc_cur + vib);
        int32_t l_out = screw_sin_q15((uint8_t)(l_ph >> 8)) >> 1;
        uint32_t b_step = i / 16000u;
        if (b_step > 3u) b_step = 3u;
        uint32_t b_pos = i - (b_step * 16000u);
        b_ph += screw_midi_phase_inc_q16(bass[b_step]) << 1;
        int32_t b_saw = (((int32_t)(uint16_t)b_ph) - 32768) >> 1;
        int32_t b_env = (b_pos < 8000u) ? 32767 - (int32_t)((b_pos * 18000u) / 8000u) : 14000;
        s->pcm[i] = screw_sat16(screw_softclip(l_out + ((b_saw * b_env) >> 16)));
    }
    copy_name(s->name, FACTORY_NAMES[3]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

static void synth_chopped_choir(screw_factory_sample_t *s) {
    static const int8_t chords[2][4] = {{48, 55, 60, 63}, {44, 51, 56, 63}};
    const uint32_t len = 64000u;
    uint32_t ph[4] = {0u, 0u, 0u, 0u}, i;
    int32_t f1 = 0, f2 = 0;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t seg = (i >= 32000u) ? 1u : 0u;
        uint32_t pos = seg ? (i - 32000u) : i;
        int32_t env = (pos < 3000u) ? (int32_t)((pos * 32767u) / 3000u)
                    : (pos > 28000u) ? (int32_t)(((32000u - pos) * 32767u) / 4000u) : 32767;
        int32_t acc = 0, v;
        for (v = 0; v < 4; v++) {
            uint32_t inc = screw_midi_phase_inc_q16(chords[seg][v]) << 1;
            ph[v] += inc;
            int32_t sq = (ph[v] & 0x8000u) ? 10000 : -10000;
            int32_t sn = screw_sin_q15((uint8_t)(ph[v] >> 8)) >> 1;
            acc += (sq + sn) >> 2;
        }
        f1 += ((acc - f1) * (seg ? 3800 : 5600)) >> 15;
        f2 += ((f1 - f2) * 4400) >> 15;
        s->pcm[i] = screw_sat16(screw_softclip(((f1 + (f2 >> 1)) * env) >> 15));
    }
    copy_name(s->name, FACTORY_NAMES[4]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

static void synth_dusty_break(screw_factory_sample_t *s) {
    const uint32_t len = 64000u;
    uint32_t rng = 0xB00B5123u, kick_ph = 0u, ch_ph[3] = {0u, 0u, 0u}, i;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t step = i / 4000u;
        uint32_t pos = i - (step * 4000u);
        int32_t acc = 0;
        if (step == 0u || step == 6u || step == 8u || step == 10u) {
            kick_ph += 180u + ((pos < 1200u) ? ((1200u - pos) >> 2) : 0u);
            int32_t k_env = (pos < 3200u) ? (int32_t)(32767u - ((pos * 32000u) / 3200u)) : 0;
            acc += (screw_sin_q15((uint8_t)(kick_ph >> 8)) * k_env) >> 15;
        }
        if (step == 4u || step == 12u) {
            int32_t n_env = (pos < 2200u) ? (int32_t)(28000u - ((pos * 27000u) / 2200u)) : 0;
            acc += (((int32_t)(screw_rng32(&rng) >> 17) - 16384) * n_env) >> 15;
        }
        if ((step & 1u) == 0u) {
            int32_t h_env = (pos < 700u) ? (int32_t)(12000u - ((pos * 12000u) / 700u)) : 0;
            acc += (((int32_t)(screw_rng32(&rng) >> 17) - 16384) * h_env) >> 16;
        }
        if (step == 0u || step == 8u) {
            int32_t c_env = (pos < 3800u) ? (int32_t)(18000u - ((pos * 16000u) / 3800u)) : 0;
            static const int8_t stab[3] = {53, 57, 60};
            int32_t v, c = 0;
            for (v = 0; v < 3; v++) {
                ch_ph[v] += screw_midi_phase_inc_q16(stab[v] + ((step == 8u) ? -2 : 0)) << 1;
                c += screw_sin_q15((uint8_t)(ch_ph[v] >> 8)) >> 2;
            }
            acc += (c * c_env) >> 15;
        }
        s->pcm[i] = screw_sat16(screw_softclip(acc));
    }
    copy_name(s->name, FACTORY_NAMES[5]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

/* South Organ: warm B3 gospel/soul drawbar chords with rotary Leslie tremolo */
static void synth_south_organ(screw_factory_sample_t *s) {
    static const int8_t chords[4][4] = {
        {48, 55, 60, 64}, /* C */
        {45, 52, 57, 60}, /* Am */
        {41, 48, 53, 57}, /* F */
        {43, 50, 55, 59}  /* G */
    };
    const uint32_t len = 64000u;
    uint32_t ph[4] = {0u, 0u, 0u, 0u}, leslie_ph = 0u, i;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t seg = i / 16000u;
        if (seg > 3u) seg = 3u;
        uint32_t pos = i - (seg * 16000u);
        int32_t env = (pos < 280u) ? (int32_t)((pos * 32767u) / 280u)
                    : (pos > 15200u) ? (int32_t)(((16000u - pos) * 32767u) / 800u) : 32767;
        leslie_ph += 19u;
        int32_t leslie = 25000 + (screw_sin_q15((uint8_t)(leslie_ph >> 8)) >> 2);
        int32_t acc = 0, v;
        for (v = 0; v < 4; v++) {
            uint32_t inc = screw_midi_phase_inc_q16(chords[seg][v]) << 1;
            ph[v] += inc;
            uint8_t p = (uint8_t)(ph[v] >> 8);
            int32_t h1 = screw_sin_q15(p);
            int32_t h2 = screw_sin_q15((uint8_t)(p * 2u)) >> 1;
            int32_t h3 = screw_sin_q15((uint8_t)(p * 3u)) >> 2;
            int32_t h4 = screw_sin_q15((uint8_t)(p * 4u)) >> 3;
            acc += (h1 + h2 + h3 + h4) >> 3;
        }
        int32_t out = (acc * env) >> 15;
        out = (out * leslie) >> 15;
        s->pcm[i] = screw_sat16(screw_softclip(out + (out >> 2)));
    }
    copy_name(s->name, FACTORY_NAMES[6]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

/* Screw Guitar: plucked Fm arpeggiated guitar with bright decay + soft echo */
static void synth_screw_guitar(screw_factory_sample_t *s) {
    static const int8_t arp[8] = {53, 56, 60, 63, 65, 63, 60, 56};
    const uint32_t len = 64000u;
    uint32_t ph = 0u, i;
    int32_t lp = 0;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t step = i / 8000u;
        if (step > 7u) step = 7u;
        uint32_t pos = i - (step * 8000u);
        uint32_t inc = screw_midi_phase_inc_q16(arp[step]) << 1;
        ph += inc;
        uint8_t p = (uint8_t)(ph >> 8);
        int32_t bright = (pos < 2000u) ? (int32_t)(32767u - ((pos * 28000u) / 2000u)) : 4000;
        int32_t raw = screw_sin_q15(p) + ((screw_sin_q15((uint8_t)(p * 2u)) * bright) >> 16)
                                       + ((screw_sin_q15((uint8_t)(p * 3u)) * bright) >> 17);
        int32_t amp = (pos < 60u) ? (int32_t)((pos * 32767u) / 60u)
                                  : 32767 - (int32_t)(((pos - 60u) * 29000u) / 8000u);
        if (amp < 1200) amp = 1200;
        lp += ((((raw * amp) >> 16) - lp) * (3500 + (bright >> 2))) >> 15;
        s->pcm[i] = screw_sat16(screw_softclip(lp));
    }
    copy_name(s->name, FACTORY_NAMES[7]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

/* Phonk Cowbell: classic Memphis metallic dual-square melody over minor sub */
static void synth_phonk_cowbell(screw_factory_sample_t *s) {
    static const int8_t mel[8] = {67, 67, 70, 67, 72, 70, 67, 65};
    const uint32_t len = 64000u;
    uint32_t p1 = 0u, p2 = 0u, sub_ph = 0u, i;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t step = i / 8000u;
        if (step > 7u) step = 7u;
        uint32_t pos = i - (step * 8000u);
        uint32_t inc = screw_midi_phase_inc_q16(mel[step]) << 1;
        p1 += inc;
        p2 += (inc * 3u) >> 1; /* metallic ~5th/cowbell interval */
        int32_t sq1 = (p1 & 0x8000u) ? 11000 : -11000;
        int32_t sq2 = (p2 & 0x8000u) ? 11000 : -11000;
        int32_t c_env = (pos < 4200u) ? (int32_t)(32767u - ((pos * 31000u) / 4200u)) : 0;
        int32_t bell = ((sq1 + sq2) * c_env) >> 16;

        sub_ph += screw_midi_phase_inc_q16((step < 4u) ? 31 : 29) << 1;
        int32_t sub = screw_sin_q15((uint8_t)(sub_ph >> 8)) >> 1;
        s->pcm[i] = screw_sat16(screw_softclip(bell + sub));
    }
    copy_name(s->name, FACTORY_NAMES[8]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

/* Soul Strings: lush detuned bowed string ensemble swell */
static void synth_soul_strings(screw_factory_sample_t *s) {
    static const int8_t chords[2][4] = {
        {45, 52, 57, 64}, /* Am add9 */
        {41, 48, 53, 60}  /* Fmaj7 */
    };
    const uint32_t len = 64000u;
    uint32_t pA[4] = {0u, 0u, 0u, 0u}, pB[4] = {0u, 0u, 0u, 0u}, i;
    int32_t lp = 0;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t seg = (i >= 32000u) ? 1u : 0u;
        uint32_t pos = seg ? (i - 32000u) : i;
        int32_t env = (pos < 6000u) ? (int32_t)((pos * 32767u) / 6000u)
                    : (pos > 26000u) ? (int32_t)(((32000u - pos) * 32767u) / 6000u) : 32767;
        int32_t acc = 0, v;
        for (v = 0; v < 4; v++) {
            uint32_t inc = screw_midi_phase_inc_q16(chords[seg][v]) << 1;
            pA[v] += inc;
            pB[v] += inc + (inc >> 8) + 1u;
            int32_t sA = ((int32_t)(uint16_t)pA[v]) - 32768;
            int32_t sB = ((int32_t)(uint16_t)pB[v]) - 32768;
            acc += (sA + sB) >> 4;
        }
        lp += ((acc - lp) * (1800 + (env >> 4))) >> 15;
        s->pcm[i] = screw_sat16(screw_softclip((lp * env) >> 14));
    }
    copy_name(s->name, FACTORY_NAMES[9]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

/* Trunk Bass: heavy gliding Houston slab Reese/sub riff */
static void synth_trunk_bass(screw_factory_sample_t *s) {
    static const int8_t notes[8] = {31, 31, 34, 31, 29, 29, 31, 34};
    const uint32_t len = 64000u;
    uint32_t pA = 0u, pB = 0u, cur_inc = screw_midi_phase_inc_q16(notes[0]) << 1, i;
    int32_t lp = 0;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t step = i / 8000u;
        if (step > 7u) step = 7u;
        uint32_t tgt = screw_midi_phase_inc_q16(notes[step]) << 1;
        cur_inc = (uint32_t)((int32_t)cur_inc + (((int32_t)tgt - (int32_t)cur_inc) >> 7));
        pA += cur_inc;
        pB += cur_inc + (cur_inc >> 6);
        int32_t sA = (((int32_t)(uint16_t)pA) - 32768) >> 1;
        int32_t sB = (((int32_t)(uint16_t)pB) - 32768) >> 1;
        int32_t sub = screw_sin_q15((uint8_t)(pA >> 8)) >> 1;
        int32_t mix = sA + sB + sub;
        lp += ((mix - lp) * 2800) >> 15;
        s->pcm[i] = screw_sat16(screw_softclip(lp + (lp >> 1)));
    }
    copy_name(s->name, FACTORY_NAMES[10]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

/* Vinyl Piano: dusty detuned lo-fi upright piano chords */
static void synth_vinyl_piano(screw_factory_sample_t *s) {
    static const int8_t chords[4][3] = {
        {51, 54, 58}, /* Ebm */
        {47, 51, 54}, /* B */
        {49, 53, 56}, /* Db */
        {46, 50, 53}  /* Bb */
    };
    const uint32_t len = 64000u;
    uint32_t pA[3] = {0u, 0u, 0u}, pB[3] = {0u, 0u, 0u}, rng = 0x1996A55Au, i;
    int32_t lp = 0;
    s->len = len;
    for (i = 0u; i < len; i++) {
        uint32_t seg = i / 16000u;
        if (seg > 3u) seg = 3u;
        uint32_t pos = i - (seg * 16000u);
        int32_t env = (pos < 120u) ? (int32_t)((pos * 32767u) / 120u)
                                   : 32767 - (int32_t)(((pos - 120u) * 26000u) / 16000u);
        if (env < 3000) env = 3000;
        int32_t acc = 0, v;
        for (v = 0; v < 3; v++) {
            uint32_t inc = screw_midi_phase_inc_q16(chords[seg][v]) << 1;
            pA[v] += inc;
            pB[v] += inc + (inc >> 8);
            int32_t t1 = screw_sin_q15((uint8_t)(pA[v] >> 8));
            int32_t t2 = screw_sin_q15((uint8_t)(pB[v] >> 8)) >> 1;
            acc += (t1 + t2) >> 2;
        }
        int32_t hiss = ((int32_t)(screw_rng32(&rng) >> 21) - 1024) >> 1;
        int32_t raw = ((acc * env) >> 15) + hiss;
        lp += ((raw - lp) * 6200) >> 15;
        s->pcm[i] = screw_sat16(screw_softclip(lp));
    }
    copy_name(s->name, FACTORY_NAMES[11]);
    s->loaded = 1u;
    compute_peaks_buf(s->pcm, s->len, s->peaks);
}

void screw_samples_init(void) {
    uint32_t i;
#ifdef PLAT_HOST
    for (i = 0u; i < SCREW_NUM_USER_SLOTS; i++) {
        g_user[i].len = 0u;
        g_user[i].loaded = 0u;
        copy_name(g_user[i].name, (i == 0u) ? "USER 1 EMPTY" : "USER 2 EMPTY");
        compute_peaks_buf(0, 0u, g_user[i].peaks);
    }
#else
    for (i = 0u; i < SCREW_NUM_USER_SLOTS; i++) {
        g_user_meta[i].len = 0u;
        g_user_meta[i].loaded = 0u;
        copy_name(g_user_meta[i].name, (i == 0u) ? "USER 1 EMPTY" : "USER 2 EMPTY");
    }
#endif
    screw_samples_load_factory(0);
}

void screw_samples_load_factory(int bank_idx) {
    int b = screw_clamp32(bank_idx, 0, (int)SCREW_NUM_FACTORY_BANKS - 1);
#ifndef PLAT_HOST
    /* On FM-1 hardware, g_factory shares the single .pool buffer with user slots. */
    {
        uint32_t i;
        for (i = 0u; i < SCREW_NUM_USER_SLOTS; i++) {
            g_user_meta[i].loaded = 0u;
            g_user_meta[i].len = 0u;
        }
    }
#endif
    switch (b) {
        case 0: synth_purple_rhodes(&g_factory); break;
        case 1: synth_houston_brass(&g_factory); break;
        case 2: synth_memphis_bells(&g_factory); break;
        case 3: synth_gfunk_lead(&g_factory);    break;
        case 4: synth_chopped_choir(&g_factory); break;
        case 5: synth_dusty_break(&g_factory);   break;
        case 6: synth_south_organ(&g_factory);   break;
        case 7: synth_screw_guitar(&g_factory);  break;
        case 8: synth_phonk_cowbell(&g_factory); break;
        case 9: synth_soul_strings(&g_factory);  break;
        case 10: synth_trunk_bass(&g_factory);   break;
        case 11: synth_vinyl_piano(&g_factory);  break;
        default: synth_purple_rhodes(&g_factory); break;
    }
    set_active_factory();
    g_current_bank = b;
}

int screw_samples_select_bank(int bank_idx) {
    int b = screw_clamp32(bank_idx, 0, (int)SCREW_NUM_BANKS - 1);
    if (b < (int)SCREW_NUM_FACTORY_BANKS) {
        screw_samples_load_factory(b);
        return b;
    }
#ifdef PLAT_HOST
    int slot = b - (int)SCREW_NUM_FACTORY_BANKS;
    if (g_user[slot].loaded && g_user[slot].len > 0u) {
        g_active_pcm   = g_user[slot].pcm;
        g_active_len   = g_user[slot].len;
        g_active_peaks = g_user[slot].peaks;
        g_current_bank = b;
        return b;
    }
#endif
    return g_current_bank;
}

int screw_samples_load_user_pcm(uint32_t slot,
                                const int16_t *pcm,
                                uint32_t frames,
                                uint32_t src_sr,
                                const char *name) {
    if (slot >= SCREW_NUM_USER_SLOTS || !pcm || frames == 0u || src_sr == 0u) {
        return -1;
    }
    uint32_t out_i = 0u;
#ifdef PLAT_HOST
    int16_t *dst_pcm = g_user[slot].pcm;
    uint8_t *dst_peaks = g_user[slot].peaks;
    uint32_t max_len = SCREW_USER_MAX_SAMPLES;
#else
    int16_t *dst_pcm = g_factory.pcm;
    uint8_t *dst_peaks = g_factory.peaks;
    uint32_t max_len = SCREW_FACTORY_SAMPLES;
#endif

    if (src_sr == SCREW_SAMPLE_SR) {
        /* Fast zero-resample direct copy (used by juji-synth off-thread resampler) */
        uint32_t n = (frames < max_len) ? frames : max_len;
        for (out_i = 0u; out_i < n; out_i++) {
            dst_pcm[out_i] = pcm[out_i];
        }
    } else {
        /* Safe 32-bit Q12 linear resample */
        uint32_t sr_clamped = (src_sr > 192000u) ? 192000u : (src_sr < 8000u ? 8000u : src_sr);
        uint32_t step_q12 = (sr_clamped << 12) / SCREW_SAMPLE_SR;
        if (step_q12 == 0u) step_q12 = 1u;
        uint32_t pos_int = 0u, pos_frac = 0u;
        while (out_i < max_len && pos_int < frames) {
            int32_t s0 = pcm[pos_int];
            int32_t s1 = (pos_int + 1u < frames) ? pcm[pos_int + 1u] : s0;
            dst_pcm[out_i++] = screw_sat16(s0 + (((s1 - s0) * (int32_t)pos_frac) >> 12));
            pos_frac += step_q12;
            pos_int += (pos_frac >> 12);
            pos_frac &= 0xFFFu;
        }
    }

    compute_peaks_buf(dst_pcm, out_i, dst_peaks);
#ifdef PLAT_HOST
    g_user[slot].len = out_i;
    g_user[slot].loaded = (out_i > 0u) ? 1u : 0u;
    copy_name(g_user[slot].name, name ? name : ((slot == 0u) ? "USER 1" : "USER 2"));
    g_active_pcm   = g_user[slot].pcm;
    g_active_len   = g_user[slot].len;
    g_active_peaks = g_user[slot].peaks;
    g_current_bank = (int)SCREW_NUM_FACTORY_BANKS + (int)slot;
#else
    g_factory.len = out_i;
    g_factory.loaded = (out_i > 0u) ? 1u : 0u;
    copy_name(g_factory.name, name ? name : ((slot == 0u) ? "USER 1" : "USER 2"));
    g_user_meta[slot].len = out_i;
    g_user_meta[slot].loaded = g_factory.loaded;
    copy_name(g_user_meta[slot].name, g_factory.name);
    set_active_factory();
    g_current_bank = (int)SCREW_NUM_FACTORY_BANKS + (int)slot;
#endif
    return 0;
}

const int16_t *screw_samples_active_pcm(void) { return g_active_pcm; }
uint32_t       screw_samples_active_len(void) { return g_active_len; }
const uint8_t *screw_samples_active_peaks(void) { return g_active_peaks; }

const char *screw_samples_bank_name(int bank_idx) {
    if (bank_idx >= 0 && bank_idx < (int)SCREW_NUM_FACTORY_BANKS) {
        return FACTORY_NAMES[bank_idx];
    }
    if (bank_idx >= (int)SCREW_NUM_FACTORY_BANKS && bank_idx < (int)SCREW_NUM_BANKS) {
        int slot = bank_idx - (int)SCREW_NUM_FACTORY_BANKS;
#ifdef PLAT_HOST
        return g_user[slot].name;
#else
        return g_user_meta[slot].name;
#endif
    }
    return "EMPTY";
}

int screw_samples_bank_loaded(int bank_idx) {
    if (bank_idx >= 0 && bank_idx < (int)SCREW_NUM_FACTORY_BANKS) return 1;
    if (bank_idx >= (int)SCREW_NUM_FACTORY_BANKS && bank_idx < (int)SCREW_NUM_BANKS) {
        int slot = bank_idx - (int)SCREW_NUM_FACTORY_BANKS;
#ifdef PLAT_HOST
        return (int)g_user[slot].loaded;
#else
        return (int)g_user_meta[slot].loaded;
#endif
    }
    return 0;
}

uint32_t screw_samples_bank_len(int bank_idx) {
    if (bank_idx >= 0 && bank_idx < (int)SCREW_NUM_FACTORY_BANKS) {
        return 64000u;
    }
    if (bank_idx >= (int)SCREW_NUM_FACTORY_BANKS && bank_idx < (int)SCREW_NUM_BANKS) {
        int slot = bank_idx - (int)SCREW_NUM_FACTORY_BANKS;
#ifdef PLAT_HOST
        return g_user[slot].len;
#else
        return g_user_meta[slot].len;
#endif
    }
    return 0u;
}
