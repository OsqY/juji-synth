/* SPDX-License-Identifier: MIT
 * SCREW-1 Houston Purple Tape 240x240 RGB565 UI Renderer */
#pragma once

#include <stdint.h>
#include "screw_config.h"
#include "screw_dsp.h"
#include "screw_seq.h"

/* Houston Purple Tape Palette (RGB565) */
#define COL_BG      0x1023u /* #12061E deep syrup */
#define COL_PANEL   0x2067u /* #240D3A card surface */
#define COL_PANEL2  0x30AAu /* #321550 elevated panel */
#define COL_BORDER  0x490Eu /* #4B2173 hairline */
#define COL_VIOLET  0xBA7Fu /* #B84CFF electric violet */
#define COL_MAGENTA 0xFA7Bu /* #FF4FD8 hot magenta */
#define COL_GOLD    0xF609u /* #F2C14E chrome gold */
#define COL_TEXT    0xEEDFu /* #E8D8FF crisp lavender-white */
#define COL_DIM     0x8B95u /* #8C72AA secondary text */
#define COL_MINT    0x5F97u /* #5CF2B8 play active */
#define COL_RED     0xFA2Du /* #FF4769 rec active */

void screw_ui_draw(int screen,
                   int cur_bank,
                   const screw_dsp_t *d,
                   const screw_seq_t *sq);
