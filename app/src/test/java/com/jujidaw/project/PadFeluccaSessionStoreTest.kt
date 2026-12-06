package com.jujidaw.project

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaNative
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.felucca.FeluccaParamFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadFeluccaSessionStoreTest {
    @Test
    fun selectPresetAcquiresDetachedPartBindsPadAndEnforcesPoolCap() {
        val fake = FakeDetachedFeluccaNative(maxParts = 8)
        val events = mutableListOf<String>()
        val bindings = mutableListOf<Pair<Int, Int>>()
        val manager = PadFeluccaManager(native = fake) { padIndex, partIndex ->
            bindings += padIndex to partIndex
            events += "bind:$padIndex:$partIndex"
        }
        fake.onReleaseCallback = { handle -> events += "release:$handle" }

        for (pad in 0 until 8) {
            assertTrue(
                "Pad $pad should acquire detached slot",
                manager.selectPreset(pad, FeluccaEngine.ANALOG, presetIndex = 0, outputGain = 0.75f),
            )
            assertTrue(manager.hasFelucca(pad))
        }
        assertEquals(8, fake.activeHandles.size)
        assertTrue(fake.detachedOutputTracks.all { it == 1 })
        assertEquals(List(8) { 0.75f }, fake.outputGains.values.toList())

        // 9th pad fails cleanly when all 8 pool parts are leased.
        assertFalse(manager.selectPreset(8, FeluccaEngine.PHASE, presetIndex = 0))
        assertFalse(manager.hasFelucca(8))
        assertEquals(8, fake.activeHandles.size)

        // Clearing pad 2 unbinds its native pad part BEFORE releasing the pool handle.
        events.clear()
        manager.clearPad(2)
        assertFalse(manager.hasFelucca(2))
        assertNull(manager.stateForPad(2))
        assertTrue(bindings.contains(2 to -1))
        val bindIdx = events.indexOf("bind:2:-1")
        val relIdx = events.indexOfFirst { it.startsWith("release:") }
        assertTrue("Expected unbind before release, got $events", bindIdx in 0 until relIdx)
        assertEquals(7, fake.activeHandles.size)

        assertTrue(manager.selectPreset(8, FeluccaEngine.PHASE, presetIndex = 1))
        assertTrue(manager.hasFelucca(8))
        assertEquals(8, fake.activeHandles.size)
    }

    @Test
    fun outputGainParamNoteAndClearBankBehaveDeterministically() {
        val fake = FakeDetachedFeluccaNative(maxParts = 8)
        val bindings = mutableMapOf<Int, Int>()
        val manager = PadFeluccaManager(native = fake) { padIndex, partIndex ->
            bindings[padIndex] = partIndex
        }

        assertTrue(manager.selectPreset(0, FeluccaEngine.WHEEL, presetIndex = 1, outputGain = 0.5f))
        assertTrue(manager.selectPreset(16, FeluccaEngine.LOFI, presetIndex = 0, outputGain = 0.9f))
        assertEquals(2, fake.activeHandles.size)

        manager.setOutputGain(0, 0.3f)
        val pad0Handle = fake.handleForPadPart(bindings[0]!!)
        assertEquals(0.3f, fake.outputGains[pad0Handle]!!, 1e-6f)

        assertTrue(manager.setParam(0, FeluccaParam.E4, 0.42f))
        assertFalse(manager.setParam(0, FeluccaParam.E4, Float.NaN))
        assertTrue(manager.noteOn(0, 60, 110))
        assertTrue(manager.noteOff(0, 60))

        val state0 = manager.stateForPad(0)
        assertNotNull(state0)
        assertEquals(FeluccaEngine.WHEEL, state0!!.engine)
        assertEquals(0.42f, state0.params[FeluccaParam.E4.nativeId]!!, 1e-6f)

        // Clearing Bank A (0..15) preserves Bank B (16..31).
        manager.clearBank(0)
        assertFalse(manager.hasFelucca(0))
        assertEquals(-1, bindings[0])
        assertTrue(manager.hasFelucca(16))
        assertEquals(1, fake.activeHandles.size)
    }

    @Test
    fun restoreReplaysEnginePresetParamsAndRespectsSynthModeAndVolume() {
        val fake = FakeDetachedFeluccaNative(maxParts = 8)
        val bindings = mutableMapOf<Int, Int>()
        val manager = PadFeluccaManager(native = fake) { padIndex, partIndex ->
            bindings[padIndex] = partIndex
        }

        val savedStates =
            mapOf(
                1 to FeluccaTrackState(
                    engine = FeluccaEngine.TRIO,
                    presetIndex = 2,
                    presetName = "P2",
                    params = mapOf(FeluccaParam.E1.nativeId to 0.65f),
                ),
                4 to FeluccaTrackState(
                    engine = FeluccaEngine.NOISE,
                    presetIndex = 0,
                    presetName = "P0",
                ),
            )
        val padSettings =
            List(32) { index ->
                when (index) {
                    1 -> PadSettings(params = PadParamValues(synthMode = true, volume = 0.4f))
                    4 -> PadSettings(params = PadParamValues(synthMode = false, volume = 0.85f))
                    else -> PadSettings()
                }
            }

        manager.restore(savedStates, padSettings)
        assertTrue(manager.hasFelucca(1))
        assertFalse("Sample-mode pad should not keep Felucca lease on restore", manager.hasFelucca(4))
        assertEquals(1, fake.activeHandles.size)
        val handle = fake.handleForPadPart(bindings[1]!!)
        assertEquals(0.4f, fake.outputGains[handle]!!, 1e-6f)
        assertEquals(listOf(FeluccaEngine.TRIO.nativeId), fake.selectedEngines)
        assertEquals(listOf(2), fake.loadedPresets)
        assertEquals(listOf(FeluccaParam.E1.nativeId to 0.65f), fake.paramWrites)
    }

    private class FakeDetachedFeluccaNative(private val maxParts: Int) : FeluccaNative {
        var onReleaseCallback: ((Long) -> Unit)? = null
        private var nextHandle = 1L
        private var nextPartIdx = 0
        val activeHandles = mutableMapOf<Long, Int>()
        val detachedOutputTracks = mutableListOf<Int>()
        val outputGains = linkedMapOf<Long, Float>()
        val selectedEngines = mutableListOf<Int>()
        val loadedPresets = mutableListOf<Int>()
        val paramWrites = mutableListOf<Pair<Int, Float>>()

        fun handleForPadPart(partIdx: Int): Long =
            activeHandles.entries.first { it.value == partIdx }.key

        override val isAvailable: Boolean = true
        override fun engineCount(): Int = 6
        override fun engineName(engine: Int): String? = FeluccaEngine.fromNativeId(engine)?.displayName
        override fun enginePageTitle(engine: Int, page: Int): String? = "PAGE$page"
        override fun engineHomeKnob(engine: Int, slot: Int): Int = FeluccaParam.E0.nativeId + slot
        override fun enginePresetCount(engine: Int): Int = 3
        override fun enginePresetName(engine: Int, preset: Int): String? = "P$preset"
        override fun enginePresetFx(engine: Int, preset: Int, slot: Int): Int = 0
        override fun paramLabel(engine: Int, paramId: Int): String? = FeluccaParam.fromNativeId(paramId)?.name
        override fun paramFmt(engine: Int, paramId: Int): Int = FeluccaParamFormat.PCT.nativeId
        override fun paramEnumName(engine: Int, paramId: Int, index: Int): String? = null
        override fun paramUnit(engine: Int, paramId: Int): String? = null
        override fun paramMin(engine: Int, paramId: Int): Int = 0
        override fun paramMax(engine: Int, paramId: Int): Int = 127
        override fun paramDef(engine: Int, paramId: Int): Int = 64

        override fun acquirePart(trackIndex: Int): Long = acquireDetachedPart(trackIndex)

        override fun acquireDetachedPart(outputTrack: Int): Long {
            if (activeHandles.size >= maxParts) return 0L
            val h = nextHandle++
            activeHandles[h] = nextPartIdx++
            detachedOutputTracks += outputTrack
            return h
        }

        override fun releasePart(handle: Long) {
            onReleaseCallback?.invoke(handle)
            activeHandles.remove(handle)
        }

        override fun partIndexForHandle(handle: Long): Int = activeHandles[handle] ?: -1

        override fun setPartOutputGain(handle: Long, gain: Float): Boolean {
            if (handle !in activeHandles) return false
            outputGains[handle] = gain
            return true
        }

        override fun bindTrack(handle: Long, trackIndex: Int): Boolean = handle in activeHandles
        override fun selectEngine(handle: Long, engineId: Int): Boolean {
            if (handle !in activeHandles) return false
            selectedEngines += engineId
            return true
        }

        override fun loadPreset(handle: Long, presetIndex: Int): Boolean {
            if (handle !in activeHandles) return false
            loadedPresets += presetIndex
            return true
        }

        override fun setParam(handle: Long, paramId: Int, normalized: Float): Boolean {
            if (handle !in activeHandles) return false
            paramWrites += paramId to normalized
            return true
        }

        override fun noteOn(handle: Long, note: Int, velocity: Int): Boolean = handle in activeHandles
        override fun noteOff(handle: Long, note: Int): Boolean = handle in activeHandles
        override fun allNotesOff(handle: Long, hard: Boolean): Boolean = handle in activeHandles
        override fun getSampleRate(): Double = 48000.0
        override fun getBankSampleRate(): Int = 48000
        override fun isResampling(): Boolean = false
        override fun getDroppedEventCount(): Long = 0L
        override fun getActivePartCount(): Int = activeHandles.size
    }
}
