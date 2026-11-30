/* Host tests for the Felucca bank (all three rate variants linked into one binary, which also proves
 * the exported symbols do not collide). Plain C99, no framework: each test runs once per rate. */
#include "felucca_bank.h"

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int g_fail = 0;
static int g_checks = 0;
static const char *g_ctx = "";

#define CHECK(cond)                                                                              \
    do {                                                                                         \
        g_checks++;                                                                              \
        if (!(cond)) {                                                                           \
            g_fail++;                                                                            \
            printf("FAIL [%s] %s:%d: %s\n", g_ctx, __FILE__, __LINE__, #cond);                   \
        }                                                                                        \
    } while (0)

/* One table of function pointers per variant, so every test body is written once. */
typedef struct {
    const char *name;
    int32_t fs;
    void (*reset)(void);
    int32_t (*sample_rate)(void);
    int32_t (*engine_count)(void);
    const char *(*engine_name)(int32_t);
    const char *(*page_title)(int32_t, int32_t);
    int32_t (*home_knob)(int32_t, int32_t);
    int32_t (*preset_count)(int32_t);
    const char *(*preset_name)(int32_t, int32_t);
    int32_t (*preset_fx)(int32_t, int32_t, int32_t);
    const char *(*param_label)(int32_t, int32_t);
    int32_t (*param_fmt)(int32_t, int32_t);
    const char *(*param_enum_name)(int32_t, int32_t, int32_t);
    const char *(*param_unit)(int32_t, int32_t);
    int32_t (*pmin)(int32_t, int32_t);
    int32_t (*pmax)(int32_t, int32_t);
    int32_t (*pdef)(int32_t, int32_t);
    void (*set_engine)(int32_t, int32_t);
    int32_t (*get_engine)(int32_t);
    void (*set_param)(int32_t, int32_t, int32_t);
    int32_t (*get_param)(int32_t, int32_t);
    void (*load_preset)(int32_t, int32_t);
    void (*note_on)(int32_t, int32_t, int32_t);
    void (*note_off)(int32_t, int32_t);
    void (*all_off)(int32_t, int32_t);
    uint32_t (*render)(int32_t, int32_t *);
    int32_t (*active)(int32_t);
    int32_t (*voice_note)(int32_t, int32_t);
    int32_t (*voice_gate)(int32_t, int32_t);
} api_t;

#define API(P, FS)                                                                               \
    {#FS, FS, P##bank_reset, P##sample_rate, P##engine_count, P##engine_name,                    \
     P##engine_page_title, P##engine_home_knob, P##engine_preset_count, P##engine_preset_name,   \
     P##engine_preset_fx, P##param_label, P##param_fmt, P##param_enum_name, P##param_unit,       \
     P##param_min, P##param_max, P##param_def, P##part_set_engine, P##part_get_engine,           \
     P##part_set_param, P##part_get_param, P##part_load_preset, P##part_note_on, P##part_note_off,\
     P##part_all_off, P##part_render, P##part_active_voices, P##part_voice_note, P##part_voice_gate}

static const api_t APIS[] = {API(fe44100_, 44100), API(fe48000_, 48000), API(fe96000_, 96000)};
#define NAPI ((int)(sizeof APIS / sizeof APIS[0]))

static const char *const ENGINE_NAMES[FE_ENGINE_COUNT] = {"ANALOG", "LOFI", "TRIO", "WHEEL", "NOISE", "PHASE"};

/* renders n blocks, returns the sum of squares / sample count (RMS^2 as double is fine on the host) */
static double render_blocks(const api_t *a, int part, int blocks, int32_t *peak)
{
    int32_t out[FE_CTL];
    double acc = 0.0;
    int b, i;
    if (peak)
        *peak = 0;
    for (b = 0; b < blocks; b++) {
        a->render(part, out);
        for (i = 0; i < FE_CTL; i++) {
            acc += (double)out[i] * (double)out[i];
            if (peak) {
                int32_t m = out[i] < 0 ? -out[i] : out[i];
                if (m > *peak)
                    *peak = m;
            }
        }
    }
    return acc / (double)(blocks * FE_CTL);
}

static int block_is_zero(const int32_t *out)
{
    int i;
    for (i = 0; i < FE_CTL; i++)
        if (out[i])
            return 0;
    return 1;
}

static void test_engines_are_listed_in_order(const api_t *a)
{
    int e;
    CHECK(a->sample_rate() == a->fs);
    CHECK(a->engine_count() == FE_ENGINE_COUNT);
    for (e = 0; e < FE_ENGINE_COUNT; e++) {
        CHECK(a->engine_name(e) != NULL && strcmp(a->engine_name(e), ENGINE_NAMES[e]) == 0);
        CHECK(a->preset_count(e) > 0);
        CHECK(a->preset_name(e, 0) != NULL);
        CHECK(a->preset_name(e, a->preset_count(e)) == NULL);
        CHECK(a->param_label(e, FE_P_E0) != NULL);
        CHECK(a->param_label(e, FE_P_ATK) != NULL);
    }
    CHECK(a->engine_name(FE_ENGINE_COUNT) == NULL);
    CHECK(a->engine_name(-1) == NULL);
    CHECK(a->preset_count(99) == 0);
    CHECK(a->param_label(0, FE_P_COUNT) == NULL);
}

static void test_metadata_descriptors(const api_t *a)
{
    int e, s, p;
    for (e = 0; e < FE_ENGINE_COUNT; e++) {
        CHECK(a->page_title(e, 0) != NULL);
        CHECK(a->page_title(e, 1) != NULL);
        CHECK(a->page_title(e, -1) == NULL);
        CHECK(a->page_title(e, 2) == NULL);

        for (s = 0; s < 4; s++) {
            int32_t k = a->home_knob(e, s);
            CHECK(k >= 0 && k < FE_P_COUNT);
        }
        CHECK(a->home_knob(e, -1) == -1);
        CHECK(a->home_knob(e, 4) == -1);

        for (p = 0; p < FE_P_COUNT; p++) {
            int32_t fmt = a->param_fmt(e, p);
            CHECK(fmt >= 0);
            if (fmt == FE_FMT_ENUM) {
                int32_t span = a->pmax(e, p) - a->pmin(e, p);
                int32_t idx;
                for (idx = 0; idx <= span; idx++)
                    CHECK(a->param_enum_name(e, p, idx) != NULL);
                CHECK(a->param_enum_name(e, p, -1) == NULL);
                CHECK(a->param_enum_name(e, p, span + 1) == NULL);
            } else {
                CHECK(a->param_enum_name(e, p, 0) == NULL);
            }
        }
        CHECK(a->param_fmt(e, -1) == -1);
        CHECK(a->param_fmt(e, FE_P_COUNT) == -1);

        for (p = 0; p < a->preset_count(e); p++) {
            for (s = 0; s < 4; s++) {
                int32_t fx = a->preset_fx(e, p, s);
                CHECK(fx >= -1 && fx <= 127);
            }
            CHECK(a->preset_fx(e, p, -1) == -1);
            CHECK(a->preset_fx(e, p, 4) == -1);
        }
        CHECK(a->preset_fx(e, a->preset_count(e), 0) == -1);
    }

    /* Spot-check known engine values against felucca_engine.h / eng_*.c */
    CHECK(strcmp(a->page_title(FE_ENGINE_ANALOG, 0), "OSC") == 0);
    CHECK(strcmp(a->page_title(FE_ENGINE_ANALOG, 1), "FLT") == 0);
    CHECK(a->home_knob(FE_ENGINE_ANALOG, 0) == FE_P_E4);
    CHECK(a->home_knob(FE_ENGINE_ANALOG, 2) == FE_P_ATK);
    CHECK(a->param_fmt(FE_ENGINE_ANALOG, FE_P_E0) == FE_FMT_ENUM);
    CHECK(strcmp(a->param_enum_name(FE_ENGINE_ANALOG, FE_P_E0, 0), "SAW") == 0);
    CHECK(strcmp(a->param_enum_name(FE_ENGINE_ANALOG, FE_P_FTYPE, 2), "HP") == 0);
    CHECK(strcmp(a->param_unit(FE_ENGINE_ANALOG, FE_P_E1), "ct") == 0);
    CHECK(a->param_unit(FE_ENGINE_ANALOG, FE_P_E0) == NULL);
    /* WHEEL FULL ORGAN preset 0: FX(0, 0, 10, 35) */
    CHECK(a->preset_fx(FE_ENGINE_WHEEL, 0, 0) == 0);
    CHECK(a->preset_fx(FE_ENGINE_WHEEL, 0, 2) == 10);
    CHECK(a->preset_fx(FE_ENGINE_WHEEL, 0, 3) == 35);
    /* Out-of-range engine */
    CHECK(a->page_title(FE_ENGINE_COUNT, 0) == NULL);
    CHECK(a->home_knob(-1, 0) == -1);
    CHECK(a->param_fmt(-1, FE_P_E0) == -1);
    CHECK(a->param_enum_name(-1, FE_P_E0, 0) == NULL);
    CHECK(a->param_unit(-1, FE_P_E1) == NULL);
    CHECK(a->preset_fx(-1, 0, 0) == -1);
}

static void test_note_on_makes_sound_for_every_engine(const api_t *a)
{
    int e;
    for (e = 0; e < FE_ENGINE_COUNT; e++) {
        int32_t peak;
        double ms;
        a->reset();
        a->set_engine(0, e);
        a->load_preset(0, 0);
        a->set_param(0, FE_P_ATK, 0);       /* presets like NOISE/WIND attack slowly: measure the engine */
        a->note_on(0, 48, 100);
        CHECK(a->active(0) >= 1);
        ms = render_blocks(a, 0, 64, &peak);
        CHECK(ms > 300.0 * 300.0);          /* RMS > 300 in int32 units */
        CHECK(peak < (1 << 20));            /* sane headroom: a few voices at most */
    }
}

static void test_note_off_reaches_silence(const api_t *a)
{
    int e;
    for (e = 0; e < FE_ENGINE_COUNT; e++) {
        int32_t out[FE_CTL];
        int b, gone = -1;
        a->reset();
        a->set_engine(0, e);
        a->load_preset(0, 0);
        a->set_param(0, FE_P_REL, 0);
        a->note_on(0, 55, 100);
        render_blocks(a, 0, 20, NULL);
        a->note_off(0, 55);
        for (b = 0; b < 200; b++) {
            a->render(0, out);
            if (a->active(0) == 0) {
                gone = b;
                break;
            }
        }
        CHECK(gone >= 0);
        a->render(0, out);
        CHECK(block_is_zero(out));
        CHECK(a->render(0, out) == 0u);
    }

    /* Final fade-out block contract: part_render must still return 1 on the block where the last
     * voice ramps down to zero and retires, and 0 starting on the following silent block. */
    {
        int32_t out[FE_CTL];
        int b, saw_ending = 0;
        a->reset();
        a->set_engine(0, FE_ENGINE_ANALOG);
        a->set_param(0, FE_P_ATK, 0);
        a->set_param(0, FE_P_SUS, 127);
        a->set_param(0, FE_P_REL, 30);
        a->note_on(0, 60, 127);
        render_blocks(a, 0, 10, NULL);
        a->note_off(0, 60);
        for (b = 0; b < 200; b++) {
            uint32_t ret = a->render(0, out);
            if (a->active(0) == 0) {
                CHECK(ret == 1u);
                CHECK(!block_is_zero(out));
                saw_ending = 1;
                break;
            }
            CHECK(ret == 1u);
        }
        CHECK(saw_ending);
        CHECK(a->render(0, out) == 0u);
        CHECK(block_is_zero(out));
    }
}

static void test_every_preset_releases(const api_t *a)
{
    int e, p;
    int blocks_cap = (int)((11LL * a->fs) / FE_CTL);      /* REL is at most 10 s */
    for (e = 0; e < FE_ENGINE_COUNT; e++) {
        for (p = 0; p < a->preset_count(e); p++) {
            int b, gone = 0;
            int32_t out[FE_CTL];
            a->reset();
            a->set_engine(0, e);
            a->load_preset(0, p);
            a->note_on(0, 52, 110);
            render_blocks(a, 0, 40, NULL);
            a->note_off(0, 52);
            for (b = 0; b < blocks_cap; b++) {
                a->render(0, out);
                if (a->active(0) == 0) {
                    gone = 1;
                    break;
                }
            }
            if (!gone)
                printf("  stuck: engine %s preset %s\n", a->engine_name(e), a->preset_name(e, p));
            CHECK(gone);
        }
    }
}

static void test_params_clamp_to_descriptor_range(const api_t *a)
{
    int e, p;
    for (e = 0; e < FE_ENGINE_COUNT; e++) {
        a->reset();
        a->set_engine(0, e);
        for (p = 0; p < FE_P_COUNT; p++) {
            int32_t lo = a->pmin(e, p), hi = a->pmax(e, p), df = a->pdef(e, p);
            CHECK(lo < hi);
            CHECK(df >= lo && df <= hi);
            a->set_param(0, p, 9999);
            CHECK(a->get_param(0, p) == hi);
            a->set_param(0, p, -9999);
            CHECK(a->get_param(0, p) == lo);
            a->set_param(0, p, df);
            CHECK(a->get_param(0, p) == df);
        }
    }
    /* invalid indices are no-ops */
    a->reset();
    a->set_param(-1, FE_P_E0, 1);
    a->set_param(FE_NPART, FE_P_E0, 1);
    a->set_param(0, -1, 1);
    a->set_param(0, FE_P_COUNT, 1);
    CHECK(a->get_param(-1, FE_P_E0) == 0);
    CHECK(a->get_param(0, FE_P_COUNT) == 0);
    CHECK(a->get_param(0, FE_P_E0) == a->pdef(FE_ENGINE_ANALOG, FE_P_E0));
}

static void test_invalid_arguments_are_ignored(const api_t *a)
{
    int32_t out[FE_CTL];
    a->reset();
    a->set_engine(0, 99);
    CHECK(a->get_engine(0) == FE_ENGINE_ANALOG);
    a->set_engine(-1, 1);
    a->set_engine(FE_NPART, 1);
    a->note_on(-1, 60, 100);
    a->note_on(FE_NPART, 60, 100);
    a->note_on(0, -1, 100);
    a->note_on(0, 128, 100);
    CHECK(a->active(0) == 0);
    a->note_off(-1, 60);
    a->note_off(0, 500);
    a->load_preset(0, -1);
    a->load_preset(0, 9999);
    a->all_off(-1, 1);
    CHECK(a->active(-1) == 0);
    CHECK(a->active(FE_NPART) == 0);
    CHECK(a->voice_note(0, -1) == -1);
    CHECK(a->voice_note(0, FE_NVOICE) == -1);
    CHECK(a->render(-1, out) == 0u);
    CHECK(a->render(0, NULL) == 0u);
    /* velocity is clamped, not rejected */
    a->note_on(0, 60, 0);
    CHECK(a->active(0) == 1);
    a->note_on(0, 62, 100000);
    CHECK(a->active(0) == 2);
}

static void test_pitch_matches_rate(const api_t *a)
{
    int32_t out[FE_CTL];
    int64_t crossings = 0;
    int32_t prev = 0;
    int b, i, blocks = a->fs / FE_CTL;     /* ~1 second */
    double hz;
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_E0, 3);           /* SIN */
    a->set_param(0, FE_P_E1, 0);           /* no detune */
    a->set_param(0, FE_P_E3, 0);           /* no noise */
    a->set_param(0, FE_P_E4, 127);         /* filter fully open */
    a->set_param(0, FE_P_E5, 0);
    a->set_param(0, FE_P_E6, 0);
    a->set_param(0, FE_P_ATK, 0);
    a->set_param(0, FE_P_SUS, 127);
    a->note_on(0, 69, 127);                /* A4 = 440 Hz */
    render_blocks(a, 0, 16, NULL);         /* settle */
    for (b = 0; b < blocks; b++) {
        a->render(0, out);
        for (i = 0; i < FE_CTL; i++) {
            if (prev <= 0 && out[i] > 0)
                crossings++;
            prev = out[i];
        }
    }
    hz = (double)crossings * (double)a->fs / (double)((int64_t)blocks * FE_CTL);
    CHECK(hz > 440.0 * 0.99 && hz < 440.0 * 1.01);
}

static void test_poly_cap_and_oldest_steal(const api_t *a)
{
    int n, v, seen[16];
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    for (n = 0; n < 9; n++) {
        a->note_on(0, 60 + n, 100);
        render_blocks(a, 0, 1, NULL);
    }
    CHECK(a->active(0) == FE_NVOICE);
    memset(seen, 0, sizeof seen);
    for (v = 0; v < FE_NVOICE; v++) {
        int note = a->voice_note(0, v);
        if (note >= 60 && note < 76)
            seen[note - 60]++;
    }
    CHECK(seen[0] == 0);                    /* the oldest (60) was stolen */
    for (n = 1; n < 9; n++)
        CHECK(seen[n] == 1);
}

static void test_poly_prefers_releasing_voice_to_steal(const api_t *a)
{
    int n, v, found60 = 0;
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_REL, 127);         /* long release: still sounding after note-off */
    for (n = 0; n < 8; n++) {
        a->note_on(0, 60 + n, 100);
        render_blocks(a, 0, 1, NULL);
    }
    a->note_off(0, 65);                     /* a middle voice is now releasing */
    render_blocks(a, 0, 1, NULL);
    a->note_on(0, 90, 100);
    for (v = 0; v < FE_NVOICE; v++) {
        CHECK(a->voice_note(0, v) != 65);   /* the releasing voice was reused ... */
        if (a->voice_note(0, v) == 60)
            found60 = 1;                    /* ... not the oldest held one */
    }
    CHECK(found60);
}

static void test_mono_legato_fallback(const api_t *a)
{
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_MONO, 1);
    a->note_on(0, 60, 100);
    render_blocks(a, 0, 4, NULL);
    a->note_on(0, 64, 100);
    render_blocks(a, 0, 4, NULL);
    CHECK(a->active(0) == 1);
    CHECK(a->voice_note(0, 0) == 64);
    a->note_off(0, 64);                     /* falls back to the still-held 60 */
    render_blocks(a, 0, 4, NULL);
    CHECK(a->voice_note(0, 0) == 60);
    CHECK(a->voice_gate(0, 0) == 1);
    a->note_off(0, 60);
    CHECK(a->voice_gate(0, 0) == 0);
}

static void test_engine_switch_zeroes_state(const api_t *a)
{
    int32_t fresh[FE_CTL], switched[FE_CTL];
    int i;
    a->reset();
    a->set_engine(0, FE_ENGINE_NOISE);
    a->note_on(0, 60, 100);
    a->render(0, fresh);

    a->reset();
    a->set_engine(0, FE_ENGINE_WHEEL);
    a->load_preset(0, 0);
    a->note_on(0, 40, 127);
    a->note_on(0, 47, 127);
    render_blocks(a, 0, 50, NULL);
    a->set_engine(0, FE_ENGINE_NOISE);
    CHECK(a->active(0) == 0);
    a->note_on(0, 60, 100);
    a->render(0, switched);
    for (i = 0; i < FE_CTL; i++)
        CHECK(fresh[i] == switched[i]);
}

static void test_reset_is_deterministic(const api_t *a)
{
    int32_t x[FE_CTL], y[FE_CTL];
    int e, i;
    for (e = 0; e < FE_ENGINE_COUNT; e++) {
        a->reset();
        a->set_engine(0, e);
        a->load_preset(0, 0);
        a->note_on(0, 57, 90);
        render_blocks(a, 0, 10, NULL);
        a->render(0, x);
        a->reset();
        a->set_engine(0, e);
        a->load_preset(0, 0);
        a->note_on(0, 57, 90);
        render_blocks(a, 0, 10, NULL);
        a->render(0, y);
        for (i = 0; i < FE_CTL; i++)
            CHECK(x[i] == y[i]);
    }
}

static void test_parts_are_independent(const api_t *a)
{
    int32_t out[FE_CTL];
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_engine(1, FE_ENGINE_WHEEL);
    a->note_on(0, 60, 100);
    CHECK(a->active(0) == 1);
    CHECK(a->active(1) == 0);
    render_blocks(a, 0, 8, NULL);
    a->render(1, out);
    CHECK(block_is_zero(out));
    CHECK(a->get_engine(0) == FE_ENGINE_ANALOG);
    CHECK(a->get_engine(1) == FE_ENGINE_WHEEL);
    a->all_off(0, 1);
    CHECK(a->active(0) == 0);
}

static void test_all_off_soft_releases_hard_cuts(const api_t *a)
{
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_REL, 100);
    a->note_on(0, 60, 100);
    a->note_on(0, 64, 100);
    render_blocks(a, 0, 4, NULL);
    a->all_off(0, 0);
    CHECK(a->voice_gate(0, 0) == 0);
    CHECK(a->voice_gate(0, 1) == 0);
    render_blocks(a, 0, 2, NULL);
    CHECK(a->active(0) == 2);               /* still releasing */
    a->all_off(0, 1);
    CHECK(a->active(0) == 0);
}

static void test_mono_toggle_mid_note(const api_t *a)
{
    int b;
    int32_t out[FE_CTL];
    /* POLY -> MONO while poly notes are held must not leave voices 1..NVOICE-1 stuck. */
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_REL, 0);
    a->note_on(0, 60, 100);
    a->note_on(0, 64, 100);
    a->note_on(0, 67, 100);
    render_blocks(a, 0, 4, NULL);
    CHECK(a->active(0) == 3);
    a->set_param(0, FE_P_MONO, 1);
    for (b = 0; b < 20; b++)
        a->render(0, out);
    CHECK(a->active(0) == 0);

    /* Preset load switching POLY -> MONO must also release poly voices cleanly. */
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->note_on(0, 55, 100);
    a->note_on(0, 62, 100);
    render_blocks(a, 0, 4, NULL);
    a->load_preset(0, 4);                  /* ACID: mono = 1 */
    CHECK(a->get_param(0, FE_P_MONO) == 1);
    a->set_param(0, FE_P_REL, 0);
    for (b = 0; b < 20; b++)
        a->render(0, out);
    CHECK(a->active(0) == 0);

    /* MONO -> POLY -> MONO must clear the mono held-key stack so no phantom key returns. */
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_REL, 0);
    a->set_param(0, FE_P_MONO, 1);
    a->note_on(0, 60, 100);
    a->note_on(0, 64, 100);
    a->set_param(0, FE_P_MONO, 0);
    a->note_off(0, 60);
    a->note_off(0, 64);
    a->set_param(0, FE_P_MONO, 1);
    for (b = 0; b < 20; b++)
        a->render(0, out);
    CHECK(a->active(0) == 0);
    a->note_on(0, 67, 100);
    a->note_off(0, 67);
    CHECK(a->voice_gate(0, 0) == 0);
    for (b = 0; b < 20; b++)
        a->render(0, out);
    CHECK(a->active(0) == 0);
}

static void test_mono_stack_overflow(const api_t *a)
{
    int k;
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_REL, 0);
    a->set_param(0, FE_P_MONO, 1);
    /* Hold FE_NVOICE + 2 keys: the oldest two (60, 61) are evicted from the stack. */
    for (k = 0; k < FE_NVOICE + 2; k++) {
        a->note_on(0, 60 + k, 80 + k);
        render_blocks(a, 0, 1, NULL);
    }
    CHECK(a->active(0) == 1);
    CHECK(a->voice_note(0, 0) == 60 + FE_NVOICE + 1);
    for (k = FE_NVOICE + 1; k > 2; k--) {
        a->note_off(0, 60 + k);
        render_blocks(a, 0, 1, NULL);
        CHECK(a->voice_note(0, 0) == 60 + k - 1);
        CHECK(a->voice_gate(0, 0) == 1);
    }
    a->note_off(0, 62);
    CHECK(a->voice_gate(0, 0) == 0);
    a->note_off(0, 60);
    a->note_off(0, 61);
    CHECK(a->voice_gate(0, 0) == 0);
}

static void test_retrigger_keeps_phases_and_keep_slots(const api_t *a)
{
    int32_t out_prev[FE_CTL], out_retrig[FE_CTL], out_fresh[FE_CTL];
    int b, found_nonzero = 0;
    /* Phase continuity across same-note retrigger on ANALOG SIN: ph[0] is preserved instead of
     * resetting to 0, so there is no step discontinuity from a non-zero sample back to sin(0). */
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_E0, 3);           /* SIN */
    a->set_param(0, FE_P_E1, 0);
    a->set_param(0, FE_P_E3, 0);
    a->set_param(0, FE_P_E4, 127);
    a->set_param(0, FE_P_E5, 0);
    a->set_param(0, FE_P_ATK, 0);
    a->set_param(0, FE_P_SUS, 127);
    a->note_on(0, 69, 127);
    for (b = 0; b < 32; b++) {
        a->render(0, out_prev);
        if (abs(out_prev[FE_CTL - 1]) > 15000) {
            found_nonzero = 1;
            break;
        }
    }
    CHECK(found_nonzero);
    a->note_on(0, 69, 127);                /* retrigger sounding voice in place */
    CHECK(a->active(0) == 1);
    a->render(0, out_retrig);
    /* A continuous 440 Hz sine moves at most ~3000 units per sample; a phase reset would jump > 15000. */
    CHECK(abs(out_retrig[0] - out_prev[FE_CTL - 1]) < 4000);

    /* Filter keep slots (s[0], s[1] on ANALOG) survive retrigger unlike a hard reset + note_on. */
    a->reset();
    a->set_engine(0, FE_ENGINE_ANALOG);
    a->set_param(0, FE_P_E4, 40);          /* resonant LP filter builds state in s[0..1] */
    a->set_param(0, FE_P_E5, 90);
    a->set_param(0, FE_P_ATK, 0);
    a->set_param(0, FE_P_SUS, 127);
    a->note_on(0, 48, 127);
    render_blocks(a, 0, 12, NULL);
    a->note_on(0, 48, 127);
    a->render(0, out_retrig);

    a->all_off(0, 1);
    a->note_on(0, 48, 127);
    a->render(0, out_fresh);
    {
        int diff = 0, i;
        for (i = 0; i < FE_CTL; i++)
            if (out_retrig[i] != out_fresh[i])
                diff = 1;
        CHECK(diff);
    }
}

static void test_lofi_step_retire_cleans_voice(const api_t *a)
{
    int32_t fresh[FE_CTL], after[FE_CTL];
    int b, retired = 0, i;
    a->reset();
    a->set_engine(0, FE_ENGINE_LOFI);
    a->set_param(0, FE_P_E0, 4);           /* CHIP_STEP */
    a->set_param(0, FE_P_E3, 4);           /* D0: fast one-shot stepped decay */
    a->set_param(0, FE_P_ATK, 0);
    a->set_param(0, FE_P_SUS, 127);
    a->set_param(0, FE_P_REL, 64);
    a->note_on(0, 60, 127);
    a->render(0, fresh);
    render_blocks(a, 0, 8, NULL);
    a->note_off(0, 60);
    for (b = 0; b < 400; b++) {
        int32_t tmp[FE_CTL];
        a->render(0, tmp);
        if (a->active(0) == 0) {
            retired = 1;
            break;
        }
    }
    CHECK(retired);
    /* Next note on the retired slot must start with zeroed phases (bit-exact with fresh). */
    a->note_on(0, 60, 127);
    a->render(0, after);
    for (i = 0; i < FE_CTL; i++)
        CHECK(fresh[i] == after[i]);
}

static void test_wheel_multi_part_and_pre_reset(const api_t *a)
{
    int32_t ref5[FE_CTL], got5[FE_CTL], tmp[FE_CTL];
    int i;
    /* Use WHEEL on part 5 alone as reference. */
    a->reset();
    a->set_engine(5, FE_ENGINE_WHEEL);
    a->load_preset(5, 0);
    a->note_on(5, 60, 100);
    render_blocks(a, 5, 16, NULL);
    a->render(5, ref5);

    /* Now exercise part 2 before/without affecting part 5, then switch part 2 away and back. */
    a->set_engine(2, FE_ENGINE_WHEEL);
    a->set_engine(5, FE_ENGINE_WHEEL);
    a->load_preset(2, 1);
    a->load_preset(5, 0);
    a->note_on(2, 48, 127);
    a->note_on(5, 60, 100);
    for (i = 0; i < 8; i++) {
        a->render(2, tmp);
        a->render(5, tmp);
    }
    a->set_engine(2, FE_ENGINE_ANALOG);
    a->note_on(2, 36, 127);
    for (i = 0; i < 8; i++) {
        a->render(2, tmp);
        a->render(5, tmp);
    }
    a->render(5, got5);
    for (i = 0; i < FE_CTL; i++)
        CHECK(ref5[i] == got5[i]);
}

typedef void (*test_fn)(const api_t *);
static const struct {
    const char *name;
    test_fn fn;
} TESTS[] = {
    {"engines_are_listed_in_order", test_engines_are_listed_in_order},
    {"metadata_descriptors", test_metadata_descriptors},
    {"note_on_makes_sound_for_every_engine", test_note_on_makes_sound_for_every_engine},
    {"note_off_reaches_silence", test_note_off_reaches_silence},
    {"every_preset_releases", test_every_preset_releases},
    {"params_clamp_to_descriptor_range", test_params_clamp_to_descriptor_range},
    {"invalid_arguments_are_ignored", test_invalid_arguments_are_ignored},
    {"pitch_matches_rate", test_pitch_matches_rate},
    {"poly_cap_and_oldest_steal", test_poly_cap_and_oldest_steal},
    {"poly_prefers_releasing_voice_to_steal", test_poly_prefers_releasing_voice_to_steal},
    {"mono_legato_fallback", test_mono_legato_fallback},
    {"engine_switch_zeroes_state", test_engine_switch_zeroes_state},
    {"reset_is_deterministic", test_reset_is_deterministic},
    {"parts_are_independent", test_parts_are_independent},
    {"all_off_soft_releases_hard_cuts", test_all_off_soft_releases_hard_cuts},
    {"mono_toggle_mid_note", test_mono_toggle_mid_note},
    {"mono_stack_overflow", test_mono_stack_overflow},
    {"retrigger_keeps_phases_and_keep_slots", test_retrigger_keeps_phases_and_keep_slots},
    {"lofi_step_retire_cleans_voice", test_lofi_step_retire_cleans_voice},
    {"wheel_multi_part_and_pre_reset", test_wheel_multi_part_and_pre_reset},
};

static void test_env_time_matches_across_rates(void)
{
    int r, before = g_fail;
    g_ctx = "env_time_matches_across_rates";
    for (r = 0; r < NAPI; r++) {
        const api_t *a = &APIS[r];
        int32_t out[FE_CTL];
        int b, rel_blocks = 0;
        double rel_ms;
        a->reset();
        a->set_engine(0, FE_ENGINE_ANALOG);
        a->set_param(0, FE_P_ATK, 0);
        a->set_param(0, FE_P_SUS, 127);
        a->set_param(0, FE_P_REL, 64);     /* H_TIME_MS[64] = 104 ms */
        a->note_on(0, 60, 127);
        render_blocks(a, 0, 10, NULL);
        a->note_off(0, 60);
        for (b = 1; b <= 2000; b++) {
            a->render(0, out);
            if (a->active(0) == 0) {
                rel_blocks = b;
                break;
            }
        }
        CHECK(rel_blocks > 0);
        rel_ms = (double)rel_blocks * (double)FE_CTL * 1000.0 / (double)a->fs;
        CHECK(rel_ms > 100.0 && rel_ms < 108.0);
    }
    printf("%s env_time_matches_across_rates\n", g_fail == before ? "ok  " : "FAIL");
}

int main(void)
{
    int t, r;
    char ctx[96];
    for (r = 0; r < NAPI; r++) {
        for (t = 0; t < (int)(sizeof TESTS / sizeof TESTS[0]); t++) {
            int before = g_fail;
            snprintf(ctx, sizeof ctx, "%s @ %s Hz", TESTS[t].name, APIS[r].name);
            g_ctx = ctx;
            TESTS[t].fn(&APIS[r]);
            printf("%s %s\n", g_fail == before ? "ok  " : "FAIL", ctx);
        }
    }
    test_env_time_matches_across_rates();
    printf("%d checks, %d failures\n", g_checks, g_fail);
    return g_fail ? 1 : 0;
}
