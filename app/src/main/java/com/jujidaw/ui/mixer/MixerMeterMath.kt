package com.jujidaw.ui.mixer

import kotlin.math.log10

const val MIXER_STEREO_PEAK_FLOATS = 34
const val METER_FLOOR_DB = -60f
const val METER_CLIP_LINEAR_THRESHOLD = 0.99f
const val METER_FALLOFF_DB_PER_SEC = 24f
const val METER_CLIP_HOLD_SEC = 1.2f

fun linearPeakToMeterNormalized(linearPeak: Float): Float {
    if (!linearPeak.isFinite() || linearPeak <= 0f) return 0f
    if (linearPeak >= 1f) return 1f
    val db = 20f * log10(linearPeak)
    return ((db - METER_FLOOR_DB) / -METER_FLOOR_DB).coerceIn(0f, 1f)
}

fun stepMeterBallistic(
    previousNorm: Float,
    incomingNorm: Float,
    dtSeconds: Float,
): Float {
    val safePrev = if (previousNorm.isFinite()) previousNorm.coerceIn(0f, 1f) else 0f
    val safeIncoming = if (incomingNorm.isFinite()) incomingNorm.coerceIn(0f, 1f) else 0f
    if (safeIncoming >= safePrev) return safeIncoming
    val drop = (METER_FALLOFF_DB_PER_SEC / -METER_FLOOR_DB) * dtSeconds.coerceAtLeast(0f)
    val decayed = (safePrev - drop).coerceAtLeast(0f)
    return if (decayed < 0.002f) 0f else decayed
}

fun mixerChannelStripWidthDp(isLandscape: Boolean): Int =
    if (isLandscape) 104 else 88

fun mixerMasterStripWidthDp(isLandscape: Boolean): Int =
    if (isLandscape) 88 else 78

fun visibleChannelStripsCount(
    viewportWidthDp: Int,
    isLandscape: Boolean,
): Float {
    val available = (viewportWidthDp - mixerMasterStripWidthDp(isLandscape) - 9).coerceAtLeast(0)
    return available / (mixerChannelStripWidthDp(isLandscape) + 4f)
}
