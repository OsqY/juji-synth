package com.jujidaw.ui.sequencer

import com.jujidaw.model.PianoRollNote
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

    @Test
    fun pianoRollNoteFromYClampsBoundsAndHandlesInvalidHeight() {
        assertEquals(84, pianoRollNoteFromY(touchY = 0f, cellHeightPx = 14f, minNote = 36, maxNote = 84))
        assertEquals(83, pianoRollNoteFromY(touchY = 14f, cellHeightPx = 14f, minNote = 36, maxNote = 84))
        assertEquals(84, pianoRollNoteFromY(touchY = -100f, cellHeightPx = 14f, minNote = 36, maxNote = 84))
        assertEquals(36, pianoRollNoteFromY(touchY = 5000f, cellHeightPx = 14f, minNote = 36, maxNote = 84))
        assertEquals(84, pianoRollNoteFromY(touchY = 100f, cellHeightPx = 0f, minNote = 36, maxNote = 84))
        assertEquals(84, pianoRollNoteFromY(touchY = Float.NaN, cellHeightPx = 14f, minNote = 36, maxNote = 84))
    }

    @Test
    fun findPianoRollNoteHitIndexSupportsHalfStepAndExclusiveRightEdge() {
        val notes =
            listOf(
                PianoRollNote(note = 60, startStep = 1.5f, duration = 0.5f, velocity = 100),
                PianoRollNote(note = 64, startStep = 2.0f, duration = 1.0f, velocity = 100),
            )
        // Fractional hit inside half-step note (integer floor 1.0 would have missed)
        assertEquals(0, findPianoRollNoteHitIndex(notes, touchCol = 1.75f, midiNote = 60))
        // Exclusive right-edge boundary
        assertEquals(-1, findPianoRollNoteHitIndex(notes, touchCol = 2.0f, midiNote = 60))
        // Wrong pitch miss
        assertEquals(-1, findPianoRollNoteHitIndex(notes, touchCol = 2.5f, midiNote = 60))
        // Exact hit on second note
        assertEquals(1, findPianoRollNoteHitIndex(notes, touchCol = 2.5f, midiNote = 64))
        // Non-finite touchCol safely misses
        assertEquals(-1, findPianoRollNoteHitIndex(notes, touchCol = Float.NaN, midiNote = 60))
    }
}
