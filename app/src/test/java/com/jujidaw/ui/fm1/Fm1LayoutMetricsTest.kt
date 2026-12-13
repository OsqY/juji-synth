package com.jujidaw.ui.fm1

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fm1LayoutMetricsTest {
    @Test
    fun `useFm1LandscapeRail activates only on wide landscape viewports`() {
        assertFalse(useFm1LandscapeRail(maxWidthDp = 412, maxHeightDp = 915))
        assertFalse(useFm1LandscapeRail(maxWidthDp = 599, maxHeightDp = 360))
        assertTrue(useFm1LandscapeRail(maxWidthDp = 840, maxHeightDp = 390))
        assertTrue(useFm1LandscapeRail(maxWidthDp = 1024, maxHeightDp = 768))
        assertFalse(useFm1LandscapeRail(maxWidthDp = 768, maxHeightDp = 1024))
        assertFalse(useFm1LandscapeRail(maxWidthDp = 640, maxHeightDp = 640))
    }

    @Test
    fun `computeFm1LandscapeOledDp clamps cleanly between 160 and 240`() {
        assertEquals(160, computeFm1LandscapeOledDp(maxHeightDp = 200))
        assertEquals(216, computeFm1LandscapeOledDp(maxHeightDp = 270))
        assertEquals(240, computeFm1LandscapeOledDp(maxHeightDp = 294))
        assertEquals(240, computeFm1LandscapeOledDp(maxHeightDp = 500))
    }

    @Test
    fun `defaultFm1KeysExpanded collapses by default in landscape rail and expands in portrait`() {
        assertFalse(defaultFm1KeysExpanded(isLandscapeRail = true))
        assertTrue(defaultFm1KeysExpanded(isLandscapeRail = false))
    }
}
