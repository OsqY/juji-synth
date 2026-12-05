package com.jujidaw.ui.sequencer

import com.jujidaw.model.NoteEvent
import com.jujidaw.model.Pattern
import com.jujidaw.model.PianoRollNote
import com.jujidaw.model.TICKS_PER_STEP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SequencerPatternConversionTest {
    @Test
    fun canonicalPatternPreservesUpTo64StepsAndMelodicFlag() {
        val seq =
            SequencerPattern(
                id = 2,
                name = "Lead 64",
                trackIndex = 4,
                lengthSteps = 16,
                pianoRollNotes =
                    listOf(
                        PianoRollNote(note = 60, startStep = 2f, duration = 2f, velocity = 100),
                        PianoRollNote(note = 67, startStep = 40f, duration = 4f, velocity = 110),
                    ),
            )

        val canonical = seq.toCanonicalPattern()
        assertEquals(48, canonical.lengthSteps)
        assertEquals(48L * TICKS_PER_STEP, canonical.lengthTicks)
        assertEquals(4, canonical.trackIndex)
        assertEquals(2, canonical.notes.size)
        assertTrue(canonical.notes.all { it.isMelodic && it.padIndex == -1 })
    }

    @Test
    fun toSequencerPatternIsolatesMelodicNotesFromDrumStepGrid() {
        val canonical =
            Pattern(
                id = 1,
                trackIndex = 2,
                lengthSteps = 32,
                notes =
                    listOf(
                        NoteEvent(note = 60, velocity = 0.9f, startTick = 0L, durationTicks = 120L, trackIndex = 0, padIndex = 0, isMelodic = false),
                        NoteEvent(note = 72, velocity = 0.8f, startTick = 0L, durationTicks = 240L, trackIndex = 2, padIndex = -1, isMelodic = true),
                    ),
            )

        val hydrated = canonical.toSequencerPattern()
        assertEquals(2, hydrated.trackIndex)
        assertEquals(32, hydrated.lengthSteps)
        // Step grid row 0 has the drum hit; melodic note at tick 0 goes only to pianoRollNotes.
        assertTrue(hydrated.tracks[0].steps[0].active)
        assertFalse(hydrated.tracks[2].steps[0].active)
        assertEquals(1, hydrated.pianoRollNotes.size)
        assertEquals(72, hydrated.pianoRollNotes.single().note)
    }

    @Test
    fun roundTripPreservesMultiBarAndBankBPadHitsBeyondSixteenSteps() {
        val canonical =
            Pattern(
                id = 0,
                lengthSteps = 32,
                lengthTicks = 32L * TICKS_PER_STEP,
                notes =
                    listOf(
                        NoteEvent(note = 60, velocity = 1f, startTick = 0L, durationTicks = 120L, trackIndex = 0, padIndex = 0, isMelodic = false),
                        // Bank B pad 16 collides on trackIndex = 0
                        NoteEvent(note = 60, velocity = 0.8f, startTick = 120L, durationTicks = 120L, trackIndex = 0, padIndex = 16, isMelodic = false),
                        // Bar 2 hit at step 16
                        NoteEvent(note = 60, velocity = 0.9f, startTick = 16L * TICKS_PER_STEP, durationTicks = 120L, trackIndex = 0, padIndex = 0, isMelodic = false),
                    ),
            )

        val roundTripped = canonical.toSequencerPattern().toCanonicalPattern()
        assertEquals(32, roundTripped.lengthSteps)
        assertEquals(3, roundTripped.notes.size)
        assertTrue(roundTripped.notes.any { it.padIndex == 16 && it.startTick == 120L })
        assertTrue(roundTripped.notes.any { it.padIndex == 0 && it.startTick == 16L * TICKS_PER_STEP })
    }

    @Test
    fun pureStepPatternRoutesToPadsTrackOneWhileMelodicKeepsExplicitTrack() {
        val tracks = List(16) { StepTrack(padIndex = it) }.toMutableList()
        val steps0 = tracks[0].steps.toMutableList()
        steps0[0] = StepCell(active = true, velocity = 100)
        tracks[0] = tracks[0].copy(steps = steps0)

        val drumPattern = SequencerPattern(id = 0, tracks = tracks, trackIndex = 0)
        val drumCanonical = drumPattern.toCanonicalPattern()
        assertEquals(1, drumCanonical.trackIndex)
        assertEquals(100f / 127f, drumCanonical.notes.single().velocity, 1e-5f)

        val synthPattern =
            SequencerPattern(
                id = 1,
                trackIndex = 0,
                pianoRollNotes = listOf(PianoRollNote(note = 60, startStep = 0f, duration = 1f)),
            )
        assertEquals(0, synthPattern.toCanonicalPattern().trackIndex)
    }
}
