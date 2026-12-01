package com.jujidaw.ui.components

import kotlin.math.round

/** Canonical mixer fader floor in decibels (matches MixerViewModel and MidiRouter). */
const val SOOT_FADER_MIN_DB = -60f

/** Canonical mixer fader ceiling in decibels (matches MixerViewModel and MidiRouter). */
const val SOOT_FADER_MAX_DB = 12f

private const val DIAL_FINE_SCALE = 0.25f
private const val PAD_MIN_VELOCITY = 0.05f
private const val PAD_DEFAULT_VELOCITY = 0.85f

/**
 * Applies a vertical pointer drag delta to a normalized `[0f..1f]` control value.
 * Dragging upward (`deltaY < 0`) increases the value. Non-finite inputs or a non-positive
 * [dragSpanPx] return a sanitized current value without throwing.
 */
fun applyDialDrag(
    current: Float,
    deltaY: Float,
    dragSpanPx: Float,
    fineMode: Boolean = false,
): Float {
    if (!current.isFinite()) return 0f
    val safeCurrent = current.coerceIn(0f, 1f)
    if (!deltaY.isFinite() || !dragSpanPx.isFinite() || dragSpanPx <= 0f) return safeCurrent
    val scale = if (fineMode) DIAL_FINE_SCALE else 1f
    val delta = (-deltaY / dragSpanPx) * scale
    return (safeCurrent + delta).coerceIn(0f, 1f)
}

/**
 * Applies a horizontal pointer drag delta to a normalized `[0f..1f]` control value.
 * Dragging rightward (`deltaX > 0`) increases the value.
 */
fun applyHorizontalDrag(
    current: Float,
    deltaX: Float,
    dragSpanPx: Float,
    fineMode: Boolean = false,
): Float = applyDialDrag(current = current, deltaY = -deltaX, dragSpanPx = dragSpanPx, fineMode = fineMode)

/**
 * Quantizes a vertical drag delta into discrete [step] increments clamped to `min..max`.
 * Dragging upward (`deltaY < 0`) increases the value.
 */
fun applyScrubberDrag(
    current: Float,
    deltaY: Float,
    min: Float,
    max: Float,
    step: Float,
    pixelsPerStep: Float,
): Float {
    if (!min.isFinite() || !max.isFinite() || max < min) return if (current.isFinite()) current else 0f
    if (!current.isFinite()) return min
    val safeCurrent = current.coerceIn(min, max)
    if (!deltaY.isFinite() || !step.isFinite() || step <= 0f || !pixelsPerStep.isFinite() || pixelsPerStep <= 0f) {
        return safeCurrent
    }
    val stepDelta = round((-deltaY.toDouble()) / pixelsPerStep.toDouble())
    if (stepDelta == 0.0) return safeCurrent
    val minD = min.toDouble()
    val maxD = max.toDouble()
    val stepD = step.toDouble()
    val raw = safeCurrent.toDouble() + (stepDelta * stepD)
    val snappedSteps = round((raw - minD) / stepD)
    val snapped = (minD + snappedSteps * stepD).coerceIn(minD, maxD)
    return snapped.toFloat().coerceIn(min, max)
}

/**
 * Maps a decibel value in `minDb..maxDb` to normalized `0f..1f`.
 * With the default `-60..+12 dB` range, `0 dB` maps to `5/6` (~0.8333f).
 */
fun dbToNormalizedFader(
    db: Float,
    minDb: Float = SOOT_FADER_MIN_DB,
    maxDb: Float = SOOT_FADER_MAX_DB,
): Float {
    if (!db.isFinite() || !minDb.isFinite() || !maxDb.isFinite() || maxDb <= minDb) return 0f
    return ((db - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
}

/**
 * Maps a normalized `0f..1f` fader position back to decibels in `minDb..maxDb`.
 */
fun normalizedFaderToDb(
    normalized: Float,
    minDb: Float = SOOT_FADER_MIN_DB,
    maxDb: Float = SOOT_FADER_MAX_DB,
): Float {
    if (!minDb.isFinite() || !maxDb.isFinite() || maxDb <= minDb) return 0f
    val safeNorm = if (normalized.isFinite()) normalized.coerceIn(0f, 1f) else 0f
    return (minDb + safeNorm * (maxDb - minDb)).coerceIn(minDb, maxDb)
}

/**
 * Clamps a live audio meter peak level into `[0f..1f]`, returning `0f` for non-finite inputs.
 */
fun meterFillFraction(level: Float): Float = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f

/**
 * Maps a tap coordinate along a fader track of [totalLengthPx] (with symmetric [insetPx]
 * end caps) to a normalized `[0f..1f]` value. Inverted for vertical faders so top = `1f`.
 */
fun faderValueFromTap(
    positionPx: Float,
    totalLengthPx: Float,
    insetPx: Float = 0f,
    vertical: Boolean = true,
): Float {
    if (!positionPx.isFinite() || !totalLengthPx.isFinite() || !insetPx.isFinite()) return 0f
    val usableSpan = totalLengthPx - insetPx * 2f
    if (usableSpan <= 0f) return 0f
    val raw = ((positionPx - insetPx) / usableSpan).coerceIn(0f, 1f)
    return if (vertical) 1f - raw else raw
}

/**
 * Maps a vertical hit coordinate on a drum pad to MIDI-style velocity `[0.05f..1f]`.
 * Hitting near the top yields maximum velocity (`1f`); hitting near the bottom yields `0.05f`.
 * Invalid coordinates or non-positive height fall back to `0.85f`.
 */
fun padVelocityFromY(touchY: Float, padHeightPx: Float): Float {
    if (!touchY.isFinite() || !padHeightPx.isFinite() || padHeightPx <= 0f) return PAD_DEFAULT_VELOCITY
    val normalizedFromBottom = 1f - (touchY / padHeightPx).coerceIn(0f, 1f)
    return (PAD_MIN_VELOCITY + normalizedFromBottom * (1f - PAD_MIN_VELOCITY)).coerceIn(PAD_MIN_VELOCITY, 1f)
}
