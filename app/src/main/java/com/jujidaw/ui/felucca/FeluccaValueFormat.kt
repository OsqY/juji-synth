package com.jujidaw.ui.felucca

import com.jujidaw.audio.felucca.FeluccaParamDescriptor
import com.jujidaw.audio.felucca.FeluccaParamFormat
import com.jujidaw.audio.felucca.denormalizeParamValue
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/** Matches `H_TIME_MS[0..127]` in `felucca_bank.c` (`round(10^(v*4/127))` ms, 1 ms..10 s). */
private val ENV_TIME_MS: IntArray =
    IntArray(128) { v -> 10.0.pow(v * 4.0 / 127.0).roundToInt().coerceIn(1, 10_000) }

/** Matches MIT `DRW_REG[16]` in `third_party/felucca-engines/src/eng_wheel.c`. */
private val WHEEL_REGISTRATIONS: List<String> =
    listOf(
        "008000000", // FLUTE
        "008400000", // MELLO
        "800800000", // HOLLW
        "838000000", // SMOOT
        "888000000", // 3BAR
        "888800000", // BLUES
        "888600006", // GOSPL
        "888000888", // ROCK
        "800000888", // TOPS
        "008080800", // CLARI
        "008765432", // REED
        "006876540", // STRNG
        "004432000", // CHAPL
        "008888000", // BRITE
        "858000000", // BASS
        "888888888", // FULL
    )

val WHEEL_DRAWBAR_LABELS: List<String> =
    listOf("16'", "5⅓'", "8'", "4'", "2⅔'", "2'", "1⅗'", "1⅓'", "1'")

val LOFI_WRAM_NAMES: List<String> =
    listOf(
        "SQ50", "SQ25", "SQ12", "SINE", "TRI", "SAW", "SAW2", "BAS1",
        "BAS2", "ORGN", "HOLW", "VOXA", "VOXO", "VOXE", "BUZZ", "STAIR",
    )

/** Matches `N_DCY[32]` in `eng_lofi.c` when `CHIP == STEP` (`CRSH / 4`). */
val LOFI_DCY_NAMES: List<String> =
    listOf(
        "CONST", "D0", "D1", "D2", "D3", "D4", "D5", "D6", "D7", "D8", "D9", "D10",
        "D11", "D12", "D13", "D14", "D15", "L1", "L2", "L3", "L4", "L5", "L6", "L7",
        "L8", "L9", "L10", "L11", "L12", "L13", "L14", "L15",
    )

/** Matches `N_NOISE_LONG[8]` and `N_NOISE_META[8]` in `eng_noise.c` (`DENS / 16`). */
val NOISE_LONG_NAMES: List<String> = listOf("L23", "L20", "L17", "L15", "L13", "L11", "L9", "L7")
val NOISE_META_NAMES: List<String> = listOf("127", "127B", "93", "63", "63B", "31", "15", "7")

/** Matches MIT `WRAM[16][16]` in `third_party/felucca-engines/src/eng_lofi.c`. */
private val LOFI_WRAM_BYTES: Array<IntArray> =
    arrayOf(
        intArrayOf(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00),
        intArrayOf(0xFF, 0xFF, 0xFF, 0xFF, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00),
        intArrayOf(0xFF, 0xFF, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00),
        intArrayOf(0x89, 0xAC, 0xDE, 0xEF, 0xFF, 0xEE, 0xDC, 0xA9, 0x86, 0x53, 0x21, 0x10, 0x00, 0x11, 0x23, 0x56),
        intArrayOf(0x01, 0x23, 0x45, 0x67, 0x89, 0xAB, 0xCD, 0xEF, 0xFE, 0xDC, 0xBA, 0x98, 0x76, 0x54, 0x32, 0x10),
        intArrayOf(0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88, 0x99, 0xAA, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF),
        intArrayOf(0x01, 0x12, 0x33, 0x45, 0x56, 0x77, 0x89, 0x9A, 0x56, 0x67, 0x88, 0x9A, 0xAB, 0xCC, 0xDE, 0xEF),
        intArrayOf(0xEE, 0xEF, 0xFF, 0xFF, 0xFF, 0xEE, 0xED, 0xDC, 0x11, 0x10, 0x00, 0x00, 0x00, 0x11, 0x12, 0x23),
        intArrayOf(0xCE, 0xFF, 0xED, 0xBA, 0x9A, 0xBD, 0xEF, 0xFE, 0xC9, 0x64, 0x21, 0x00, 0x00, 0x01, 0x24, 0x69),
        intArrayOf(0x8B, 0xEF, 0xED, 0xBA, 0x9A, 0xAA, 0x98, 0x77, 0x88, 0x87, 0x65, 0x55, 0x65, 0x42, 0x10, 0x14),
        intArrayOf(0x8D, 0xFE, 0xDD, 0xDD, 0xCD, 0xDD, 0xDE, 0xFD, 0x82, 0x01, 0x22, 0x22, 0x32, 0x22, 0x21, 0x02),
        intArrayOf(0x8F, 0xFC, 0xA7, 0x67, 0x89, 0x88, 0x88, 0x87, 0x88, 0x77, 0x77, 0x76, 0x78, 0x98, 0x53, 0x00),
        intArrayOf(0x8F, 0xEE, 0xFD, 0xDB, 0x98, 0x66, 0x66, 0x77, 0x88, 0x89, 0x99, 0x97, 0x64, 0x22, 0x01, 0x10),
        intArrayOf(0x7F, 0x96, 0xCF, 0xBB, 0xCC, 0xBB, 0xAA, 0x98, 0x77, 0x65, 0x54, 0x43, 0x34, 0x40, 0x39, 0x60),
        intArrayOf(0xF3, 0x00, 0x12, 0x22, 0x11, 0x22, 0x22, 0x22, 0x22, 0x22, 0x22, 0x22, 0x22, 0x22, 0x22, 0x22),
        intArrayOf(0xFF, 0xFF, 0xFF, 0xFF, 0xAA, 0xAA, 0xAA, 0xAA, 0x55, 0x55, 0x55, 0x55, 0x00, 0x00, 0x00, 0x00),
    )

/** Formats a normalized `0f..1f` parameter value for tabular mono display. */
fun formatFeluccaParamValue(
    descriptor: FeluccaParamDescriptor,
    normalized: Float,
): String {
    val safeNorm = if (normalized.isFinite()) normalized.coerceIn(0f, 1f) else 0f
    val raw = denormalizeParamValue(safeNorm, descriptor.min, descriptor.max)
    return when (descriptor.format) {
        FeluccaParamFormat.PCT -> {
            val span = (descriptor.max - descriptor.min).coerceAtLeast(1)
            val pct = ((raw - descriptor.min) * 100f / span).roundToInt().coerceIn(0, 100)
            "$pct%"
        }
        FeluccaParamFormat.BIPCT -> {
            val pct =
                if (descriptor.min < 0 && descriptor.max > 0) {
                    val denom = if (raw < 0) -descriptor.min else descriptor.max
                    ((raw * 100f) / denom.coerceAtLeast(1)).roundToInt().coerceIn(-100, 100)
                } else {
                    (safeNorm * 200f - 100f).roundToInt().coerceIn(-100, 100)
                }
            if (pct > 0) "+$pct%" else "$pct%"
        }
        FeluccaParamFormat.TIME -> {
            val ms = ENV_TIME_MS[raw.coerceIn(0, 127)]
            if (ms < 1000) "${ms}ms" else String.format(Locale.US, "%.1fs", ms / 1000f)
        }
        FeluccaParamFormat.CUTOFF -> {
            val hz = 30.0 * (16000.0 / 30.0).pow(raw.coerceIn(0, 127) / 127.0)
            if (hz < 1000.0) {
                "${hz.roundToInt()}Hz"
            } else {
                String.format(Locale.US, "%.1fkHz", hz / 1000.0)
            }
        }
        FeluccaParamFormat.SEMI -> {
            if (raw > 0) "+${raw}st" else "${raw}st"
        }
        FeluccaParamFormat.ENUM -> {
            val idx = raw - descriptor.min
            descriptor.enumNames.getOrNull(idx) ?: raw.toString()
        }
        FeluccaParamFormat.ONOFF -> if (raw > 0) "ON" else "OFF"
        FeluccaParamFormat.DB -> if (raw > 0) "+${raw}dB" else "${raw}dB"
        FeluccaParamFormat.OCT -> if (raw > 0) "+${raw}oct" else "${raw}oct"
        else -> {
            val prefix = if (descriptor.min < 0 && raw > 0) "+" else ""
            val suffix = descriptor.unit.orEmpty()
            "$prefix$raw$suffix"
        }
    }
}

/**
 * Computes the 9 drawbar levels (`0..8`) for WHEEL given registration (`0..15`),
 * `SUB`/`BODY`/`TOP` offsets (`-8..8`), and `PERC` mode (`0` = off, `1..6` mutes the 1' bar).
 */
fun computeWheelDrawbarLevels(
    regIndex: Int,
    subOffset: Int,
    bodyOffset: Int,
    topOffset: Int,
    percMode: Int,
): List<Int> {
    val reg = WHEEL_REGISTRATIONS[regIndex.coerceIn(0, WHEEL_REGISTRATIONS.lastIndex)]
    return List(9) { bar ->
        if (percMode > 0 && bar == 8) {
            0
        } else {
            val base = reg[bar] - '0'
            val offset = when {
                bar < 2 -> subOffset
                bar < 4 -> bodyOffset
                else -> topOffset
            }
            (base + offset).coerceIn(0, 8)
        }
    }
}

/** Decodes one of LOFI's 16 wave-RAM tables (`0..15`) into 32 normalized `0f..1f` samples. */
fun decodeLofiWaveRam(tableIndex: Int): List<Float> {
    val bytes = LOFI_WRAM_BYTES[tableIndex.coerceIn(0, LOFI_WRAM_BYTES.lastIndex)]
    val out = ArrayList<Float>(32)
    for (byte in bytes) {
        val hi = (byte ushr 4) and 0xF
        val lo = byte and 0xF
        out.add(hi / 15f)
        out.add(lo / 15f)
    }
    return out
}
