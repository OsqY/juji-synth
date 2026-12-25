package com.jujidaw.ui.sequencer

import com.jujidaw.project.AutomationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AutomationLaneOverlayMathTest {
    @Test
    fun `automationPointFromTouch maps corners, clamps out-of-bounds, and rejects invalid dimensions`() {
        val topLeft = automationPointFromTouch(0f, 0f, 160f, 100f, 16)
        assertNotNull(topLeft)
        assertEquals(0L, topLeft!!.position)
        assertEquals(1f, topLeft.value, 1e-5f)

        val bottomRight = automationPointFromTouch(160f, 100f, 160f, 100f, 16)
        assertNotNull(bottomRight)
        assertEquals(15L, bottomRight!!.position)
        assertEquals(0f, bottomRight.value, 1e-5f)

        val clamped = automationPointFromTouch(-50f, 250f, 160f, 100f, 16)
        assertNotNull(clamped)
        assertEquals(0L, clamped!!.position)
        assertEquals(0f, clamped.value, 1e-5f)

        assertNull(automationPointFromTouch(10f, 10f, 0f, 100f, 16))
        assertNull(automationPointFromTouch(10f, 10f, 160f, -5f, 16))
        assertNull(automationPointFromTouch(10f, 10f, 160f, 100f, 0))
    }

    @Test
    fun `findNearestAutomationPointIndex picks closest within radius and returns -1 otherwise`() {
        val points =
            listOf(
                AutomationPoint(position = 8L, value = 0.5f),
                AutomationPoint(position = 9L, value = 0.5f),
            )
        // Width 160, 16 steps => x=80 for pos 8, x=90 for pos 9, y=50 for value 0.5
        assertEquals(1, findNearestAutomationPointIndex(points, 88f, 50f, 160f, 100f, 16, 20f))
        assertEquals(0, findNearestAutomationPointIndex(points, 81f, 50f, 160f, 100f, 16, 20f))
        assertEquals(-1, findNearestAutomationPointIndex(points, 10f, 10f, 160f, 100f, 16, 20f))
        assertEquals(-1, findNearestAutomationPointIndex(emptyList(), 80f, 50f, 160f, 100f, 16, 20f))
    }

    @Test
    fun `upsertSortedAutomationPoint inserts sorted and replaces duplicate positions`() {
        val initial =
            listOf(
                AutomationPoint(position = 0L, value = 0.2f),
                AutomationPoint(position = 16L, value = 0.8f),
            )
        val inserted = upsertSortedAutomationPoint(initial, AutomationPoint(position = 8L, value = 0.5f))
        assertEquals(listOf(0L, 8L, 16L), inserted.map { it.position })

        val replaced = upsertSortedAutomationPoint(inserted, AutomationPoint(position = 8L, value = 0.9f))
        assertEquals(3, replaced.size)
        assertEquals(0.9f, replaced[1].value, 1e-5f)
    }
}
