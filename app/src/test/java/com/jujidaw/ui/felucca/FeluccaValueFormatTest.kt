package com.jujidaw.ui.felucca

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.felucca.FeluccaParamDescriptor
import com.jujidaw.audio.felucca.FeluccaParamFormat
import com.jujidaw.audio.felucca.normalizeParamValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeluccaValueFormatTest {
    @Test
    fun formatsAllFeluccaParameterFormats() {
        val pct = FeluccaParamDescriptor(FeluccaParam.E2, "MIX", FeluccaParamFormat.PCT, 0, 127, 64, null, emptyList())
        assertEquals("0%", formatFeluccaParamValue(pct, 0f))
        assertEquals("50%", formatFeluccaParamValue(pct, 64f / 127f))
        assertEquals("100%", formatFeluccaParamValue(pct, 1f))

        val semi = FeluccaParamDescriptor(FeluccaParam.E1, "INT2", FeluccaParamFormat.SEMI, -24, 24, 0, null, emptyList())
        assertEquals("-24st", formatFeluccaParamValue(semi, 0f))
        assertEquals("0st", formatFeluccaParamValue(semi, 0.5f))
        assertEquals("+24st", formatFeluccaParamValue(semi, 1f))

        val time = FeluccaParamDescriptor(FeluccaParam.ATK, "ATK", FeluccaParamFormat.TIME, 0, 127, 0, null, emptyList())
        assertEquals("1ms", formatFeluccaParamValue(time, 0f))
        assertEquals("104ms", formatFeluccaParamValue(time, 64f / 127f))
        assertEquals("10.0s", formatFeluccaParamValue(time, 1f))

        val cents = FeluccaParamDescriptor(FeluccaParam.E1, "DTN", FeluccaParamFormat.INT, 0, 127, 10, "ct", emptyList())
        assertEquals("10ct", formatFeluccaParamValue(cents, 10f / 127f))

        val signedInt = FeluccaParamDescriptor(FeluccaParam.E1, "SUB", FeluccaParamFormat.INT, -8, 8, 0, null, emptyList())
        assertEquals("-8", formatFeluccaParamValue(signedInt, 0f))
        assertEquals("0", formatFeluccaParamValue(signedInt, 0.5f))
        assertEquals("+8", formatFeluccaParamValue(signedInt, 1f))

        val cutoff = FeluccaParamDescriptor(FeluccaParam.E4, "CUT", FeluccaParamFormat.CUTOFF, 0, 127, 90, null, emptyList())
        assertEquals("30Hz", formatFeluccaParamValue(cutoff, 0f))
        assertEquals("16.0kHz", formatFeluccaParamValue(cutoff, 1f))

        val bipct = FeluccaParamDescriptor(FeluccaParam.FENV, "FENV", FeluccaParamFormat.BIPCT, -64, 63, 0, null, emptyList())
        assertEquals("-100%", formatFeluccaParamValue(bipct, 0f))
        assertEquals("0%", formatFeluccaParamValue(bipct, normalizeParamValue(0, -64, 63)))
        assertEquals("+100%", formatFeluccaParamValue(bipct, 1f))

        val db = FeluccaParamDescriptor(FeluccaParam.E0, "GAIN", FeluccaParamFormat.DB, -12, 12, 0, null, emptyList())
        assertEquals("-12dB", formatFeluccaParamValue(db, 0f))
        assertEquals("0dB", formatFeluccaParamValue(db, 0.5f))
        assertEquals("+12dB", formatFeluccaParamValue(db, 1f))

        val oct = FeluccaParamDescriptor(FeluccaParam.E0, "OCT", FeluccaParamFormat.OCT, -2, 2, 0, null, emptyList())
        assertEquals("-2oct", formatFeluccaParamValue(oct, 0f))
        assertEquals("+2oct", formatFeluccaParamValue(oct, 1f))

        val onOff = FeluccaParamDescriptor(FeluccaParam.MONO, "MONO", FeluccaParamFormat.ONOFF, 0, 1, 0, null, emptyList())
        assertEquals("OFF", formatFeluccaParamValue(onOff, 0f))
        assertEquals("ON", formatFeluccaParamValue(onOff, 1f))

        val enumDesc = FeluccaParamDescriptor(
            FeluccaParam.E0,
            "WAVE",
            FeluccaParamFormat.ENUM,
            0,
            2,
            0,
            null,
            listOf("SAW", "SQR", "TRI"),
        )
        assertEquals("SAW", formatFeluccaParamValue(enumDesc, 0f))
        assertEquals("SQR", formatFeluccaParamValue(enumDesc, 0.5f))
        assertEquals("TRI", formatFeluccaParamValue(enumDesc, 1f))
        assertEquals("SAW", formatFeluccaParamValue(enumDesc, Float.NaN))

        val shortEnum = enumDesc.copy(max = 5)
        assertEquals("5", formatFeluccaParamValue(shortEnum, 1f))
    }

    @Test
    fun factoryPresetTableMatchesUpstreamSpotChecks() {
        // ANALOG preset 0 ("SAW LEAD"): mono=1, cut=90, res=30
        assertEquals(1, feluccaPresetRawValue(FeluccaEngine.ANALOG, 0, FeluccaParam.MONO))
        assertEquals(90, feluccaPresetRawValue(FeluccaEngine.ANALOG, 0, FeluccaParam.E4))
        // ANALOG preset 4 ("ACID"): res=100, fenv=48
        assertEquals(100, feluccaPresetRawValue(FeluccaEngine.ANALOG, 4, FeluccaParam.E5))
        assertEquals(48, feluccaPresetRawValue(FeluccaEngine.ANALOG, 4, FeluccaParam.FENV))
        // LOFI preset 3 ("WAVE LEAD"): WAVE=4 (WRAM), DUTY=92 (VOXA = 11), MONO=1
        assertEquals(4, feluccaPresetRawValue(FeluccaEngine.LOFI, 3, FeluccaParam.E1))
        assertEquals(92, feluccaPresetRawValue(FeluccaEngine.LOFI, 3, FeluccaParam.E2))
        assertEquals(1, feluccaPresetRawValue(FeluccaEngine.LOFI, 3, FeluccaParam.MONO))
        // WHEEL preset 0 ("FULL ORGAN"): REG=15, DRV=20
        assertEquals(15, feluccaPresetRawValue(FeluccaEngine.WHEEL, 0, FeluccaParam.E0))
        // Out-of-bounds preset index safely returns null
        assertNull(feluccaPresetRawValue(FeluccaEngine.PHASE, 99, FeluccaParam.E0))
    }

    @Test
    fun computesWheelDrawbarLevelsAndPercussionOneFootMute() {
        // Registration 15 ("FULL") = "888888888"
        assertEquals(listOf(8, 8, 8, 8, 8, 8, 8, 8, 8), computeWheelDrawbarLevels(15, 0, 0, 0, percMode = 0))
        // Percussion ON mutes the 1' bar (index 8)
        assertEquals(listOf(8, 8, 8, 8, 8, 8, 8, 8, 0), computeWheelDrawbarLevels(15, 0, 0, 0, percMode = 1))
        // Registration 4 ("3BAR") = "888000000" + offsets clamped to 0..8
        assertEquals(listOf(6, 6, 8, 2, 3, 3, 3, 3, 3), computeWheelDrawbarLevels(4, -2, +2, +3, percMode = 0))
        // Registration index clamped safely
        assertEquals(9, computeWheelDrawbarLevels(-5, 0, 0, 0, 0).size)
        assertEquals(9, computeWheelDrawbarLevels(99, 0, 0, 0, 0).size)
    }

    @Test
    fun decodesAllSixteenLofiWaveRamTablesToThirtyTwoSamples() {
        for (table in 0 until 16) {
            val samples = decodeLofiWaveRam(table)
            assertEquals(32, samples.size)
            assertTrue(samples.all { it in 0f..1f })
        }
        // SQ50 (table 0): first 16 samples = 1.0f, last 16 samples = 0.0f
        val sq50 = decodeLofiWaveRam(0)
        assertTrue(sq50.take(16).all { it == 1f })
        assertTrue(sq50.drop(16).all { it == 0f })
        // STAIR (table 15): 4 descending steps
        val stair = decodeLofiWaveRam(15)
        assertEquals(1f, stair[0], 1e-4f)
        assertEquals(10f / 15f, stair[8], 1e-4f)
        assertEquals(5f / 15f, stair[16], 1e-4f)
        assertEquals(0f, stair[24], 1e-4f)
    }
}
