package com.jujidaw.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class SootThemeContrastTest {

    private fun contrastRatio(a: Color, b: Color): Double {
        val lumA = a.luminance().toDouble()
        val lumB = b.luminance().toDouble()
        val lighter = max(lumA, lumB)
        val darker = min(lumA, lumB)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun `soot surface ramp rises monotonically from soot0 to soot3`() {
        val c = DefaultSootColors
        assertTrue(c.soot0.luminance() < c.soot1.luminance())
        assertTrue(c.soot1.luminance() < c.soot2.luminance())
        assertTrue(c.soot2.luminance() < c.soot3.luminance())
    }

    @Test
    fun `text, focal amber, functional state roles, and M3 inverse surfaces pass WCAG AA contrast`() {
        val c = DefaultSootColors
        assertTrue(contrastRatio(c.textPrimary, c.soot1) >= 10.0)
        assertTrue(contrastRatio(c.textSecondary, c.soot1) >= 4.5)
        assertTrue(contrastRatio(c.onAmber, c.amber) >= 7.0)
        assertTrue(contrastRatio(c.amber, c.soot1) >= 7.0)
        assertTrue(contrastRatio(c.onSignalTeal, c.signalTeal) >= 7.0)
        assertTrue(contrastRatio(c.onStatePlay, c.statePlay) >= 4.5)
        assertTrue(contrastRatio(c.onStateRecord, c.stateRecord) >= 4.5)
        assertTrue(contrastRatio(c.onStateSolo, c.stateSolo) >= 7.0)
        assertTrue(contrastRatio(c.textPrimary, c.stateMute) >= 4.5)

        val scheme = sootDarkColorScheme(c)
        assertTrue(contrastRatio(scheme.inverseOnSurface, scheme.inverseSurface) >= 10.0)
    }

    @Test
    fun `sootDarkColorScheme propagates custom SootColors overrides`() {
        val customAmber = Color(0xFF00C2FF)
        val customSoot0 = Color(0xFF050607)
        val custom = DefaultSootColors.copy(amber = customAmber, soot0 = customSoot0)
        val scheme = sootDarkColorScheme(custom)

        assertEquals(customAmber, scheme.primary)
        assertEquals(customSoot0, scheme.background)
        assertEquals(customSoot0, scheme.inverseOnSurface)
    }

    @Test
    fun `clipHue handles negative indices and Int MIN_VALUE safely`() {
        assertEquals(ClipHueAnchors.first(), clipHue(0))
        assertEquals(ClipHueAnchors.last(), clipHue(-1))
        assertTrue(clipHue(Int.MIN_VALUE) in ClipHueAnchors)
        assertTrue(clipHue(Int.MAX_VALUE) in ClipHueAnchors)
    }
}
