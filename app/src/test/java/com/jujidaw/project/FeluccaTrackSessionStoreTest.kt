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

class FeluccaTrackSessionStoreTest {
    @Test
    fun switchingToFeluccaAcquiresLeaseAndEnforcesEightPartCap() {
        val fake = FakePoolFeluccaNative(maxParts = 8)
        val manager = FeluccaTrackManager(native = fake)

        for (track in 0 until 8) {
            assertTrue("Track $track should acquire", manager.setTrackInstrument(track, TrackInstrumentKind.FELUCCA))
            assertEquals(TrackInstrumentKind.FELUCCA, manager.instrumentForTrack(track))
        }
        assertEquals(8, fake.activeHandles.size)

        // 9th track must fail cleanly without mutating state or leaking handles.
        assertFalse(manager.setTrackInstrument(8, TrackInstrumentKind.FELUCCA))
        assertEquals(TrackInstrumentKind.SUBTRACTIVE, manager.instrumentForTrack(8))
        assertEquals(8, fake.activeHandles.size)

        // Switching track 2 back to SUBTRACTIVE frees a slot for track 8.
        assertTrue(manager.setTrackInstrument(2, TrackInstrumentKind.SUBTRACTIVE))
        assertEquals(TrackInstrumentKind.SUBTRACTIVE, manager.instrumentForTrack(2))
        assertEquals(7, fake.activeHandles.size)

        assertTrue(manager.setTrackInstrument(8, TrackInstrumentKind.FELUCCA))
        assertEquals(TrackInstrumentKind.FELUCCA, manager.instrumentForTrack(8))
        assertEquals(8, fake.activeHandles.size)
    }

    @Test
    fun switchingBackToSubtractiveInvokesClearFxCallbackOnlyWhenLeavingFelucca() {
        val fake = FakePoolFeluccaNative(maxParts = 8)
        val clearedTracks = mutableListOf<Int>()
        val manager = FeluccaTrackManager(
            native = fake,
            onClearPresetFx = { track -> clearedTracks += track },
        )

        assertTrue(manager.setTrackInstrument(1, TrackInstrumentKind.SUBTRACTIVE))
        assertTrue(clearedTracks.isEmpty())

        assertTrue(manager.setTrackInstrument(1, TrackInstrumentKind.FELUCCA))
        assertTrue(clearedTracks.isEmpty())

        assertTrue(manager.setTrackInstrument(1, TrackInstrumentKind.SUBTRACTIVE))
        assertEquals(listOf(1), clearedTracks)
    }

    @Test
    fun restoreResetsPresetFxTrackingCallback() {
        val fake = FakePoolFeluccaNative(maxParts = 8)
        var resetCount = 0
        val manager = FeluccaTrackManager(
            native = fake,
            onResetFxTracking = { resetCount++ },
        )

        manager.restore(emptyMap(), emptyMap())
        assertEquals(1, resetCount)
    }

    @Test
    fun selectEngineLoadPresetSetParamAndSnapshotRestoreRoundTrip() {
        val fake = FakePoolFeluccaNative(maxParts = 8)
        val fxCallbacks = mutableListOf<Pair<Int, List<Int>>>()
        val manager = FeluccaTrackManager(
            native = fake,
            onApplyPresetFx = { track, sends -> fxCallbacks += track to sends },
        )

        assertTrue(manager.setTrackInstrument(3, TrackInstrumentKind.FELUCCA))
        assertTrue(manager.selectEngine(3, FeluccaEngine.WHEEL))
        assertTrue(manager.loadPreset(3, 1))
        assertTrue(manager.setParam(3, FeluccaParam.E6, 0.75f))
        assertFalse(manager.setParam(3, FeluccaParam.E6, Float.NaN))
        assertTrue(manager.noteOn(3, 60, 110))
        assertTrue(manager.noteOff(3, 60))

        // Preset FX hint fired for loadPreset(3, 1), and state records engine/preset/override.
        assertTrue(fxCallbacks.any { it.first == 3 && it.second == listOf(0, 0, 10, 35) })
        val state = manager.stateForTrack(3)
        assertNotNull(state)
        assertEquals(FeluccaEngine.WHEEL, state!!.engine)
        assertEquals(1, state.presetIndex)
        assertEquals(0.75f, state.params[FeluccaParam.E6.nativeId]!!, 1e-6f)

        val savedInstruments = manager.snapshotInstruments()
        val savedStates = manager.snapshotStates()

        // Restoring an empty legacy project releases prior leases.
        manager.restore(emptyMap(), emptyMap())
        assertEquals(0, fake.activeHandles.size)
        assertEquals(TrackInstrumentKind.SUBTRACTIVE, manager.instrumentForTrack(3))
        assertNull(manager.stateForTrack(3))

        // Restoring the saved snapshot re-acquires and replays engine, preset, and overrides without clobbering Mixer FX.
        fxCallbacks.clear()
        fake.clearOperationLog()
        manager.restore(savedInstruments, savedStates)
        assertEquals(1, fake.activeHandles.size)
        assertEquals(TrackInstrumentKind.FELUCCA, manager.instrumentForTrack(3))
        assertEquals(listOf(FeluccaEngine.WHEEL.nativeId), fake.selectedEngines)
        assertEquals(listOf(1), fake.loadedPresets)
        assertEquals(listOf(FeluccaParam.E6.nativeId to 0.75f), fake.paramWrites)
        assertTrue("Project restore must not overwrite saved mixer FX", fxCallbacks.isEmpty())
    }

    private class FakePoolFeluccaNative(private val maxParts: Int) : FeluccaNative {
        private var nextHandle = 1L
        val activeHandles = mutableSetOf<Long>()
        val selectedEngines = mutableListOf<Int>()
        val loadedPresets = mutableListOf<Int>()
        val paramWrites = mutableListOf<Pair<Int, Float>>()

        fun clearOperationLog() {
            selectedEngines.clear()
            loadedPresets.clear()
            paramWrites.clear()
        }

        override val isAvailable: Boolean = true
        override fun engineCount(): Int = 6
        override fun engineName(engine: Int): String? = FeluccaEngine.fromNativeId(engine)?.displayName
        override fun enginePageTitle(engine: Int, page: Int): String? = if (page == 0) "PAGE1" else "PAGE2"
        override fun engineHomeKnob(engine: Int, slot: Int): Int = FeluccaParam.E0.nativeId + slot
        override fun enginePresetCount(engine: Int): Int = 3
        override fun enginePresetName(engine: Int, preset: Int): String? = "P$preset"
        override fun enginePresetFx(engine: Int, preset: Int, slot: Int): Int = listOf(0, 0, 10, 35)[slot]
        override fun paramLabel(engine: Int, paramId: Int): String? = FeluccaParam.fromNativeId(paramId)?.name
        override fun paramFmt(engine: Int, paramId: Int): Int = FeluccaParamFormat.PCT.nativeId
        override fun paramEnumName(engine: Int, paramId: Int, index: Int): String? = null
        override fun paramUnit(engine: Int, paramId: Int): String? = null
        override fun paramMin(engine: Int, paramId: Int): Int = 0
        override fun paramMax(engine: Int, paramId: Int): Int = 127
        override fun paramDef(engine: Int, paramId: Int): Int = 64

        override fun acquirePart(trackIndex: Int): Long {
            if (trackIndex < 0 || activeHandles.size >= maxParts) return 0L
            val h = nextHandle++
            activeHandles += h
            return h
        }

        override fun releasePart(handle: Long) {
            activeHandles.remove(handle)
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
