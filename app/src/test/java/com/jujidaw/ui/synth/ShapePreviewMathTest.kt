package com.jujidaw.ui.synth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapePreviewMathTest {
    @Test
    fun octaveClampingStaysWithinC2ToC5() {
        assertEquals(2, clampPreviewBaseOctave(-1))
        assertEquals(2, clampPreviewBaseOctave(2))
        assertEquals(4, clampPreviewBaseOctave(4))
        assertEquals(5, clampPreviewBaseOctave(8))
    }

    @Test
    fun releaseWithoutHoldTurnsNoteOffImmediately() {
        val events = mutableListOf<Pair<String, Int>>()
        val session = ShapePreviewSession(
            onNoteOn = { note, vel -> events += "on:$vel" to note },
            onNoteOff = { note -> events += "off" to note },
        )

        session.pressNote(60, 100)
        session.releaseNote(60)
        assertTrue(session.heldNotes.isEmpty())
        assertEquals(listOf("on:100" to 60, "off" to 60), events)
    }

    @Test
    fun holdLatchesNotesUntilHoldDisabledOrReleaseAll() {
        val events = mutableListOf<Pair<String, Int>>()
        val session = ShapePreviewSession(
            onNoteOn = { note, vel -> events += "on:$vel" to note },
            onNoteOff = { note -> events += "off" to note },
        )

        session.setHoldEnabled(true)
        session.pressNote(60, 100)
        session.pressNote(64, 100)
        // Releasing finger while Hold is ON keeps notes sounding.
        session.releaseNote(60)
        assertEquals(setOf(60, 64), session.heldNotes)
        assertEquals(listOf("on:100" to 60, "on:100" to 64), events)

        // Pressing already-latched note retriggers or toggles clean without duplicate leaks; turning Hold off releases all.
        session.setHoldEnabled(false)
        assertTrue(session.heldNotes.isEmpty())
        assertEquals(
            listOf("on:100" to 60, "on:100" to 64, "off" to 60, "off" to 64),
            events,
        )
    }

    @Test
    fun releaseAllClearsChordNotesOnDispose() {
        val released = mutableListOf<Int>()
        val session = ShapePreviewSession(
            onNoteOn = { _, _ -> },
            onNoteOff = { note -> released += note },
        )

        session.pressChord(SHAPE_PREVIEW_CHORD_NOTES, velocity = 96)
        assertEquals(setOf(60, 63, 67), session.heldNotes)

        session.releaseAll()
        assertTrue(session.heldNotes.isEmpty())
        assertEquals(listOf(60, 63, 67), released)
    }

    @Test
    fun overlappingPressesRefCountUntilLastFingerLifts() {
        val events = mutableListOf<Pair<String, Int>>()
        val session = ShapePreviewSession(
            onNoteOn = { note, vel -> events += "on:$vel" to note },
            onNoteOff = { note -> events += "off" to note },
        )

        session.pressNote(60, 100)
        session.pressNote(60, 100)
        session.releaseNote(60)
        // One finger still active -> no premature note-off
        assertEquals(setOf(60), session.heldNotes)
        assertEquals(listOf("on:100" to 60), events)

        session.releaseNote(60)
        assertTrue(session.heldNotes.isEmpty())
        assertEquals(listOf("on:100" to 60, "off" to 60), events)
    }
}
