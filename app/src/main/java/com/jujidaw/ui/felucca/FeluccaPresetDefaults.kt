package com.jujidaw.ui.felucca

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaParam

/**
 * Immutable mirror of the 37 MIT-licensed factory preset raw parameter tables from
 * `app/src/main/cpp/third_party/felucca-engines/src/eng_*.c`.
 *
 * Keeps the Kotlin Engine Device UI in exact sync with native `fe_part_load_preset`
 * (knobs, WHEEL drawbars, LOFI WRAM wave preview, and MONO/POLY indicator) with
 * zero C++ edits.
 */
private class FeluccaFactoryPreset(
    val e: IntArray,
    val atk: Int,
    val dec: Int,
    val sus: Int,
    val rel: Int,
    val fenv: Int,
    val mono: Int,
) {
    fun rawValue(param: FeluccaParam): Int =
        when (param) {
            FeluccaParam.ATK -> atk
            FeluccaParam.DEC -> dec
            FeluccaParam.SUS -> sus
            FeluccaParam.REL -> rel
            FeluccaParam.FENV -> fenv
            FeluccaParam.FTYPE -> 0
            FeluccaParam.MONO -> mono
            FeluccaParam.E0 -> e[0]
            FeluccaParam.E1 -> e[1]
            FeluccaParam.E2 -> e[2]
            FeluccaParam.E3 -> e[3]
            FeluccaParam.E4 -> e[4]
            FeluccaParam.E5 -> e[5]
            FeluccaParam.E6 -> e[6]
            FeluccaParam.E7 -> e[7]
        }
}

private val FACTORY_PRESETS: Map<FeluccaEngine, List<FeluccaFactoryPreset>> =
    mapOf(
        FeluccaEngine.ANALOG to listOf(
            FeluccaFactoryPreset(intArrayOf(0, 12, 64, 0, 90, 30, 10, 64), 4, 70, 100, 50, 20, 1),   // SAW LEAD
            FeluccaFactoryPreset(intArrayOf(0, 20, 64, 4, 60, 10, 0, 32), 80, 90, 110, 95, 10, 0),   // SOFT PAD
            FeluccaFactoryPreset(intArrayOf(1, 0, 0, 0, 50, 70, 40, 64), 0, 60, 40, 30, 30, 1),      // SQR BASS
            FeluccaFactoryPreset(intArrayOf(4, 8, 40, 0, 75, 20, 0, 48), 60, 80, 110, 85, 8, 0),     // PWM STR
            FeluccaFactoryPreset(intArrayOf(0, 0, 0, 0, 50, 100, 25, 64), 0, 55, 20, 30, 48, 1),     // ACID
            FeluccaFactoryPreset(intArrayOf(3, 6, 50, 0, 127, 0, 0, 0), 2, 80, 30, 70, 0, 0),        // SINE KEY
            FeluccaFactoryPreset(intArrayOf(4, 30, 64, 0, 85, 20, 30, 64), 20, 80, 110, 60, 10, 1),  // RAVE
            FeluccaFactoryPreset(intArrayOf(3, 0, 0, 0, 40, 0, 20, 0), 0, 60, 100, 20, 0, 1),        // SUB BASS
            FeluccaFactoryPreset(intArrayOf(0, 8, 50, 0, 30, 40, 0, 64), 0, 88, 0, 60, 55, 0),       // PLUCK
            FeluccaFactoryPreset(intArrayOf(0, 10, 64, 0, 45, 20, 10, 64), 35, 70, 90, 45, 40, 0),   // BRASS
            FeluccaFactoryPreset(intArrayOf(0, 0, 0, 90, 30, 90, 0, 0), 60, 90, 60, 80, 50, 0),      // WIND
            FeluccaFactoryPreset(intArrayOf(0, 25, 64, 0, 70, 10, 0, 32), 70, 90, 115, 90, 5, 0),    // STRINGS
        ),
        FeluccaEngine.LOFI to listOf(
            FeluccaFactoryPreset(intArrayOf(0, 0, 32, 0, 0, 20, 0, 127), 0, 60, 90, 30, 0, 1),       // PULSE LD
            FeluccaFactoryPreset(intArrayOf(1, 1, 0, 0, 0, 0, 0, 90), 0, 50, 70, 20, 0, 1),          // WAVE BASS
            FeluccaFactoryPreset(intArrayOf(2, 0, 96, 0, 0, 0, 2, 110), 0, 60, 80, 40, 0, 0),        // ARP 8BIT
            FeluccaFactoryPreset(intArrayOf(0, 4, 92, 0, 0, 18, 0, 110), 0, 70, 90, 30, 0, 1),       // WAVE LEAD
            FeluccaFactoryPreset(intArrayOf(4, 0, 40, 34, 0, 16, 0, 127), 0, 64, 127, 55, 0, 1),     // STEP LEAD
        ),
        FeluccaEngine.TRIO to listOf(
            FeluccaFactoryPreset(intArrayOf(0, 0, -12, 9, 0, 62, 45, 64), 0, 62, 60, 25, 40, 1),     // FAT BASS
            FeluccaFactoryPreset(intArrayOf(2, 12, 0, 4, 0, 88, 25, 32), 0, 60, 90, 30, 8, 0),       // ARP LEAD
            FeluccaFactoryPreset(intArrayOf(9, 9, 0, 0, 0, 82, 30, 64), 2, 70, 100, 40, 18, 1),      // SYNC LEAD
            FeluccaFactoryPreset(intArrayOf(13, 0, 18, 6, 1, 96, 30, 64), 0, 92, 0, 80, 0, 0),       // RING BELL
            FeluccaFactoryPreset(intArrayOf(1, 0, 12, 7, 1, 62, 95, 40), 70, 90, 110, 85, 30, 0),    // CHIP CHOIR
        ),
        FeluccaEngine.WHEEL to listOf(
            FeluccaFactoryPreset(intArrayOf(15, 0, 0, 0, 0, 30, 20, 1), 0, 64, 127, 45, 0, 0),       // FULL ORGAN
            FeluccaFactoryPreset(intArrayOf(4, 0, 0, 0, 2, 50, 8, 1), 0, 64, 127, 40, 0, 0),         // JAZZ PERC
            FeluccaFactoryPreset(intArrayOf(6, 0, 0, 0, 1, 60, 40, 2), 0, 64, 127, 45, 0, 0),        // GOSPEL
            FeluccaFactoryPreset(intArrayOf(1, 0, -2, 0, 0, 10, 0, 1), 0, 64, 127, 55, 0, 0),        // SOFT FLUTE
            FeluccaFactoryPreset(intArrayOf(7, 0, 0, 0, 0, 70, 100, 2), 0, 64, 127, 40, 0, 0),       // ROCK DRIVE
        ),
        FeluccaEngine.NOISE to listOf(
            FeluccaFactoryPreset(intArrayOf(0, 64, 70, 100, 127, 0, 70, 0), 90, 90, 110, 90, 0, 0),  // WIND
            FeluccaFactoryPreset(intArrayOf(1, 30, 88, 80, 64, 105, 40, 0), 10, 90, 127, 70, 0, 0),  // RAIN
            FeluccaFactoryPreset(intArrayOf(2, 0, 127, 0, 127, 112, 0, 84), 0, 80, 0, 50, 0, 0),     // ARCADE
            FeluccaFactoryPreset(intArrayOf(3, 0, 100, 40, 100, 32, 0, 0), 0, 75, 40, 60, 10, 0),    // METAL
        ),
        FeluccaEngine.PHASE to listOf(
            FeluccaFactoryPreset(intArrayOf(0, 0, 30, 90, 0, 0, 0, 0), 8, 70, 90, 40, 0, 0),         // BRASS
            FeluccaFactoryPreset(intArrayOf(3, 0, 40, 0, 0, 0, 0, 0), 0, 127, 127, 30, 0, 0),        // ORGAN
            FeluccaFactoryPreset(intArrayOf(0, 4, 50, 40, 12, 0, 0, 0), 40, 90, 100, 70, 0, 0),      // STRING
            FeluccaFactoryPreset(intArrayOf(5, 0, 60, 60, 0, 0, 0, 0), 0, 70, 30, 60, 0, 0),         // RESO
            FeluccaFactoryPreset(intArrayOf(6, 0, 80, 50, 0, 0, 0, 0), 0, 95, 0, 90, 0, 0),          // BELL
            FeluccaFactoryPreset(intArrayOf(4, 7, 70, 40, 7, 0, 0, 0), 10, 80, 80, 60, 0, 0),        // WIRE
        ),
    )

/**
 * Returns the factory preset raw integer value for [param], or `null` if [presetIndex] is out of range.
 */
fun feluccaPresetRawValue(
    engine: FeluccaEngine,
    presetIndex: Int,
    param: FeluccaParam,
): Int? = FACTORY_PRESETS[engine]?.getOrNull(presetIndex)?.rawValue(param)
