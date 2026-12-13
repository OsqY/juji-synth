package com.jujidaw.ui.main

import com.jujidaw.model.TICKS_PER_STEP
import java.util.Locale
import kotlin.math.roundToInt

const val STUDIO_MIN_BPM = 30f
const val STUDIO_MAX_BPM = 300f
const val STUDIO_DEFAULT_BPM = 120f
private const val UNIFIED_TOP_BAR_MIN_WIDTH_DP = 640

enum class StudioWorkspace(
    val label: String,
    val testTagSuffix: String,
) {
    ARRANGE("Arrange", "arrange"),
    CREATE("Create", "create"),
    MIX("Mix", "mix"),
}

enum class CreateSubMode(val label: String) {
    PERFORM("Perform"),
    SHAPE("Shape"),
    SEQUENCE("Sequence"),
    BOXES("Boxes"),
}

enum class PerformMode(val label: String) {
    PADS("Pads"),
    KEYS("Keys"),
}

enum class UtilityDestination(val label: String) {
    PROJECT("Project"),
    SETTINGS("Settings"),
    HELP("Help"),
}

/**
 * Formats 0-based transport bar/beat/tick coordinates into a zero-padded tabular readout
 * (`001.1.1`). Negative inputs or a non-positive [ticksPerStep] clamp safely to `001.1.1`.
 */
fun formatTransportPosition(
    bar: Int,
    beat: Int,
    tick: Long,
    ticksPerStep: Int = TICKS_PER_STEP,
): String {
    val safeBar = bar.coerceIn(0, Int.MAX_VALUE - 1) + 1
    val safeBeat = beat.coerceIn(0, Int.MAX_VALUE - 1) + 1
    val safeStep =
        if (ticksPerStep > 0 && tick > 0L) {
            (tick / ticksPerStep.toLong()).coerceAtMost(Int.MAX_VALUE.toLong() - 1L).toInt() + 1
        } else {
            1
        }
    return String.format(Locale.US, "%03d.%d.%d", safeBar, safeBeat, safeStep)
}

/**
 * Clamps [bpm] to `30..300` and replaces non-finite inputs with [STUDIO_DEFAULT_BPM].
 */
fun clampStudioBpm(bpm: Float): Float =
    if (bpm.isFinite()) bpm.coerceIn(STUDIO_MIN_BPM, STUDIO_MAX_BPM) else STUDIO_DEFAULT_BPM

/**
 * Formats a studio tempo value into a whole-number tabular string (e.g. `"128"`).
 */
fun formatStudioBpm(bpm: Float): String = clampStudioBpm(bpm).roundToInt().toString()

/**
 * Returns `true` when the viewport is wide enough in landscape to merge the 3-workspace
 * switcher and transport strip into a single 48dp top studio bar without clipping.
 */
fun useUnifiedTopBar(
    screenWidthDp: Int,
    isLandscape: Boolean,
): Boolean = isLandscape && screenWidthDp >= UNIFIED_TOP_BAR_MIN_WIDTH_DP

const val COMPACT_TRANSPORT_MAX_WIDTH_DP = 440
const val STUDIO_TRACK_COUNT = 16

fun useCompactTransportLayout(screenWidthDp: Int): Boolean =
    screenWidthDp <= COMPACT_TRANSPORT_MAX_WIDTH_DP

fun stepActiveTrack(
    currentTrack: Int,
    delta: Int,
    trackCount: Int = STUDIO_TRACK_COUNT,
): Int {
    if (trackCount <= 0) return 0
    return (currentTrack + delta).coerceIn(0, trackCount - 1)
}

fun swipeDeltaToTrackStep(
    dragAmountPx: Float,
    thresholdPx: Float,
): Int {
    if (thresholdPx <= 0f) return 0
    return when {
        dragAmountPx <= -thresholdPx -> 1
        dragAmountPx >= thresholdPx -> -1
        else -> 0
    }
}
