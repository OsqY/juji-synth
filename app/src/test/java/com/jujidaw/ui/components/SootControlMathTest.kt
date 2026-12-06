package com.jujidaw.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SootControlMathTest {

    @Test
    fun `applyDialDrag increases on upward drag, supports fine mode, and sanitizes invalid inputs`() {
        assertEquals(0.75f, applyDialDrag(0.5f, deltaY = -50f, dragSpanPx = 200f), 1e-4f)
        assertEquals(0.5625f, applyDialDrag(0.5f, deltaY = -50f, dragSpanPx = 200f, fineMode = true), 1e-4f)
        assertEquals(1f, applyDialDrag(0.9f, deltaY = -200f, dragSpanPx = 200f), 1e-4f)
        assertEquals(0f, applyDialDrag(0.1f, deltaY = 200f, dragSpanPx = 200f), 1e-4f)
        assertEquals(0.5f, applyDialDrag(0.5f, deltaY = Float.NaN, dragSpanPx = 200f), 1e-4f)
        assertEquals(0.5f, applyDialDrag(0.5f, deltaY = Float.POSITIVE_INFINITY, dragSpanPx = 200f), 1e-4f)
        assertEquals(0.5f, applyDialDrag(0.5f, deltaY = -20f, dragSpanPx = 0f), 1e-4f)
        assertEquals(0.5f, applyDialDrag(0.5f, deltaY = -20f, dragSpanPx = -100f), 1e-4f)
        assertEquals(0f, applyDialDrag(Float.NaN, deltaY = -20f, dragSpanPx = 200f), 1e-4f)
    }

    @Test
    fun `applyHorizontalDrag increases on rightward drag and clamps safely`() {
        assertEquals(0.75f, applyHorizontalDrag(0.5f, deltaX = 50f, dragSpanPx = 200f), 1e-4f)
        assertEquals(0.25f, applyHorizontalDrag(0.5f, deltaX = -50f, dragSpanPx = 200f), 1e-4f)
        assertEquals(0.5f, applyHorizontalDrag(0.5f, deltaX = Float.NaN, dragSpanPx = 200f), 1e-4f)
        assertEquals(0.5f, applyHorizontalDrag(0.5f, deltaX = 50f, dragSpanPx = 0f), 1e-4f)
    }

    @Test
    fun `applyScrubberDrag quantizes steps within bounds and rejects degenerate params`() {
        assertEquals(125f, applyScrubberDrag(120f, deltaY = -50f, min = 30f, max = 300f, step = 1f, pixelsPerStep = 10f), 1e-4f)
        assertEquals(115f, applyScrubberDrag(120f, deltaY = 50f, min = 30f, max = 300f, step = 1f, pixelsPerStep = 10f), 1e-4f)
        assertEquals(300f, applyScrubberDrag(298f, deltaY = -100f, min = 30f, max = 300f, step = 1f, pixelsPerStep = 10f), 1e-4f)
        assertEquals(30f, applyScrubberDrag(32f, deltaY = 100f, min = 30f, max = 300f, step = 1f, pixelsPerStep = 10f), 1e-4f)
        assertEquals(120f, applyScrubberDrag(120f, deltaY = -50f, min = 30f, max = 300f, step = 0f, pixelsPerStep = 10f), 1e-4f)
        assertEquals(120f, applyScrubberDrag(120f, deltaY = -50f, min = 30f, max = 300f, step = 1f, pixelsPerStep = 0f), 1e-4f)
        assertEquals(120f, applyScrubberDrag(120f, deltaY = Float.POSITIVE_INFINITY, min = 30f, max = 300f, step = 1f, pixelsPerStep = 10f), 1e-4f)
        assertEquals(30f, applyScrubberDrag(Float.NaN, deltaY = -20f, min = 30f, max = 300f, step = 1f, pixelsPerStep = 10f), 1e-4f)
        // Tiny step must not saturate Int.MAX_VALUE and teleport to max
        val tinyStepResult = applyScrubberDrag(0.5f, deltaY = -10f, min = 0f, max = 1f, step = 1e-10f, pixelsPerStep = 10f)
        assertEquals(0.5f, tinyStepResult, 1e-4f)
    }

    @Test
    fun `fader dB conversion round-trips across -60 to +12 dB and matches 0 dB unity`() {
        assertEquals(0f, dbToNormalizedFader(-60f), 1e-4f)
        assertEquals(5f / 6f, dbToNormalizedFader(0f), 1e-4f)
        assertEquals(1f, dbToNormalizedFader(12f), 1e-4f)
        assertEquals(-60f, normalizedFaderToDb(0f), 1e-3f)
        assertEquals(0f, normalizedFaderToDb(5f / 6f), 1e-3f)
        assertEquals(12f, normalizedFaderToDb(1f), 1e-3f)
        assertEquals(0f, dbToNormalizedFader(Float.NaN), 1e-4f)
        assertEquals(-60f, normalizedFaderToDb(Float.NaN), 1e-4f)
    }

    @Test
    fun `meterFillFraction and padVelocityFromY clamp edge and non-finite inputs`() {
        assertEquals(0f, meterFillFraction(Float.NaN), 1e-4f)
        assertEquals(0f, meterFillFraction(Float.NEGATIVE_INFINITY), 1e-4f)
        assertEquals(0f, meterFillFraction(-0.5f), 1e-4f)
        assertEquals(0.42f, meterFillFraction(0.42f), 1e-4f)
        assertEquals(1f, meterFillFraction(1.4f), 1e-4f)

        assertEquals(1f, padVelocityFromY(touchY = 0f, padHeightPx = 100f), 1e-4f)
        assertEquals(0.05f, padVelocityFromY(touchY = 100f, padHeightPx = 100f), 1e-4f)
        assertEquals(0.05f, padVelocityFromY(touchY = 150f, padHeightPx = 100f), 1e-4f)
        assertEquals(1f, padVelocityFromY(touchY = -20f, padHeightPx = 100f), 1e-4f)
        assertEquals(0.85f, padVelocityFromY(touchY = Float.NaN, padHeightPx = 100f), 1e-4f)
        assertEquals(0.85f, padVelocityFromY(touchY = 50f, padHeightPx = 0f), 1e-4f)
    }

    @Test
    fun `faderValueFromTap maps vertical and horizontal taps and clamps non-finite bounds`() {
        assertEquals(1f, faderValueFromTap(positionPx = 10f, totalLengthPx = 120f, insetPx = 10f, vertical = true), 1e-4f)
        assertEquals(0.5f, faderValueFromTap(positionPx = 60f, totalLengthPx = 120f, insetPx = 10f, vertical = true), 1e-4f)
        assertEquals(0f, faderValueFromTap(positionPx = 110f, totalLengthPx = 120f, insetPx = 10f, vertical = true), 1e-4f)
        assertEquals(0f, faderValueFromTap(positionPx = 10f, totalLengthPx = 120f, insetPx = 10f, vertical = false), 1e-4f)
        assertEquals(1f, faderValueFromTap(positionPx = 110f, totalLengthPx = 120f, insetPx = 10f, vertical = false), 1e-4f)
        assertEquals(0f, faderValueFromTap(positionPx = Float.NaN, totalLengthPx = 120f, insetPx = 10f), 1e-4f)
        assertEquals(0f, faderValueFromTap(positionPx = 50f, totalLengthPx = 10f, insetPx = 10f), 1e-4f)
    }
}
