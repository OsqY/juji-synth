package com.jujidaw.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class PerformInputMathTest {
    @Test
    fun chromaticCellLocalYNormalizesEveryRowIdentically() {
        val cellH = 100f
        assertEquals(10f, chromaticCellLocalY(touchY = 10f, rowFromTop = 0, cellHeightPx = cellH), 0.001f)
        assertEquals(10f, chromaticCellLocalY(touchY = 110f, rowFromTop = 1, cellHeightPx = cellH), 0.001f)
        assertEquals(50f, chromaticCellLocalY(touchY = 250f, rowFromTop = 2, cellHeightPx = cellH), 0.001f)
        assertEquals(90f, chromaticCellLocalY(touchY = 390f, rowFromTop = 3, cellHeightPx = cellH), 0.001f)
    }

    @Test
    fun chromaticCellLocalYClampsOutOfRangeAndNonFiniteInputs() {
        assertEquals(0f, chromaticCellLocalY(touchY = -20f, rowFromTop = 0, cellHeightPx = 100f), 0.001f)
        assertEquals(100f, chromaticCellLocalY(touchY = 500f, rowFromTop = 1, cellHeightPx = 100f), 0.001f)
        assertEquals(50f, chromaticCellLocalY(touchY = Float.NaN, rowFromTop = 1, cellHeightPx = 100f), 0.001f)
        assertEquals(0f, chromaticCellLocalY(touchY = 20f, rowFromTop = 0, cellHeightPx = 0f), 0.001f)
    }

    @Test
    fun padVisualIntensityMatchesTopLoudVelocityDirection() {
        assertEquals(1f, padVisualIntensityFromNormalizedY(0f), 0.001f)
        assertEquals(0.5f, padVisualIntensityFromNormalizedY(0.5f), 0.001f)
        assertEquals(0f, padVisualIntensityFromNormalizedY(1f), 0.001f)
        assertEquals(0.5f, padVisualIntensityFromNormalizedY(Float.NaN), 0.001f)
        assertEquals(1f, padVisualIntensityFromNormalizedY(-0.5f), 0.001f)
        assertEquals(0f, padVisualIntensityFromNormalizedY(2.5f), 0.001f)
    }
}
