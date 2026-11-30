package com.jujidaw.audio.felucca

import kotlinx.serialization.Serializable
import kotlin.math.floor

/**
 * Six MIT-licensed synthesis engines from hugelton/Felucca-Engines.
 * `nativeId` matches `FE_ENGINE_*` in `felucca_bank.h`.
 */
@Serializable
enum class FeluccaEngine(val nativeId: Int, val displayName: String) {
    ANALOG(0, "ANALOG"),
    LOFI(1, "LOFI"),
    TRIO(2, "TRIO"),
    WHEEL(3, "WHEEL"),
    NOISE(4, "NOISE"),
    PHASE(5, "PHASE"),
    ;

    companion object {
        fun fromNativeId(id: Int): FeluccaEngine? = entries.firstOrNull { it.nativeId == id }
    }
}

/**
 * Per-part parameters exposed by `felucca_bank.h` (`FE_P_*`).
 */
enum class FeluccaParam(val nativeId: Int) {
    ATK(0),
    DEC(1),
    SUS(2),
    REL(3),
    FENV(4),
    FTYPE(5),
    MONO(6),
    E0(7),
    E1(8),
    E2(9),
    E3(10),
    E4(11),
    E5(12),
    E6(13),
    E7(14),
    ;

    companion object {
        fun fromNativeId(id: Int): FeluccaParam? = entries.firstOrNull { it.nativeId == id }
    }
}

/**
 * Display format matching `FE_FMT_*` in `felucca_bank.h`.
 */
enum class FeluccaParamFormat(val nativeId: Int) {
    INT(0),
    PCT(1),
    BIPCT(2),
    TIME(3),
    LFOHZ(4),
    CUTOFF(5),
    DB(6),
    SEMI(7),
    ENUM(8),
    BPM(9),
    NOTE(10),
    ONOFF(11),
    OCT(12),
    STEPS(13),
    ;

    companion object {
        fun fromNativeId(id: Int): FeluccaParamFormat =
            entries.firstOrNull { it.nativeId == id } ?: INT
    }
}

data class FeluccaParamDescriptor(
    val param: FeluccaParam,
    val label: String,
    val format: FeluccaParamFormat,
    val min: Int,
    val max: Int,
    val defaultValue: Int,
    val unit: String?,
    val enumNames: List<String>,
)

data class FeluccaPresetDescriptor(
    val index: Int,
    val name: String,
    val fxSends: List<Int>,
)

data class FeluccaEngineDescriptor(
    val engine: FeluccaEngine,
    val name: String,
    val pageTitles: List<String>,
    val homeKnobs: List<FeluccaParam>,
    val params: List<FeluccaParamDescriptor>,
    val presets: List<FeluccaPresetDescriptor>,
)

fun normalizeParamValue(raw: Int, min: Int, max: Int): Float {
    if (max <= min) return 0f
    val clamped = raw.coerceIn(min, max)
    return ((clamped - min).toFloat() / (max - min).toFloat()).coerceIn(0f, 1f)
}

fun denormalizeParamValue(normalized: Float, min: Int, max: Int): Int {
    if (max <= min || !normalized.isFinite()) return min
    val clamped = normalized.coerceIn(0f, 1f)
    val span = (max - min).toFloat()
    val offset = floor(clamped * span + 0.5f).toInt()
    return (min + offset).coerceIn(min, max)
}
