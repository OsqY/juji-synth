package com.jujidaw.ui.mixer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixerMeterMathTest {
    @Test
    fun `linearPeakToMeterNormalized maps -60dB to 0dBFS cleanly`() {
        assertEquals(0f, linearPeakToMeterNormalized(0f), 1e-4f)
        assertEquals(0f, linearPeakToMeterNormalized(-0.2f), 1e-4f)
        assertEquals(0f, linearPeakToMeterNormalized(Float.NaN), 1e-4f)
        assertEquals(0f, linearPeakToMeterNormalized(0.001f), 1e-3f)
        assertEquals(0.90f, linearPeakToMeterNormalized(0.5f), 0.01f)
        assertEquals(1f, linearPeakToMeterNormalized(1f), 1e-4f)
        assertEquals(1f, linearPeakToMeterNormalized(1.5f), 1e-4f)
    }

    @Test
    fun `stepMeterBallistic attacks instantly and decays smoothly to zero`() {
        assertEquals(0.85f, stepMeterBallistic(previousNorm = 0.2f, incomingNorm = 0.85f, dtSeconds = 0.03f), 1e-4f)

        var level = 0.85f
        val next = stepMeterBallistic(previousNorm = level, incomingNorm = 0f, dtSeconds = 0.03f)
        assertTrue(next < level && next > 0.8f)

        repeat(100) {
            level = stepMeterBallistic(previousNorm = level, incomingNorm = 0f, dtSeconds = 0.03f)
        }
        assertEquals(0f, level, 1e-6f)
    }

    @Test
    fun `portrait strip widths fit at least 3 tracks beside pinned Master on 412dp phone`() {
        assertEquals(88, mixerChannelStripWidthDp(isLandscape = false))
        assertEquals(78, mixerMasterStripWidthDp(isLandscape = false))
        assertEquals(104, mixerChannelStripWidthDp(isLandscape = true))
        assertEquals(88, mixerMasterStripWidthDp(isLandscape = true))

        val visiblePortrait = visibleChannelStripsCount(viewportWidthDp = 412, isLandscape = false)
        assertTrue("Expected >= 3.5 visible strips, got $visiblePortrait", visiblePortrait >= 3.5f)
    }
}
