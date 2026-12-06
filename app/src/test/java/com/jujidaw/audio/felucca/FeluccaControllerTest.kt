package com.jujidaw.audio.felucca

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeluccaControllerTest {
    @Test
    fun normalizeAndDenormalizeRoundTripPositiveAndSignedRanges() {
        // Unsigned 0..127
        assertEquals(0f, normalizeParamValue(0, 0, 127), 1e-6f)
        assertEquals(1f, normalizeParamValue(127, 0, 127), 1e-6f)
        assertEquals(0, denormalizeParamValue(0f, 0, 127))
        assertEquals(127, denormalizeParamValue(1f, 0, 127))
        assertEquals(64, denormalizeParamValue(normalizeParamValue(64, 0, 127), 0, 127))

        // Signed -24..24 (TRIO INT2 / INT3)
        assertEquals(0.5f, normalizeParamValue(0, -24, 24), 1e-6f)
        assertEquals(0, denormalizeParamValue(0.5f, -24, 24))
        assertEquals(-24, denormalizeParamValue(-1f, -24, 24))
        assertEquals(24, denormalizeParamValue(2f, -24, 24))

        // Signed -8..8 (WHEEL SUB/BODY/TOP) & -64..63 (FENV)
        assertEquals(0, denormalizeParamValue(0.5f, -8, 8))
        assertEquals(-64, denormalizeParamValue(0f, -64, 63))
        assertEquals(63, denormalizeParamValue(1f, -64, 63))

        // NaN / Inf / zero-span safety
        assertEquals(0f, normalizeParamValue(5, 5, 5), 1e-6f)
        assertEquals(-8, denormalizeParamValue(Float.NaN, -8, 8))
        assertEquals(-8, denormalizeParamValue(Float.POSITIVE_INFINITY, -8, 8))
        assertEquals(5, denormalizeParamValue(0.5f, 5, 5))
    }

    @Test
    fun acquireReturnsNullWhenNativeUnavailableOrPoolExhausted() {
        val unavailable = FakeFeluccaNative(available = false)
        assertNull(FeluccaController.acquire(trackIndex = 0, native = unavailable))

        val fullPool = FakeFeluccaNative(nextHandle = 0L)
        assertNull(FeluccaController.acquire(trackIndex = 0, native = fullPool))
        assertNull(FeluccaController.acquire(trackIndex = -1, native = FakeFeluccaNative()))
    }

    @Test
    fun controllerClampsRejectsInvalidAndDelegatesExactly() {
        val fake = FakeFeluccaNative(nextHandle = 0x00000001_00000002L)
        val controller = FeluccaController.acquire(trackIndex = 3, native = fake)
        assertNotNull(controller)
        controller!!

        assertTrue(controller.selectEngine(FeluccaEngine.WHEEL))
        assertEquals(listOf(0x00000001_00000002L to FeluccaEngine.WHEEL.nativeId), fake.selectedEngines)

        assertTrue(controller.loadPreset(2))
        assertEquals(listOf(0x00000001_00000002L to 2), fake.loadedPresets)
        assertFalse(controller.loadPreset(-1))

        assertTrue(controller.setParam(FeluccaParam.E4, 1.8f))
        assertTrue(controller.setParam(FeluccaParam.E5, -0.4f))
        assertFalse(controller.setParam(FeluccaParam.E4, Float.NaN))
        assertFalse(controller.setParam(FeluccaParam.E4, Float.NEGATIVE_INFINITY))
        assertEquals(
            listOf(
                Triple(0x00000001_00000002L, FeluccaParam.E4.nativeId, 1.0f),
                Triple(0x00000001_00000002L, FeluccaParam.E5.nativeId, 0.0f),
            ),
            fake.paramWrites,
        )

        assertTrue(controller.noteOn(60, 200))
        assertTrue(controller.noteOn(64, 0))
        assertFalse(controller.noteOn(-1, 100))
        assertFalse(controller.noteOn(128, 100))
        assertEquals(
            listOf(
                Triple(0x00000001_00000002L, 60, 127),
                Triple(0x00000001_00000002L, 64, 1),
            ),
            fake.noteOns,
        )

        assertTrue(controller.noteOff(60))
        assertFalse(controller.noteOff(999))
        assertEquals(listOf(0x00000001_00000002L to 60), fake.noteOffs)

        assertTrue(controller.allNotesOff(hard = true))
        assertEquals(listOf(0x00000001_00000002L to true), fake.allNotesOffs)
    }

    @Test
    fun closeIsIdempotentAndSilencesAllSubsequentCalls() {
        val fake = FakeFeluccaNative(nextHandle = 42L)
        val controller = FeluccaController.acquire(trackIndex = 1, native = fake)!!

        controller.close()
        controller.close()  // second close is a no-op

        assertTrue(controller.isClosed)
        assertEquals(listOf(42L), fake.releasedHandles)
        assertFalse(controller.selectEngine(FeluccaEngine.NOISE))
        assertFalse(controller.loadPreset(0))
        assertFalse(controller.setParam(FeluccaParam.ATK, 0.5f))
        assertFalse(controller.noteOn(60, 100))
        assertFalse(controller.noteOff(60))
        assertFalse(controller.allNotesOff())
        assertFalse(controller.bindTrack(2))
        assertTrue(fake.selectedEngines.isEmpty())
        assertTrue(fake.noteOns.isEmpty())
    }

    @Test
    fun loadDescriptorsBuildsImmutableMetadataAcrossAllEngines() {
        val fake = FakeFeluccaNative()
        val descriptors = FeluccaController.loadDescriptors(fake)

        assertEquals(FeluccaEngine.entries.size, descriptors.size)
        val analog = descriptors[0]
        assertEquals(FeluccaEngine.ANALOG, analog.engine)
        assertEquals(listOf("OSC", "FLT"), analog.pageTitles)
        assertEquals(
            listOf(FeluccaParam.E4, FeluccaParam.E5, FeluccaParam.ATK, FeluccaParam.REL),
            analog.homeKnobs,
        )
        assertEquals(FeluccaParam.entries.size, analog.params.size)
        val wave = analog.params.first { it.param == FeluccaParam.E0 }
        assertEquals(FeluccaParamFormat.ENUM, wave.format)
        assertEquals(listOf("SAW", "SQR", "TRI", "SIN", "PWM", "SYNC", "SUB"), wave.enumNames)
        assertEquals(1, analog.presets.size)
        assertEquals(listOf(0, 0, 10, 35), analog.presets[0].fxSends)
    }

    private class FakeFeluccaNative(
        private val available: Boolean = true,
        private val nextHandle: Long = 1L,
    ) : FeluccaNative {
        val releasedHandles = mutableListOf<Long>()
        val selectedEngines = mutableListOf<Pair<Long, Int>>()
        val loadedPresets = mutableListOf<Pair<Long, Int>>()
        val paramWrites = mutableListOf<Triple<Long, Int, Float>>()
        val noteOns = mutableListOf<Triple<Long, Int, Int>>()
        val noteOffs = mutableListOf<Pair<Long, Int>>()
        val allNotesOffs = mutableListOf<Pair<Long, Boolean>>()

        override val isAvailable: Boolean get() = available

        override fun engineCount(): Int = 6
        override fun engineName(engine: Int): String? = FeluccaEngine.fromNativeId(engine)?.displayName
        override fun enginePageTitle(engine: Int, page: Int): String? = if (page == 0) "OSC" else "FLT"
        override fun engineHomeKnob(engine: Int, slot: Int): Int = when (slot) {
            0 -> FeluccaParam.E4.nativeId
            1 -> FeluccaParam.E5.nativeId
            2 -> FeluccaParam.ATK.nativeId
            else -> FeluccaParam.REL.nativeId
        }
        override fun enginePresetCount(engine: Int): Int = 1
        override fun enginePresetName(engine: Int, preset: Int): String? = "PRESET $preset"
        override fun enginePresetFx(engine: Int, preset: Int, slot: Int): Int = listOf(0, 0, 10, 35)[slot]
        override fun paramLabel(engine: Int, paramId: Int): String? = FeluccaParam.fromNativeId(paramId)?.name
        override fun paramFmt(engine: Int, paramId: Int): Int =
            if (paramId == FeluccaParam.E0.nativeId) FeluccaParamFormat.ENUM.nativeId else FeluccaParamFormat.PCT.nativeId
        override fun paramEnumName(engine: Int, paramId: Int, index: Int): String? =
            if (paramId == FeluccaParam.E0.nativeId) {
                listOf("SAW", "SQR", "TRI", "SIN", "PWM", "SYNC", "SUB").getOrNull(index)
            } else {
                null
            }
        override fun paramUnit(engine: Int, paramId: Int): String? = null
        override fun paramMin(engine: Int, paramId: Int): Int = 0
        override fun paramMax(engine: Int, paramId: Int): Int =
            if (paramId == FeluccaParam.E0.nativeId) 6 else 127
        override fun paramDef(engine: Int, paramId: Int): Int = 0

        override fun acquirePart(trackIndex: Int): Long = nextHandle
        override fun releasePart(handle: Long) { releasedHandles += handle }
        override fun bindTrack(handle: Long, trackIndex: Int): Boolean = true
        override fun selectEngine(handle: Long, engineId: Int): Boolean {
            selectedEngines += handle to engineId
            return true
        }
        override fun loadPreset(handle: Long, presetIndex: Int): Boolean {
            loadedPresets += handle to presetIndex
            return true
        }
        override fun setParam(handle: Long, paramId: Int, normalized: Float): Boolean {
            paramWrites += Triple(handle, paramId, normalized)
            return true
        }
        override fun noteOn(handle: Long, note: Int, velocity: Int): Boolean {
            noteOns += Triple(handle, note, velocity)
            return true
        }
        override fun noteOff(handle: Long, note: Int): Boolean {
            noteOffs += handle to note
            return true
        }
        override fun allNotesOff(handle: Long, hard: Boolean): Boolean {
            allNotesOffs += handle to hard
            return true
        }
        override fun getSampleRate(): Double = 48000.0
        override fun getBankSampleRate(): Int = 48000
        override fun isResampling(): Boolean = false
        override fun getDroppedEventCount(): Long = 0L
        override fun getActivePartCount(): Int = 1
    }
}
