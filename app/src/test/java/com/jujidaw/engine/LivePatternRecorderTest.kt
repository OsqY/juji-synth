package com.jujidaw.engine

import com.jujidaw.model.NoteEvent
import com.jujidaw.model.Pattern
import com.jujidaw.model.TICKS_PER_STEP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePatternRecorderTest {
    @Test
    fun emptyTakeReturnsNullWithoutMutatingPatterns() {
        val session = LivePatternRecorderSession(originTick = 0L, targetTrack = 2)
        val result = session.finish(endTick = 480L, existingPatterns = emptyList(), preferredPatternId = 0)
        assertNull(result)
    }

    @Test
    fun capturesMelodicKeysAndFlushesOpenNotesAtStopTick() {
        val session = LivePatternRecorderSession(originTick = 480L, targetTrack = 3)
        session.onMelodicNoteOn(note = 60, velocity = 100, trackIndex = 3, currentTick = 480L)
        session.onMelodicNoteOff(note = 60, trackIndex = 3, currentTick = 720L)
        // Held beyond step 16 into bar 2 -> rounds pattern length up to 32 steps.
        session.onMelodicNoteOn(note = 67, velocity = 110, trackIndex = 3, currentTick = 20L * TICKS_PER_STEP)

        val take = session.finish(
            endTick = 22L * TICKS_PER_STEP + 480L,
            existingPatterns = List(16) { id ->
                if (id == 0) {
                    Pattern(id = 0, notes = listOf(NoteEvent(note = 36, velocity = 1f, startTick = 0L, durationTicks = 120L, padIndex = 0)))
                } else {
                    Pattern(id = id)
                }
            },
            preferredPatternId = 0,
        )

        assertNotNull(take)
        val recorded = take!!
        // Pattern 0 was non-empty -> selects first free slot (1)
        assertEquals(1, recorded.pattern.id)
        assertEquals(3, recorded.pattern.trackIndex)
        assertEquals(32, recorded.pattern.lengthSteps)
        assertEquals(480L, recorded.clipStartTick)
        assertTrue(recorded.preferPianoRoll)
        assertEquals(2, recorded.pattern.notes.size)
        assertTrue(recorded.pattern.notes.all { it.isMelodic && it.padIndex == -1 })
        assertEquals(0L, recorded.pattern.notes[0].startTick)
        assertEquals(240L, recorded.pattern.notes[0].durationTicks)
        assertEquals(20L * TICKS_PER_STEP - 480L, recorded.pattern.notes[1].startTick)
        assertTrue(recorded.pattern.notes[1].durationTicks > 0L)
    }

    @Test
    fun capturesPadPerformanceIntoFreePatternSlotWithStepModePreference() {
        val session = LivePatternRecorderSession(originTick = 0L, targetTrack = 1)
        session.onPadHitOn(padIndex = 5, velocity = 127, currentTick = 0L)
        session.onPadHitOff(padIndex = 5, currentTick = 120L)

        val take = session.finish(
            endTick = 960L,
            existingPatterns = List(16) { Pattern(id = it) },
            preferredPatternId = 0,
        )!!

        assertEquals(0, take.pattern.id)
        assertFalse(take.preferPianoRoll)
        assertEquals(16, take.pattern.lengthSteps)
        val hit = take.pattern.notes.single()
        assertFalse(hit.isMelodic)
        assertEquals(5, hit.padIndex)
        assertEquals(5, hit.trackIndex)
    }

    @Test
    fun takesBeyond64StepsClampNotesWithinPatternLengthTicks() {
        val session = LivePatternRecorderSession(originTick = 0L, targetTrack = 0)
        session.onMelodicNoteOn(note = 60, velocity = 100, trackIndex = 0, currentTick = 0L)
        session.onMelodicNoteOff(note = 60, trackIndex = 0, currentTick = 240L)
        // Event starting beyond 64 steps (64 * 120 = 7680 ticks) must not extend past lengthTicks.
        session.onMelodicNoteOn(note = 64, velocity = 100, trackIndex = 0, currentTick = 8000L)
        session.onMelodicNoteOff(note = 64, trackIndex = 0, currentTick = 8240L)

        val take = session.finish(endTick = 8300L, existingPatterns = emptyList(), preferredPatternId = 0)!!
        assertEquals(64, take.pattern.lengthSteps)
        assertEquals(7680L, take.pattern.lengthTicks)
        assertTrue(take.pattern.notes.all { it.startTick + it.durationTicks <= take.pattern.lengthTicks })
    }

    @Test
    fun singletonCoordinatorCountInCancelAndDrainResetCleanly() {
        val fakeScheduler = FakeSynthEngineScheduler()
        val controller = TransportController(sampleRate = 44100, scheduler = fakeScheduler)
        LivePatternRecorder.reset()
        try {
            LivePatternRecorder.start(
                transportController = controller,
                countInBars = 1,
                scopeOverride = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )
            LivePatternRecorder.cancelCountIn()
            assertNull(LivePatternRecorder.countInBeat.value)
            assertFalse(LivePatternRecorder.isRecordingActive.value)
            assertTrue(LivePatternRecorder.drainPendingTakes().isEmpty())
        } finally {
            LivePatternRecorder.reset()
            controller.release()
        }
    }
}
