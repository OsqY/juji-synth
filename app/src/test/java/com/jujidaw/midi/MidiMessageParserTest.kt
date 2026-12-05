package com.jujidaw.midi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MidiMessageParserTest {
    @Test
    fun parseNoteOnNoteOffControlChangeProgramChangeAndPitchBendWithChannel() {
        val noteOn = parseMidiMessage(byteArrayOf(0x93.toByte(), 60, 112), 0, 3)
        assertEquals(ParsedMidiMessage.NoteOn(channel = 3, note = 60, velocity = 112), noteOn)

        // Note On with velocity 0 normalizes to Note Off preserving channel.
        val velZero = parseMidiMessage(byteArrayOf(0x95.toByte(), 64, 0), 0, 3)
        assertEquals(ParsedMidiMessage.NoteOff(channel = 5, note = 64), velZero)

        val noteOff = parseMidiMessage(byteArrayOf(0x82.toByte(), 67, 0), 0, 3)
        assertEquals(ParsedMidiMessage.NoteOff(channel = 2, note = 67), noteOff)

        val cc = parseMidiMessage(byteArrayOf(0xB4.toByte(), 74, 127), 0, 3) as ParsedMidiMessage.ControlChange
        assertEquals(4, cc.channel)
        assertEquals(74, cc.controller)
        assertEquals(1.0f, cc.value, 1e-6f)

        // Program change is a 2-byte channel message.
        val pc = parseMidiMessage(byteArrayOf(0xCF.toByte(), 27), 0, 2)
        assertEquals(ParsedMidiMessage.ProgramChange(channel = 15, program = 27), pc)

        val bendCenter = parseMidiMessage(byteArrayOf(0xE1.toByte(), 0x00, 0x40), 0, 3) as ParsedMidiMessage.PitchBend
        assertEquals(1, bendCenter.channel)
        assertEquals(0.0f, bendCenter.normalized, 1e-5f)

        val bendMin = parseMidiMessage(byteArrayOf(0xE1.toByte(), 0x00, 0x00), 0, 3) as ParsedMidiMessage.PitchBend
        assertEquals(-1.0f, bendMin.normalized, 1e-5f)

        val bendMax = parseMidiMessage(byteArrayOf(0xE1.toByte(), 0x7F, 0x7F), 0, 3) as ParsedMidiMessage.PitchBend
        assertTrue(bendMax.normalized > 0.99f)
    }

    @Test
    fun invalidOrTruncatedBuffersReturnNullSafely() {
        assertNull(parseMidiMessage(null, 0, 3))
        assertNull(parseMidiMessage(byteArrayOf(0x90.toByte(), 60, 100), -1, 3))
        assertNull(parseMidiMessage(byteArrayOf(0x90.toByte(), 60), 0, 2))
        assertNull(parseMidiMessage(byteArrayOf(0xB0.toByte(), 74), 0, 2))
        assertNull(parseMidiMessage(byteArrayOf(0x90.toByte(), 60, 100), 2, 3))
    }
}
