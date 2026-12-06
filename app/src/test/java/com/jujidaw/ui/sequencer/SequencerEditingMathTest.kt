package com.jujidaw.ui.sequencer

import org.junit.Assert.assertEquals
import org.junit.Test

class SequencerEditingMathTest {
    @Test
    fun computePianoRollMoveSnapsAndClampsStepAndPitch() {
        val (step, note) =
            computePianoRollMove(
                startStep = 2f,
                startNote = 60,
                deltaX = 50f, // +1.0 step at 50px/step
                deltaY = -60f, // +2 semitones up at 30px/row
                cellWidthPx = 50f,
                cellHeightPx = 30f,
                numSteps = 16,
                minNote = 36,
                maxNote = 84,
            )
        assertEquals(3f, step, 0.001f)
        assertEquals(62, note)

        val (clampedStep, clampedNote) =
            computePianoRollMove(
                startStep = 14f,
                startNote = 82,
                deltaX = 500f,
                deltaY = -500f,
                cellWidthPx = 50f,
                cellHeightPx = 30f,
                numSteps = 16,
                minNote = 36,
                maxNote = 84,
            )
        assertEquals(15.5f, clampedStep, 0.001f)
        assertEquals(84, clampedNote)
    }

    @Test
    fun computePianoRollResizeGrowsShrinksAndEnforcesMinimumSnap() {
        val grown =
            computePianoRollResize(
                origDuration = 1f,
                deltaX = 75f, // +1.5 steps at 50px/step
                cellWidthPx = 50f,
                maxDuration = 16f,
            )
        assertEquals(2.5f, grown, 0.001f)

        val shrunkFloor =
            computePianoRollResize(
                origDuration = 1f,
                deltaX = -200f,
                cellWidthPx = 50f,
                maxDuration = 16f,
            )
        assertEquals(0.5f, shrunkFloor, 0.001f)

        val clampedMax =
            computePianoRollResize(
                origDuration = 12f,
                deltaX = 500f,
                cellWidthPx = 50f,
                maxDuration = 14f,
            )
        assertEquals(14f, clampedMax, 0.001f)
    }

    @Test
    fun pianoRollMathHandlesZeroCellSizeAndNaNSafely() {
        val (step, note) =
            computePianoRollMove(
                startStep = 4f,
                startNote = 60,
                deltaX = Float.NaN,
                deltaY = Float.POSITIVE_INFINITY,
                cellWidthPx = 0f,
                cellHeightPx = 0f,
                numSteps = 16,
                minNote = 36,
                maxNote = 84,
            )
        assertEquals(4f, step, 0.001f)
        assertEquals(60, note)

        val dur =
            computePianoRollResize(
                origDuration = 2f,
                deltaX = Float.NaN,
                cellWidthPx = 50f,
                maxDuration = 16f,
            )
        assertEquals(2f, dur, 0.001f)

        val (nanStartStep, extremeNote) =
            computePianoRollMove(
                startStep = Float.NaN,
                startNote = 60,
                deltaX = Float.MAX_VALUE,
                deltaY = -Float.MAX_VALUE,
                cellWidthPx = 1f,
                cellHeightPx = 1f,
                numSteps = 16,
                minNote = 84, // inverted bounds should still clamp safely
                maxNote = 36,
            )
        assertEquals(15.5f, nanStartStep, 0.001f)
        assertEquals(84, extremeNote)

        val nanOrigDur =
            computePianoRollResize(
                origDuration = Float.NaN,
                deltaX = Float.MAX_VALUE,
                cellWidthPx = 1f,
                maxDuration = 16f,
            )
        assertEquals(16f, nanOrigDur, 0.001f)
    }
}
