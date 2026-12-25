package com.jujidaw.ui.timeline

import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineAutomationDragMathTest {
    @Test
    fun `zero pixel drag preserves automation value without inversion`() {
        for (v in listOf(0.0f, 0.2f, 0.5f, 0.8f, 1.0f)) {
            assertEquals(v, computeDraggedAutomationValue(v, laneHeightPx = 100f, dragDeltaY = 0f), 1e-5f)
        }
    }

    @Test
    fun `dragging up increases value and dragging down decreases value`() {
        assertEquals(0.75f, computeDraggedAutomationValue(0.5f, laneHeightPx = 100f, dragDeltaY = -25f), 1e-5f)
        assertEquals(0.25f, computeDraggedAutomationValue(0.5f, laneHeightPx = 100f, dragDeltaY = 25f), 1e-5f)
    }

    @Test
    fun `over-dragging clamps cleanly to unit range`() {
        assertEquals(1.0f, computeDraggedAutomationValue(0.8f, laneHeightPx = 100f, dragDeltaY = -200f), 1e-5f)
        assertEquals(0.0f, computeDraggedAutomationValue(0.2f, laneHeightPx = 100f, dragDeltaY = 200f), 1e-5f)
    }

    @Test
    fun `invalid lane heights return clamped current value`() {
        assertEquals(0.6f, computeDraggedAutomationValue(0.6f, laneHeightPx = 0f, dragDeltaY = 50f), 1e-5f)
        assertEquals(0.6f, computeDraggedAutomationValue(0.6f, laneHeightPx = -10f, dragDeltaY = 50f), 1e-5f)
        assertEquals(1.0f, computeDraggedAutomationValue(1.4f, laneHeightPx = Float.NaN, dragDeltaY = 10f), 1e-5f)
    }
}
