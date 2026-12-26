package com.jujidaw.ui.sequencer

import com.jujidaw.model.PianoRollNote
import kotlin.math.roundToInt

/**
 * Maps a piano-roll vertical touch coordinate into a MIDI note clamped to `[minNote, maxNote]`.
 */
internal fun pianoRollNoteFromY(
    touchY: Float,
    cellHeightPx: Float,
    minNote: Int,
    maxNote: Int,
): Int {
    val safeMin = minOf(minNote, maxNote)
    val safeMax = maxOf(minNote, maxNote)
    if (!touchY.isFinite() || !cellHeightPx.isFinite() || cellHeightPx <= 0f) {
        return safeMax
    }
    val row = (touchY / cellHeightPx).toInt()
    return (safeMax - row).coerceIn(safeMin, safeMax)
}

/**
 * Finds the index of the piano-roll note hit by a fractional column coordinate `[startStep, startStep + duration)`.
 */
internal fun findPianoRollNoteHitIndex(
    notes: List<PianoRollNote>,
    touchCol: Float,
    midiNote: Int,
): Int {
    if (!touchCol.isFinite()) return -1
    return notes.indexOfFirst { n ->
        n.note == midiNote &&
            touchCol >= n.startStep &&
            touchCol < n.startStep + n.duration
    }
}

/**
 * Computes snapped piano-roll `(startStep, midiNote)` during a note move drag.
 */
fun computePianoRollMove(
    startStep: Float,
    startNote: Int,
    deltaX: Float,
    deltaY: Float,
    cellWidthPx: Float,
    cellHeightPx: Float,
    numSteps: Int,
    minNote: Int,
    maxNote: Int,
    stepSnap: Float = 0.5f,
): Pair<Float, Int> {
    val safeSnap = if (stepSnap.isFinite() && stepSnap > 0f) stepSnap else 0.5f
    val maxStep = (numSteps - safeSnap).coerceAtLeast(0f)
    val safeStartStep = if (startStep.isFinite()) startStep.coerceIn(0f, maxStep) else 0f
    val safeMin = minOf(minNote, maxNote)
    val safeMax = maxOf(minNote, maxNote)
    val safeStartNote = startNote.coerceIn(safeMin, safeMax)
    val nextStep =
        if (deltaX.isFinite() && cellWidthPx.isFinite() && cellWidthPx > 0f) {
            val rawStep =
                (safeStartStep.toDouble() + (deltaX.toDouble() / cellWidthPx.toDouble()))
                    .coerceIn(0.0, maxStep.toDouble())
            ((rawStep / safeSnap.toDouble()).roundToInt() * safeSnap).coerceIn(0f, maxStep)
        } else {
            safeStartStep
        }
    val nextNote =
        if (deltaY.isFinite() && cellHeightPx.isFinite() && cellHeightPx > 0f) {
            val span = (safeMax - safeMin).toDouble()
            val deltaRows =
                (-(deltaY.toDouble() / cellHeightPx.toDouble()))
                    .coerceIn(-span, span)
                    .roundToInt()
            (safeStartNote + deltaRows).coerceIn(safeMin, safeMax)
        } else {
            safeStartNote
        }
    return nextStep to nextNote
}

/**
 * Computes snapped piano-roll note duration during a right-edge resize drag.
 */
fun computePianoRollResize(
    origDuration: Float,
    deltaX: Float,
    cellWidthPx: Float,
    maxDuration: Float,
    stepSnap: Float = 0.5f,
): Float {
    val safeSnap = if (stepSnap.isFinite() && stepSnap > 0f) stepSnap else 0.5f
    val safeMax = if (maxDuration.isFinite() && maxDuration >= safeSnap) maxDuration else safeSnap
    val safeOrig = if (origDuration.isFinite()) origDuration.coerceIn(safeSnap, safeMax) else safeSnap
    if (!deltaX.isFinite() || !cellWidthPx.isFinite() || cellWidthPx <= 0f) {
        return safeOrig
    }
    val rawDur =
        (safeOrig.toDouble() + (deltaX.toDouble() / cellWidthPx.toDouble()))
            .coerceIn(safeSnap.toDouble(), safeMax.toDouble())
    val snapped = (rawDur / safeSnap.toDouble()).roundToInt() * safeSnap
    return snapped.coerceIn(safeSnap, safeMax)
}
