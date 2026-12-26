package com.jujidaw.ui.mixer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MixerViewModelSafetyTest {
    @Test
    fun `StereoMeterSnapshot safely handles empty or short arrays`() {
        val snap = StereoMeterSnapshot(levels = FloatArray(0), clipped = BooleanArray(0))
        assertEquals(0f, snap.leftLevel(0), 1e-5f)
        assertEquals(0f, snap.rightLevel(15), 1e-5f)
        assertEquals(0f, snap.masterLeft, 1e-5f)
        assertEquals(0f, snap.masterRight, 1e-5f)
        assertFalse(snap.leftClipped(0))
        assertFalse(snap.rightClipped(15))
        assertFalse(snap.masterLeftClipped)
        assertFalse(snap.masterRightClipped)
    }

    @Test
    fun `StereoMeterSnapshot reads populated track and master entries accurately`() {
        val levels = FloatArray(MIXER_STEREO_PEAK_FLOATS)
        val clipped = BooleanArray(MIXER_STEREO_PEAK_FLOATS)
        levels[0] = 0.25f
        levels[1] = 0.75f
        levels[32] = 0.9f
        levels[33] = 0.6f
        clipped[1] = true
        clipped[32] = true

        val snap = StereoMeterSnapshot(levels = levels, clipped = clipped, revision = 7L)
        assertEquals(7L, snap.revision)
        assertEquals(0.25f, snap.leftLevel(0), 1e-5f)
        assertEquals(0.75f, snap.rightLevel(0), 1e-5f)
        assertFalse(snap.leftClipped(0))
        assertTrue(snap.rightClipped(0))
        assertEquals(0.9f, snap.masterLeft, 1e-5f)
        assertEquals(0.6f, snap.masterRight, 1e-5f)
        assertTrue(snap.masterLeftClipped)
        assertFalse(snap.masterRightClipped)
        assertEquals(0f, snap.leftLevel(-1), 1e-5f)
        assertEquals(0f, snap.rightLevel(16), 1e-5f)
    }
}
