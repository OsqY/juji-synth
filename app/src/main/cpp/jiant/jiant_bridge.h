#ifndef JUJIDAW_JIANT_BRIDGE_H
#define JUJIDAW_JIANT_BRIDGE_H

#include "jiant_core.h"

#ifdef __cplusplus
extern "C" {
#endif

/** Configure JIANT for 6-channel multitimbral track routing (CH1..CH6) and 6 active tracks. */
void jiant_juji_configure_multitimbral(void);

/** Total factory + user preset count capped at 128 for MIDI Program Change (0..127). */
uint32_t jiant_juji_preset_count(void);

/**
 * Copy name and engine name for catalogue preset [index] into caller buffers.
 * Returns 1 on success, 0 if [index] is out of range.
 */
int jiant_juji_preset_info(
    uint32_t index,
    char* nameBuf,
    size_t nameCap,
    char* engineBuf,
    size_t engineCap);

/** Send MIDI CC120 (All Sound Off), CC123 (All Notes Off), and stop playback across CH1..CH6. */
void jiant_juji_all_notes_off(void);

/** Switch JIANT's active hardware/OLED track selection (`song.sel`, 0..5). */
void jiant_juji_select_track(uint32_t channel);

/** Return JIANT's active hardware/OLED track selection (`song.sel`, 0..5). */
int jiant_juji_selected_track(void);

/** Reset synth channel [channel] (0..5) to its distinct factory power-on default (`TRK_DEF[channel]`). */
void jiant_juji_reset_channel_default(uint32_t channel);

/** Read current engine/preset tuple on [channel] (0..5). Returns 1 on success, 0 on out-of-range. */
int jiant_juji_channel_eng_preset(uint32_t channel, int* outEngine, int* outPreset);

/** Return catalogue program index (`0..127`) for [channel] (0..5), or `-1` if custom/unmapped. */
int jiant_juji_channel_program(uint32_t channel);

/**
 * Synchronously dispatch a MIDI channel message (`0x80..0xEF`) on the audio thread.
 * Drains any prior `midi_in_q` items, executes Program Change immediately, and
 * bypasses the 64-entry USB ring for all other channel messages so bursts (>64 CCs)
 * and mixed `CC/NoteOn -> PC -> CC` sequences execute in exact chronological order.
 */
void jiant_juji_dispatch_midi_now(uint8_t status, uint8_t d1, uint8_t d2);

/** Immediately load catalogue preset [program] on synth track [channel] (0..5). */
void jiant_juji_apply_program_now(uint32_t channel, uint32_t program);

/** Render stereo master + 6 per-channel stereo sub-buses in a single firmware step. */
void jiant_juji_render_multi_bus(
    float* masterL, float* masterR,
    float* const* busL, float* const* busR,
    uint32_t busCount, uint32_t frames);

#ifdef __cplusplus
}
#endif

#endif /* JUJIDAW_JIANT_BRIDGE_H */
