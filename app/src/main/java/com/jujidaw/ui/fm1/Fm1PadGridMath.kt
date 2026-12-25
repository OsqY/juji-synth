package com.jujidaw.ui.fm1

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig

/** Pure descriptor for a single playable pad or loop-segment slot in the FM-1 MPC pad grid. */
data class Fm1PadSlotSpec(
    val padNumber: Int,
    val keyIndex: Int,
    val label: String,
    val sublabel: String,
)

/** Filter options shown in the Boxes FM-1 Hardware Rack Picker dialog. */
enum class Fm1PickerFilter(val label: String) {
    ALL("ALL"),
    ACTIVE("ACTIVE"),
    GROOVE("GROOVE"),
    DRUMS("DRUMS"),
    SYNTH("SYNTH"),
    AMBIENT("AMBIENT"),
}

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private val WHITE_KEY_INDICES: IntArray =
    intArrayOf(0, 2, 4, 6, 7, 9, 11, 12, 14, 16, 18, 19, 21, 23, 24, 26)

private val BLACK_KEY_INDICES: IntArray =
    intArrayOf(1, 3, 5, 8, 10, 13, 15, 17, 20, 22, 25)

private fun noteLabelForKeyIndex(keyIndex: Int): String {
    val midiNote = 53 + keyIndex // F3 = 53, G5 = 79
    val name = NOTE_NAMES[midiNote % 12]
    val octave = (midiNote / 12) - 1
    return "$name$octave"
}

/**
 * Build a 4×4 MPC pad grid ordered bottom-left-to-top-right:
 * - Row 0 (top):    Pads 13, 14, 15, 16
 * - Row 1:          Pads  9, 10, 11, 12
 * - Row 2:          Pads  5,  6,  7,  8
 * - Row 3 (bottom): Pads  1,  2,  3,  4
 *
 * When [useWhiteKeys] is true (e.g. ZP-12), pads 1..16 map to the 16 white keys (`A1..A8`, `B1..B8`).
 * Otherwise Bank A (`bankIndex == 0`) maps chromatic keys `0..15` (`F3..G#4`) and Bank B maps `11..26` (`E4..G5`).
 */
fun buildFm1MpcPadRows(
    useWhiteKeys: Boolean,
    bankIndex: Int,
): List<List<Fm1PadSlotSpec>> {
    val slots =
        (0 until 16).map { i ->
            val padNumber = i + 1
            val keyIndex =
                if (useWhiteKeys) {
                    WHITE_KEY_INDICES[i]
                } else if (bankIndex == 0) {
                    i
                } else {
                    11 + i
                }
            val label =
                if (useWhiteKeys) {
                    if (i < 8) "A${i + 1}" else "B${i - 7}"
                } else {
                    "P$padNumber"
                }
            Fm1PadSlotSpec(
                padNumber = padNumber,
                keyIndex = keyIndex,
                label = label,
                sublabel = noteLabelForKeyIndex(keyIndex),
            )
        }
    return listOf(
        slots.subList(12, 16),
        slots.subList(8, 12),
        slots.subList(4, 8),
        slots.subList(0, 4),
    )
}

/** Build the 11 black-key loop-segment triggers (`L1..L11`) used alongside ZP-12's white-key pad grid. */
fun buildFm1BlackKeyLoops(): List<Fm1PadSlotSpec> =
    BLACK_KEY_INDICES.mapIndexed { idx, keyIndex ->
        Fm1PadSlotSpec(
            padNumber = idx + 1,
            keyIndex = keyIndex,
            label = "L${idx + 1}",
            sublabel = noteLabelForKeyIndex(keyIndex),
        )
    }

/** Pure filter helper for the Boxes FM-1 Hardware Rack Picker. */
fun <T> filterFm1Modules(
    modules: List<Pair<T, Fm1DeviceConfig>>,
    filter: Fm1PickerFilter,
    boundModuleIds: Set<String>,
    playingMap: Map<String, Boolean>,
): List<Pair<T, Fm1DeviceConfig>> =
    when (filter) {
        Fm1PickerFilter.ALL -> modules
        Fm1PickerFilter.ACTIVE ->
            modules.filter { (_, cfg) ->
                cfg.moduleId in boundModuleIds || playingMap[cfg.moduleId] == true
            }
        Fm1PickerFilter.GROOVE -> modules.filter { (_, cfg) -> cfg.category == Fm1Category.GROOVE }
        Fm1PickerFilter.DRUMS -> modules.filter { (_, cfg) -> cfg.category == Fm1Category.DRUMS }
        Fm1PickerFilter.SYNTH -> modules.filter { (_, cfg) -> cfg.category == Fm1Category.SYNTH }
        Fm1PickerFilter.AMBIENT -> modules.filter { (_, cfg) -> cfg.category == Fm1Category.AMBIENT }
    }
