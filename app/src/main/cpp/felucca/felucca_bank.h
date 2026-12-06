/* Public C ABI of the Felucca engine bank (JujiDAW host for the MIT Felucca-Engines).
 *
 * One bank is compiled per sample rate (felucca_bank.c with FE_FS = 44100, 48000 or 96000); every
 * exported symbol carries the rate as a prefix: fe44100_part_render, fe48000_part_render, ...
 * Callers pick the variant that matches the audio stream's rate.
 *
 * Threading: the bank has static state and no locking. All functions of one variant must be called
 * from ONE thread at a time (the audio thread once a stream runs; setup code before it starts). The
 * lock-free hand-off from the UI thread is the job of the C++ host (6B), not of this file.
 *
 * Real-time contract: part_render (and every part_* call) never allocates, locks, logs or calls libc
 * I/O. Out-of-range part / parameter / engine / note / preset arguments are ignored, never undefined.
 *
 * Clean-room: written from the contract documented in third_party/felucca-engines/src/felucca_engine.h
 * (MIT). Nothing here is derived from the GPL-3.0 Felucca firmware. */
#ifndef JUJIDAW_FELUCCA_BANK_H
#define JUJIDAW_FELUCCA_BANK_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define FE_NPART 8          /* parts: one per mixer track that hosts a Felucca engine */
#define FE_NVOICE 8         /* voices per part */
#define FE_CTL 32           /* samples per render block (the engines' control period) */
#define FE_ENGINE_COUNT 6

enum {                      /* engine ids */
    FE_ENGINE_ANALOG = 0,
    FE_ENGINE_LOFI = 1,
    FE_ENGINE_TRIO = 2,
    FE_ENGINE_WHEEL = 3,
    FE_ENGINE_NOISE = 4,
    FE_ENGINE_PHASE = 5
};

enum {                      /* parameter ids; E0..E7 are the engine's eight edit parameters */
    FE_P_ATK = 0,           /* 0..127 : 1 ms .. 10 s */
    FE_P_DEC = 1,           /* 0..127 : 1 ms .. 10 s (full-scale fall time) */
    FE_P_SUS = 2,           /* 0..127 : sustain level */
    FE_P_REL = 3,           /* 0..127 : 1 ms .. 10 s (full-scale fall time) */
    FE_P_FENV = 4,          /* -64..63 : envelope -> filter / shape amount */
    FE_P_FTYPE = 5,         /* 0 low-pass, 1 band-pass, 2 high-pass (ANALOG) */
    FE_P_MONO = 6,          /* 0 poly, 1 mono (last-note priority with fallback) */
    FE_P_E0 = 7,
    FE_P_E1 = 8,
    FE_P_E2 = 9,
    FE_P_E3 = 10,
    FE_P_E4 = 11,
    FE_P_E5 = 12,
    FE_P_E6 = 13,
    FE_P_E7 = 14,
    FE_P_COUNT = 15
};

enum {                      /* parameter display format (matches felucca_engine.h F_*) */
    FE_FMT_INT = 0,
    FE_FMT_PCT = 1,
    FE_FMT_BIPCT = 2,
    FE_FMT_TIME = 3,
    FE_FMT_LFOHZ = 4,
    FE_FMT_CUTOFF = 5,
    FE_FMT_DB = 6,
    FE_FMT_SEMI = 7,
    FE_FMT_ENUM = 8,
    FE_FMT_BPM = 9,
    FE_FMT_NOTE = 10,
    FE_FMT_ONOFF = 11,
    FE_FMT_OCT = 12,
    FE_FMT_STEPS = 13
};

/* P is the variant prefix: fe44100_, fe48000_ or fe96000_ */
#define FE_BANK_PROTOS(P)                                                                           \
    void P##bank_reset(void);                       /* all parts: engine ANALOG, defaults, silent */ \
    int32_t P##sample_rate(void);                   /* the variant's rate in Hz */                  \
    int32_t P##engine_count(void);                                                                  \
    const char *P##engine_name(int32_t engine);     /* NULL when out of range */                    \
    const char *P##engine_page_title(int32_t engine, int32_t page); /* page 0..1 */                 \
    int32_t P##engine_home_knob(int32_t engine, int32_t slot);      /* slot 0..3 -> FE_P_* or -1 */ \
    int32_t P##engine_preset_count(int32_t engine);                                                 \
    const char *P##engine_preset_name(int32_t engine, int32_t preset);                              \
    int32_t P##engine_preset_fx(int32_t engine, int32_t preset, int32_t slot); /* 0..3 -> 0..127 or -1 */ \
    const char *P##param_label(int32_t engine, int32_t p);                                          \
    int32_t P##param_fmt(int32_t engine, int32_t p);                                                \
    const char *P##param_enum_name(int32_t engine, int32_t p, int32_t index);                       \
    const char *P##param_unit(int32_t engine, int32_t p);                                           \
    int32_t P##param_min(int32_t engine, int32_t p);                                                \
    int32_t P##param_max(int32_t engine, int32_t p);                                                \
    int32_t P##param_def(int32_t engine, int32_t p);                                                \
    void P##part_set_engine(int32_t part, int32_t engine); /* resets the part: voices, params */    \
    int32_t P##part_get_engine(int32_t part);                                                       \
    void P##part_set_param(int32_t part, int32_t p, int32_t value); /* clamped to the range */      \
    int32_t P##part_get_param(int32_t part, int32_t p);                                             \
    void P##part_load_preset(int32_t part, int32_t preset);                                         \
    void P##part_note_on(int32_t part, int32_t note, int32_t velocity);                             \
    void P##part_note_off(int32_t part, int32_t note);                                              \
    void P##part_all_off(int32_t part, int32_t hard); /* hard: cut now; else release */             \
    /* Writes (not adds) FE_CTL mono samples, roughly Q15 full scale 32768, summed over voices */   \
    /* (may exceed it: the host scales). Returns 1 while the part still sounds, else 0. */          \
    uint32_t P##part_render(int32_t part, int32_t *out);                                            \
    int32_t P##part_active_voices(int32_t part);                                                    \
    int32_t P##part_voice_note(int32_t part, int32_t voice); /* -1 when the voice is idle */        \
    int32_t P##part_voice_gate(int32_t part, int32_t voice); /* 1 while its key is held */

FE_BANK_PROTOS(fe44100_)
FE_BANK_PROTOS(fe48000_)
FE_BANK_PROTOS(fe96000_)

#ifdef __cplusplus
}
#endif

#endif /* JUJIDAW_FELUCCA_BANK_H */
