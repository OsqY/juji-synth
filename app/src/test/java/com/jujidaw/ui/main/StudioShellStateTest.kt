package com.jujidaw.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioShellStateTest {

    @Test
    fun `studio exposes exactly three top-level workspaces and complete sub-modes`() {
        assertEquals(
            listOf("Arrange", "Create", "Mix"),
            StudioWorkspace.entries.map { it.label },
        )
        assertEquals(
            listOf("Perform", "Shape", "Sequence", "Boxes"),
            CreateSubMode.entries.map { it.label },
        )
        assertEquals(
            listOf("Pads", "Keys"),
            PerformMode.entries.map { it.label },
        )
        assertEquals(
            listOf("Project", "Settings", "Help"),
            UtilityDestination.entries.map { it.label },
        )
    }

    @Test
    fun `formatTransportPosition zero-pads bars and sanitizes negative or degenerate inputs`() {
        assertEquals("001.1.1", formatTransportPosition(bar = 0, beat = 0, tick = 0L))
        assertEquals("012.4.4", formatTransportPosition(bar = 11, beat = 3, tick = 720L, ticksPerStep = 240))
        assertEquals("001.1.1", formatTransportPosition(bar = -5, beat = -2, tick = -100L))
        assertEquals("001.1.1", formatTransportPosition(bar = 0, beat = 0, tick = 480L, ticksPerStep = 0))
        assertEquals("${Int.MAX_VALUE}.${Int.MAX_VALUE}.1", formatTransportPosition(bar = Int.MAX_VALUE, beat = Int.MAX_VALUE, tick = 0L))
    }

    @Test
    fun `clampStudioBpm and formatStudioBpm enforce 30 to 300 BPM and sanitize non-finite inputs`() {
        assertEquals(30f, clampStudioBpm(10f), 1e-4f)
        assertEquals(300f, clampStudioBpm(450f), 1e-4f)
        assertEquals(128f, clampStudioBpm(128f), 1e-4f)
        assertEquals(STUDIO_DEFAULT_BPM, clampStudioBpm(Float.NaN), 1e-4f)
        assertEquals(STUDIO_DEFAULT_BPM, clampStudioBpm(Float.POSITIVE_INFINITY), 1e-4f)
        assertEquals("128", formatStudioBpm(128.4f))
        assertEquals("120", formatStudioBpm(Float.NaN))
    }

    @Test
    fun `useUnifiedTopBar activates only on wide landscape viewports`() {
        assertTrue(useUnifiedTopBar(screenWidthDp = 720, isLandscape = true))
        assertTrue(useUnifiedTopBar(screenWidthDp = 640, isLandscape = true))
        assertFalse(useUnifiedTopBar(screenWidthDp = 639, isLandscape = true))
        assertFalse(useUnifiedTopBar(screenWidthDp = 720, isLandscape = false))
        assertFalse(useUnifiedTopBar(screenWidthDp = 412, isLandscape = false))
    }
}
