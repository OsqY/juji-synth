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

    @Test
    fun streamFramerHandlesPackedPacketsRunningStatusRealtimeAndSysEx() {
        val framer = MidiByteStreamFramer()

        // Packed chord (running status) + interleaved realtime 0xF8 + long SysEx (>32B skipped) + Pitch Bend + CC mod strip
        val longSysEx = ByteArray(40) { idx ->
            when (idx) {
                0 -> 0xF0.toByte()
                39 -> 0xF7.toByte()
                else -> 0x20.toByte()
            }
        }
        val packet =
            byteArrayOf(
                0x90.toByte(), 60, 100, // NoteOn ch0 C4
                0xF8.toByte(),          // Realtime clock (must not clobber running status)
                64, 110,                // Running-status NoteOn ch0 E4
            ) + longSysEx +
                byteArrayOf(
                    0xB0.toByte(), 1, 64,   // Mod strip CC 1
                    0xE0.toByte(), 0x00, 0x60, // Pitch bend strip
                )
        val parsed = framer.feed(packet, 0, packet.size)
        assertEquals(4, parsed.size)
        assertEquals(ParsedMidiMessage.NoteOn(0, 60, 100), parsed[0])
        assertEquals(ParsedMidiMessage.NoteOn(0, 64, 110), parsed[1])
        val cc = parsed[2] as ParsedMidiMessage.ControlChange
        assertEquals(1, cc.controller)
        assertEquals(64f / 127f, cc.value, 1e-5f)
        assertTrue(parsed[3] is ParsedMidiMessage.PitchBend)

        // Split 3-byte NoteOn across two USB packets
        assertTrue(framer.feed(byteArrayOf(0x92.toByte(), 67), 0, 2).isEmpty())
        val tail = framer.feed(byteArrayOf(90), 0, 1)
        assertEquals(listOf(ParsedMidiMessage.NoteOn(2, 67, 90)), tail)
    }

    @Test
    fun streamFramerExtractsMmcSysExAndRealtimeTransportButtonsPreservingRunningStatus() {
        val framer = MidiByteStreamFramer()

        // Running-status NoteOn continues seamlessly across interleaved 0xFA/0xFB/0xFC & 0xF8 real-time bytes
        val runningAndRealtime =
            byteArrayOf(
                0x90.toByte(), 60, 100, // NoteOn C4
                0xFA.toByte(),          // RT Start (preserves runningStatus = 0x90)
                62, 110,                // Running-status NoteOn D4
                0xF8.toByte(),          // RT Clock (ignored, preserves runningStatus)
                0xFB.toByte(),          // RT Continue
                0xFC.toByte(),          // RT Stop
                64, 120,                // Running-status NoteOn E4
            )
        assertEquals(
            listOf(
                ParsedMidiMessage.NoteOn(0, 60, 100),
                ParsedMidiMessage.SystemTransport(0xFA),
                ParsedMidiMessage.NoteOn(0, 62, 110),
                ParsedMidiMessage.SystemTransport(0xFB),
                ParsedMidiMessage.SystemTransport(0xFC),
                ParsedMidiMessage.NoteOn(0, 64, 120),
            ),
            framer.feed(runningAndRealtime, 0, runningAndRealtime.size),
        )

        // MMC SysEx across split USB packets + interleaved 0xF8 clock inside SysEx
        assertTrue(framer.feed(byteArrayOf(0xF0.toByte(), 0x7F, 0x7F), 0, 3).isEmpty())
        val mmcTail =
            framer.feed(
                byteArrayOf(
                    0xF8.toByte(), // real-time clock inside SysEx must not corrupt sysExBuf
                    0x06,
                    0x02,
                    0xF7.toByte(), // MMC Play
                    0xF0.toByte(), 0x7F, 0x00, 0x06, 0x01, 0xF7.toByte(), // MMC Stop (devId=0)
                    0xF0.toByte(), 0x7F, 0x7F, 0x06, 0x06, 0xF7.toByte(), // MMC Rec
                ),
                0,
                16,
            )
        assertEquals(
            listOf(
                ParsedMidiMessage.MmcCommand(0x02),
                ParsedMidiMessage.MmcCommand(0x01),
                ParsedMidiMessage.MmcCommand(0x06),
            ),
            mmcTail,
        )

        // Compact vendor SysEx button, Song Select (0xF3), Tune Request (0xF6), Channel Pressure (0xD0), Poly Aftertouch (0xA0)
        val extra =
            byteArrayOf(
                0xF0.toByte(), 0x00, 0x20, 0x33, 0x01, 0xF7.toByte(),
                0xF3.toByte(), 0x07,
                0xF6.toByte(),
                0xD2.toByte(), 0x40,
                0xA1.toByte(), 60, 100,
            )
        val extraParsed = framer.feed(extra, 0, extra.size)
        assertEquals(5, extraParsed.size)
        assertEquals(ParsedMidiMessage.SysExButton("00203301"), extraParsed[0])
        assertEquals(ParsedMidiMessage.SongSelect(7), extraParsed[1])
        assertEquals(ParsedMidiMessage.SystemTransport(0xF6), extraParsed[2])
        val chPres = extraParsed[3] as ParsedMidiMessage.ChannelPressure
        assertEquals(2, chPres.channel)
        assertEquals(64f / 127f, chPres.normalized, 1e-5f)
        assertEquals(ParsedMidiMessage.PolyAftertouch(1, 60, 100), extraParsed[4])
    }

    @Test
    fun `framer suppresses oversized SysEx and preserves running status across interleaved clock bytes`() {
        val framer = MidiByteStreamFramer()
        val oversized =
            ByteArray(40).apply {
                this[0] = 0xF0.toByte()
                for (i in 1..38) this[i] = 0x41
                this[39] = 0xF7.toByte()
            }
        assertEquals(emptyList<ParsedMidiMessage>(), framer.feed(oversized, 0, oversized.size))

        val stream =
            byteArrayOf(
                0x90.toByte(),
                0xF8.toByte(), // real-time clock mid-message
                60,
                0xF8.toByte(),
                100,
                64, // running status NoteOn ch 0
                90,
            )
        assertEquals(
            listOf(
                ParsedMidiMessage.NoteOn(channel = 0, note = 60, velocity = 100),
                ParsedMidiMessage.NoteOn(channel = 0, note = 64, velocity = 90),
            ),
            framer.feed(stream, 0, stream.size),
        )
    }
}
