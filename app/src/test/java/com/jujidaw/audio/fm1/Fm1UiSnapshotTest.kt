package com.jujidaw.audio.fm1

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Fm1UiSnapshotTest {
    @Test
    fun `snapshot equality skips redundant UI updates when unchanged`() {
        val a =
            Fm1UiSnapshot(
                telemetry = Fm1Telemetry(ledButtons = 0x15, ledKeys = 0x03, playing = true, bpm = 128, voicesSounding = 4, selectedTrack = 2),
                channelProgram = 7,
                clockSyncEnabled = true,
                isResampling = false,
                resampleProgressFrames = 0,
                resampleTargetFrames = 44100,
            )
        val b = a.copy(telemetry = a.telemetry.copy())
        val c = a.copy(telemetry = a.telemetry.copy(voicesSounding = 5))

        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test
    fun `pollUiSnapshot returns null safely when native library is not loaded`() {
        assertNull(Fm1NativeBridge.pollUiSnapshot("jiant", 0, IntArray(11)))
    }
}
