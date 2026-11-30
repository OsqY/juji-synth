/* JujiDAW host for the MIT Felucca-Engines: voices, envelope, pitch and per-block modulation.
 *
 * Built once per sample rate (-DFE_FS=44100 | 48000 | 96000); see felucca_bank.h for the ABI.
 *
 * CLEAN-ROOM: everything below is written from the host contract documented in
 * third_party/felucca-engines/src/felucca_engine.h (MIT) and from tests/fe_host.c (MIT, the
 * upstream reference host). Nothing here is derived from the GPL-3.0 Felucca firmware.
 *
 * The engines are `static` and are compiled into THIS translation unit, in the order the
 * header documents: host definitions, rate tables, felucca_engine.h, dsp.c, eng_*.c.
 *
 * Host design decisions (ours):
 *  - Control rate: one envelope step per FE_CTL-sample block.
 *  - Envelope: linear ADSR in Q24. ATK/DEC/REL map exponentially to 1 ms .. 10 s (full-scale time,
 *    so times are identical in seconds at every rate). Release is linear to zero.
 *  - Velocity: linear gain applied after the engine's own amplitude hook.
 *  - Poly allocation: free voice, else the oldest releasing voice, else the oldest voice. A stolen
 *    or re-pressed voice is retriggered in place (phases and the engine's `keep` slots survive,
 *    the envelope attacks from where it is), as the header specifies for a sounding voice.
 *  - Mono: voice 0, last-note priority with a small held-key stack for fallback (legato).
 *  - Engine switch is immediate (the part is zeroed); any cross-fade belongs to the audio host.
 *
 * Real-time contract: no heap, no libc I/O, no locks. Not thread-safe: one thread per variant. */
#include <stddef.h>
#include <stdint.h>

#include "felucca_bank.h"

#ifndef FE_FS
#error "felucca_bank.c: build with -DFE_FS=<44100|48000|96000>"
#endif

#define FE_CAT2(a, b) a##b
#define FE_CAT(a, b) FE_CAT2(a, b)
/* fe<rate>_<name>, e.g. fe48000_part_render. Must match the prefixes in felucca_bank.h. */
#define FE_API(name) FE_CAT(FE_CAT(fe, FE_FS), FE_CAT(_, name))

/* ---------------------------------------------- the host's part (before the engines) --- */
#define NVOICE FE_NVOICE
#define NPART FE_NPART

#if FE_FS == 44100
#include "fe_tables_44100.h"
#elif FE_FS == 48000
#include "fe_tables_48000.h"
#elif FE_FS == 96000
#include "fe_tables_96000.h"
#else
#error "felucca_bank.c: unsupported FE_FS (add its table header under felucca/tables/)"
#endif

#if FS != FE_FS
#error "felucca_bank.c: the table header does not match FE_FS"
#endif
#if CTL != FE_CTL
#error "felucca_bank.c: the engines' CTL differs from FE_CTL"
#endif

#include "felucca_engine.h"

/* the engines read the part's parameters by these names */
enum {
    P_ATK = FE_P_ATK,
    P_DEC = FE_P_DEC,
    P_SUS = FE_P_SUS,
    P_REL = FE_P_REL,
    P_FENV = FE_P_FENV,
    P_FTYPE = FE_P_FTYPE,
    P_MONO = FE_P_MONO,
    P_E0 = FE_P_E0,
    P_E1 = FE_P_E1,
    P_E2 = FE_P_E2,
    P_E3 = FE_P_E3,
    P_E4 = FE_P_E4,
    P_E5 = FE_P_E5,
    P_E6 = FE_P_E6,
    P_E7 = FE_P_E7,
    P_COUNT = FE_P_COUNT
};

typedef struct track {
    int16_t p[P_COUNT];
    voice_t v[NVOICE];
} track_t;
static track_t trk[NPART];

#include "dsp.c"
#include "eng_analog.c"
#include "eng_lofi.c"
#include "eng_trio.c"
#include "eng_wheel.c"
#include "eng_noise.c"
#include "eng_phase.c"

/* ------------------------------------------------------------------ host state --- */
#define H_ENV_ONE (1 << 24)

static const engine_t *const H_ENGINES[FE_ENGINE_COUNT] = {
    &ENG_ANALOG, &ENG_LOFI, &ENG_TRIO, &ENG_WHEEL, &ENG_NOISE, &ENG_PHASE,
};

typedef struct {
    int32_t engine;                 /* index into H_ENGINES */
    uint32_t age;                   /* advanced per voice start (a noise seed, steal order) */
    int32_t amp_last[NVOICE];       /* previous block's amplitude (Q15): the ramp start */
    uint8_t stack_note[NVOICE];     /* mono: held keys, oldest first */
    uint8_t stack_vel[NVOICE];      /* mono: velocity of each held key */
    int32_t stack_n;
} hpart_t;

static hpart_t hp[NPART];

static track_t H_ZERO_TRACK;   /* never written: all-zero (static storage) */
static hpart_t H_ZERO_PART;   /* never written: all-zero (static storage) */
static voice_t H_ZERO_VOICE;   /* never written: all-zero (static storage) */
static drw_trk_t H_ZERO_DRW_T;   /* never written: all-zero (static storage) */
static drw_vc_t H_ZERO_DRW_V;   /* never written: all-zero (static storage) */

/* host parameters: ATK DEC SUS REL FENV FTYPE MONO */
#define H_NHOSTP 7
static const int16_t H_PMIN[H_NHOSTP] = {0, 0, 0, 0, -64, 0, 0};
static const int16_t H_PMAX[H_NHOSTP] = {127, 127, 127, 127, 63, 2, 1};
static const int16_t H_PDEF[H_NHOSTP] = {0, 64, 127, 40, 0, 0, 0};
static const int16_t H_PFMT[H_NHOSTP] = {
    FE_FMT_TIME, FE_FMT_TIME, FE_FMT_PCT, FE_FMT_TIME, FE_FMT_INT, FE_FMT_ENUM, FE_FMT_ONOFF
};
static const char *const H_PLABEL[H_NHOSTP] = {"ATK", "DEC", "SUS", "REL", "FENV", "FTYPE", "MONO"};
static const char *const H_FTYPE_NAMES[3] = {"LP", "BP", "HP"};

typedef char h_fmt_enum_check[((int)F_INT == (int)FE_FMT_INT && (int)F_ENUM == (int)FE_FMT_ENUM &&
                               (int)F_ONOFF == (int)FE_FMT_ONOFF &&
                               (int)F_STEPS == (int)FE_FMT_STEPS) ? 1 : -1];

/* round(10 ^ (v * 4 / 127)) milliseconds: 1 ms .. 10 s */
static const uint16_t H_TIME_MS[128] = {
    1,    1,    1,    1,    1,    1,    2,    2,    2,    2,    2,    2,    2,    3,    3,    3,
    3,    3,    4,    4,    4,    5,    5,    5,    6,    6,    7,    7,    8,    8,    9,    9,
    10,   11,   12,   13,   14,   15,   16,   17,   18,   20,   21,   23,   24,   26,   28,   30,
    32,   35,   38,   40,   43,   47,   50,   54,   58,   62,   67,   72,   78,   83,   90,   96,
    104,  111,  120,  129,  139,  149,  160,  172,  185,  199,  214,  230,  248,  266,  286,  308,
    331,  356,  383,  411,  442,  476,  511,  550,  591,  636,  683,  735,  790,  849,  913,  982,
    1056, 1135, 1221, 1313, 1411, 1517, 1632, 1754, 1886, 2028, 2181, 2345, 2521, 2711, 2915, 3134,
    3369, 3623, 3895, 4188, 4503, 4842, 5206, 5598, 6019, 6472, 6959, 7482, 8045, 8650, 9300, 10000,
};

static int32_t h_clamp(int32_t v, int32_t lo, int32_t hi) { return v < lo ? lo : v > hi ? hi : v; }

/* the envelope step per block (Q24) for a time parameter 0..127 */
static int32_t h_env_step(int32_t param)
{
    uint32_t ms = H_TIME_MS[h_clamp(param, 0, 127)];
    uint32_t blocks = (ms * (uint32_t)FE_FS + (uint32_t)(FE_CTL * 1000 / 2)) / (uint32_t)(FE_CTL * 1000);
    if (blocks < 1u)
        blocks = 1u;
    return (int32_t)((uint32_t)H_ENV_ONE / blocks);
}

/* range of parameter p of an engine; 0 when invalid */
static int h_range(int32_t engine, int32_t p, int32_t *lo, int32_t *hi, int32_t *def)
{
    if (engine < 0 || engine >= FE_ENGINE_COUNT || p < 0 || p >= P_COUNT)
        return 0;
    if (p < H_NHOSTP) {
        *lo = H_PMIN[p];
        *hi = H_PMAX[p];
        *def = H_PDEF[p];
    } else {
        const param_desc_t *d = &H_ENGINES[engine]->edit[p - P_E0];
        *lo = d->min;
        *hi = d->max;
        *def = d->def;
    }
    return 1;
}

static int h_part_ok(int32_t part) { return part >= 0 && part < NPART; }
static int h_vsounding(const voice_t *v) { return v->active && v->stage != 0; }

static void h_wheel_reset(uint32_t part)
{
    uint32_t k;
    drw_t[part] = H_ZERO_DRW_T;
    for (k = 0; k < NVOICE; k++)
        drw_v[part][k] = H_ZERO_DRW_V;
}

static void h_part_init(uint32_t part, int32_t engine)
{
    track_t *t = &trk[part];
    const engine_t *e = H_ENGINES[engine];
    uint32_t k;
    *t = H_ZERO_TRACK;
    hp[part] = H_ZERO_PART;
    hp[part].engine = engine;
    h_wheel_reset(part);
    for (k = 0; k < H_NHOSTP; k++)
        t->p[k] = H_PDEF[k];
    for (k = 0; k < 8u; k++)
        t->p[P_E0 + k] = e->edit[k].def;
}

/* ------------------------------------------------------------------- voices --- */
/* Start (or retrigger) voice vi. A sounding voice keeps its phases and the engine's `keep` slots. */
static void h_voice_on(track_t *t, hpart_t *H, const engine_t *e, uint32_t vi, int32_t note, int32_t vel)
{
    voice_t *v = &t->v[vi];
    int sounding = h_vsounding(v);
    uint32_t ph0 = v->ph[0], ph1 = v->ph[1], ph2 = v->ph[2], k;
    int32_t s[8];
    for (k = 0; k < 8u; k++)
        s[k] = v->s[k];
    v->note = (uint8_t)note;
    v->vel = (uint8_t)vel;
    v->mvel = (uint8_t)vel;
    v->mrnd = 0;
    v->side = 0;
    v->gate = 1;
    v->active = 1;
    v->stage = 1;
    v->age = ++H->age;
    v->pitch16 = v->pitch_cur = note * 16;
    v->fine = 0;
    v->gstep = 0;
    if (!sounding) {
        v->env = v->env_out = 0;
        H->amp_last[vi] = 0;
    }
    e->note_on(t, v);
    if (sounding) {
        v->ph[0] = ph0;
        v->ph[1] = ph1;
        v->ph[2] = ph2;
        for (k = 0; k < 8u; k++)
            if (k != 2u && k != 3u && (((uint32_t)e->keep >> k) & 1u))
                v->s[k] = s[k];
    }
}

static void h_voice_release(voice_t *v)
{
    if (h_vsounding(v)) {
        v->gate = 0;
        v->stage = 3;
    }
}

static int32_t h_alloc_voice(const track_t *t, int32_t cap, int32_t note)
{
    int32_t i, oldest_rel = -1, oldest = -1;
    for (i = 0; i < cap; i++) {                      /* the same key pressed again: retrigger it */
        const voice_t *v = &t->v[i];
        if (h_vsounding(v) && v->gate && v->note == (uint8_t)note)
            return i;
    }
    for (i = 0; i < cap; i++)
        if (!t->v[i].active)
            return i;
    for (i = 0; i < cap; i++) {
        const voice_t *v = &t->v[i];
        if (!v->gate && (oldest_rel < 0 || (int32_t)(v->age - t->v[oldest_rel].age) < 0))
            oldest_rel = i;
        if (oldest < 0 || (int32_t)(v->age - t->v[oldest].age) < 0)
            oldest = i;
    }
    return oldest_rel >= 0 ? oldest_rel : oldest;
}

/* mono: remove a key from the held stack (if present) */
static void h_stack_remove(hpart_t *H, int32_t note)
{
    int32_t i, j = 0;
    for (i = 0; i < H->stack_n; i++) {
        if (H->stack_note[i] != (uint8_t)note) {
            H->stack_note[j] = H->stack_note[i];
            H->stack_vel[j] = H->stack_vel[i];
            j++;
        }
    }
    H->stack_n = j;
}

static void h_stack_push(hpart_t *H, int32_t note, int32_t vel)
{
    int32_t i;
    h_stack_remove(H, note);
    if (H->stack_n >= NVOICE) {                      /* full: forget the oldest key */
        for (i = 1; i < NVOICE; i++) {
            H->stack_note[i - 1] = H->stack_note[i];
            H->stack_vel[i - 1] = H->stack_vel[i];
        }
        H->stack_n = NVOICE - 1;
    }
    H->stack_note[H->stack_n] = (uint8_t)note;
    H->stack_vel[H->stack_n] = (uint8_t)vel;
    H->stack_n++;
}

/* ---------------------------------------------------------------- the ABI --- */
void FE_API(bank_reset)(void)
{
    uint32_t part;
    for (part = 0; part < NPART; part++)
        h_part_init(part, FE_ENGINE_ANALOG);
}

int32_t FE_API(sample_rate)(void) { return FE_FS; }

int32_t FE_API(engine_count)(void) { return FE_ENGINE_COUNT; }

const char *FE_API(engine_name)(int32_t engine)
{
    return engine >= 0 && engine < FE_ENGINE_COUNT ? H_ENGINES[engine]->name : NULL;
}

const char *FE_API(engine_page_title)(int32_t engine, int32_t page)
{
    if (engine < 0 || engine >= FE_ENGINE_COUNT || page < 0 || page > 1)
        return NULL;
    return H_ENGINES[engine]->page_title[page];
}

int32_t FE_API(engine_home_knob)(int32_t engine, int32_t slot)
{
    int32_t p;
    if (engine < 0 || engine >= FE_ENGINE_COUNT || slot < 0 || slot >= 4)
        return -1;
    p = (int32_t)H_ENGINES[engine]->knob[slot];
    return (p >= 0 && p < P_COUNT) ? p : -1;
}

int32_t FE_API(engine_preset_count)(int32_t engine)
{
    return engine >= 0 && engine < FE_ENGINE_COUNT ? (int32_t)H_ENGINES[engine]->npresets : 0;
}

const char *FE_API(engine_preset_name)(int32_t engine, int32_t preset)
{
    if (engine < 0 || engine >= FE_ENGINE_COUNT || preset < 0 || preset >= (int32_t)H_ENGINES[engine]->npresets)
        return NULL;
    return H_ENGINES[engine]->presets[preset].name;
}

int32_t FE_API(engine_preset_fx)(int32_t engine, int32_t preset, int32_t slot)
{
    uint8_t v;
    if (engine < 0 || engine >= FE_ENGINE_COUNT || preset < 0 ||
        preset >= (int32_t)H_ENGINES[engine]->npresets || slot < 0 || slot >= 4)
        return -1;
    v = H_ENGINES[engine]->presets[preset].fx[slot];
    return v > 0u ? (int32_t)(v - 1u) : -1;
}

const char *FE_API(param_label)(int32_t engine, int32_t p)
{
    if (engine < 0 || engine >= FE_ENGINE_COUNT || p < 0 || p >= P_COUNT)
        return NULL;
    return p < H_NHOSTP ? H_PLABEL[p] : H_ENGINES[engine]->edit[p - P_E0].label;
}

int32_t FE_API(param_fmt)(int32_t engine, int32_t p)
{
    if (engine < 0 || engine >= FE_ENGINE_COUNT || p < 0 || p >= P_COUNT)
        return -1;
    return p < H_NHOSTP ? (int32_t)H_PFMT[p] : (int32_t)H_ENGINES[engine]->edit[p - P_E0].fmt;
}

const char *FE_API(param_enum_name)(int32_t engine, int32_t p, int32_t index)
{
    const param_desc_t *d;
    if (engine < 0 || engine >= FE_ENGINE_COUNT || p < 0 || p >= P_COUNT || index < 0)
        return NULL;
    if (p == FE_P_FTYPE)
        return index < 3 ? H_FTYPE_NAMES[index] : NULL;
    if (p < H_NHOSTP)
        return NULL;
    d = &H_ENGINES[engine]->edit[p - P_E0];
    if (d->fmt != F_ENUM || !d->names || index > (int32_t)(d->max - d->min))
        return NULL;
    return d->names[index];
}

const char *FE_API(param_unit)(int32_t engine, int32_t p)
{
    if (engine < 0 || engine >= FE_ENGINE_COUNT || p < H_NHOSTP || p >= P_COUNT)
        return NULL;
    return H_ENGINES[engine]->edit[p - P_E0].unit;
}

int32_t FE_API(param_min)(int32_t engine, int32_t p)
{
    int32_t lo = 0, hi = 0, def = 0;
    return h_range(engine, p, &lo, &hi, &def) ? lo : 0;
}

int32_t FE_API(param_max)(int32_t engine, int32_t p)
{
    int32_t lo = 0, hi = 0, def = 0;
    return h_range(engine, p, &lo, &hi, &def) ? hi : 0;
}

int32_t FE_API(param_def)(int32_t engine, int32_t p)
{
    int32_t lo = 0, hi = 0, def = 0;
    return h_range(engine, p, &lo, &hi, &def) ? def : 0;
}

void FE_API(part_set_engine)(int32_t part, int32_t engine)
{
    if (!h_part_ok(part) || engine < 0 || engine >= FE_ENGINE_COUNT)
        return;
    h_part_init((uint32_t)part, engine);
}

int32_t FE_API(part_get_engine)(int32_t part) { return h_part_ok(part) ? hp[part].engine : -1; }

void FE_API(part_set_param)(int32_t part, int32_t p, int32_t value)
{
    int32_t lo, hi, def, clamped;
    if (!h_part_ok(part) || !h_range(hp[part].engine, p, &lo, &hi, &def))
        return;
    clamped = h_clamp(value, lo, hi);
    if (p == P_MONO && clamped != trk[part].p[P_MONO])
        FE_API(part_all_off)(part, 0);
    trk[part].p[p] = (int16_t)clamped;
}

int32_t FE_API(part_get_param)(int32_t part, int32_t p)
{
    if (!h_part_ok(part) || p < 0 || p >= P_COUNT)
        return 0;
    return trk[part].p[p];
}

void FE_API(part_load_preset)(int32_t part, int32_t preset)
{
    const engine_t *e;
    const preset_t *pr;
    uint32_t k;
    if (!h_part_ok(part))
        return;
    e = H_ENGINES[hp[part].engine];
    if (preset < 0 || preset >= (int32_t)e->npresets)
        return;
    pr = &e->presets[preset];
    for (k = 0; k < 8u; k++)
        FE_API(part_set_param)(part, (int32_t)(P_E0 + k), pr->e[k]);
    FE_API(part_set_param)(part, P_ATK, pr->env[0]);
    FE_API(part_set_param)(part, P_DEC, pr->env[1]);
    FE_API(part_set_param)(part, P_SUS, pr->env[2]);
    FE_API(part_set_param)(part, P_REL, pr->env[3]);
    FE_API(part_set_param)(part, P_FENV, pr->fenv);
    FE_API(part_set_param)(part, P_MONO, pr->mono);
}

void FE_API(part_note_on)(int32_t part, int32_t note, int32_t velocity)
{
    track_t *t;
    hpart_t *H;
    const engine_t *e;
    int32_t vel, vi, cap;
    if (!h_part_ok(part) || note < 0 || note > 127)
        return;
    t = &trk[part];
    H = &hp[part];
    e = H_ENGINES[H->engine];
    vel = h_clamp(velocity, 1, 127);
    if (t->p[P_MONO]) {
        h_stack_push(H, note, vel);
        h_voice_on(t, H, e, 0, note, vel);
        return;
    }
    cap = e->poly && e->poly < NVOICE ? (int32_t)e->poly : NVOICE;
    vi = h_alloc_voice(t, cap, note);
    h_voice_on(t, H, e, (uint32_t)vi, note, vel);
}

void FE_API(part_note_off)(int32_t part, int32_t note)
{
    track_t *t;
    hpart_t *H;
    int32_t i;
    if (!h_part_ok(part) || note < 0 || note > 127)
        return;
    t = &trk[part];
    H = &hp[part];
    if (t->p[P_MONO]) {
        h_stack_remove(H, note);
        if (h_vsounding(&t->v[0]) && t->v[0].gate && t->v[0].note == (uint8_t)note) {
            if (H->stack_n > 0)                       /* fall back to the key still held (legato) */
                h_voice_on(t, H, H_ENGINES[H->engine], 0,
                           H->stack_note[H->stack_n - 1], H->stack_vel[H->stack_n - 1]);
            else
                h_voice_release(&t->v[0]);
        }
        return;
    }
    for (i = 0; i < NVOICE; i++)
        if (t->v[i].gate && t->v[i].note == (uint8_t)note)
            h_voice_release(&t->v[i]);
}

void FE_API(part_all_off)(int32_t part, int32_t hard)
{
    track_t *t;
    hpart_t *H;
    int32_t i;
    if (!h_part_ok(part))
        return;
    t = &trk[part];
    H = &hp[part];
    H->stack_n = 0;
    for (i = 0; i < NVOICE; i++) {
        if (hard) {
            t->v[i] = H_ZERO_VOICE;
            H->amp_last[i] = 0;
            drw_v[part][i] = H_ZERO_DRW_V;
        } else {
            h_voice_release(&t->v[i]);
        }
    }
}

/* the ADSR, once per block: returns the envelope in Q15. A release that reaches zero leaves the
 * voice in stage 0 (still active) so its last amplitude ramp is rendered; the caller retires it. */
static int32_t h_env_tick(const track_t *t, voice_t *v)
{
    switch (v->stage) {
    case 1:
        v->env += h_env_step(t->p[P_ATK]);
        if (v->env >= H_ENV_ONE) {
            v->env = H_ENV_ONE;
            v->stage = 2;
        }
        break;
    case 2: {
        int32_t sus = (int32_t)(((uint32_t)h_clamp(t->p[P_SUS], 0, 127) << 24) / 127u);
        int32_t step = h_env_step(t->p[P_DEC]);
        if (v->env > sus) {
            v->env -= step;
            if (v->env < sus)
                v->env = sus;
        } else if (v->env < sus) {                   /* SUS raised while held */
            v->env += step;
            if (v->env > sus)
                v->env = sus;
        }
        break;
    }
    case 3:
    case 4:
        v->env -= h_env_step(t->p[P_REL]);
        if (v->env < 512) {                          /* below 1 Q15 LSB: finish release now */
            v->env = 0;
            v->stage = 0;
        }
        break;
    default:
        break;
    }
    v->env_out = v->env >> 9;                        /* Q15 */
    return v->env_out;
}

uint32_t FE_API(part_render)(int32_t part, int32_t *out)
{
    track_t *t;
    hpart_t *H;
    const engine_t *e;
    uint32_t i, vi, sounding = 0;
    if (!out)
        return 0;
    for (i = 0; i < FE_CTL; i++)
        out[i] = 0;
    if (!h_part_ok(part))
        return 0;
    t = &trk[part];
    H = &hp[part];
    e = H_ENGINES[H->engine];
    if (e->block)
        e->block(t);
    for (vi = 0; vi < NVOICE; vi++) {
        voice_t *v = &t->v[vi];
        vmod_t m;
        int32_t env, a;
        int ending = 0;
        uint32_t base;
        if (!v->active)
            continue;
        if (e->ownenv) {                             /* the engine's own envelopes are the amplitude */
            if (e->done && e->done(t, v)) {
                *v = H_ZERO_VOICE;
                H->amp_last[vi] = 0;
                continue;
            }
            env = 0;
            a = 32767;
        } else {
            env = h_env_tick(t, v);
            if (v->stage == 0) {                     /* release finished: ramp the last block to zero */
                ending = 1;
                a = 0;
            } else {
                a = e->amp ? e->amp(t, v, env) : env;
                if (!v->active) {                    /* the amp hook ended the voice */
                    *v = H_ZERO_VOICE;
                    H->amp_last[vi] = 0;
                    continue;
                }
                a = (a * ((int32_t)v->vel * 258)) >> 15;     /* velocity: linear, 127 -> ~1.0 */
            }
        }
        base = pitch_inc((uint32_t)clamp(v->pitch16, 0, 2047));
        m.pitch16 = v->pitch16;
        m.inc = base + (uint32_t)((int32_t)(base >> 12) * v->fine);
        m.fine = v->fine;
        m.amp0 = H->amp_last[vi];
        m.amp1 = a;
        m.envq15 = env;
        m.cutoff = ((int32_t)t->p[P_FENV] * 256 * env) / 32768;
        m.shape = 64 << 8;
        H->amp_last[vi] = a;
        e->render(t, v, out, FE_CTL, &m);
        sounding = 1;
        if (ending) {
            *v = H_ZERO_VOICE;
            H->amp_last[vi] = 0;
        }
    }
    for (vi = 0; vi < NVOICE; vi++)
        if (h_vsounding(&t->v[vi]))
            sounding = 1;
    if (e->post && e->post(t, out, FE_CTL))
        sounding = 1;
    return sounding;
}

int32_t FE_API(part_active_voices)(int32_t part)
{
    int32_t i, n = 0;
    if (!h_part_ok(part))
        return 0;
    for (i = 0; i < NVOICE; i++)
        if (h_vsounding(&trk[part].v[i]))
            n++;
    return n;
}

int32_t FE_API(part_voice_note)(int32_t part, int32_t voice)
{
    if (!h_part_ok(part) || voice < 0 || voice >= NVOICE || !h_vsounding(&trk[part].v[voice]))
        return -1;
    return trk[part].v[voice].note;
}

int32_t FE_API(part_voice_gate)(int32_t part, int32_t voice)
{
    if (!h_part_ok(part) || voice < 0 || voice >= NVOICE || !h_vsounding(&trk[part].v[voice]))
        return 0;
    return trk[part].v[voice].gate;
}
