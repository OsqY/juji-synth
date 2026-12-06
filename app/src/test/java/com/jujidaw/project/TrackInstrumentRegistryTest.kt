package com.jujidaw.project

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaNative
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.felucca.FeluccaParamFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackInstrumentRegistryTest {
    @Test
    fun switchBetweenSubtractiveFeluccaAndFirmwareModulePreservesLeasesAndRollsBackOnFailure() {
        val fakeFelucca = FakePoolFeluccaNative(maxParts = 8)
        val feluccaManager = FeluccaTrackManager(native = fakeFelucca)
        val coordinator = TrackInstrumentCoordinator(feluccaManager)
        val jiant = FakeSoundModuleBackend(moduleId = "jiant", displayName = "JIANT", channelLimit = 6)
        coordinator.registerModule(jiant)

        assertEquals(TrackSoundSource.Subtractive, coordinator.sourceForTrack(0))
        assertNull(coordinator.badgeLabelForTrack(0))

        // Unregistered or invalid channel fails cleanly.
        assertFalse(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("unknown", 0)))
        assertFalse(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 16)))
        assertEquals(TrackSoundSource.Subtractive, coordinator.sourceForTrack(0))

        // Switch Track 0 to Felucca, then to JIANT Ch 1 (channel 0).
        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.Felucca))
        assertEquals(TrackInstrumentKind.FELUCCA, coordinator.kindForTrack(0))
        assertEquals("FELUCCA", coordinator.badgeLabelForTrack(0))
        assertEquals(1, fakeFelucca.activeHandles.size)

        val jiantCh0 = TrackSoundSource.FirmwareModule("jiant", 0)
        assertTrue(coordinator.setTrackSource(0, jiantCh0))
        assertEquals(jiantCh0, coordinator.sourceForTrack(0))
        assertEquals("JIANT CH1", coordinator.badgeLabelForTrack(0))
        assertEquals(0, fakeFelucca.activeHandles.size)

        // Track 1 leases channel 2 (index 1). Trying to move Track 0 onto taken channel 2 rolls back to Ch 1.
        assertTrue(coordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("jiant", 1)))
        assertFalse(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 1)))
        assertEquals(jiantCh0, coordinator.sourceForTrack(0))
        assertEquals(0, jiant.channelForTrack(0))

        // Moving Track 0 to free channel 3 succeeds cleanly without detaching first.
        jiant.detachCalls.clear()
        val jiantCh2 = TrackSoundSource.FirmwareModule("jiant", 2)
        assertTrue(coordinator.setTrackSource(0, jiantCh2))
        assertTrue(jiant.detachCalls.isEmpty())
        assertEquals(2, jiant.channelForTrack(0))
        assertEquals("JIANT CH3", coordinator.badgeLabelForTrack(0))

        // Dispatch NoteOn/NoteOff/CC/PitchBend/ProgramChange and explicit source noteOn/noteOff.
        assertTrue(coordinator.noteOn(0, 60, 110))
        assertTrue(coordinator.noteOff(0, 60))
        val explicitCh4 = TrackSoundSource.FirmwareModule("jiant", 4)
        assertTrue(coordinator.noteOnForSource(0, explicitCh4, 64, 96))
        assertTrue(coordinator.noteOffForSource(0, explicitCh4, 64))
        assertTrue(coordinator.sendTrackCc(0, 74, 0.65f))
        assertTrue(coordinator.pitchBend(0, -0.5f))
        assertTrue(coordinator.programChange(0, 12))
        assertEquals(
            listOf(
                "noteOn:0:60:110:2",
                "noteOff:0:60:2",
                "noteOn:0:64:96:4",
                "noteOff:0:64:4",
                "cc:0:74:0.65:2",
                "bend:0:-0.5:2",
                "pc:0:12:2",
            ),
            jiant.events,
        )
    }

    @Test
    fun snapshotRestoreAndClearHandleBothModernSourcesAndLegacyFeluccaProjects() {
        val fakeFelucca = FakePoolFeluccaNative(maxParts = 8)
        val feluccaManager = FeluccaTrackManager(native = fakeFelucca)
        val coordinator = TrackInstrumentCoordinator(feluccaManager)
        val jiant = FakeSoundModuleBackend(moduleId = "jiant", displayName = "JIANT", channelLimit = 6)
        coordinator.registerModule(jiant)

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.Felucca))
        assertTrue(coordinator.setTrackSource(2, TrackSoundSource.FirmwareModule("jiant", 4)))

        val snapshot = coordinator.snapshotSources()
        val legacyKinds = feluccaManager.snapshotInstruments()
        val feluccaStates = feluccaManager.snapshotStates()

        coordinator.clear()
        assertEquals(0, fakeFelucca.activeHandles.size)
        assertNull(jiant.channelForTrack(2))
        assertEquals(TrackSoundSource.Subtractive, coordinator.sourceForTrack(0))
        assertEquals(TrackSoundSource.Subtractive, coordinator.sourceForTrack(2))

        // Modern snapshot restore re-attaches both Felucca and JIANT channel cleanly.
        coordinator.restore(snapshot, legacyKinds, feluccaStates)
        assertEquals(TrackSoundSource.Felucca, coordinator.sourceForTrack(0))
        assertEquals(TrackSoundSource.FirmwareModule("jiant", 4), coordinator.sourceForTrack(2))
        assertEquals(4, jiant.channelForTrack(2))
        assertEquals(1, fakeFelucca.activeHandles.size)

        // Legacy project JSON (empty trackSoundSources, legacy trackInstruments) restores Felucca cleanly.
        coordinator.restore(
            sources = emptyMap(),
            legacyInstruments = mapOf(5 to TrackInstrumentKind.FELUCCA),
            feluccaStates = mapOf(5 to FeluccaTrackState(engine = FeluccaEngine.PHASE, presetIndex = 0)),
        )
        assertEquals(TrackSoundSource.Subtractive, coordinator.sourceForTrack(2))
        assertNull(jiant.channelForTrack(2))
        assertEquals(TrackSoundSource.Felucca, coordinator.sourceForTrack(5))
    }

    @Test
    fun initSyncsFeluccaSingleDetachDoubleFailureRollbackAndPanicAll() {
        val fakeFelucca = FakePoolFeluccaNative(maxParts = 8)
        var coordinator: TrackInstrumentCoordinator? = null
        val feluccaManager =
            FeluccaTrackManager(
                native = fakeFelucca,
                onTrackInstrumentsChanged = { instruments -> coordinator?.syncFromFelucca(instruments) },
            )
        // Pre-seed Felucca track 3 BEFORE constructing coordinator.
        assertTrue(feluccaManager.setTrackInstrument(3, TrackInstrumentKind.FELUCCA))

        val createdCoordinator = TrackInstrumentCoordinator(feluccaManager).also { coordinator = it }
        assertEquals(mapOf(3 to TrackSoundSource.Felucca), createdCoordinator.trackSources.value)

        val jiant = FakeSoundModuleBackend(moduleId = "jiant", displayName = "JIANT", channelLimit = 6)
        createdCoordinator.registerModule(jiant)

        // Switching FirmwareModule -> Felucca must call detachTrack cleanly ONCE, never twice.
        assertTrue(createdCoordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 0)))
        jiant.detachCalls.clear()
        assertTrue(createdCoordinator.setTrackSource(0, TrackSoundSource.Felucca))
        assertEquals(listOf(0), jiant.detachCalls)

        // Same-module channel switch failure keeps the existing channel lease intact without detaching.
        assertTrue(createdCoordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("jiant", 2)))
        jiant.detachCalls.clear()
        jiant.failNextAttaches = 1
        assertFalse(createdCoordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("jiant", 3)))
        assertTrue(jiant.detachCalls.isEmpty())
        assertEquals(TrackSoundSource.FirmwareModule("jiant", 2), createdCoordinator.sourceForTrack(1))
        assertEquals(2, jiant.channelForTrack(1))

        // panicAll dispatches allNotesOff across active firmware tracks cleanly.
        assertTrue(createdCoordinator.setTrackSource(2, TrackSoundSource.FirmwareModule("jiant", 4)))
        jiant.events.clear()
        createdCoordinator.panicAll()
        assertEquals(listOf("panic:1:2", "panic:2:4"), jiant.events)
    }

    private class FakeSoundModuleBackend(
        override val moduleId: String,
        override val displayName: String,
        private val channelLimit: Int,
    ) : SoundModuleBackend {
        private val trackToChannel = mutableMapOf<Int, Int>()
        val events = mutableListOf<String>()
        val detachCalls = mutableListOf<Int>()
        var failNextAttaches = 0

        fun channelForTrack(trackIndex: Int): Int? = trackToChannel[trackIndex]

        override fun attachTrack(
            trackIndex: Int,
            channel: Int,
        ): Boolean {
            if (failNextAttaches > 0) {
                failNextAttaches--
                return false
            }
            if (channel !in 0 until channelLimit) return false
            if (trackToChannel.any { (t, ch) -> ch == channel && t != trackIndex }) return false
            trackToChannel[trackIndex] = channel
            return true
        }

        override fun detachTrack(trackIndex: Int) {
            detachCalls += trackIndex
            trackToChannel.remove(trackIndex)
        }

        override fun noteOn(
            trackIndex: Int,
            note: Int,
            velocity: Int,
            channel: Int,
        ): Boolean {
            events += "noteOn:$trackIndex:$note:$velocity:$channel"
            return true
        }

        override fun noteOff(
            trackIndex: Int,
            note: Int,
            channel: Int,
        ): Boolean {
            events += "noteOff:$trackIndex:$note:$channel"
            return true
        }

        override fun sendCc(
            trackIndex: Int,
            ccNumber: Int,
            value: Float,
            channel: Int,
        ): Boolean {
            events += "cc:$trackIndex:$ccNumber:$value:$channel"
            return true
        }

        override fun pitchBend(
            trackIndex: Int,
            value: Float,
            channel: Int,
        ): Boolean {
            events += "bend:$trackIndex:$value:$channel"
            return true
        }

        override fun programChange(
            trackIndex: Int,
            program: Int,
            channel: Int,
        ): Boolean {
            events += "pc:$trackIndex:$program:$channel"
            return true
        }

        override fun allNotesOff(
            trackIndex: Int,
            channel: Int,
        ) {
            events += "panic:$trackIndex:$channel"
        }
    }

    private class FakePoolFeluccaNative(private val maxParts: Int) : FeluccaNative {
        private var nextHandle = 1L
        val activeHandles = mutableSetOf<Long>()

        override val isAvailable: Boolean = true
        override fun engineCount(): Int = 6
        override fun engineName(engine: Int): String? = FeluccaEngine.fromNativeId(engine)?.displayName
        override fun enginePageTitle(engine: Int, page: Int): String? = "PAGE$page"
        override fun engineHomeKnob(engine: Int, slot: Int): Int = FeluccaParam.E0.nativeId + slot
        override fun enginePresetCount(engine: Int): Int = 2
        override fun enginePresetName(engine: Int, preset: Int): String? = "P$preset"
        override fun enginePresetFx(engine: Int, preset: Int, slot: Int): Int = 0
        override fun paramLabel(engine: Int, paramId: Int): String? = FeluccaParam.fromNativeId(paramId)?.name
        override fun paramFmt(engine: Int, paramId: Int): Int = FeluccaParamFormat.PCT.nativeId
        override fun paramEnumName(engine: Int, paramId: Int, index: Int): String? = null
        override fun paramUnit(engine: Int, paramId: Int): String? = null
        override fun paramMin(engine: Int, paramId: Int): Int = 0
        override fun paramMax(engine: Int, paramId: Int): Int = 127
        override fun paramDef(engine: Int, paramId: Int): Int = 64
        override fun acquirePart(trackIndex: Int): Long {
            if (trackIndex < 0 || activeHandles.size >= maxParts) return 0L
            return nextHandle++.also { activeHandles += it }
        }
        override fun releasePart(handle: Long) { activeHandles.remove(handle) }
        override fun bindTrack(handle: Long, trackIndex: Int): Boolean = handle in activeHandles
        override fun selectEngine(handle: Long, engineId: Int): Boolean = handle in activeHandles
        override fun loadPreset(handle: Long, presetIndex: Int): Boolean = handle in activeHandles
        override fun setParam(handle: Long, paramId: Int, normalized: Float): Boolean = handle in activeHandles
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
