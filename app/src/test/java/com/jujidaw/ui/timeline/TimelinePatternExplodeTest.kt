package com.jujidaw.ui.timeline

import com.jujidaw.model.NoteClip
import com.jujidaw.model.NoteEvent
import com.jujidaw.model.PPQ
import com.jujidaw.model.PadClip
import com.jujidaw.model.PadGateMode
import com.jujidaw.model.Pattern
import com.jujidaw.model.PatternClip
import com.jujidaw.model.TICKS_PER_STEP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelinePatternExplodeTest {
    @Test
    fun explodesMixedDrumAndMelodicPatternRespectingLoopCyclesAndContentOffset() {
        val pattern =
            Pattern(
                id = 2,
                name = "Groove",
                lengthSteps = 4,
                lengthTicks = 4L * TICKS_PER_STEP,
                notes =
                    listOf(
                        NoteEvent(note = 60, velocity = 1.0f, startTick = 0L, durationTicks = 120L, padIndex = 0),
                        NoteEvent(note = 60, velocity = 0.8f, startTick = 120L, durationTicks = 120L, padIndex = 2),
                        NoteEvent(note = 64, velocity = 0.7f, startTick = 240L, durationTicks = 240L, padIndex = -1, isMelodic = true),
                    ),
            )
        val clip =
            PatternClip(
                id = "pat-1",
                trackIndex = 3,
                startTick = PPQ.toLong(),
                durationTicks = 4L * TICKS_PER_STEP,
                patternId = 2,
                transpose = 5,
            )

        val exploded = explodePatternClip(clip, pattern, idSeed = 42L)
        assertEquals(3, exploded.size)

        val kick = exploded[0] as PadClip
        val snare = exploded[1] as PadClip
        val lead = exploded[2] as NoteClip

        assertEquals(0, kick.padIndex)
        assertEquals(3, kick.trackIndex) // first drum lane anchored on clip.trackIndex
        assertEquals(PadGateMode.TIMELINE_GATE, kick.gateMode)

        assertEquals(2, snare.padIndex)
        assertEquals(4, snare.trackIndex) // distinct pad placed on next lane

        assertEquals(3, lead.trackIndex)
        assertEquals(69, lead.midiNote) // 64 + 5 transpose
        assertEquals(240L, lead.durationTicks)
        assertEquals(PPQ + 240L, lead.startTick)
    }

    @Test
    fun explodesMultiCycleLoopWithTruncatedFinalDuration() {
        val pattern =
            Pattern(
                id = 0,
                lengthSteps = 4,
                lengthTicks = 480L,
                notes = listOf(NoteEvent(note = 60, velocity = 1f, startTick = 0L, durationTicks = 240L, padIndex = -1, isMelodic = true)),
            )
        val clip =
            PatternClip(
                id = "pat-loop",
                trackIndex = 1,
                startTick = 0L,
                durationTicks = 600L, // 1 full 480-tick cycle + 120 ticks into cycle 2
                patternId = 0,
            )

        val exploded = explodePatternClip(clip, pattern, idSeed = 99L)
        assertEquals(2, exploded.size)
        val first = exploded[0] as NoteClip
        val second = exploded[1] as NoteClip
        assertEquals(0L, first.startTick)
        assertEquals(240L, first.durationTicks)
        assertEquals(480L, second.startTick)
        assertEquals(120L, second.durationTicks) // clamped at clipEndTick = 600L
    }

    @Test
    fun emptyPatternReturnsEmptyExplodedList() {
        val empty = Pattern(id = 4, lengthSteps = 16, notes = emptyList())
        val clip = PatternClip(id = "empty", trackIndex = 0, startTick = 0L, durationTicks = 960L, patternId = 4)
        assertTrue(explodePatternClip(clip, empty).isEmpty())
    }

    @Test
    fun explodesRespectingNonZeroContentOffsetTicks() {
        val pattern =
            Pattern(
                id = 1,
                lengthSteps = 4,
                lengthTicks = 480L,
                notes =
                    listOf(
                        NoteEvent(note = 60, velocity = 1f, startTick = 0L, durationTicks = 120L, padIndex = 0),
                        NoteEvent(note = 62, velocity = 1f, startTick = 240L, durationTicks = 120L, padIndex = 1),
                    ),
            )
        val clip =
            PatternClip(
                id = "pc-offset",
                trackIndex = 2,
                startTick = 1000L,
                durationTicks = 240L,
                patternId = 1,
                contentOffsetTicks = 240L,
            )

        val exploded = explodePatternClip(clip, pattern, idSeed = 7L)
        assertEquals(1, exploded.size)
        val padClip = exploded.single() as PadClip
        assertEquals(1, padClip.padIndex)
        assertEquals(1000L, padClip.startTick)
        assertEquals(120L, padClip.durationTicks)
    }
}
